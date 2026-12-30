// Имитатор моста BMPCC Bridge для разработки и автотестов без железа.
//   node tools/mock-bridge.mjs [порт=8788]
// Веб-клиент с этим имитатором: http://127.0.0.1:<порт>/?host=127.0.0.1:<порт> — без ?host страница пойдёт искать НАСТОЯЩИЙ мост.
// Отдаёт /api/state, принимает /api/raw (применяет команды «assign» к своим значениям и возвращает их как эхо
// камеры), /api/power, /api/resync — как настоящий мост. Исходные значения сняты с реальной Pocket 4K.
// Поворотная голова (имитация): /api/ptz* с «мёртвой рукой» 1 с и номерами команд; /api/mockhead — журнал команд;
// /api/mockfz?on=1 — блок FZ-1 (фокус и зум на объективе) «найден»; оновлення моста й блока — /api/mockver, /api/mockfz (нижче).
// Помехи для проверки залипания: /api/mockfault?delay=мс&busy=0..1&drop=0..1 (задержка, «503 busy», обрыв);
// all=1 — те же помехи и на /api/state и /api/raw (связь с камерой); head=1 — голова не подтверждает команд (но едет).
// deaf=1 — голова не слышит радио: стоит и не подтверждает, а мост жив (похоже на случай 25.12.2026, 11:35, настоящая голова).
// Программы движения ведёт тот же двигатель, что в прошивке (src/motion.*): имитатор сам собирает tools/motion/rig.cpp
// (нужен c++) и держит его рядом; голова — модель со своими, неточными скоростями. /api/mocktrue — где голова «на самом деле» и сколько всего
// послали кольцу фокуса (focus);
// /api/mockbump?pan=&tilt= — голову повернули рукой (мост об этом не знает).
//   MOCK_REAL=192.168.1.50 node mock-bridge.mjs … — СТЕНД С НАСТОЯЩИМ ЖЕЛЕЗОМ: двигатель здесь, а ступени едут настоящей
//   голове через прошитый мост (BMPCC Link), камера — тоже настоящая (состояние и команды передаются мосту как есть).
//   Так новая прошивка проверяется вместе с программой до прошивания. Банки точек — только в памяти имитатора.
// BMPCC Link (src/link.h) — на том же номере порта, только UDP: стенд указывает его программе (Link.port), обычные программы ходят
// на 5006 и сюда не попадают. Помехи Link: /api/mockfault?uloss=0..1 (потеря каждого пакета, в каждую сторону) &udmin=&udmax= (мс, в одну сторону);
// &umute=мс&uevery=мс — каждые uevery мс столько мс не доходят ответы моста, а команды к нему доходят (uback=1 — не доходят и они).
// /api/mockboot?down=5000&cam=3000&say=1500 — міст перезапустився, як справжній: down мс мовчить (HTTP і Link), камеру знаходить через cam мс
//   від старту (cam=-1 — камери немає), ще через say мс — «під’єднана», далі надходять значення. new=1 — прошивка від 2.2.15: номер сесії й
//   лічильник змін ніколи не повторюються; без цього — як до неї: сесія з 1, лічильник з 0. v= — інша версія прошивки, set=1.14:20030000 —
//   поки міст мовчав, у камері змінили значення; /api/mockseq?v=4600 — міст працює давно (лічильник великий); /api/mockcam?on=0|1 — камеру
//   вимкнули чи ввімкнули; /api/mockset?k=1.14&hex=20030000 — значення змінили на самій камері; /api/mockfault?tick=1000 — камера щосекунди шле напругу; &uswap=0..1 — частка пакетів Link, що приходять не по черзі.
//   MOCK_TRACE=файл — ход двигателя (ступени, положение, фаза, поправки) и всё, что программа сообщает о картинке.
//   MOCK_OLD=1 — отвечать как прошивка до 23.12.2026 (без motion, phase, eta): проверить программы со старым мостом.
import { spawn, spawnSync } from 'node:child_process';
import dgram from 'node:dgram';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseStream, fromHex, toHex } from '../web/protocol.js';

const port = Number(process.argv[2] || 8788);
const state = new Map();       // 'c.p' -> {cat,param,type,hex,seq}
let seq = 0, epoch = 1;
// camera — що задано в самій камері: перезапуск моста цього не змінює, міст лише дізнається все наново
const camera = new Map();
const put = (cat, param, type, hex) => { const e = { cat, param, type, hex, seq: ++seq }; state.set(`${cat}.${param}`, e); camera.set(`${cat}.${param}`, e); };
const dump = [[12, 14, 1, '00'], [1, 14, 3, '800c0000'], [1, 7, 1, '01'], [1, 15, 1, '0301'], [9, 7, 2, '8702520400000000' + '10270000'],
  [1, 8, 1, '00'], [1, 2, 2, '4e0c0000'], [0, 2, 128, 'c4270000'], [0, 3, 128, '0000'], [0, 7, 2, '5000'], [9, 1, 1, '000000'],
  [3, 3, 1, '01321401'], [9, 5, 1, '000d0005'], [9, 6, 1, '0001'], [1, 9, 2, '1e001e00001070080000'], [1, 12, 3, '64000000'],
  [1, 10, 1, '00'], [9, 2, 2, '0000000000000000'], [10, 0, 1, '0305'], [9, 0, 2, '6f2e64000b00'],
  [12, 0, 1, '02000100'], [12, 2, 5, '31'], [12, 3, 1, '3d00']];
dump.forEach(([c, p, t, h]) => put(c, p, t, h));

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Methods': 'GET, POST, OPTIONS', 'Access-Control-Allow-Headers': 'Content-Type', 'Cache-Control': 'no-store' };
const send = (res, code, obj) => { res.writeHead(code, { ...cors, 'Content-Type': 'application/json' }); res.end(JSON.stringify(obj)); };

// late, latems — частка відповідей, що приходять на стільки мс пізніше: команду вже виконано, загубився пакет відповіді; lost — не приходять зовсім
const fault = { delay: 0, busy: 0, drop: 0, all: 0, head: 0, deaf: 0, oneway: 0, cut: 0, tick: 0, uswap: 0, uloss: 0, udmin: 0, udmax: 0, umute: 0, uevery: 3000, uback: 0, late: 0, lost: 0, latems: 3000, road: 0, oldlink: Number(process.env.MOCK_OLDLINK || 0) };
// road — довга дорога до моста, мс в один бік (виміряно 25.12.2026 о 05:36: пінг 0,8–2 с, запит новим з’єднанням 2,6–3,7 с)
const way = () => fault.road * (0.8 + Math.random() * 0.6), again = () => (Math.random() < 0.12 ? 1000 : 0);      // again — пакет загубився, TCP досилає за 1 с
// Категории, которые «камера» НЕ отражает эхом. Настоящая Pocket 4K сообщает лишь ~36 параметров (нет всей категории 8 —
// коррекции цвета, нет звука 2.x и почти всего экрана 4.x) и принятые команды в них не отзывает: клиент не видит, что задано.
// MOCK_SILENT=2,4,8 node mock-bridge.mjs … (или /api/mocksilent?cats=2,4,8) — повторить это поведение.
const ble = { state: 'connected', error: '', pin: '' };      // /api/mockble
const silent = new Set(String(process.env.MOCK_SILENT ?? '').split(',').filter(Boolean).map(Number));
const PROTO = { id: 'zifon-yt1500', name: 'Zifon YT1500Pro (канал 00)', zoom: false };
const head = { pan: 0, tilt: 0, zoom: 0, focus: 0, until: 0, lensUntil: 0, seq: 0, ok: 0, lost: 0, loop: false, banks: Array.from({ length: 10 }, () => []) };
const REAL = process.env.MOCK_REAL || '', OLD = !!process.env.MOCK_OLD;

