// Мост перезапустился, а страница открыта (29.12.2026, побажання: «сообщение „камера не на связи“ всё ещё есть, часть функций не
// работает»). Прошивки до 2.2.15 каждый раз начинали счёт изменений с нуля, а сессии камеры — с единицы: первая сессия всегда 2.
// Страница, помнившая «сессия 2, изменение 4640», считала новые ответы запоздалыми. Проверяем на поддельном мосту с обеими нумерациями:
// после любого перезапуска страница показывает то, что есть, а запоздавшие ответы за перезапуск не принимает.
//   node web/test/boot.test.mjs [путь к другой версии camera.js]
import assert from 'node:assert/strict';
import http from 'node:http';
import { pathToFileURL } from 'node:url';

const { Bridge, Camera } = await import(process.argv[2] ? pathToFileURL(process.argv[2]).href : '../camera.js');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const store = new Map();
globalThis.localStorage = { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)) };

const hexOf = (n) => Buffer.from(Int32Array.of(n).buffer).toString('hex');
/** Поддельный мост: значения с номерами изменений, перезапуск, молчание, опоздания ответов. */
function fakeBridge(fresh) {
  const B = { epoch: 1, seq: 0, ble: 'scanning', items: new Map(), down: false, boots: 0, slow: () => 0, asked: [] };
  const put = (key, n) => { B.items.set(key, { hex: hexOf(n), seq: ++B.seq }); };
  B.set = put;
  B.boot = () => { B.boots++; B.epoch = fresh ? B.boots * 4096 + 1 : 1; B.seq = fresh ? B.boots * 2 ** 22 : 0; B.ble = 'scanning'; B.items.clear(); };
  B.camera = (iso) => { B.epoch++; B.ble = 'connected'; put('1.14', iso); for (let i = 0; i < 12; i++) put('9.0', i); };
  B.work = (n) => { for (let i = 0; i < n; i++) put('9.0', i); };                 // телеметрия камеры: счётчик растёт
  B.server = http.createServer(async (req, res) => {
    if (B.down) { req.socket.destroy(); return; }
    const u = new URL(req.url, 'http://x');
    if (u.pathname !== '/api/state') { res.writeHead(404); res.end('{}'); return; }
    let since = Number(u.searchParams.get('since')); const ep = Number(u.searchParams.get('epoch')); B.asked.push([ep, since]);
    if (ep !== B.epoch) since = 0;
    const out = { epoch: B.epoch, seq: B.seq, ble: B.ble, items: [...B.items].filter(([, v]) => v.seq > since).map(([k, v]) => [...k.split('.').map(Number), 3, v.hex, 1]) };
    const wait = B.slow(); if (wait) await sleep(wait);
    if (B.down) { req.socket.destroy(); return; }
    res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }); res.end(JSON.stringify(out));
  });
  return new Promise((ok) => B.server.listen(0, '127.0.0.1', () => { B.port = B.server.address().port; ok(B); }));
}
async function page(B) {
  const br = new Bridge(), cam = new Camera(br); let resets = 0; br.on('reset', () => resets++);
  br.setBase('127.0.0.1:' + B.port); br.start(); br.touch();
  const iso = () => { const d = cam.decoded.get('1.14'); return d ? d.values[0] : null; };
  const wait = async (want, ms) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { if (br.info.ble === 'connected' && iso() === want) return Date.now() - t0; br.touch(); await sleep(20); } return -1; };
  return { br, iso, wait, resets: () => resets, stop: () => { br.stop(); B.server.close(); B.server.closeAllConnections(); } };
}
let bad = 0;
const check = (name, ok, note = '') => { if (!ok) bad++; console.log(`  ${ok ? 'ok ' : 'FAIL'} ${name}${note ? '   ' + note : ''}`); };

