// Голова из веб-клиента, когда ответы моста опаздывают или теряются (25.12.2026). Точку надо записать ровно один раз, программу — пустить и не
// сорвать своим же запоздавшим «стоп», движение — не прерывать, состояние — показывать вовремя.
//   node web/test/ptz.test.mjs [путь к другой версии camera.js]
import assert from 'node:assert/strict';
import http from 'node:http';
import { pathToFileURL } from 'node:url';

const { Bridge } = await import(process.argv[2] ? pathToFileURL(process.argv[2]).href : '../camera.js');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const store = new Map();
globalThis.localStorage = { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)) };

// Мост: plan(n, путь) → {exec, reply, lost}: когда выполнить, когда ответить (мс), пропал ли запрос; n — номер запроса такого рода
const S = { plan: () => ({}), n: {}, log: [], pts: [], run: -1, seq: 0 };
const server = http.createServer(async (req, res) => {
  const u = new URL(req.url, 'http://x'), kind = u.pathname.replace('/api/ptz', '') || '/', q = u.searchParams;
  const { exec = 0, reply = 0, lost = false } = S.plan((S.n[kind] = (S.n[kind] || 0) + 1), kind) || {};
  if (lost) return;
  await sleep(exec);
  const seq = Number(q.get('seq') || 0), stale = seq && seq < S.seq;
  if (seq && !stale) S.seq = seq;
  S.log.push({ at: Date.now(), kind, op: q.get('op'), seq, stale: !!stale });
  let out = { ok: true };
  if (kind === '/point' && q.get('op') === 'add') { S.pts.push([S.pts.length, 0, 60, 1, 70, 1, 0]); out = { ok: true, points: S.pts.slice(), eta: [] }; }
  else if (kind === '/point' && q.get('op') === 'del') { S.pts.splice(Number(q.get('i')), 1); out = { ok: true, points: S.pts.slice(), eta: [] }; }
  else if (kind === '/bank') out = { points: S.pts.slice(), eta: [] };
  else if (kind === '/run' && stale) out = { ok: true, stale: true };
  else if (kind === '/run') { S.run = Number(q.get('bank')); out = { ok: true, prog: { bank: S.run } }; }
  else if (kind === '/stop' || kind === '/move') { if (!stale) S.run = -1; }
  else if (kind === '/') out = { present: true, prog: { bank: S.run } };
  await sleep(reply);
  if (res.destroyed) return;
  res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(out));
});
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const base = `http://127.0.0.1:${server.address().port}`;
const fresh = (plan) => { Object.assign(S, { plan, n: {}, log: [], pts: [[0, 0, 60, 1, 70, 1, 0]], run: -1, seq: 0 }); const b = new Bridge(); b.base = base; return b; };
let n = 0, bad = 0;
const ok = async (name, f) => { try { const note = await f(); n++; console.log('ok', name + (note ? ` — ${note}` : '')); } catch (e) { bad++; console.log('ПОГАНО', name, '—', e.message); } };
const took = async (f) => { const t = Date.now(); const r = await f(); return [Date.now() - t, r]; };

