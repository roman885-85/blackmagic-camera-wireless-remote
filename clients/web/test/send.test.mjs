// Отправка значений веб-клиентом, когда ответы моста опаздывают (25.12.2026). Мост выполняет команду сразу, но его ответ — несколько
// мелких пакетов, и потеря любого из них задерживает ответ на 1,5–9 с. Новое значение не должно этого ждать, а в камере в конце
// должно остаться последнее заданное, даже если запросы обогнали друг друга.
//   node web/test/send.test.mjs [путь к другой версии camera.js]
import assert from 'node:assert/strict';
import http from 'node:http';
import { pathToFileURL } from 'node:url';
import { parseStream, fromHex, decodeValues } from '../protocol.js';

const { Bridge, Camera } = await import(process.argv[2] ? pathToFileURL(process.argv[2]).href : '../camera.js');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const store = new Map();
globalThis.localStorage = { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)) };

// Мост: plan(n, путь) → {exec, reply, code}: через сколько мс выполнить и ответить (n — номер запроса такого рода)
const srv = { plan: () => ({}), got: [], cam: new Map(), seq: 1, n: {} };
const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x'), kind = u.pathname;
  const { exec = 0, reply = 0, code = 200 } = srv.plan((srv.n[kind] = (srv.n[kind] || 0) + 1), kind) || {};
  let body = '';
  req.on('data', (d) => { body += d; });
  req.on('end', async () => {
    await sleep(exec);
    let out = {};
    if (kind === '/api/raw' && code === 200) {
      for (const p of parseStream(fromHex(body))) { const v = decodeValues(p.type, p.data); srv.got.push({ at: Date.now(), k: `${p.cat}.${p.param}`, v }); srv.cam.set(`${p.cat}.${p.param}`, v); }
      out = { ok: true };
    } else if (kind === '/api/state') {
      out = { epoch: 1, seq: srv.seq, ble: 'connected', items: [[1, 14, 3, Buffer.from(Int32Array.of(400 + srv.seq).buffer).toString('hex'), 1]] };
    }
    await sleep(reply);
    res.writeHead(code, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(out));
  });
});
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const base = `http://127.0.0.1:${server.address().port}`;
const fresh = (plan) => { store.clear(); Object.assign(srv, { plan, got: [], cam: new Map(), n: {} }); const b = new Bridge(); b.base = base; b.info = { ble: 'connected', model: 'x' }; const c = new Camera(b); b.errors = []; b.on('error', (e) => b.errors.push(e)); return [b, c]; };
let n = 0, bad = 0;
const ok = async (name, f) => { try { const note = await f(); n++; console.log('ok', name + (note ? ` — ${note}` : '')); } catch (e) { bad++; console.log('ПОГАНО', name, '—', e.message); } };
/** Ползунок: [count] значений через [gap] мс; возвращает, через сколько мс последнее оказалось в камере. */
async function drag(b, c, count, gap, limit) {
  let last = 0;
  for (let i = 1; i <= count; i++) { last = 1000 + i; c.set(1, 14, [last]); if (i < count) await sleep(gap); }
  const t = Date.now();
  while (Date.now() - t < limit) { if (srv.got.some((g) => g.v[0] === last)) return Date.now() - t; await sleep(5); }
  return Infinity;
}

