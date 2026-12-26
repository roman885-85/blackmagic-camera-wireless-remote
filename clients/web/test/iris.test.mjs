// Диафрагма в веб-клиенте: объектив ходит ступенями, ближнюю цель молча пропускает, новое f камера сообщает через 1–2 с.
// Модель снята с живой камеры 25.12.2026 (LUMIX G VARIO 35-100 на 37 мм): ступень 0,0513 шкалы 0.3, f = 4,104 + 4,85·x (в стопах).
//   node web/test/iris.test.mjs
import assert from 'node:assert/strict';
import { Camera } from '../camera.js';
import { avFromFnumber, fnumberFromAV, parseStream, decodeValues } from '../protocol.js';

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
globalThis.localStorage = { getItem: () => null, setItem: () => {} };
const STEP = 0.0513, LAG = 1300, SPEED = 10;                       // время в проверке идёт вдесятеро быстрее
const realNow = Date.now, t0 = realNow(), realTimer = globalThis.setTimeout;
Date.now = () => t0 + (realNow() - t0) * SPEED;
globalThis.setTimeout = (f, ms, ...a) => realTimer(f, ms / SPEED, ...a);

/** Камера с объективом: положение — целые ступени; команда 0.3 ближе одной ступени ничего не делает. */
class Lens {
  constructor(x) { this.lag = LAG; this.n = Math.round(x / STEP); this.h = {}; this.items = new Map(); this.info = { ble: 'connected', model: 'Pocket 4K' }; this.epoch = 1; this.sent = []; }
  get x() { return Math.min(1, this.n * STEP); }
  get av() { return Math.max(4.27, 4.104 + 4.85 * this.x); }
  on(e, f) { (this.h[e] ||= []).push(f); }
  emit(e, ...a) { (this.h[e] || []).forEach((f) => f(...a)); }
  tell() {
    const fx = (v) => { const b = Buffer.alloc(2); b.writeInt16LE(Math.round(v * 2048)); return b.toString('hex'); };
    this.items.set('0.2', { type: 128, hex: fx(this.av), fresh: true }); this.items.set('0.3', { type: 128, hex: fx(this.x), fresh: true });
    this.emit('state', ['0.2', '0.3']);
  }
  unsent() { return false; }
  queue(key, bytes) {
    for (const p of parseStream(bytes)) {
      if (`${p.cat}.${p.param}` !== '0.3') continue;
      const to = decodeValues(p.type, p.data)[0]; this.sent.push(to);
      realTimer(() => this.emit('flushed', { keys: ['0.3'], ok: true }), 100 / SPEED);
      if (Math.abs(to - this.x) < 0.055 && to > 0.001 && to < 0.999) continue;                       // камера молча пропустила
      this.n = Math.round(Math.min(1, Math.max(0, to)) / STEP);
      setTimeout(() => this.tell(), this.lag);
    }
  }
}
function setup(x) { const l = new Lens(x), c = new Camera(l); l.tell(); return [l, c]; }
const M = { lo: avFromFnumber(4.4), hi: avFromFnumber(21) };
let n = 0, bad = 0;
const ok = async (name, f) => { try { const note = await f(); n++; console.log('ok', name + (note ? ` — ${note}` : '')); } catch (e) { bad++; console.log('ПОГАНО', name, '—', e.message); } };
const f = (l) => fnumberFromAV(l.av);

await ok('заданное f: доходит до ближайшей ступени объектива', async () => {
  const out = [];
  for (const [from, want] of [[0.105, 8], [0.36, 5.6], [0.2, 5.2], [0.105, 5.6], [0.2, 11], [0.6, 4.4], [0, 5.2], [0.3, 21]]) {
    const [l, c] = setup(from); const a = avFromFnumber(want);
    c.irisTo(a, M); assert.ok(Math.abs(c.irisShown() - Math.min(M.hi, Math.max(M.lo, a))) < 0.001, 'показано не заданное');
    await sleep(9000);
    out.push(`f/${want} → f/${f(l).toFixed(1)} (${l.sent.length})`);
    assert.ok(Math.abs(l.av - a) < 0.2 || want === 21 || want === 4.4, `просили f/${want}, стало f/${f(l).toFixed(2)}, команд ${l.sent.length}`);
    assert.ok(l.sent.length <= 3); assert.equal(c.irisShown(), c.irisAv());
  }
  return out.join(', ');
});
await ok('каждое нажатие «+» и «−» двигает объектив', async () => {
  const [l, c] = setup(0.2); const seen = [f(l)];
  for (const d of [1, 1, 1, -1, -1, -1]) { const was = l.x; c.irisTo(c.irisShown() + d / 3, M); await sleep(9000); assert.ok(d > 0 ? l.x > was : l.x < was, `нажатие ${d}: ${was} → ${l.x}`); seen.push(f(l)); }
  return seen.map((v) => 'f/' + v.toFixed(1)).join(' → ');
});
await ok('камера ответила через 3,4 и через 4 с: лишней ступени нет', async () => {
  for (const lag of [3400, 4000]) {
    const [l, c] = setup(0.2); l.lag = lag; const a = avFromFnumber(11); c.irisTo(a, M); await sleep(16000);
    assert.ok(Math.abs(l.av - a) < 0.2, `ответ через ${lag}: стало f/${f(l).toFixed(2)}, команд ${l.sent.map((v) => v.toFixed(3))}`);
  }
});
await ok('быстрые нажатия складываются: идём сразу к последнему', async () => {
  const [l, c] = setup(0.2); const a = c.irisAv();
  for (let i = 0; i < 4; i++) { c.irisTo(c.irisShown() + 1 / 3, M); await sleep(150); }
  await sleep(9000); assert.ok(Math.abs(l.av - (a + 4 / 3)) < 0.2, `хотели ${(a + 4 / 3).toFixed(2)}, стало ${l.av.toFixed(2)}`);
});
await ok('диафрагму повёл кто-то другой (пресет): наш счёт бросаем', async () => {
  const [l, c] = setup(0.2); c.irisTo(avFromFnumber(11), M); await sleep(200); c.set(0, 3, [0.1]); const k = l.sent.length; await sleep(9000);
  assert.equal(l.sent.length, k); assert.equal(c.irisShown(), c.irisAv());
});
console.log(`${n} passed, ${bad} failed`);
process.exit(bad ? 1 : 0);
