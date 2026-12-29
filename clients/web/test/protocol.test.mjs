// Проверка кодека на примерах пакетов из официального документа Blackmagic Camera Control
import assert from 'node:assert/strict';
import { T, OP, encodePacket, parseStream, encodeValues, decodeValues, toHex, fromHex,
         PARAMS, PARAM_BY_KEY, GROUPS, COMPAT, COMPAT_NONE, CODEC_VARIANTS, tx, encodeCoord, decodeCoord, decodeTimecode, fnumberFromAV, avFromFnumber } from '../protocol.js';
import { SECTIONS } from '../layout.js';
import { S } from '../i18n.js';
import { readFileSync } from 'node:fs';

const hex = (a) => toHex(a);
const ex = (arr) => Uint8Array.from(arr);
let n = 0;
const ok = (name, fn) => { fn(); n++; console.log('ok -', name); };

ok('doc: trigger autofocus on camera 4', () => {
  assert.equal(hex(encodePacket({ cat: 0, param: 1, type: T.VOID, dest: 4 })), hex(ex([4, 4, 0, 0, 0, 1, 0, 0])));
});
ok('doc: OIS on for all cameras', () => {
  assert.equal(hex(encodePacket({ cat: 0, param: 6, type: T.VOID, data: encodeValues(T.VOID, [1]) })), hex(ex([255, 5, 0, 0, 0, 6, 0, 0, 1, 0, 0, 0])));
});
ok('doc: exposure 10 ms on camera 4', () => {
  assert.equal(hex(encodePacket({ cat: 1, param: 5, type: T.I32, dest: 4, data: encodeValues(T.I32, [10000]) })), hex(ex([4, 8, 0, 0, 1, 5, 3, 0, 0x10, 0x27, 0, 0])));
});
ok('doc: add 15% to zebra level (offset)', () => {
  const p = encodePacket({ cat: 4, param: 2, type: T.FIX, op: OP.OFFSET, dest: 4, data: encodeValues(T.FIX, [0.15]) });
  assert.equal(hex(p), hex(ex([4, 6, 0, 0, 4, 2, 128, 1, 0x33, 0x01, 0, 0])));
});
ok('doc: select 1080p 23.98 on all cameras', () => {
  assert.equal(hex(encodePacket({ cat: 1, param: 0, type: T.I8, data: encodeValues(T.I8, [24, 1, 3, 0, 0]) })),
    hex(ex([255, 9, 0, 0, 1, 0, 1, 0, 24, 1, 3, 0, 0, 0, 0, 0])));
});
ok('doc: subtract 0.3 from gamma green & blue', () => {
  const p = encodePacket({ cat: 8, param: 1, type: T.FIX, op: OP.OFFSET, dest: 4, data: encodeValues(T.FIX, [0, -0.3, -0.3, 0]) });
  assert.equal(hex(p), hex(ex([4, 12, 0, 0, 8, 1, 128, 1, 0, 0, 0x9a, 0xfd, 0x9a, 0xfd, 0, 0])));
});
ok('doc: "all operations combined" parses into 6 commands', () => {
  const all = ex([4, 4, 0, 0, 0, 1, 0, 0, 255, 5, 0, 0, 0, 6, 0, 0, 1, 0, 0, 0, 4, 8, 0, 0, 1, 5, 3, 0, 0x10, 0x27, 0, 0,
    4, 6, 0, 0, 4, 2, 128, 1, 0x33, 0x01, 0, 0, 255, 9, 0, 0, 1, 0, 1, 0, 24, 1, 3, 0, 0, 0, 0, 0,
    4, 12, 0, 0, 8, 1, 128, 1, 0, 0, 0x9a, 0xfd, 0x9a, 0xfd, 0, 0]);
  const cmds = parseStream(all);
  assert.equal(cmds.length, 6);
  assert.deepEqual(cmds.map((c) => `${c.cat}.${c.param}`), ['0.1', '0.6', '1.5', '4.2', '1.0', '8.1']);
  assert.deepEqual(decodeValues(cmds[5].type, cmds[5].data).map((v) => +v.toFixed(2)), [0, -0.3, -0.3, 0]);
});
ok('values: all numeric types round-trip', () => {
  for (const [t, vals] of [[T.I8, [-5, 127, -128]], [T.I16, [-300, 32767]], [T.I32, [123456789, -1]], [T.FIX, [-0.5, 0.25, 15.5]]]) {
    assert.deepEqual(decodeValues(t, encodeValues(t, vals)), vals);
  }
  assert.deepEqual(decodeValues(T.I64, encodeValues(T.I64, [1234567890123])), [1234567890123]);
  assert.equal(decodeValues(T.STR, encodeValues(T.STR, 'ru')), 'ru');
  // стерти текст: камера слухає лише нульовий байт, а назад віддає його ж
  assert.equal(toHex(encodeValues(T.STR, '')), '00');
  assert.equal(decodeValues(T.STR, fromHex('00')), '');
  assert.equal(decodeValues(T.STR, fromHex('414200')), 'AB');
});
ok('real camera dump: ISO / WB / aperture / recording format decode', () => {
  assert.deepEqual(decodeValues(T.I32, fromHex('800c0000')), [3200]);
  assert.deepEqual(decodeValues(T.I16, fromHex('4e0c0000')), [3150, 0]);
  assert.equal(+fnumberFromAV(decodeValues(T.FIX, fromHex('c427'))[0]).toFixed(1), 5.6);
  assert.deepEqual(decodeValues(T.I16, fromHex('1e001e00001070080000')), [30, 30, 4096, 2160, 0]);
});
ok('f-number <-> AV', () => {
  assert.ok(Math.abs(fnumberFromAV(avFromFnumber(2.8)) - 2.8) < 1e-9);
  assert.ok(Math.abs(avFromFnumber(4) - 4) < 1e-9);
});
ok('coordinates BCD round-trip', () => {
  assert.ok(Math.abs(decodeCoord(encodeCoord(50.4501, true), true) - 50.4501) < 1e-9);
  assert.ok(Math.abs(decodeCoord(encodeCoord(-30.5234, true), true) + 30.5234) < 1e-9);
  assert.ok(Math.abs(decodeCoord(encodeCoord(30.5234, false), false) - 30.5234) < 1e-9);
  assert.ok(Math.abs(decodeCoord(encodeCoord(-122.4194, false), false) + 122.4194) < 1e-9);
});
ok('timecode BCD decoding picks plausible byte order', () => {
  assert.equal(decodeTimecode('10531209'), '09:12:53:10');   // little-endian
  assert.equal(decodeTimecode('23595924'), '23:59:59:24');   // как little-endian было бы ЧЧ=24 — значит big-endian
});
ok('parameter table is consistent', () => {
  const keys = new Set();
  for (const p of PARAMS) {
    const k = `${p.cat}.${p.param}`;
    assert.ok(!keys.has(k), 'duplicate ' + k);
    keys.add(k);
    assert.ok(PARAM_BY_KEY.get(k) === p);
    assert.ok(p.action || (p.fields && p.fields.length), 'no fields: ' + k);
  }
  assert.ok(PARAMS.length >= 60, 'table too small: ' + PARAMS.length);
});
ok('real camera dump: slate (cat 12) and battery (9.0) decode', () => {
  assert.equal(decodeValues(T.STR, fromHex('4c554d4958204720564152494f2033352d3130302f46342e302d352e36')), 'LUMIX G VARIO 35-100/F4.0-5.6');
  assert.deepEqual(decodeValues(T.I8, fromHex('3700')), [55, 0]);                     // 12.3: дубль 55, тип «нет»
  assert.deepEqual(decodeValues(T.I16, fromHex('6f2e64000b00')), [11887, 100, 11]);     // 9.0: 11,9 В, 100 %
  assert.ok(PARAM_BY_KEY.get('12.15').readonly && PARAM_BY_KEY.get('9.0').readonly);
  // хлопавка — за офіційним описом (Pocket Cinema Camera, Developer Information)
  const mark = (key, k, uk) => PARAM_BY_KEY.get(key).fields[k].options.find(([, l]) => l.uk.includes(uk))[0];
  assert.deepEqual(['не вказано', '(WS)', '(CU)', '(MS)', '(BCU)', '(MCU)', '(ECU)'].map((x) => mark('12.1', 0, x)), [-1, 0, 1, 2, 3, 4, 5]);
  assert.deepEqual([mark('12.1', 1, 'вулиця'), mark('12.1', 1, 'приміщення'), mark('12.1', 2, 'ніч'), mark('12.1', 2, 'день')], [0, 1, 0, 1]);
  assert.deepEqual(['звичайний', '(PU)', '(VFX)', '(SER)'].map((x) => mark('12.3', 1, x)), [-1, 0, 1, 2]);
  assert.deepEqual([PARAM_BY_KEY.get('12.3').fields[0].min, PARAM_BY_KEY.get('12.3').fields[0].max], [1, 99]);
});
ok('every label has uk, ru and en text', () => {
  const missing = [];
  const walk = (v, where) => {
    if (!v || typeof v !== 'object' || v instanceof RegExp) return;
    if ('uk' in v && 'en' in v) {
      for (const lg of ['uk', 'ru', 'en']) { const s = tx(v, lg); if (!s || (lg === 'ru' && s === v.uk && /[іїєґ’]/i.test(v.uk))) missing.push(`${where} [${lg}] ${v.uk}`); }
      return;
    }
    for (const k of Object.keys(v)) walk(v[k], where);
  };
  for (const p of PARAMS) walk(p, `${p.cat}.${p.param}`);
  walk(GROUPS, 'groups'); walk(COMPAT, 'compat'); walk(COMPAT_NONE, 'compat'); walk(CODEC_VARIANTS, 'codec');
  assert.deepEqual(missing, []);
});
ok('layout places every parameter exactly once', () => {
  const seen = new Map();
  for (const s of SECTIONS) for (const c of s.cards || []) for (const k of [...(c.keys || []), ...(c.grid || [])]) {
    assert.ok(PARAM_BY_KEY.has(k), 'unknown key in layout: ' + k);
    assert.ok(!seen.has(k), `${k} twice (${seen.get(k)}, ${s.id})`);
    seen.set(k, s.id);
  }
  assert.deepEqual(PARAMS.map((p) => `${p.cat}.${p.param}`).filter((k) => !seen.has(k)), []);
  walk: for (const s of SECTIONS) { assert.ok(tx(s.name, 'ru') && tx(s.name, 'en')); for (const c of s.cards || []) assert.ok(tx(c.name, 'ru') && tx(c.name, 'en')); }
});
ok('UI strings: three languages, every key used by the UI exists', () => {
  for (const [k, v] of Object.entries(S)) assert.ok(Array.isArray(v) && v.length === 3 && v.every((x) => typeof x === 'string' && x), 'bad entry ' + k);
  const src = ['ui.js', 'unit.js', 'drive.js', 'app.js', 'discover.js'].map((f) => readFileSync(new URL('../' + f, import.meta.url), 'utf8')).join('\n');
  const used = new Set([...src.matchAll(/\bt\('([a-z_0-9]+)'/g)].map((m) => m[1]));
  for (const m of src.matchAll(/onStatus\('([a-z_0-9]+)'|tryHosts\([^)]*'([a-z_]+)'\)/g)) used.add(m[1] || m[2]);
  for (const st of ['idle', 'scanning', 'connecting', 'waiting_pin', 'pairing', 'connected', 'unknown']) used.add('ble_' + st);
  for (const c of ['tested', 'official', 'likely', 'unknown']) used.add('c_' + c);
  for (const l of ['uk', 'ru', 'en']) used.add('lang_name_' + l);
  for (const e of ['e_nobase', 'e_cam', 'e_rej', 'e_packet', 'e_net', 'f_start', 'f_scan']) used.add(e);
  assert.deepEqual([...used].filter((k) => !k.endsWith('_') && !S[k]), []);   // 'ble_' + стан — склеюються в коді
});
console.log(`\n${n} tests passed, ${PARAMS.length} parameters in table`);
