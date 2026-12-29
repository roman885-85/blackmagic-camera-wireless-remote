// Потік команд пульта (drive.js): голова й кільця об’єктива не заважають одне одному, команди йдуть без пауз, «стоп» — лише тому,
// кого відпустили. Міст — заглушка з журналом: новий (apart) і старий.
//   node web/test/drive.test.mjs
import assert from 'node:assert/strict';
import { Drive } from '../drive.js';

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const make = (two) => {
  const log = [], t0 = performance.now();
  const b = {
    ptzDrive(pan, tilt, zoom, focus, who) { log.push({ at: performance.now() - t0, k: 'move', pan, tilt, zoom, focus, who }); return Promise.resolve({ body: { ok: true } }); },
    async ptzHalt(still, who) { log.push({ at: performance.now() - t0, k: 'stop', who }); return true; },
    async ptzStop(ms, who) { log.push({ at: performance.now() - t0, k: 'stop1', who }); },
  };
  return { d: new Drive(b, { apart: () => two, every: 30 }), log };
};
let n = 0;
const ok = async (name, f) => { await f(); n++; console.log('ok', name); };
const gaps = (l) => Math.max(...l.slice(1).map((x, i) => x.at - l[i].at));

await ok('зум і фокус разом: один потік, обидві осі в кожній команді, лише кільцям', async () => {
  const { d, log } = make(true);
  d.lens('zoom', 0.5); await sleep(100); d.lens('focus', -0.2); await sleep(200);
  const m = log.filter((x) => x.k === 'move');
  assert.ok(m.every((x) => x.who === 'lens' && x.zoom === 0.5)); assert.ok(m.slice(-4).every((x) => x.focus === -0.2)); assert.ok(gaps(m) < 90, 'пауза ' + gaps(m));
  d.lens('zoom', 0); await sleep(100);
  assert.ok(!log.some((x) => x.k === 'stop'), 'відпустили одне — «стоп» не потрібен');
  const l = log.filter((x) => x.k === 'move').at(-1); assert.ok(l.zoom === 0 && l.focus === -0.2);
  d.lens('focus', 0); await sleep(80);
  const s = log.filter((x) => x.k === 'stop'); assert.deepEqual(s.map((x) => x.who), ['lens']); assert.equal(log.at(-1).k, 'stop');
});
await ok('ручка голови відпущена, зум тримають: голові «стоп», зум іде без пауз', async () => {
  const { d, log } = make(true);
  d.headOn(() => ({ x: 0.3, y: 0 })); d.lens('zoom', 1); await sleep(120);
  assert.ok(log.filter((x) => x.k === 'move').slice(1).every((x) => x.who === '' && x.pan === 0.3 && x.zoom === 1));
  d.headOff(); await sleep(150);
  assert.deepEqual(log.filter((x) => x.k === 'stop').map((x) => x.who), ['head']);
  const m = log.filter((x) => x.k === 'move'); assert.ok(m.slice(-3).every((x) => x.who === 'lens' && x.zoom === 1)); assert.ok(gaps(m) < 90, 'пауза ' + gaps(m));
  d.lens('zoom', 0); assert.equal(log.at(-1).who, 'lens'); assert.ok(!d.busy && !d.timer);
});
await ok('зум відпущено, голову ведуть: «стоп» лише кільцям', async () => {
  const { d, log } = make(true);
  d.headOn(() => ({ x: 0, y: -0.4 })); d.lens('focus', 0.7); await sleep(100); d.lens('focus', 0); await sleep(100);
  assert.deepEqual(log.filter((x) => x.k === 'stop').map((x) => x.who), ['lens']); assert.equal(log.at(-1).who, 'head'); assert.equal(log.at(-1).tilt, -0.4);
  d.headOff();
});
await ok('зум не скасовує пуску програми, ручка й «Стоп» — скасовують', async () => {
  const { d } = make(true); let e = d.epoch;
  d.lens('zoom', 0.4); await sleep(70); d.lens('zoom', 0); assert.equal(d.epoch, e);
  d.headOn(() => ({ x: 0.1, y: 0 })); assert.ok(d.epoch > e); d.headOff(); e = d.epoch; d.stopAll(); assert.ok(d.epoch > e);
});
await ok('пуск програми, поки тримають зум: зум їде далі, голові — «стоп» лише її', async () => {
  const { d, log } = make(true);
  d.headOn(() => ({ x: 0.2, y: 0 })); d.lens('zoom', 0.6); await sleep(60); await d.hush(false); await sleep(80);
  assert.deepEqual(log.filter((x) => x.k === 'stop1').map((x) => x.who), ['head']); assert.equal(log.at(-1).who, 'lens'); assert.ok(d.timer); d.lensOff(); assert.ok(!d.timer);
});
await ok('голова м’яко згасла сама: крок повернув null — «стоп», потік скінчився', async () => {
  const { d, log } = make(true); let k = 3;
  d.headOn(() => (k-- > 0 ? { x: 0.1 * k, y: 0 } : null)); await sleep(200);
  assert.equal(log.at(-1).k, 'stop'); assert.equal(log.at(-1).who, 'head'); assert.ok(!d.timer);
});
await ok('старий міст: кільця тримають, голову відпустили — нуль у наступному русі, а не «стоп»', async () => {
  const { d, log } = make(false);
  d.headOn(() => ({ x: 0.5, y: 0 })); d.lens('zoom', 1); await sleep(70); d.headOff(); await sleep(70);
  assert.ok(!log.some((x) => x.k === 'stop')); assert.ok(log.every((x) => x.who === '')); assert.ok(log.at(-1).pan === 0 && log.at(-1).zoom === 1);
  d.headOn(() => ({ x: 0.5, y: 0 })); d.lens('zoom', 0); await sleep(70); assert.ok(!log.some((x) => x.k === 'stop')); assert.ok(log.at(-1).pan === 0.5 && log.at(-1).zoom === 0);
  d.headOff(); assert.equal(log.at(-1).k, 'stop'); assert.equal(log.at(-1).who, '');
});
await ok('розділ змінили, а щось тримали: спиняємо те, що тримали; нічого — мовчимо', async () => {
  const a = make(true); a.d.leave(); assert.equal(a.log.length, 0);
  a.d.lens('zoom', 1); a.d.lens('focus', 1); a.d.leave(); assert.deepEqual(a.log.filter((x) => x.k === 'stop').map((x) => x.who), ['lens']); assert.ok(!a.d.timer);
});
console.log(`\n${n} tests passed`);
