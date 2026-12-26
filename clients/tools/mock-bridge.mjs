// Имитатор моста BMPCC Bridge для разработки и автотестов без железа.
//   node tools/mock-bridge.mjs [порт=8788]
// Веб-клиент с этим имитатором: http://127.0.0.1:<порт>/?host=127.0.0.1:<порт> — без ?host страница пойдёт искать НАСТОЯЩИЙ мост.
// Отдаёт /api/state, принимает /api/raw (применяет команды «assign» к своим значениям и возвращает их как эхо
// камеры), /api/power, /api/resync — как настоящий мост. Исходные значения сняты с реальной Pocket 4K.
// Поворотная голова (имитация): /api/ptz* с «мёртвой рукой» 1 с и номерами команд; /api/mockhead — журнал команд;
// /api/mockfz?on=1 — блок FZ-1 (фокус и зум на объективе) «найден».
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
const put = (cat, param, type, hex) => { state.set(`${cat}.${param}`, { cat, param, type, hex, seq: ++seq }); };
const dump = [[12, 14, 1, '00'], [1, 14, 3, '800c0000'], [1, 7, 1, '01'], [1, 15, 1, '0301'], [9, 7, 2, '8702520400000000' + '10270000'],
  [1, 8, 1, '00'], [1, 2, 2, '4e0c0000'], [0, 2, 128, 'c4270000'], [0, 3, 128, '0000'], [0, 7, 2, '5000'], [9, 1, 1, '000000'],
  [3, 3, 1, '01321401'], [9, 5, 1, '000d0005'], [9, 6, 1, '0001'], [1, 9, 2, '1e001e00001070080000'], [1, 12, 3, '64000000'],
  [1, 10, 1, '00'], [9, 2, 2, '0000000000000000'], [10, 0, 1, '0305'], [9, 0, 2, '6f2e64000b00'],
  [12, 0, 1, '02000100'], [12, 2, 5, '31'], [12, 3, 1, '3d00']];
dump.forEach(([c, p, t, h]) => put(c, p, t, h));

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Methods': 'GET, POST, OPTIONS', 'Access-Control-Allow-Headers': 'Content-Type', 'Cache-Control': 'no-store' };
const send = (res, code, obj) => { res.writeHead(code, { ...cors, 'Content-Type': 'application/json' }); res.end(JSON.stringify(obj)); };