await ok('ответ сразу: каждое значение доходит, лишних повторов нет', async () => {
  const [b, c] = fresh(() => ({ reply: 30 }));
  const ms = await drag(b, c, 10, 60, 2000); await sleep(500);
  assert.ok(ms < 200, `последнее дошло через ${ms} мс`);
  assert.equal(srv.got.filter((g) => g.v[0] === 1010).length, 1);
  assert.equal(b.unsent('1.14'), false);
  return `через ${ms} мс`;
});
await ok('ответ на первое значение опоздал на 3 с: следующие его не ждут', async () => {
  const [b, c] = fresh((i, k) => ({ reply: i === 1 && k === '/api/raw' ? 3000 : 30 }));
  const ms = await drag(b, c, 10, 60, 5000);
  assert.ok(ms < 450, `последнее дошло через ${ms} мс`);
  await sleep(3400);
  assert.deepEqual(srv.cam.get('1.14'), [1010]);
  assert.equal(b.unsent('1.14'), false);
  return `через ${ms} мс`;
});
await ok('опоздали ответы на два запроса подряд: третий уходит', async () => {
  const [b, c] = fresh((i, k) => ({ reply: i <= 2 && k === '/api/raw' ? 3000 : 30 }));
  const ms = await drag(b, c, 10, 60, 5000);
  assert.ok(ms < 700, `последнее дошло через ${ms} мс`);
  await sleep(3400);
  assert.deepEqual(srv.cam.get('1.14'), [1010]);
  return `через ${ms} мс`;
});
await ok('опаздывают ВСЕ ответы: последнее значение всё равно доходит меньше чем за секунду и повторяется, пока мост не подтвердит', async () => {
  let slow = true;
  const [b, c] = fresh((i, k) => ({ reply: k === '/api/raw' && slow ? 3000 : 30 }));
  const ms = await drag(b, c, 20, 80, 6000);
  assert.ok(ms < 1000, `последнее дошло через ${ms} мс`);
  assert.equal(b.unsent('1.14'), true);
  slow = false; await sleep(3600);
  assert.deepEqual(srv.cam.get('1.14'), [1020]); assert.equal(b.unsent('1.14'), false); assert.equal(b.errors.length, 0);
  return `через ${ms} мс, запросов ${srv.n['/api/raw']}`;
});
await ok('первый запрос сам застрял на 1,5 с и выполнился последним: в камере всё равно последнее заданное', async () => {
  const [b, c] = fresh((i, k) => ({ exec: i === 1 && k === '/api/raw' ? 1500 : 0, reply: 30 }));
  await drag(b, c, 5, 60, 5000);
  await sleep(2300);
  assert.deepEqual(srv.cam.get('1.14'), [1005]);
  assert.equal(b.unsent('1.14'), false);
});
await ok('мост занят (503): повторяем уже новое значение, а не старое', async () => {
  const [b, c] = fresh((i, k) => (k === '/api/raw' && i <= 2 ? { code: 503 } : { reply: 30 }));
  c.set(1, 14, [100]); await sleep(60); c.set(1, 14, [200]);
  await sleep(1500);
  assert.deepEqual(srv.cam.get('1.14'), [200]);
  assert.ok(srv.got.filter((g) => g.v[0] === 100).length === 0, 'старое значение тоже ушло в камеру');
  assert.equal(b.errors.length, 0);
});
await ok('моста нет: одна ошибка и показано прежнее', async () => {
  const [b, c] = fresh(() => ({}));
  b.base = 'http://127.0.0.1:1';
  c.set(1, 14, [100]); assert.deepEqual(c.val(1, 14), [100]);
  await sleep(900);
  assert.equal(b.errors.length, 1); assert.equal(c.val(1, 14), null);
});
await ok('ответ на опрос опоздал на 3 с: новое состояние видно раньше', async () => {
  const [b, c] = fresh((i, k) => ({ reply: k === '/api/state' && i === 2 ? 3000 : 20 }));
  srv.seq = 1; b.running = true; b.pollSoon(0);
  while (!c.val(1, 14)) await sleep(10);
  while ((srv.n['/api/state'] || 0) < 2) await sleep(5);
  srv.seq = 7; const t = Date.now();
  while ((c.val(1, 14) || [0])[0] !== 407 && Date.now() - t < 6000) await sleep(10);
  const ms = Date.now() - t; await sleep(3200); const still = c.val(1, 14)[0]; b.stop();
  assert.ok(ms < 1100, `через ${ms} мс`); assert.equal(still, 407);
  return `через ${ms} мс`;
});
await ok('опоздали ответы на три опроса подряд: новое состояние видно через две секунды, а не через три с лишним', async () => {
  const [b, c] = fresh((i, k) => ({ reply: k === '/api/state' && i >= 2 && i <= 4 ? 5000 : 20 }));
  srv.seq = 1; b.running = true; b.pollSoon(0);
  while (!c.val(1, 14)) await sleep(10);
  while ((srv.n['/api/state'] || 0) < 2) await sleep(5);
  srv.seq = 9; const t = Date.now();
  while ((c.val(1, 14) || [0])[0] !== 409 && Date.now() - t < 6000) await sleep(10);
  const ms = Date.now() - t; await sleep(300); const on = b.online; b.stop();
  assert.ok(ms < 2500, `через ${ms} мс`); assert.equal(on, true);
  return `через ${ms} мс`;
});
await ok('«Offset»: общая яркость уходит в R, G и B, на экране остаётся как задано', async () => {
  const [b, c] = fresh(() => ({ reply: 20 }));
  c.set(8, 3, [0.1, 0, 0, 0.5]); await sleep(300);
  srv.cam.get('8.3').forEach((v, i) => assert.ok(Math.abs(v - [0.6, 0.5, 0.5, 0][i]) < 0.001, String(srv.cam.get('8.3'))));
  assert.deepEqual(c.val(8, 3), [0.1, 0, 0, 0.5]);
});
server.closeAllConnections?.(); server.close();
console.log(`${n} passed, ${bad} failed`);
process.exit(bad ? 1 : 0);