// ---- двигатель программ — отдельным процессом (tools/motion/rig.cpp)
const tune = { idle: 0, creep: [-1, -1] }, FACTORY_CREEP = [0, 0.45];      // доведення руху (у прошивці — /api/ptz/cal?idle=&creep=&creepPan=)
const eng = { runs: 0, st: [0, 0], pos: [0, 0], cam: [0, 0], phase: 0, at: 0, n: 0, left: 0, tries: 0, stuck: 0, seen: 9900, taught: 0, odo: [0, 0], table: null, max: [18.8, 4.5], bank: -1, eye: false, err: '', seenAt: 0, since: 0 };
const PHASES = ['idle', 'move', 'settle', 'align', 'hold'];
const etas = new Map(); let etaId = 0; const sees = [];
const rig = (() => {
  const dir = path.join(path.dirname(fileURLToPath(import.meta.url)), '../..');
  const src = ['tools/motion/rig.cpp', 'src/motion.cpp', 'tools/motion/head.h', 'src/motion.h'].map((f) => path.join(dir, f));
  const bin = path.join(os.tmpdir(), 'bmpcc-motion-rig');
  const fresh = fs.existsSync(bin) && src.every((f) => fs.statSync(f).mtimeMs < fs.statSync(bin).mtimeMs);
  if (!fresh) { const r = spawnSync('c++', ['-std=c++11', '-O2', '-o', bin, src[0], src[1]], { encoding: 'utf8' }); if (r.status !== 0) { console.log('motion engine: not built —', r.error?.message || r.stderr); return null; } }
  const p = spawn(bin, REAL ? [] : ['7'], { stdio: ['pipe', 'pipe', 'inherit'] });
  let buf = '';
  p.stdout.on('data', (d) => { buf += d; let e; while ((e = buf.indexOf('\n')) >= 0) { rigLine(buf.slice(0, e).split(' ')); buf = buf.slice(e + 1); } });
  return p;
})();
const trace = process.env.MOCK_TRACE ? fs.createWriteStream(process.env.MOCK_TRACE) : null; let traced = '';
const note = (...a) => trace?.write(Date.now() + ' ' + a.join(' ') + '\n');
const tell = (l) => { if (rig) rig.stdin.write(l + '\n'); };
const udp = REAL ? dgram.createSocket('udp4') : null, me = (Math.random() * 2 ** 32) >>> 0;
let sent = [0, 0], sentAt = 0, stops = 0;
function toHead() {                                     // настоящей голове: ступени — потоком, «стоп» — пачкой
  if (!udp) return;
  const now = Date.now(), run = eng.st[0] || eng.st[1], same = sent[0] === eng.st[0] && sent[1] === eng.st[1];
  if (!run && !same) stops = 6;
  if (run ? same && now - sentAt < 35 : !stops) return;
  const b = Buffer.alloc(run ? 20 : 12); b.write('BL'); b[2] = 1; b[3] = run ? 77 : 88; b.writeUInt32LE(me, 4); b.writeUInt32LE(now % 1e9, 8);
  if (run) { b.writeInt16LE(Math.round(eng.st[0] * 125), 12); b.writeInt16LE(Math.round(eng.st[1] * 125), 14); } else stops--;
  udp.send(b, 5006, REAL); sent = [...eng.st]; sentAt = now;
}
function rigLine(a) {
  const v = a.map(Number);
  if (a[0] === 'T') {
    const was = eng.phase, before = [...eng.st, eng.at, eng.tries];
    if (v[1] || v[2]) { if (fault.head || fault.oneway) head.lost += 10; else head.ok += 10; }      // голова підтверджує пакети й тоді, коли її веде програма
    Object.assign(eng, { st: [v[1], v[2]], pos: [v[3], v[4]], seen: v[11], taught: v[12], cam: [v[14], v[15]], odo: [v[16], v[17]] });
    if (v[18] !== eng.runs) return;                       // рушій ще не прочитав наш «run»: його «стою» — про те, що було до пуску
    Object.assign(eng, { phase: v[5], at: v[6], n: v[7], left: v[8], tries: v[9], stuck: v[10] });
    if (trace) { const k = [v[1], v[2], v[5], v[6], v[9]].join(' '); if (k !== traced) { traced = k; note('T', k, v[3], v[4], v[11]); } }
    if (eng.bank >= 0 && !eng.phase && was) { eng.bank = -1; eng.err = eng.stuck ? 'stuck' : ''; }
    if (eng.phase === 1 && (was !== 1 || eng.at !== before[2] || eng.tries !== before[3])) eng.legAt = Date.now();
    // cut=1 — вада прошивки 2.2.8 (24.12.2026, на справжній голові): переїзд, довший за 3 с, обривається на зміні ступеня, хоча голова відповідає
    if (eng.bank >= 0 && fault.cut && eng.phase === 1 && Date.now() - eng.legAt > 3000 && (v[1] || v[2]) && (v[1] !== before[0] || v[2] !== before[1])) {
      eng.bank = -1; eng.err = 'no_head'; tell('stop'); hlog({ type: 'cut', at: eng.at, pos: [...eng.pos] });
    }
    if (eng.bank >= 0 && fault.head && Date.now() - eng.since > 3000) { eng.bank = -1; eng.err = 'no_head'; tell('stop'); }
    toHead();
  } else if (a[0] === 'V') { eng.table = [v.slice(1, 9), v.slice(9, 17)]; eng.max = v.slice(17, 19); }
  else if (a[0] === 'E') { etas.get(a[1])?.(v.slice(2)); etas.delete(a[1]); }
  else if (a[0] === 'U') sees.shift()?.(v[1] === 1);
}
const stepOf = (v) => (Math.abs(v) <= 0.02 ? 0 : Math.sign(v) * Math.min(8, Math.max(1, Math.ceil(Math.abs(v) * 8 - 0.01))));
const wire = (pts) => `${pts.length} ` + pts.map((p) => [p[0], p[1], p[2], Math.round(p[3] * 10), p[4], Math.round(p[5] * 10), Math.round(p[6] * 10)].join(' ')).join(' ');
const eta = (pts) => new Promise((ok) => { if (!rig || !pts.length) return ok(pts.map(() => 0)); const id = `e${++etaId}`; etas.set(id, ok); tell(`eta ${id} ${wire(pts)}`); });
const sendBank = async (res, b) => { const pts = head.banks[b]; send(res, 200, OLD ? { bank: b, points: pts.map((p) => p.slice(0, 6)) } : { bank: b, points: pts, eta: await eta(pts) }); };
const progStop = (err = '') => { if (eng.bank >= 0) { eng.bank = -1; eng.err = err; tell('stop'); } };
// міст від 2.2.13 розрізняє, кому «рух» і «стоп»: 1 — голові, 2 — зуму й фокусу, 3 — усім (старий — завжди всім)
const apart = () => !OLD && !fault.oldlink && !br.old;
const done = [];                                             // останні номери натискань (id) /api/ptz/point
const WHO = { head: 1, lens: 2 };
const headLog = [];
const hlog = (e) => { note('H', JSON.stringify(e)); headLog.push({ t: Date.now(), ...e }); headLog.splice(0, Math.max(0, headLog.length - 600)); };
const moving = () => !!(head.pan || head.tilt || head.zoom || head.focus);
setInterval(() => {                                      // «мертва рука»: у голови й у кілець — своя
  const now = Date.now(), h = !!(head.pan || head.tilt) && now > head.until, l = !!(head.zoom || head.focus) && now > head.lensUntil;
  if (!h && !l) return;
  if (h) { head.pan = head.tilt = 0; if (eng.bank < 0) tell('hand 0 0'); }
  if (l) head.zoom = head.focus = 0;
  hlog({ type: 'deadman', ...(h && l ? {} : { who: h ? 1 : 2 }) });
}, 20);
// Блок FZ-1 на объективе (имитация): /api/mockfz?on=1|0 — «найден» / «пропал»; кольца едут по zoom/focus из /api/ptz/move,
// «в положение» — /api/ptz/lens (едет с заданной скоростью). Как у моста: стан — в /api/ptz «fz», протокол с ним «умеет зум».
const fz = { on: false, z: 0.5, f: 0.5, vz: 0, vf: 0, fw: 3, ver: '3.1.0', rev: [0, 0], turn: 1, loader: false, vin: 12.1, drv: 3, locked: 0, trusted: 1,
  mode: 0, smooth: [3, 3], vmax: [500, 500], accel: 1500, lang: 0, span: [1800, 2400], upd: { phase: 'idle', pct: 0, err: '', ver: '' }, img: null, fail: '', saves: 0, to: [null, null], toV: [1, 1], lim: true };