// late, latems — частка відповідей, що приходять на стільки мс пізніше: команду вже виконано, загубився пакет відповіді; lost — не приходять зовсім
const fault = { delay: 0, busy: 0, drop: 0, all: 0, head: 0, deaf: 0, oneway: 0, cut: 0, uloss: 0, udmin: 0, udmax: 0, umute: 0, uevery: 3000, uback: 0, late: 0, lost: 0, latems: 3000, road: 0, oldlink: Number(process.env.MOCK_OLDLINK || 0) };
// road — довга дорога до моста, мс в один бік (виміряно 25.12.2026 о 05:36: пінг 0,8–2 с, запит новим з’єднанням 2,6–3,7 с)
const way = () => fault.road * (0.8 + Math.random() * 0.6), again = () => (Math.random() < 0.12 ? 1000 : 0);      // again — пакет загубився, TCP досилає за 1 с
// Категории, которые «камера» НЕ отражает эхом. Настоящая Pocket 4K сообщает лишь ~36 параметров (нет всей категории 8 —
// коррекции цвета, нет звука 2.x и почти всего экрана 4.x) и принятые команды в них не отзывает: клиент не видит, что задано.
// MOCK_SILENT=2,4,8 node mock-bridge.mjs … (или /api/mocksilent?cats=2,4,8) — повторить это поведение.
const ble = { state: 'connected', error: '', pin: '' };      // /api/mockble
const silent = new Set(String(process.env.MOCK_SILENT ?? '').split(',').filter(Boolean).map(Number));
const PROTO = { id: 'zifon-yt1500', name: 'Zifon YT1500Pro (канал 00)', zoom: false };
const head = { pan: 0, tilt: 0, zoom: 0, focus: 0, until: 0, seq: 0, ok: 0, lost: 0, loop: false, banks: Array.from({ length: 10 }, () => []) };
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
const headLog = [];
const hlog = (e) => { note('H', JSON.stringify(e)); headLog.push({ t: Date.now(), ...e }); headLog.splice(0, Math.max(0, headLog.length - 600)); };
const moving = () => !!(head.pan || head.tilt || head.zoom || head.focus);
setInterval(() => { if (moving() && Date.now() > head.until) { head.pan = head.tilt = head.zoom = head.focus = 0; if (eng.bank < 0) tell('hand 0 0'); hlog({ type: 'deadman' }); } }, 20);
// Блок FZ-1 на объективе (имитация): /api/mockfz?on=1|0 — «найден» / «пропал»; кольца едут по zoom/focus из /api/ptz/move,
// «в положение» — /api/ptz/lens (сразу). Как у моста: стан — в /api/ptz «fz», протокол с ним «умеет зум».
const fz = { on: false, z: 0.5, f: 0.5 };
const clamp01 = (v) => Math.min(1, Math.max(0, v));
setInterval(() => { if (fz.on) { fz.z = clamp01(fz.z + (head.zoom || 0) * 0.004); fz.f = clamp01(fz.f + (head.focus || 0) * 0.004); } }, 20);
const fzStatus = () => (fz.on ? { present: true, ok: head.ok, noack: 0, v: [head.zoom || 0, head.focus || 0], age: 120, zoom: fz.z, focus: fz.f,
  moving: [!!head.zoom, !!head.focus], drv: [true, true], vin: 12.1, vinOk: true, local: false, trusted: true, locked: false, fw: 1 }
  : { present: false, ok: 0, noack: 0, v: [0, 0] });
const headStatus = () => ({ present: true, ready: true, protocol: fz.on ? { ...PROTO, zoom: true } : PROTO, protocols: [PROTO], fz: fzStatus(),
  radio: { ch: 10, rate: '250k', pwr: 3, addr: '0015a17090', payload: 5, crc: 2, ack: true, retries: 1 },
  move: eng.bank >= 0 ? { pan: eng.st[0] / 8, tilt: eng.st[1] / 8, zoom: 0, active: !!(eng.st[0] || eng.st[1]) } : { pan: head.pan, tilt: head.tilt, zoom: head.zoom, active: moving() }, tx: { ok: head.ok, noack: head.lost, fail: 0, last: '' },
  listen: false, rxSeq: 0, deadmanMs: 1000, zoomDev: { on: false, addr: '425a4f4f4d', v: 0, ok: 0, noack: 0 },
  pos: eng.pos.map((v) => Math.round(v * 100) / 100), cal: OLD ? [30, 15] : eng.max,
  ...(OLD ? {} : { motion: { v: 2, seen: eng.seenAt ? Date.now() - eng.seenAt : -1, taught: eng.taught, idle: tune.idle, creep: tune.creep.map((v, i) => (v >= 0 ? v : FACTORY_CREEP[i])),
    odo: eng.odo, speed: eng.table || [[], []] } }),
  prog: { bank: eng.bank, step: eng.bank < 0 ? -1 : eng.at, n: eng.n, ...(OLD || fault.oldlink ? {} : { link: 1 }), loop: head.loop, banks: head.banks.map((b) => b.length),
    ...(OLD ? {} : { phase: PHASES[eng.bank < 0 ? 0 : eng.phase], left: eng.left, tries: eng.tries, eye: eng.bank >= 0 && eng.eye, err: eng.err }) } });