await ok('состояние: первый ответ опоздал на 3 с — спрашиваем ещё раз', async () => {
  const b = fresh((i, k) => ({ reply: k === '/' && i === 1 ? 3000 : 20 }));
  const [ms, r] = await took(() => b.ptzState());
  assert.ok(r.body.present && ms < 1000, `${ms} мс`); return `${ms} мс`;
});
await ok('состояние: мост не отвечает совсем — ошибка, а не вечное ожидание', async () => {
  const b = fresh(() => ({ lost: true }));
  const [ms, e] = await took(() => b.ptzState().then(() => null, (x) => x));
  assert.ok(e && ms < 6000, `${ms} мс`); return `${ms} мс`;
});
await ok('точка: ответ опоздал на 3 с — записана один раз', async () => {
  const b = fresh((i, k) => ({ reply: k === '/point' ? 3000 : 20 }));
  const [ms, r] = await took(() => b.ptzPoint({ bank: 0, op: 'add' }, S.pts.slice()));
  await sleep(200);
  assert.equal(S.pts.length, 2); assert.equal(r.body.points.length, 2); assert.ok(ms < 2000, `${ms} мс`); return `${ms} мс`;
});
await ok('точка: пропал сам запрос — записана один раз', async () => {
  const b = fresh((i, k) => ({ lost: k === '/point' && i === 1, reply: 20 }));
  const [ms, r] = await took(() => b.ptzPoint({ bank: 0, op: 'add' }, S.pts.slice()));
  assert.equal(S.pts.length, 2); assert.equal(r.body.points.length, 2); assert.ok(ms < 2500, `${ms} мс`); return `${ms} мс`;
});
await ok('точка удалена один раз, хотя ответ пропал', async () => {
  const b = fresh((i, k) => ({ reply: k === '/point' ? 9000 : 20 }));
  S.pts.push([5, 0, 60, 1, 70, 1, 0], [9, 0, 60, 1, 70, 1, 0]);
  await b.ptzPoint({ bank: 0, op: 'del', i: 1 }, S.pts.slice());
  await sleep(200);
  assert.deepEqual(S.pts.map((p) => p[0]), [0, 9]);
});
await ok('пуск: ответ опоздал — программа пущена один раз и идёт', async () => {
  const b = fresh((i, k) => ({ reply: k === '/run' ? 3000 : 20 }));
  const [ms] = await took(() => b.ptzRun({ bank: 3 }));
  assert.equal(S.log.filter((x) => x.kind === '/run').length, 1); assert.equal(S.run, 3); assert.ok(ms < 2000, `${ms} мс`); return `${ms} мс`;
});
await ok('пуск: пропал запрос, а человек уже нажал «Стоп» — второй раз не пускаем', async () => {
  const b = fresh((i, k) => ({ lost: k === '/run' && i === 1, reply: 20 })); let want = true;
  const go = b.ptzRun({ bank: 3 }, () => want); await sleep(400); want = false; await b.ptzStop(500); await go; await sleep(300);
  assert.equal(S.log.filter((x) => x.kind === '/run').length, 0); assert.equal(S.run, -1);
});
await ok('«стоп» с большим номером отменяет всё, что ещё в пути', async () => {
  const b = fresh((i, k) => ({ exec: k === '/move' ? 400 : 0, reply: 10 }));
  b.ptzMove(0.5, 0).catch(() => {}); await sleep(30);
  await b.ptzStop(500); await b.ptzRun({ bank: 2 }); await sleep(600);
  assert.equal(S.run, 2, 'запоздавшее движение сорвало программу');
});
await ok('движение: ответы на все «рух» опаздывают на 3 с — мост получает их чаще «мёртвой руки» (1 с)', async () => {
  const b = fresh((i, k) => ({ reply: k === '/move' ? 3000 : 20 }));
  if (!b.ptzDrive) throw new Error('нет ptzDrive');
  for (let i = 0; i < 40; i++) { const go = b.ptzDrive(0.5, 0); if (go) go.catch(() => {}); await sleep(120); }
  const at = S.log.filter((x) => x.kind === '/move').map((x) => x.at), gap = Math.max(...at.slice(1).map((x, i) => x - at[i]));
  assert.ok(at.length >= 10 && gap < 600, `движений ${at.length}, наибольшая пауза ${gap} мс`); return `наибольшая пауза ${gap} мс`;
});
// Длинная дорога (25.12.2026): запрос доходит за 0,7 с, ответ — ещё за 0,7 с; на новом соединении — ещё дольше
const road = (i, k) => ({ exec: 900, reply: 700 });
await ok('длинная дорога: точка записана один раз', async () => {
  const b = fresh(road); for (let i = 0; i < 6; i++) await b.ptzState();
  const [ms, r] = await took(() => b.ptzPoint({ bank: 0, op: 'add' }, S.pts.slice())); await sleep(1000);
  assert.equal(S.pts.length, 2); assert.equal(r.body.points.length, 2); assert.equal(S.log.filter((x) => x.kind === '/point').length, 1); assert.ok(ms < 2500, `${ms} мс`); return `${ms} мс`;
});
await ok('длинная дорога: пуск одним запросом, программа идёт', async () => {
  const b = fresh(road); const [ms] = await took(() => b.ptzRun({ bank: 4 }, () => true, true)); await sleep(1200);
  assert.equal(S.run, 4); assert.equal(S.log.filter((x) => x.kind === '/run').length, 1); assert.equal(S.log.filter((x) => x.kind === '/stop').length, 0); assert.ok(ms < 2500, `${ms} мс`); return `${ms} мс`;
});
await ok('длинная дорога: «Стоп» доходит', async () => {
  const b = fresh(road); S.run = 4; const [ms, heard] = await took(() => b.ptzHalt());
  assert.equal(S.run, -1); assert.ok(heard && ms < 2500, `${ms} мс`); return `${ms} мс`;
});
await ok('«Стоп» обогнал пуск с номером — мост такого пуска не выполняет', async () => {
  const b = fresh((i, k) => ({ exec: k === '/run' ? 800 : 0, reply: 10 }));
  const go = b.ptzRun({ bank: 5 }, () => false, true).catch(() => {}); await sleep(100); await b.ptzHalt(); await go; await sleep(1000);
  assert.equal(S.run, -1);
});
await ok('«Стоп»: два первых пропали — третий дошёл; новое движение — старого «стоп» больше не шлём', async () => {
  let b = fresh((i, k) => ({ lost: k === '/stop' && i < 3, reply: 10 })); S.run = 1; const [ms] = await took(() => b.ptzHalt()); assert.equal(S.run, -1); assert.ok(ms < 2200, `${ms} мс`);
  b = fresh((i, k) => ({ lost: k === '/stop' })); let still = true; setTimeout(() => { still = false; }, 300); await b.ptzHalt(() => still); assert.equal(S.n['/stop'], 1); return `${ms} мс`;
});
console.log(`\n${n} хорошо, ${bad} плохо`);
process.exit(bad ? 1 : 0);
