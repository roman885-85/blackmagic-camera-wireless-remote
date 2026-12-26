// Память заданных значений в веб-клиенте (Camera.memo*): камера не сообщает категорию 8 (коррекция цвета) и подобные —
// заданное должно оставаться на ползунках и после паузы больше окна ожидания, и после «перезапуска» страницы.
//   node web/test/memo.test.mjs
import assert from 'node:assert/strict';
import { Camera } from '../camera.js';

const store = new Map();
globalThis.localStorage = { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)) };

class FakeBridge {
  constructor() { this.h = {}; this.items = new Map(); this.epoch = 1; this.info = { model: 'Pocket Cinema Camera 4K' }; this.sent = []; }
  on(e, f) { (this.h[e] ||= []).push(f); }
  emit(e, ...a) { (this.h[e] || []).forEach((f) => f(...a)); }
  unsent() { return false; }
  queue(k, pkt) { this.sent.push([k, pkt]); }
  async sendRaw(pkt) { this.sent.push(['raw', pkt]); }
  report(cat, param, type, hex, fresh = true) { this.items.set(`${cat}.${param}`, { type, hex, fresh }); this.emit('state', [`${cat}.${param}`]); }
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const expire = (cam) => { for (const p of cam.pending.values()) p.until = 0; };      // «прошло больше окна ожидания»
let n = 0;
const ok = (name, f) => Promise.resolve(f()).then(() => { n++; console.log('ok', name); });

await ok('заданное круга 8.0 остаётся после окна ожидания', () => {
  const b = new FakeBridge(), cam = new Camera(b);
  assert.equal(cam.val(8, 0), null);
  assert.equal(cam.known(8, 0), false);
  cam.set(8, 0, [0.1, 0.2, 0.3, 0.5]);
  expire(cam);
  assert.deepEqual(cam.val(8, 0), [0.1, 0.2, 0.3, 0.5]);
  assert.equal(cam.known(8, 0), true);
  assert.equal(cam.assumed(8, 0), true);
});

await sleep(800);          // запись в localStorage — с задержкой 0,7 с

await ok('после «перезапуска» страницы значения на месте', () => {
  const b = new FakeBridge(), cam = new Camera(b);
  assert.deepEqual(cam.val(8, 0), [0.1, 0.2, 0.3, 0.5]);
  assert.equal(cam.assumed(8, 0), true);
});

await ok('setField берёт остальные поля из памяти, а не из типовых', () => {
  const b = new FakeBridge(), cam = new Camera(b);
  cam.setField(8, 0, 3, 0.9);
  expire(cam);
  assert.deepEqual(cam.val(8, 0), [0.1, 0.2, 0.3, 0.9]);
});

await ok('камера сообщила другое — верим камере и забываем своё', () => {
  const b = new FakeBridge(), cam = new Camera(b);
  b.report(8, 0, 128, '0000000000000000', true);     // что-то иное, чем запомнено (база была «не сообщала»)
  assert.equal(cam.assumed(8, 0), false);
  assert.notDeepEqual(cam.val(8, 0), [0.1, 0.2, 0.3, 0.9]);
  b.report(8, 0, 128, '0000000000000000', true);
  assert.equal(cam.memo.has('8.0'), false);
});

await ok('параметр, который камера сообщает сама, в память не попадает', () => {
  const b = new FakeBridge(), cam = new Camera(b);
  b.report(1, 14, 3, '800c0000', true);              // ISO 3200, свежий
  cam.set(1, 14, [6400]);
  expire(cam);
  assert.equal(cam.memo.has('1.14'), false);
  assert.deepEqual(cam.val(1, 14), cam.decoded.get('1.14').values);    // через окно — слово камеры
});

await ok('сообщаемый «с прошлого подключения» (fresh=false) параметр — в память попадает, пока камера молчит', () => {
  const b = new FakeBridge(), cam = new Camera(b);
  b.report(1, 8, 1, '00', false);                    // резкость: старое значение, в этом подключении не сообщалось
  cam.set(1, 8, [2]);
  expire(cam);
  assert.deepEqual(cam.val(1, 8), [2]);
  b.report(1, 8, 1, '00', false);                    // тот же старый ответ — память остаётся
  assert.deepEqual(cam.val(1, 8), [2]);
  b.epoch = 2; b.report(1, 8, 1, '00', true);        // новое подключение, камера сообщила свежее — слово камеры
  assert.equal(cam.assumed(1, 8), false);
  assert.deepEqual(cam.val(1, 8), [0]);
});

await ok('«Скинуть коррекцию» (8.7) очищает память категории 8', async () => {
  const b = new FakeBridge(), cam = new Camera(b);
  b.sendRaw = async () => {};
  cam.set(8, 1, [1, 1, 1, 0.5]); expire(cam);
  assert.equal(cam.assumed(8, 1), true);
  await cam.trigger(8, 7);
  assert.equal(cam.assumed(8, 1), false);
  assert.equal(cam.val(8, 1), null);
});

await ok('звук 2.x и экран 4.x — тоже в памяти; камера 0 (объектив) — нет', () => {
  const b = new FakeBridge(), cam = new Camera(b);
  cam.set(2, 0, [0.7]); cam.set(4, 0, [0.5]); cam.set(0, 3, [0.3]); expire(cam);
  assert.deepEqual(cam.val(2, 0), [0.7]);
  assert.deepEqual(cam.val(4, 0), [0.5]);
  assert.equal(cam.val(0, 3), null);
});

await ok('пресет: цвет, звук и экран уходят в мост, а после возврата видны и там, где их не задавали', () => {
  store.clear();
  const b = new FakeBridge(), cam = new Camera(b);
  cam.set(8, 6, [0, 1.31]); cam.set(2, 5, [1, 0.8]); cam.set(4, 3, [0.9]);
  const extra = cam.presetExtra(16 | 32);
  assert.equal(extra, '08068004' + '0000' + '7b0a' + '02058004' + '0008' + '6606');       // [кат, парам, тип, длина, данные]
  assert.equal(cam.presetExtra(1), '');
  store.clear();
  const other = new Camera(new FakeBridge());
  other.presetApply(extra);
  assert.ok(Math.abs(other.val(8, 6)[1] - 1.31) < 0.001 && Math.abs(other.val(2, 5)[1] - 0.8) < 0.001);
  assert.equal(other.assumed(8, 6), true);
  assert.equal(other.bridge.sent.length, 0);                                                // камере уже отправил мост
});

await ok('подсказки камеры включаются только на её экране, выключаются везде', async () => {
  store.clear();
  const b = new FakeBridge(), cam = new Camera(b);
  const hex = () => b.sent.map(([k, p]) => k + ':' + [...p].map((x) => x.toString(16).padStart(2, '0')).join('').slice(8, 24));
  await cam.setLcdTools(2);
  assert.deepEqual(hex(), ['raw:0401020000001e00', '4.1:0401020002000100']);
  assert.equal(cam.lcdTools(), 2);
  b.sent.length = 0;
  await cam.setLcdTools(0);
  assert.deepEqual(hex(), ['4.1:0401020000001f00']);
  assert.equal(cam.lcdTools(), 0);
});

console.log(`${n} passed`);
process.exit(0);