const clamp01 = (v) => Math.min(1, Math.max(0, v));
const RAMP = [0, 0.4, 0.5, 0.65, 0.8, 1, 1.3, 1.7, 2.2, 3, 4];           // с від нуля до найбільшої швидкості — як у блоці
const axisOn = (a) => fz.on && !fz.loader && (fz.mode === 0 || (fz.mode === 2 ? a === 0 : a === 1));
setInterval(() => {                                      // кільця їдуть із власною найбільшою швидкістю й плавністю
  if (!fz.on) return;
  const go = (a, v, want) => { const t = axisOn(a) ? want : 0, d = 0.02 / Math.max(0.05, RAMP[fz.smooth[a]] || 0.3); return v < t ? Math.min(t, v + d) : Math.max(t, v - d); };
  // «у положення»: швидкість — до цілі, з гальмуванням перед нею; рука (швидкість) цей рух скасовує
  const want = (a, hand, at, v) => {
    if (hand) fz.to[a] = null;
    if (fz.to[a] === null) return hand;
    // швидкість — така, з якої ще встигнемо стати рівно в цілі (без перельоту й повзання наприкінці)
    const per = fz.vmax[a] / fz.span[a], left = fz.to[a] - at, room = Math.max(0, Math.abs(left) - Math.abs(v) * per * 0.02);
    if (Math.abs(left) < 0.002) { fz.to[a] = null; if (a) fz.f = at + left; else fz.z = at + left; return 0; }
    return Math.sign(left) * Math.min(fz.toV[a], Math.max(0.02, 0.95 * Math.sqrt(2 * room / (Math.max(0.05, RAMP[fz.smooth[a]] || 0.3) * per))));
  };
  fz.vz = go(0, fz.vz, want(0, head.zoom || 0, fz.z, fz.vz)); fz.vf = go(1, fz.vf, want(1, head.focus || 0, fz.f, fz.vf));
  fz.z = clamp01(fz.z + fz.vz * fz.vmax[0] / fz.span[0] * 0.02); fz.f = clamp01(fz.f + fz.vf * fz.vmax[1] / fz.span[1] * 0.02);
}, 20);
// реверс мотора: кільце стоїть, а відсотки — дзеркальні (0 % і 100 % міняються місцями), як у прошивці 3.1.0
const turnAxis = (a, v) => { if (fz.rev[a] === v) return; fz.rev[a] = v; fz.to[a] = null; if (a) { fz.f = 1 - fz.f; fz.vf = 0; } else { fz.z = 1 - fz.z; fz.vz = 0; } };
const fzStatus = () => {                                 // ті самі поля, що дає міст (src/fz.cpp, json)
  const ap = apart() ? { apart: true } : {};
  if (!fz.on) return { present: false, ok: 0, noack: 0, ...ap, v: [0, 0], upd: fz.upd };
  const o = { present: true, ok: head.ok, noack: 0, ...ap, v: [head.zoom || 0, head.focus || 0] };
  if (fz.loader) return { ...o, link: { ch: 82, rate: '1M' }, boot: { state: 0, why: 3, res: 1, hw: 1 }, upd: fz.upd };
  Object.assign(o, { age: 120, zoom: fz.lim && axisOn(0) ? fz.z : null, focus: fz.lim && axisOn(1) ? fz.f : null, moving: [!!fz.vz, !!fz.vf], drv: [!!(fz.drv & 1), !!(fz.drv & 2)],
    vin: fz.vin, vinOk: fz.vin > 8.5, local: false, trusted: !!fz.trusted, locked: !!fz.locked, axes: [axisOn(0), axisOn(1)], canUpdate: fz.fw >= 3, fw: fz.fw });
  if (fz.fw >= 3) o.info = { ver: fz.ver, fw: fz.fw, res: 1, hw: 1, mode: fz.mode, smooth: fz.smooth, vmax: fz.vmax, accel: fz.accel, ...(fz.turn ? { reverse: fz.rev.map(Boolean) } : {}), current: [3, 3], span: fz.lim ? fz.span : [0, 0], lang: fz.lang };
  return { ...o, link: fz.fw >= 3 ? { ch: 82, rate: '1M' } : { ch: 10, rate: '250k' }, upd: fz.upd };
};
// ---- оновлення: міст (/update, /api/version, /api/key) і блок (/api/fz, /api/fz/update). OLD — прошивка, що цього не знає (404).
//   /api/mockver?v=2.2.12&key=…&old=1&next=ok|silent|rollback — що «стоїть» у мості, його ключ і чим скінчиться наступне оновлення
//   /api/mockfz?on=&fw=&ver=&turn=0|1&limits=0|1&loader=&vin=&drv=&locked=&trusted=&mode=&fail=radio|flash|no_start — стан блока й чим зіпсувати передачу
const PUBLIC_KEY = 'bmpcc-bridge';
const br = { ver: '2.2.20', boots: 1, key: PUBLIC_KEY, own: false, old: false, next: 'ok', at: Date.now() - 3600000, trialTo: 0, down: 0, flashed: 0, rec: false };
const crc16 = (b) => { let c = 0xFFFF; for (const x of b) { c ^= x; for (let i = 0; i < 8; i++) c = c & 1 ? c >> 1 ^ 0x8408 : c >> 1; } return c; };
const fzImage = (b) => (b && b.length > 256 && b.subarray(0, 4).toString('latin1') === 'FZ1A' && b.readUInt16LE(6) === b.length && crc16(b.subarray(6)) === b.readUInt16LE(4)
  ? { ver: b.subarray(12, 24).toString('latin1').replace(/\0.*/s, ''), bytes: b } : null);