const cases = [];
for (const fresh of [false, true]) {
  const kind = fresh ? 'номера 2.2.15' : 'старые номера';
  cases.push(async () => {                                                        // случай с настоящим мостом: мост проработал долго и перезапустился
    const B = await fakeBridge(fresh); B.boot(); B.camera(400); B.work(4600);
    const p = await page(B); const a = await p.wait(400, 4000);
    B.down = true; await sleep(900); B.boot(); B.down = false; await sleep(1200); B.camera(800);
    const b = await p.wait(800, 6000); const c0 = p.br.info.ble; B.work(3); B.set('1.14', 1600); const c = await p.wait(1600, 4000); p.stop();
    check(`${kind}: перезапуск после долгой работы`, a >= 0 && b >= 0 && c >= 0, `камера видна через ${b} мс (${c0}), новое значение — через ${c} мс`);
  });
  cases.push(async () => {                                                        // перезапуск короче одного опроса: ни одной неудачи не было
    const B = await fakeBridge(fresh); B.boot(); B.camera(400); B.work(500);
    const p = await page(B); await p.wait(400, 4000); B.boot(); B.camera(3200);
    const b = await p.wait(3200, 4000); p.stop(); check(`${kind}: перезапуск между двумя опросами`, b >= 0, `через ${b} мс`);
  });
  cases.push(async () => {                                                        // пока молчал, набрал больше изменений, чем мы знали
    const B = await fakeBridge(fresh); B.boot(); B.camera(400);
    const p = await page(B); await p.wait(400, 4000); const knew = B.seq; B.down = true; await sleep(1500); B.boot(); B.camera(640); B.work(knew % 2 ** 22 + 200); B.down = false;
    const b = await p.wait(640, 5000); p.stop(); check(`${kind}: счётчик уже обогнал прежний`, b >= 0, `через ${b} мс`);
  });
  cases.push(async () => {                                                        // три перезапуска подряд, ответы идут вразнобой
    const B = await fakeBridge(fresh); let k = 0; B.slow = () => [0, 350, 40, 900, 10, 600][k++ % 6]; B.boot(); B.camera(400); B.work(900);
    const p = await page(B); await p.wait(400, 5000); let worst = 0, ok = true;
    for (const iso of [500, 640, 800]) { B.down = true; await sleep(400); B.boot(); B.down = false; await sleep(300); B.camera(iso); const t = await p.wait(iso, 7000); ok &&= t >= 0; worst = Math.max(worst, t); }
    p.stop(); check(`${kind}: три перезапуска, ответы вразнобой`, ok, `дольше всего ${worst} мс`);
  });
  cases.push(async () => {                                                        // запоздавшие ответы — не перезапуск: страница не моргает
    const B = await fakeBridge(fresh); let k = 0; B.slow = () => [0, 800, 30, 950, 0, 760, 500][k++ % 7]; B.boot(); B.camera(400);
    const p = await page(B); await p.wait(400, 5000); const r0 = p.resets(); let back = 0, last = 0;
    const t0 = Date.now(); while (Date.now() - t0 < 6000) { B.set('9.0', 7); B.set('1.14', 400 + B.seq); p.br.touch(); await sleep(60); const v = p.iso(); if (v < last) back++; last = v; }
    p.stop(); check(`${kind}: ответы опаздывают, мост не перезапускался`, p.resets() === r0 && back === 0 && last > 400, `сбросов ${p.resets() - r0}, откатов значения ${back}`);
  });
  cases.push(async () => {                                                        // камера пропала и вернулась: новая сессия, мост тот же
    const B = await fakeBridge(fresh); B.boot(); B.camera(400); const p = await page(B); await p.wait(400, 4000); const r0 = p.resets();
    B.ble = 'scanning'; await sleep(700); const seen = p.br.info.ble; B.camera(1250); const b = await p.wait(1250, 4000); p.stop();
    check(`${kind}: камера пропала и вернулась`, seen === 'scanning' && b >= 0 && p.resets() === r0 + 1, `через ${b} мс`);
  });
}
await Promise.all(cases.map((f) => f()));
console.log(bad ? `boot: ошибок ${bad}` : `boot: ${cases.length} passed`);
process.exit(bad ? 1 : 0);