function drive(type, pan, tilt, zoom, focus, n, dead) {
  Object.assign(head, { pan, tilt, zoom, focus, until: Date.now() + dead }); if (fault.deaf || fault.oneway) head.lost += 10; else head.ok++;
  progStop(); tell(fault.deaf ? 'hand 0 0' : `hand ${stepOf(pan)} ${stepOf(tilt)}`);
  hlog({ type, pan, tilt, seq: n, zoom, focus });
}
function headRoute(u, res) {
  const q = u.searchParams, p = u.pathname.slice('/api/ptz'.length);
  if (Math.random() < fault.busy) { res.writeHead(503, cors); return res.end('busy'); }
  if (p === '/move' || p === '/stop') {
    const n = Number(q.get('seq') || 0);
    if (n && head.seq && n < head.seq && head.seq - n < 600000) { hlog({ type: 'stale', seq: n }); return send(res, 200, { ok: true, stale: true }); }
    if (n) head.seq = n;
    const v = (k) => (p === '/stop' ? 0 : Number(q.get(k) || 0));
    drive(p.slice(1), v('pan'), v('tilt'), v('zoom'), v('focus'), n, 1000);
    return send(res, 200, { ok: true });
  }
  if (p === '/lens') {                                   // блок FZ-1: кольцо в положение (0…1) или стоп
    if (!fz.on) return send(res, 409, { ok: false, error: 'no_unit' });
    if (q.has('stop')) { head.zoom = head.focus = 0; hlog({ type: 'lens', stop: true }); return send(res, 200, { ok: true }); }
    const ax = q.get('axis'), pos = clamp01(Number(q.get('pos')));
    if (ax !== 'zoom' && ax !== 'focus') return send(res, 409, { ok: false, error: 'axis' });
    if (ax === 'zoom') fz.z = pos; else fz.f = pos;
    hlog({ type: 'lens', axis: ax, pos, speed: Number(q.get('speed') || 60) });
    return send(res, 200, { ok: true });
  }
  const b = Number(q.get('bank') || 0), pts = head.banks[b];
  const bad = (code, error) => send(res, code, { ok: false, error });
  if (p === '/bank') return pts ? void sendBank(res, b) : bad(200, 'bank: 0..9');
  if (p === '/point') {                                  // как ptzPointOp в src/ptz.cpp
    if (!pts) return bad(400, 'bank: 0..9');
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
function fresh(n) { if (head.seq && n < head.seq && head.seq - n < 600000) { hlog({ type: 'stale', seq: n }); return false; } head.seq = n; drive('stop', 0, 0, 0, 0, n, 400); return true; }
/** Пуск банку: веб-запитом чи каналом Link. */
function runBank(b, step, only, eye) {
  const pts = head.banks[b];
  Object.assign(eng, { runs: eng.runs + 1, bank: b, eye, err: '', since: Date.now(), legAt: Date.now(), phase: 1, at: step, n: pts.length });
  head.pan = head.tilt = head.zoom = 0;
  hlog({ type: 'run', bank: b, step: eng.at, only, eye: eng.eye });
  tell(`run ${+eng.eye} ${+only} ${eng.at} ${wire(pts)}`);
}
// 'K': 1–3 — камера; 4 — пуск програми, 5 — «стоп» (прошивка від 25.12.2026; без неї — /api/mockfault?oldlink=1)
function linkAct(p) {
  if (p[0] < 4) return 1;
  if (fault.oldlink) return -1;
  const n = p.readUInt32LE(p[0] === 4 ? 4 : 1);
  if (!fresh(n)) return p[0] === 5 ? 1 : -15;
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
    return type === 'X' ? drive('stop', 0, 0, 0, 0, n, 400) : drive('move', i16(12), i16(14), i16(16), b.length >= 20 ? i16(18) : 0, n, 400);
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
link?.on('message', (b, from) => { if (b.length >= 8 && b[0] === 66 && b[1] === 76 && b[2] === 1) wire2(0, () => linkPacket(b, from)); });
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
  if (u.pathname === '/api/mocksilent') { silent.clear(); for (const c of String(u.searchParams.get('cats') || '').split(',').filter(Boolean)) silent.add(Number(c)); return send(res, 200, [...silent]); }
  if (u.pathname === '/api/mockfault') { for (const k of Object.keys(fault)) if (u.searchParams.has(k)) fault[k] = Number(u.searchParams.get(k)); return send(res, 200, fault); }
  if (u.pathname === '/api/mockfz') { if (u.searchParams.has('on')) fz.on = u.searchParams.get('on') === '1'; return send(res, 200, fzStatus()); }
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