const readBody = (req, limit = 9e6) => new Promise((ok) => { const p = []; let n = 0; req.on('data', (d) => { n += d.length; if (n <= limit) p.push(d); }); req.on('end', () => ok(Buffer.concat(p))); req.on('error', () => ok(Buffer.alloc(0))); });
// файл — як є або формою (multipart): беремо вміст першої частини
const fileOf = (req, b) => { const m = /boundary=(.+)$/.exec(req.headers['content-type'] || ''); if (!m) return b; const h = b.indexOf('\r\n\r\n'); return b.subarray(h + 4, b.lastIndexOf('\r\n--' + m[1])); };
function fzUpdate() {
  if (fz.upd.phase === 'send' || fz.upd.phase === 'wait' || fz.upd.phase === 'start') return 'busy';
  if (!fz.on) return 'no_unit';
  if (!fz.loader && fz.fw < 3) return 'old_fw';
  if (!fz.img) return 'image';
  fz.upd = { phase: 'wait', pct: 0, err: '', ver: fz.img.ver }; let pct = 0;
  const t = setInterval(() => {
    if (fz.upd.phase === 'wait') { fz.upd.phase = 'send'; fz.loader = true; return; }
    if (fz.upd.phase === 'send') {
      pct += 2; fz.upd.pct = Math.min(98, pct);
      if (fz.fail && fz.fail !== 'no_start' && pct > 40) { clearInterval(t); fz.upd = { ...fz.upd, phase: 'fail', err: fz.fail }; return; }
      if (pct >= 98) { fz.upd.phase = 'start'; fz.upd.pct = 99; pct = 0; }
      return;
    }
    if (++pct < 10) return;
    clearInterval(t);
    if (fz.fail) { fz.upd = { ...fz.upd, phase: 'fail', err: fz.fail }; return; }
    fz.loader = false; fz.fw = 3; fz.ver = fz.img.ver; fz.upd = { ...fz.upd, phase: 'done', pct: 100 };
  }, 80);
  return '';
}
const newer = (a, b) => { const x = String(a).split('.').map(Number), y = b.split('.').map(Number); for (let i = 0; i < 3; i++) if (x[i] !== y[i]) return x[i] > y[i]; return true; };
/** Старт моста: доки не минуло down мс, він не відповідає; камера живе своїм часом і може під’єднатися раніше за Wi-Fi. */
function boot({ down = 5000, cam = 3000, say = 1500, new: fresh = false } = {}) {
  const no = ++br.boots, all = [...camera.values()], later = (ms, f) => setTimeout(() => { if (no === br.boots) f(); }, ms);
  br.down = Date.now() + down; br.at = Date.now(); state.clear(); ble.state = 'scanning'; ble.error = '';
  seq = fresh ? no * 2 ** 22 : 0; epoch = fresh ? no * 4096 + 1 : 1;
  if (cam >= 0) join(cam, say, all, later);
}
/** Камера під’єднується: нова сесія починається ще до «під’єднана» (так у прошивці), значення надходять уже після. */
function join(cam, say, all, later) {
  later(cam, () => { ble.state = 'connecting'; }); later(cam + say / 2, () => { epoch++; });
  later(cam + say, () => { ble.state = 'connected'; all.forEach((e, i) => later(20 * i, () => put(e.cat, e.param, e.type, e.hex))); });
}
async function updateRoute(u, req, res) {
  const q = u.searchParams, p = u.pathname, bad = (code, error) => send(res, code, { ok: false, error });
  if (p === '/update') {
    const b = fileOf(req, await readBody(req));
    if (q.get('key') !== br.key) return bad(403, 'key required');
    if (br.rec && q.get('force') !== '1') return bad(409, 'recording');
    if (b[0] !== 0xE9) return bad(500, 'update failed');
    const m = /@BMPCC-BRIDGE:([\d.]+):/.exec(b.toString('latin1'));
    send(res, 200, { ok: true, rebooting: true });
    note('U', m ? m[1] : '?', b.length, br.next);
    boot({ down: br.next === 'silent' ? 1e9 : 2500, cam: 1200, say: 900, new: m && newer(m[1], '2.2.15') }); br.flashed++;
    if (br.next !== 'rollback') { br.ver = m ? m[1] : ''; br.old = !m; br.trialTo = br.down + 4000; if (!br.own) br.key = PUBLIC_KEY; }
    return;
  }
  if (br.old) { await readBody(req); return send(res, 404, 'Not found'); }
  if (p === '/api/version') return send(res, 200, { ok: true, device: 'bmpcc-bridge', board: 'esp32-32e', version: br.ver, defaultKey: br.key === PUBLIC_KEY, uptime: Math.floor((Date.now() - br.at) / 1000), trial: Date.now() < br.trialTo,
    fzImage: fz.img ? fz.img.ver : null, fz: { present: fz.on, fw: fz.on && !fz.loader ? fz.fw : 0, version: fz.on && !fz.loader && fz.fw >= 3 ? fz.ver : null, loader: fz.on && fz.loader } });
  if (p === '/api/key') {
    const f = new URLSearchParams((await readBody(req)).toString());
    if (f.get('old') !== br.key) return bad(403, 'key');
    if (!/^[\x20-\x7e]{8,63}$/.test(f.get('new') || '')) return bad(400, 'bad_key');
    br.key = f.get('new'); br.own = true; return send(res, 200, { ok: true });
  }
  if (p === '/api/fz/update') {
    const b = fileOf(req, await readBody(req));
    if (q.get('key') !== br.key) return bad(403, 'key');
    if (br.rec) return bad(409, 'recording');
    if (moving()) return bad(409, 'moving');
    const im = fzImage(b); if (!im) return bad(409, 'image');
    fz.img = im; const err = q.get('start') === '0' ? '' : fzUpdate();
    return send(res, err ? 409 : 200, { ok: !err, ...(err ? { error: err } : {}), version: im.ver, stored: true });
  }
  // /api/fz: стан або налаштування — їх пам’ятає сам блок
  const KEYS = { mode: [0, 2, (v) => { fz.mode = v; }], smoothZoom: [0, 10, (v) => { fz.smooth[0] = v; }], smoothFocus: [0, 10, (v) => { fz.smooth[1] = v; }],
    speedZoom: [100, 1500, (v) => { fz.vmax[0] = v; }], speedFocus: [100, 1500, (v) => { fz.vmax[1] = v; }], accel: [200, 5000, (v) => { fz.accel = v; }], lang: [0, 1, (v) => { fz.lang = v; }],
    ...(fz.turn ? { reverseZoom: [0, 1, (v) => turnAxis(0, v)], reverseFocus: [0, 1, (v) => turnAxis(1, v)] } : {}) };
  if (!fz.turn && (q.has('reverseZoom') || q.has('reverseFocus'))) return bad(409, 'old_fw');
  let any = false;
  for (const [k, [a, z, set]] of Object.entries(KEYS)) {
    if (!q.has(k)) continue;
    any = true;
    if (!fz.on || fz.loader) return bad(409, 'no_unit');
    if (fz.fw < 3) return bad(409, 'old_fw');
    setTimeout(set, 150, Math.min(z, Math.max(a, Number(q.get(k))))); fz.saves++; hlog({ type: 'fz', key: k, v: Number(q.get(k)) });
  }
  if (q.has('update')) { if (q.get('key') !== br.key) return bad(403, 'key'); any = true; if (q.get('update') === 'cancel') fz.upd = { phase: 'idle', pct: 0, err: '', ver: '' }; else { const e = fzUpdate(); if (e) return bad(409, e); } }
  return send(res, 200, any ? { ok: true } : fzStatus());
}
const headStatus = () => ({ present: true, ready: true, protocol: fz.on ? { ...PROTO, zoom: true } : PROTO, protocols: [PROTO], fz: fzStatus(),
  radio: { ch: 10, rate: '250k', pwr: 3, addr: '0015a17090', payload: 5, crc: 2, ack: true, retries: 1 },
  move: eng.bank >= 0 ? { pan: eng.st[0] / 8, tilt: eng.st[1] / 8, zoom: 0, active: !!(eng.st[0] || eng.st[1]) } : { pan: head.pan, tilt: head.tilt, zoom: head.zoom, active: moving() }, tx: { ok: head.ok, noack: head.lost, fail: 0, last: '' },
  listen: false, rxSeq: 0, deadmanMs: 1000, zoomDev: { on: false, addr: '425a4f4f4d', v: 0, ok: 0, noack: 0 },
  pos: eng.pos.map((v) => Math.round(v * 100) / 100), cal: OLD ? [30, 15] : eng.max,
  ...(OLD ? {} : { motion: { v: 2, seen: eng.seenAt ? Date.now() - eng.seenAt : -1, taught: eng.taught, idle: tune.idle, creep: tune.creep.map((v, i) => (v >= 0 ? v : FACTORY_CREEP[i])),
    odo: eng.odo, speed: eng.table || [[], []] } }),
  prog: { bank: eng.bank, step: eng.bank < 0 ? -1 : eng.at, n: eng.n, ...(OLD || fault.oldlink ? {} : { link: 1 }), loop: head.loop, banks: head.banks.map((b) => b.length),
    ...(OLD ? {} : { phase: PHASES[eng.bank < 0 ? 0 : eng.phase], left: eng.left, tries: eng.tries, eye: eng.bank >= 0 && eng.eye, err: eng.err }) } });
function drive(type, pan, tilt, zoom, focus, n, dead, who = 3) {
  who = apart() ? who & 3 || 3 : 3;
  if (who & 2) Object.assign(head, { zoom, focus, lensUntil: Date.now() + dead });
  if (who === 3 && type === 'stop') fz.to = [null, null];      // «Стоп» усьому — і рухові «у положення»
  // програма веде голову, а клієнт стоїть (зум зі старої програми — «0, 0») — новий міст голови не чіпає
  if (who & 1 && !(apart() && type === 'move' && !pan && !tilt && eng.bank >= 0)) {
    Object.assign(head, { pan, tilt, until: Date.now() + dead });
    progStop(); tell(fault.deaf ? 'hand 0 0' : `hand ${stepOf(pan)} ${stepOf(tilt)}`);
  }
  if (fault.deaf || fault.oneway) head.lost += 10; else head.ok++;
  hlog({ type, pan, tilt, seq: n, zoom, focus, ...(who === 3 ? {} : { who }) });
}
function headRoute(u, res) {
  const q = u.searchParams, p = u.pathname.slice('/api/ptz'.length);
  if (Math.random() < fault.busy) { res.writeHead(503, cors); return res.end('busy'); }
  if (p === '/move' || p === '/stop') {
    const n = Number(q.get('seq') || 0);
    if (n && head.seq && n < head.seq && head.seq - n < 600000) { hlog({ type: 'stale', seq: n }); return send(res, 200, { ok: true, stale: true }); }
    if (n) head.seq = n;
    const v = (k) => (p === '/stop' ? 0 : Number(q.get(k) || 0));
    drive(p.slice(1), v('pan'), v('tilt'), v('zoom'), v('focus'), n, 1000, WHO[q.get('who')]);
    return send(res, 200, { ok: true });
  }
  if (p === '/lens') {                                   // блок FZ-1: кольцо в положение (0…1) или стоп
    if (!fz.on) return send(res, 409, { ok: false, error: 'no_unit' });
    const ax = q.get('axis'), pos = clamp01(Number(q.get('pos'))), a = ax === 'zoom' ? 0 : 1;
    if (q.has('stop')) {                                 // без осі — обидва кільця; з віссю — лише одне (мости з 2.2.13)
      const one = ax && !OLD;
      for (const i of one ? [a] : [0, 1]) { fz.to[i] = null; head[i ? 'focus' : 'zoom'] = 0; }
      hlog({ type: 'lens', stop: true, ...(one ? { axis: ax } : {}) }); return send(res, 200, { ok: true });
    }
    if (ax !== 'zoom' && ax !== 'focus') return send(res, 409, { ok: false, error: 'axis' });
    if (!axisOn(ax === 'zoom' ? 0 : 1)) return send(res, 409, { ok: false, error: 'axis_off' });
    if (!fz.lim) return send(res, 409, { ok: false, error: 'no_limits' });
    head[a ? 'focus' : 'zoom'] = 0; fz.to[a] = pos; fz.toV[a] = Math.min(1, Math.max(0.0001, Number(q.get('speed') || 60) / 100));
    hlog({ type: 'lens', axis: ax, pos, speed: Number(q.get('speed') || 60), ...(q.has('smooth') ? { smooth: Number(q.get('smooth')) } : {}) });
    return send(res, 200, { ok: true });
  }
  const b = Number(q.get('bank') || 0), pts = head.banks[b];
  const bad = (code, error) => send(res, code, { ok: false, error });
  if (p === '/bank') return pts ? void sendBank(res, b) : bad(200, 'bank: 0..9');
  if (p === '/point') {                                  // как ptzPointOp в src/ptz.cpp
    if (!pts) return bad(400, 'bank: 0..9');
    const id = Number(q.get('id') || 0); if (id && apart() && done.includes(id)) return void sendBank(res, b);      // той самий запит удруге
    const op = q.get('op'), i = q.has('i') ? Number(q.get('i')) : -1, lim = (v, lo, hi) => Math.min(hi, Math.max(lo, v)), one = (v) => Math.round(v * 10) / 10;
    const at = () => eng.pos.map((v) => Math.round(v * 100) / 100);
    const params = (t) => { [['pan', 0, (v) => v], ['tilt', 1, (v) => v], ['speed', 2, (v) => lim(Math.trunc(v), 10, 100)], ['accel', 3, (v) => lim(one(v), 0, 10)],
      ['smooth', 4, (v) => lim(Math.trunc(v), 0, 100)], ['hold', 5, (v) => lim(one(v), 0, 3600)], ['time', 6, (v) => lim(one(v), 0, 3600)]].forEach(([k, n, f]) => { if (q.has(k)) t[n] = f(Number(q.get(k))); }); return t; };
    if (eng.bank === b) progStop();
    if (op === 'add') {
      if (pts.length >= 16) return bad(400, 'max 16 points');
      const t = params([...at(), ...(pts.length ? pts[pts.length - 1].slice(2, 6) : [60, 1, 70, 1]), 0]);
      pts.splice(i >= 0 && i < pts.length ? i : pts.length, 0, t);
    } else if (op === 'clear') pts.length = 0;
    else {
      if (i < 0 || i >= pts.length) return bad(400, 'point: no such');
      if (op === 'here') [pts[i][0], pts[i][1]] = at();
      else if (op === 'del') pts.splice(i, 1);
      else if (op === 'set') params(pts[i]);
      else if (op === 'up' || op === 'down') { const j = op === 'up' ? i - 1 : i + 1; if (j < 0 || j >= pts.length) return bad(400, 'point: edge'); [pts[i], pts[j]] = [pts[j], pts[i]]; }
      else return bad(400, 'op');
    }
    if (id) { done.push(id); if (done.length > 8) done.shift(); }
    hlog({ type: 'point', op, bank: b, i, points: pts.map((t) => [...t]) });
    return void sendBank(res, b);
  }
  if (p === '/run') {
    if (!pts) return bad(409, 'bank'); if (!pts.length) return bad(409, 'empty'); if (!rig) return bad(409, 'no_module');
    if (q.has('seq') && !fault.oldlink && !fresh(Number(q.get('seq')))) return send(res, 200, { ok: true, stale: true });
    runBank(b, Number(q.get('step') || 0), q.get('only') === '1', q.get('eye') === '1');
  }
  if (p === '/loop') { head.loop = q.get('on') === '1'; tell(`loop ${+head.loop}`); }
  if (p === '/zero' || p === '/pos') {
    const t = p === '/zero' ? [0, 0] : [Number(q.get('pan')), Number(q.get('tilt'))];
    tell(`put ${t[0]} ${t[1]}`); eng.pos = t; hlog({ type: 'pos', pan: t[0], tilt: t[1] });
  }
  if (p === '/see') {
    if (!rig) return send(res, 200, { ok: true, used: false });
    note('S', q.get('pan'), q.get('tilt'), q.get('age'), ...eng.pos);
    sees.push((used) => { if (used) eng.seenAt = Date.now(); send(res, 200, { ok: true, used }); });
    return tell(`see ${Number(q.get('pan'))} ${Number(q.get('tilt'))} ${Number(q.get('age') || 0)}`);
  }
  if (p === '/cal') {                                   // як у прошивці: швидкості (pan, tilt, reset) і доведення (idle, creep, creepPan)
    if (q.get('reset') === '1') tell('reset'); else if (q.has('pan') || q.has('tilt')) tell(`cal ${Number(q.get('pan') || 0)} ${Number(q.get('tilt') || 0)}`);
    if (q.get('idle') === '0' || q.get('idle') === '1') tune.idle = Number(q.get('idle'));
    const cr = (k, i) => { if (!q.has(k)) return; const v = Number(q.get(k)); if (Number.isFinite(v) && v <= 3) tune.creep[i] = v < 0 ? -1 : v; };
    cr('creepPan', 0); cr('creep', 1);
    if (q.has('creep') || q.has('creepPan')) tell(`tune ${tune.creep[0]} ${tune.creep[1]}`);
  }
  return send(res, 200, headStatus());
}

const rawLog = [];
const presetExtra = Array(10).fill('');            // пресети камери: значення, яких камера не повідомляє (hex, як у мості)
const camx = { focus: { pos: null, slots: [null, null, null], t: 1.5, moving: false }, scenes: Array.from({ length: 10 }, () => [0, 0]), lockRec: false, locked: false };
const toReal = (u, req, res) => {                       // камера настоящая: запрос — мосту как есть
  const r = http.request({ host: REAL, path: u.pathname + u.search, method: req.method, headers: { 'Content-Type': req.headers['content-type'] || 'text/plain' }, timeout: 4000 },
    (a) => { res.writeHead(a.statusCode, { ...cors, 'Content-Type': a.headers['content-type'] || 'application/json' }); a.pipe(res); });
  r.on('timeout', () => r.destroy()); r.on('error', () => { if (!res.headersSent) res.writeHead(502, cors); res.end(); }); req.pipe(r);
};
const ring = { sum: 0, moves: 0 };                  // фокус (0.0) «прибавить»: скільки разом послали кільцю; камера не на зв’язку — воно стоїть
// хлопушка — как у живой Pocket 4K (25.12.2026): дубль 0 не берёт, чужие пометки становятся «не указано» или 0, новая сцена начинает дубли с 1
function slate(param, data) {
  const d = Uint8Array.from(data), i8 = (v) => v << 24 >> 24;
  if (param === 1) { if (i8(d[0]) < -1 || i8(d[0]) > 5) d[0] = 255; for (const k of [1, 2]) if (d[k] !== 1) d[k] = 0; }
  if (param === 2 && toHex(d) !== state.get('12.2')?.hex) setTimeout(() => put(12, 3, 1, '01' + (state.get('12.3')?.hex.slice(2) || 'ff')), 60);
  if (param === 3) { if (i8(d[0]) < 1) return null; if (i8(d[1]) < -1 || i8(d[1]) > 2) d[1] = 255; }
  return d;
}
function toCamera(bytes) {
  const cmds = parseStream(bytes);
  for (const c of cmds) if (c.cat === 0 && c.param === 0 && c.op === 1 && c.data.length >= 2 && ble.state === 'connected') { ring.sum += ((c.data[0] | c.data[1] << 8) << 16 >> 16) / 2048; ring.moves++; }
  for (const c of cmds) rawLog.push({ t: Date.now(), cat: c.cat, param: c.param, op: c.op, hex: toHex(c.data) });
  rawLog.splice(0, Math.max(0, rawLog.length - 100));
  for (const c of cmds) if (c.op === 0 && c.data.length && !silent.has(c.cat)) { const d = c.cat === 12 ? slate(c.param, c.data) : c.data; if (d) put(c.cat, c.param, c.type, toHex(d)); }   // эхо камеры
  return cmds.length;
}

// ---- BMPCC Link: те же пакеты, что у моста (src/link.h, src/link.cpp)
const link = REAL ? null : dgram.createSocket('udp4');
const linkDone = new Map(), linkEye = new Map(), wires = [0, 0];       // выполненные команды камеры; номера «ока»; Wi-Fi: пакеты не обгоняют друг друга
function wire2(dir, f) {
  if (Math.random() < fault.uloss || fault.umute && (dir === 1 || fault.uback) && Date.now() % fault.uevery < fault.umute) return;
  if (fault.uswap && dir === 1 && Math.random() < fault.uswap) return void setTimeout(f, 150 + Math.random() * 550);      // цей пакет обженуть наступні
  const now = Date.now(); wires[dir] = Math.max(wires[dir], now + fault.udmin + Math.random() * Math.max(0, fault.udmax - fault.udmin));
  if (wires[dir] - now < 1) f(); else setTimeout(f, wires[dir] - now);
}
function linkState(to, ep, since) {
  const from = ep === epoch ? since : 0, list = [...state.values()].filter((e) => e.seq > from); let part = 0;
  const str = (s) => { const b = Buffer.from(s, 'utf8').subarray(0, 48); return Buffer.concat([Buffer.from([b.length]), b]); };
  do {
    const items = []; let size = 0;
    while (list.length && size < 1000) { const e = list.shift(), d = Buffer.from(e.hex, 'hex'); const b = Buffer.concat([Buffer.from([e.cat, e.param, e.type, 1, d.length]), d]); items.push(b); size += b.length; }
    const a = Buffer.alloc(14); a.write('BL'); a[2] = 1; a[3] = 83; a.writeUInt32LE(epoch, 4); a.writeUInt32LE(seq, 8); a[12] = part++; a[13] = list.length ? 0 : 1;
    const z = Buffer.alloc(12); z[0] = 3; z.writeUInt32LE(seq, 6); z.writeUInt16LE(items.length, 10);
    const d = Buffer.concat([a, str(ble.state), str('Pocket Cinema Camera 4K'), str('Pocket Cinema Camera 4K'), str('0.1.0'), str('mock'), str('127.0.0.1'), str(ble.error), z, ...items]);
    wire2(1, () => link.send(d, to.port, to.address));
  } while (list.length);
}
/** «Стоп» із номером, що йде разом із пуском; застарілий — false. */
function fresh(n, who = 1) { if (head.seq && n < head.seq && head.seq - n < 600000) { hlog({ type: 'stale', seq: n }); return false; } head.seq = n; drive('stop', 0, 0, 0, 0, n, 400, who); return true; }
/** Пуск банку: веб-запитом чи каналом Link. */
function runBank(b, step, only, eye) {
  const pts = head.banks[b];
  Object.assign(eng, { runs: eng.runs + 1, bank: b, eye, err: '', since: Date.now(), legAt: Date.now(), phase: 1, at: step, n: pts.length });
  head.pan = head.tilt = 0; if (!apart()) head.zoom = 0;
  hlog({ type: 'run', bank: b, step: eng.at, only, eye: eng.eye });
  tell(`run ${+eng.eye} ${+only} ${eng.at} ${wire(pts)}`);
}
// 'K': 1–3 — камера; 4 — пуск програми, 5 — «стоп» (прошивка від 25.12.2026; без неї — /api/mockfault?oldlink=1)
function linkAct(p) {
  if (p[0] < 4) return 1;
  if (fault.oldlink) return -1;
  const n = p.readUInt32LE(p[0] === 4 ? 4 : 1);
  if (!fresh(n, p[0] === 5 ? p[5] || 3 : 1)) return p[0] === 5 ? 1 : -15;
  if (p[0] === 5) return 1;
  const pts = head.banks[p[1]];
  if (!pts) return -13; if (!pts.length) return -14; if (!rig) return -11;
  runBank(p[1], p[2], !!(p[3] & 1), !!(p[3] & 2)); return 1;
}
function linkPacket(b, from) {
  const type = String.fromCharCode(b[3]), who = b.readUInt32LE(4), i16 = (o) => b.readInt16LE(o) / 1000;
  if (type === 'H' && b.length >= 16) return linkState(from, b.readUInt32LE(8), b.readUInt32LE(12));
  const n = b.readUInt32LE(8);
  if (type === 'M' || type === 'X') {
    if (head.seq && n < head.seq && head.seq - n < 600000) return hlog({ type: 'stale', seq: n, link: true });
    head.seq = n;
    return type === 'X' ? drive('stop', 0, 0, 0, 0, n, 400, b.length >= 13 ? b[12] : 3) : drive('move', i16(12), i16(14), i16(16), b.length >= 20 ? i16(18) : 0, n, 400, b.length >= 25 ? b[24] : 3);
  }
  if (type === 'E' && b.length >= 22) {
    const was = linkEye.get(who) || 0; if (n <= was && was - n < 600000) return;
    linkEye.set(who, n); const pan = b.readInt32LE(12) / 1000, tilt = b.readInt32LE(16) / 1000, age = b.readUInt16LE(20);
    note('S', pan, tilt, age, ...eng.pos); sees.push((used) => { if (used) eng.seenAt = Date.now(); }); return tell(`see ${pan} ${tilt} ${age}`);
  }
  if (type === 'C' || type === 'K') {
    const key = who + '.' + n; let r = linkDone.get(key);
    if (r === undefined) { r = type === 'K' ? linkAct(b.subarray(12)) : toCamera(new Uint8Array(b.subarray(14, 14 + b.readUInt16LE(12)))); linkDone.set(key, r); if (linkDone.size > 64) linkDone.delete(linkDone.keys().next().value); }
    const a = Buffer.alloc(10); a.write('BL'); a[2] = 1; a[3] = 65; a.writeUInt32LE(n, 4); a.writeInt16LE(r, 8);
    wire2(1, () => link.send(a, from.port, from.address));
  }
}
link?.on('message', (b, from) => { if (Date.now() >= br.down && b.length >= 8 && b[0] === 66 && b[1] === 76 && b[2] === 1) wire2(0, () => linkPacket(b, from)); });
let volts = 0;
setInterval(() => { if (fault.tick && ble.state === 'connected' && Date.now() - volts >= fault.tick) { volts = Date.now(); const e = camera.get('9.0'); if (e) put(9, 0, e.type, (volts & 1 ? '70' : '6f') + e.hex.slice(2)); } }, 50).unref();
link?.on('error', (e) => console.log('link:', e.message));
link?.bind(port, '127.0.0.1');

const PAGE = { html: 'text/html; charset=utf-8', js: 'text/javascript; charset=utf-8', css: 'text/css; charset=utf-8', svg: 'image/svg+xml' };
function handle(u, req, res) {
  if (req.method === 'OPTIONS') { res.writeHead(204, cors); return res.end(); }
  if (REAL && /^\/api\/(state|raw|limits|camx|resync)$/.test(u.pathname)) return toReal(u, req, res);
  if (u.pathname === '/api/mockbump') { tell(`bump ${Number(u.searchParams.get('pan') || 0)} ${Number(u.searchParams.get('tilt') || 0)}`); return send(res, 200, { ok: true }); }
  if (u.pathname === '/api/mocktrue') return send(res, 200, { pan: eng.cam[0], tilt: eng.cam[1], pos: eng.pos, seen: eng.seen, focus: ring.sum, turns: ring.moves });
  if (u.pathname.startsWith('/cams/') && /^\/cams\/[a-z0-9]+\.png$/.test(u.pathname)) {   // мініатюри камер (як на мосту)
    try { const b = fs.readFileSync(new URL('../web' + u.pathname, import.meta.url)); res.writeHead(200, { 'Content-Type': 'image/png', ...cors }); return res.end(b); }
    catch { res.writeHead(404, cors); return res.end(); }
  }
  const page = u.pathname === '/' ? 'index.html' : /^\/[\w-]+\.(js|css|svg)$/.test(u.pathname) ? u.pathname.slice(1) : '';   // сам веб-клієнт — просто з робочої папки
  if (page) {
    try { const b = fs.readFileSync(new URL('../web/' + page, import.meta.url)); res.writeHead(200, { 'Content-Type': PAGE[page.split('.').pop()], 'Cache-Control': 'no-store', ...cors }); return res.end(b); }
    catch { res.writeHead(404, cors); return res.end(); }
  }
  if (u.pathname === '/api/mockboot') {
    const q = u.searchParams, n = (k, d) => (q.has(k) ? Number(q.get(k)) : d);
    for (const p of q.getAll('set')) { const [k, hex] = p.split(':'), e = camera.get(k); if (e) camera.set(k, { ...e, hex }); }
    if (q.has('v')) { br.ver = q.get('v'); br.old = q.get('v') === ''; }
    boot({ down: n('down', 5000), cam: n('cam', 3000), say: n('say', 1500), new: q.get('new') === '1' }); return send(res, 200, { epoch, seq });
  }
  if (u.pathname === '/api/mockseq') { const base = Math.floor(seq / 2 ** 22) * 2 ** 22, v = Number(u.searchParams.get('v') || 0); if (v) seq = base + v; return send(res, 200, { epoch, seq, ble: ble.state, items: [...state.values()].map((e) => [e.cat, e.param, e.hex]) }); }
  if (u.pathname === '/api/mockset') { const e = camera.get(u.searchParams.get('k')); if (e) put(e.cat, e.param, e.type, u.searchParams.get('hex')); return send(res, 200, { ok: !!e }); }
  if (u.pathname === '/api/mockcam') {
    const no = ++br.boots, later = (ms, f) => setTimeout(() => { if (no === br.boots) f(); }, ms);
    if (u.searchParams.get('on') === '0') ble.state = 'scanning'; else join(500, Number(u.searchParams.get('say') || 1500), [...camera.values()], later);
    return send(res, 200, { ok: true });
  }
  if (u.pathname === '/api/mocksilent') { silent.clear(); for (const c of String(u.searchParams.get('cats') || '').split(',').filter(Boolean)) silent.add(Number(c)); return send(res, 200, [...silent]); }
  if (u.pathname === '/api/mockfault') { for (const k of Object.keys(fault)) if (u.searchParams.has(k)) fault[k] = Number(u.searchParams.get(k)); return send(res, 200, fault); }
  if (u.pathname === '/api/mockfz') {
    const q = u.searchParams;
    if (q.has('on')) fz.on = q.get('on') === '1';
    for (const k of ['fw', 'vin', 'drv', 'locked', 'trusted', 'mode', 'turn']) if (q.has(k)) fz[k] = Number(q.get(k));
    if (q.has('ver')) fz.ver = q.get('ver');
    if (q.has('limits')) fz.lim = q.get('limits') === '1';      // межі кілець на блоці задано
    if (q.has('fail')) fz.fail = q.get('fail');
    if (q.has('loader')) fz.loader = q.get('loader') === '1';
    if (q.has('fresh')) { fz.img = null; fz.upd = { phase: 'idle', pct: 0, err: '', ver: '' }; }
    return send(res, 200, { ...fzStatus(), saves: fz.saves });
  }
  if (u.pathname === '/api/mockver') {
    const q = u.searchParams;
    if (q.has('v')) br.ver = q.get('v');
    if (q.has('old')) br.old = q.get('old') === '1';
    if (q.has('key')) { br.key = q.get('key'); br.own = false; }
    if (q.has('next')) br.next = q.get('next');
    if (q.has('up')) br.down = 0;
    if (q.has('rec')) br.rec = q.get('rec') === '1';
    return send(res, 200, br);
  }
  if (/^\/(update|api\/(version|key|fz|fz\/update))$/.test(u.pathname)) return void updateRoute(u, req, res);
  if (u.pathname === '/api/mockhead') { if (u.searchParams.get('clear')) headLog.length = 0; return send(res, 200, headLog); }
  if (u.pathname === '/api/ptz' || u.pathname.startsWith('/api/ptz/')) {
    if (Math.random() < fault.drop) { hlog({ type: 'drop', path: u.pathname }); return void setTimeout(() => res.destroy(), 3000); }
    return void setTimeout(() => headRoute(u, res), fault.delay);
  }
  if (u.pathname === '/api/camx') {                // фокус A/B/C, сцени, блокування (як у мості, у пам’яті)
    const q = u.searchParams, fx = camx.focus;
    if (q.get('focus') === 'set') fx.pos = Math.min(1, Math.max(0, Number(q.get('v'))));
    if (q.get('focus') === 't') fx.t = Number(q.get('v'));
    if (q.get('focus') === 'store') { if (fx.pos === null) return send(res, 409, { ok: false, error: 'focus unknown' }); fx.slots[Number(q.get('slot'))] = fx.pos; }
    if (q.get('focus') === 'go') { const v = fx.slots[Number(q.get('slot'))]; if (v === null) return send(res, 409, { ok: false, error: 'empty' }); fx.pos = v; }
    const si = Number(q.get('i'));
    if (q.get('scene') === 'save') { camx.scenes[si] = [5, Number(q.get('groups'))]; presetExtra[si] = OLD ? '' : q.get('extra') || ''; }
    if (q.get('scene') === 'clear') { camx.scenes[si] = [0, 0]; presetExtra[si] = ''; }
    if (q.get('scene') === 'load' && !camx.scenes[si][0]) return send(res, 409, { ok: false, error: 'empty' });
    if (q.has('lock')) camx.lockRec = q.get('lock') === '1';
    if (OLD) return send(res, 200, camx);            // прошивка до 23.12.2026: пресет без того, про що камера мовчить
    return send(res, 200, { ...camx, extra: true, ...(q.get('scene') === 'load' ? { loaded: presetExtra[si] } : {}) });
  }
  if (u.pathname === '/api/limits') {               // межі камери (як віддає міст: база моделей + об’єктив)
    res.writeHead(200, { 'Content-Type': 'application/json', ...cors });
    res.end(JSON.stringify({ rev: 1, model: 'Pocket Cinema Camera 4K', id: 'p4k', title: 'Pocket Cinema Camera 4K', verified: true,
      iso: [100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600],
      gain: [], kelvin: [2500, 10000, 50], tint: [-50, 50], shutter: [24, 5000], angle: [5, 360], fps: [24, 25, 30, 50, 60], sensorFpsMax: 120, nd: [],
      lens: { name: 'LUMIX G VARIO 35-100/F4.0-5.6', focal: 36, av: [4.27, 8.78], f: [4.4, 21], known: true, probing: false } }));
    return;
  }
  if (u.pathname === '/api/state') {
    const since = Number(u.searchParams.get('since') || 0), ep = Number(u.searchParams.get('epoch') || 0);
    const from = ep === epoch ? since : 0;
    const items = [...state.values()].filter((e) => e.seq > from).map((e) => [e.cat, e.param, e.type, e.hex, 1]);
    return send(res, 200, { epoch, seq, ble: ble.state, camera: 'Pocket Cinema Camera 4K', model: 'Pocket Cinema Camera 4K', proto: '0.1.0',
      status: 3, tc: null, rx: seq, ip: '127.0.0.1', error: ble.error, items });
  }
  // Стан Bluetooth камери для перевірок: /api/mockble?state=waiting_pin|scanning|connecting|pairing|connected[&error=…]
  if (u.pathname === '/api/mockble') { ble.state = u.searchParams.get('state') || 'connected'; ble.error = u.searchParams.get('error') || ''; return send(res, 200, ble); }
  if (u.pathname === '/api/cmd' && u.searchParams.get('a') === 'pin') {
    const ok = ble.state === 'waiting_pin' && /^\d{6}$/.test(u.searchParams.get('v') || '');
    if (ok) { ble.pin = u.searchParams.get('v'); ble.state = 'connected'; ble.error = ''; }
    return send(res, ok ? 200 : 409, ok ? { ok } : { ok, error: 'camera is not waiting for PIN or PIN is not 6 digits' });
  }
  if (u.pathname === '/api/raw') {
    let body = '';
    req.on('data', (d) => { body += d; });
    req.on('end', () => {
      const n = toCamera(fromHex(body || u.searchParams.get('hex') || ''));
      if (!n) return send(res, 400, { ok: false, error: 'bad packet layout' });
      send(res, 200, { ok: true, packets: n });
    });
    return;
  }
  if (u.pathname === '/api/power' || u.pathname === '/api/resync') return send(res, 200, { ok: true });
  if (u.pathname === '/api/mockprog') return send(res, 200, { bank: eng.bank, runs: eng.runs, n: head.banks[Number(u.searchParams.get('bank') ?? 9)].length, at: eng.at, pos: eng.pos, err: eng.err });    // програма й точки банку — без перешкод
  if (u.pathname === '/api/mockcamx') return send(res, 200, camx);    // те саме, що /api/camx, але без перешкод
  if (u.pathname === '/api/mocklog') return send(res, 200, rawLog);   // лише в імітаторі: останні 100 пакетів камері (перевірка кнопок)
  send(res, 404, { error: 'not found' });
}

http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  if (!fault.road || req.method === 'OPTIONS' || u.pathname.startsWith('/api/mock')) return serve(u, req, res);
  const fresh = !req.socket.known; req.socket.known = true;
  const head = res.writeHead.bind(res), end = res.end.bind(res); let h = [200];
  res.writeHead = (...a) => { h = a; return res; };
  res.end = (...a) => { setTimeout(() => { if (!res.destroyed) { head(...h); end(...a); } }, way() + again()); return res; };
  // запит, що вже в ефірі, дійде, навіть коли його перестали чекати; запити одного з’єднання — строго по черзі, як у справжнього моста
  const s = req.socket, lost = again() + (fresh ? way() + way() : 0), at = Date.now() + lost + way(); let flown = false;
  setTimeout(() => { flown = !s.destroyed; }, lost);
  s.chain = (s.chain || Promise.resolve()).then(() => new Promise((ok) => setTimeout(() => { if (flown) serve(u, req, res); ok(); }, Math.max(0, at - Date.now()))));
}).listen(port, '127.0.0.1', () => console.log(`mock bridge on http://127.0.0.1:${port}${REAL ? ` — REAL head and camera at ${REAL}` : ''}`));
function serve(u, req, res) {
  if (Date.now() < br.down && !u.pathname.startsWith('/api/mock')) return void res.destroy();      // міст «перезапускається»
  if (!u.pathname.startsWith('/api/mock')) note('<', u.pathname + u.search);
  if ((fault.late || fault.lost) && req.method !== 'OPTIONS' && !u.pathname.startsWith('/api/mock')) {
    const lost = Math.random() < fault.lost;
    if (lost || Math.random() < fault.late) {
      const head = res.writeHead.bind(res), end = res.end.bind(res); let h = [200];
      res.writeHead = (...a) => { h = a; return res; };
      res.end = (...a) => { setTimeout(() => { if (lost) res.destroy(); else if (!res.destroyed) { head(...h); end(...a); } }, fault.latems); return res; };
    }
  }
  if (fault.all && req.method !== 'OPTIONS' && (u.pathname === '/api/state' || u.pathname === '/api/raw')) {
    if (Math.random() < fault.drop) { hlog({ type: 'drop', path: u.pathname }); return void setTimeout(() => res.destroy(), 3000); }
    if (Math.random() < fault.busy) { hlog({ type: 'busy', path: u.pathname }); res.writeHead(503, cors); return res.end('busy'); }
    return void setTimeout(() => handle(u, req, res), fault.delay);
  }
  handle(u, req, res);
}
