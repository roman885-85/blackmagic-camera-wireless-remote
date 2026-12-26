// Blackmagic Camera Control Protocol (тот же формат, что «SDI Camera Control Protocol v1.6.2»,
// используется и по Bluetooth LE): кодек пакетов и ТАБЛИЦА ВСЕХ ПАРАМЕТРОВ из официального документа
// «Blackmagic Camera Control» (август 2025). Файл не зависит от браузера — его же гоняют тесты в Node.
//
// Пакет: [dest][len][cmd=0][0] [category][parameter][type][operation][data...] + добивка нулями до 4 байт.
// len — длина команды (category..data), без 4-байтового заголовка и без добивки.

import { RU } from './ru.js';
export const T = { VOID: 0, I8: 1, I16: 2, I32: 3, I64: 4, STR: 5, FIX: 128 };
export const OP = { ASSIGN: 0, OFFSET: 1 };
const ELEM = { 1: 1, 2: 2, 3: 4, 4: 8, 128: 2 };

export const toHex = (b) => Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('');
export const fromHex = (s) => {
  const clean = s.replace(/[^0-9a-fA-F]/g, '');
  const out = new Uint8Array(clean.length >> 1);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.substr(i * 2, 2), 16);
  return out;
};

// ---------- Значения ----------
export function encodeValues(type, values) {
  // void: пусто = «выполнить действие»; boolean передаётся как void с одним байтом 0/1
  if (type === T.VOID) return values && values.length ? new Uint8Array([values[0] ? 1 : 0]) : new Uint8Array(0);
  // порожній рядок камера не помічає — поле стирає лише нульовий байт (жива Pocket 4K, 25.12.2026)
  if (type === T.STR) return new TextEncoder().encode(String(values) || '\0');
  const size = ELEM[type];
  if (!size) throw new Error('unsupported type ' + type);
  const out = new Uint8Array(size * values.length);
  const dv = new DataView(out.buffer);
  values.forEach((v, i) => {
    const o = i * size;
    if (type === T.I8) dv.setInt8(o, Math.max(-128, Math.min(127, Math.round(v))));
    else if (type === T.I16) dv.setInt16(o, wrap16(v), true);
    else if (type === T.I32) dv.setInt32(o, Math.max(-2147483648, Math.min(2147483647, Math.round(v))), true);
    else if (type === T.I64) dv.setBigInt64(o, BigInt(typeof v === 'bigint' ? v : Math.round(v)), true);
    else if (type === T.FIX) dv.setInt16(o, Math.max(-32768, Math.min(32767, Math.round(v * 2048))), true);
  });
  return out;
}
const wrap16 = (v) => { v = Math.round(v); return v > 32767 ? v - 65536 : v; };   // 0..65535 тоже принимаем

export function decodeValues(type, bytes) {
  if (type === T.VOID) return bytes.length ? [bytes[0] ? 1 : 0] : [];
  if (type === T.STR) return new TextDecoder().decode(bytes).replace(/\0+$/, '');
  const size = ELEM[type];
  if (!size) return Array.from(bytes);
  const n = Math.floor(bytes.length / size);
  const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const out = [];
  for (let i = 0; i < n; i++) {
    const o = i * size;
    if (type === T.I8) out.push(dv.getInt8(o));
    else if (type === T.I16) out.push(dv.getInt16(o, true));
    else if (type === T.I32) out.push(dv.getInt32(o, true));
    else if (type === T.I64) { const b = dv.getBigInt64(o, true); out.push(b >= -(2n ** 53n) && b <= 2n ** 53n ? Number(b) : b); }
    else if (type === T.FIX) out.push(dv.getInt16(o, true) / 2048);
  }
  return out;
}

// ---------- Пакеты ----------
export function encodePacket({ cat, param, type, op = OP.ASSIGN, data = new Uint8Array(0), dest = 255 }) {
  const payload = data instanceof Uint8Array ? data : Uint8Array.from(data);
  if (payload.length > 56) throw new Error('payload too long');
  const cmdLen = 4 + payload.length;
  let total = 4 + cmdLen;
  while (total % 4) total++;
  const out = new Uint8Array(total);
  out.set([dest, cmdLen, 0, 0, cat, param, type, op]);
  out.set(payload, 8);
  return out;
}

export function parseStream(bytes) {
  const out = [];
  let pos = 0;
  while (pos + 4 <= bytes.length) {
    const len = bytes[pos + 1];
    if (pos + 4 + len > bytes.length) break;
    if (bytes[pos + 2] === 0 && len >= 4) {
      out.push({
        dest: bytes[pos], cmd: 0, cat: bytes[pos + 4], param: bytes[pos + 5], type: bytes[pos + 6], op: bytes[pos + 7],
        data: bytes.slice(pos + 8, pos + 4 + len),
      });
    }
    let total = 4 + len;
    while (total % 4) total++;
    pos += total;
  }
  return out;
}

// ---------- Вспомогательные преобразования ----------
export const fnumberFromAV = (av) => Math.pow(2, av / 2);          // f = sqrt(2^AV)
export const avFromFnumber = (f) => 2 * Math.log2(f);

// BCD: 0x09125310 -> «09:12:53:10»
export function bcdToString(n, groups = 4) {
  const s = (n >>> 0).toString(16).padStart(groups * 2, '0');
  return s.match(/../g).join(':');
}
export const toBcd = (digits) => parseInt(String(digits), 16) >>> 0;

// Таймкод с характеристики Timecode: 4 байта BCD. Порядок байтов не задокументирован — выбираем тот,
// при котором получается правдоподобное время (ЧЧ<24, ММ<60, СС<60).
export function decodeTimecode(hex) {
  if (!hex || hex.length < 8) return null;
  const b = fromHex(hex).slice(0, 4);
  const cands = [[b[3], b[2], b[1], b[0]], [b[0], b[1], b[2], b[3]]];   // little-endian, big-endian
  for (const c of cands) {
    const v = c.map((x) => (x >> 4) * 10 + (x & 15));
    if ((c[0] >> 4) < 10 && (c[0] & 15) < 10 && v[0] < 24 && v[1] < 60 && v[2] < 60) {
      return c.map((x) => x.toString(16).padStart(2, '0')).join(':');
    }
  }
  return null;
}

// Координаты (параметр 7.3): BCD «s0DDdddddddddddd» (широта) и «sDDDdddddddddddd» (долгота)
export function encodeCoord(deg, isLat) {
  const neg = deg < 0;
  const a = Math.abs(deg);
  const whole = Math.floor(a);
  const frac = Math.round((a - whole) * 1e12);
  const sign = isLat ? (neg ? 1 : 0) : (neg ? 0 : 1);        // широта: 0 — север; долгота: 0 — запад, 1 — восток
  const w = String(whole).padStart(isLat ? 2 : 3, '0');
  const hex = String(sign) + (isLat ? '0' : '') + w + String(frac).padStart(12, '0');
  return BigInt('0x' + hex);
}
export function decodeCoord(v, isLat) {
  const hex = BigInt(v).toString(16).padStart(16, '0');
  const sign = parseInt(hex[0], 10);
  const whole = parseInt(isLat ? hex.slice(2, 4) : hex.slice(1, 4), 10);
  const frac = parseInt(hex.slice(4), 10) / 1e12;
  const a = whole + frac;
  return isLat ? (sign ? -a : a) : (sign ? a : -a);
}

// ---------- ТАБЛИЦА ПАРАМЕТРІВ (українська + English) ----------
// Підписи — об'єкти {uk, en[, ru]} (L(...)); tx(v, lang) повертає рядок потрібною мовою (uk | ru | en).
// Російський переклад — у ru.js (ключ — український текст), щоб таблиця лишалася читабельною.
// field.k:  range | enum | bool | flags | int | text
//   range: min, max, step, unit, dec, def, scale (raw = ui*scale), conv ('fnumber'), spring (повертається в 0)
//   enum:  options [[значення, підпис], ...]; flags: bits [[біт, підпис], ...]
// param.d — коротко «для чого» (вбудована довідка); action — кнопка (void); special — особливий віджет.
export const L = (uk, en, ru) => (ru ? { uk, en: en || uk, ru } : { uk, en: en || uk });
export const LANGS = ['uk', 'ru', 'en'];
export function tx(v, lang = 'uk') {
  if (!v || typeof v !== 'object' || !('uk' in v)) return v;
  if (lang === 'ru') return v.ru || RU[v.uk] || v.uk;
  return v[lang] || v.uk;
}

const R = (name, min, max, step, o = {}) => ({ k: 'range', name, min, max, step, ...o });
const E = (name, options, o = {}) => ({ k: 'enum', name, options, ...o });
const B = (name, o = {}) => ({ k: 'bool', name, ...o });
const F = (name, bits, o = {}) => ({ k: 'flags', name, bits, ...o });
const N = (name, min, max, o = {}) => ({ k: 'int', name, min, max, ...o });
const S = (name, max = 32) => ({ k: 'text', name, max });
const OFF_ON = [[0, L('вимк.', 'off')], [1, L('увімк.', 'on')]];
const DISPLAYS = [[0, 'LCD'], [1, 'HDMI'], [2, 'EVF'], [3, 'Main SDI'], [4, 'Front SDI']];
const RGBY = (min, max, def) => ['R', 'G', 'B', L('Яскравість', 'Luma')].map((n) => R(n, min, max, 0.01, { dec: 2, def }));

export const GROUPS = [
  { id: 'lens', cat: 0, name: L('Об’єктив', 'Lens') }, { id: 'video', cat: 1, name: L('Відео', 'Video') },
  { id: 'audio', cat: 2, name: L('Звук', 'Audio') }, { id: 'output', cat: 3, name: L('Вихід', 'Output') },
  { id: 'display', cat: 4, name: L('Дисплей', 'Display') }, { id: 'tally', cat: 5, name: 'Tally' },
  { id: 'reference', cat: 6, name: L('Синхронізація', 'Reference') }, { id: 'config', cat: 7, name: L('Налаштування', 'Configuration') },
  { id: 'color', cat: 8, name: L('Кольорокорекція', 'Color correction') }, { id: 'media', cat: 10, name: L('Медіа', 'Media') },
  { id: 'slate', cat: 12, name: L('Хлопавка', 'Slate', 'Хлопушка') }, { id: 'ptz', cat: 11, name: 'PTZ' }, { id: 'power', cat: 9, name: L('Батарея', 'Battery') },
];

export const PARAMS = [
  // ---- Lens (0)
  { cat: 0, param: 0, name: L('Фокус', 'Focus'), type: T.FIX, d: L('Положення фокуса: 0 — близько, 1 — далеко. Лише об’єктиви з електронним керуванням.', 'Focus position: 0 near, 1 far. Electronic lenses only.'), fields: [R(L('Фокус', 'Focus'), 0, 1, 0.001, { dec: 3, def: 0.5 })] },
  { cat: 0, param: 1, name: L('Автофокус', 'Autofocus'), type: T.VOID, action: true, d: L('Одноразове наведення фокуса камерою.', 'One-shot autofocus.') },
  { cat: 0, param: 2, name: L('Діафрагма (f-число)', 'Iris (f-stop)'), type: T.FIX, d: L('Діафрагма у f-числах (Aperture Value, крок 1/3 ступеня). Увага: деякі об’єктиви (Pocket 4K з цим об’єктивом, 01.12.2026) f-число ігнорують — тоді лише нормована (0.3).', 'Iris as f-number (Aperture Value, 1/3-stop steps). Note: some lenses ignore the f-number — then only the normalised one (0.3) works.'), fields: [R('f', -1, 16, 1 / 3, { dec: 2, def: 4, conv: 'fnumber' })] },
  { cat: 0, param: 3, name: L('Діафрагма (0–1)', 'Iris (normalised)'), type: T.FIX, d: L('Діафрагма в частках діапазону об’єктива: 0 — повністю відкрита, 1 — закрита (перевірено на Pocket 4K: 0 → f/4.4, 0,5 → f/9.5, 1 → f/21). Деякі об’єктиви приймають лише її, а не f-число.', 'Iris as a fraction of the lens range: 0 fully open, 1 closed (checked on Pocket 4K: 0 → f/4.4, 0.5 → f/9.5, 1 → f/21). Some lenses accept only this, not the f-number.'), fields: [R(L('Діафрагма', 'Iris'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 0, param: 4, name: L('Діафрагма (крок)', 'Iris (ordinal)'), type: T.I16, d: L('Номер положення діафрагми від найменшого (0).', 'Iris position index from the smallest (0).'), fields: [N(L('Крок', 'Step'), 0, 200, { def: 0 })] },
  { cat: 0, param: 5, name: L('Автодіафрагма', 'Auto iris'), type: T.VOID, action: true, d: L('Одноразове автоматичне налаштування діафрагми.', 'One-shot auto iris.') },
  { cat: 0, param: 6, name: L('Оптичний стабілізатор', 'Optical image stabiliser'), type: T.VOID, boolVoid: true, d: L('Стабілізатор об’єктива (OIS), якщо він є.', 'Lens image stabilisation (OIS), if available.'), fields: [B(L('Стабілізатор', 'Stabiliser', 'Стабилизатор'))] },
  { cat: 0, param: 7, name: L('Зум (мм)', 'Zoom (mm)'), type: T.I16, d: L('Фокусна відстань у міліметрах (зум-об’єктиви з електронним керуванням).', 'Focal length in mm (electronic zoom lenses).'), fields: [N(L('Фокусна, мм', 'Focal length, mm'), 0, 2000, { def: 0 })] },
  { cat: 0, param: 8, name: L('Зум (0–1)', 'Zoom (normalised)'), type: T.FIX, d: L('Зум у частках: 0 — найширше, 1 — найдовше.', 'Zoom as a fraction: 0 wide, 1 tele.'), fields: [R(L('Зум', 'Zoom'), 0, 1, 0.01, { dec: 2, def: 0 })] },
  { cat: 0, param: 9, name: L('Зум (безперервний)', 'Zoom (continuous)'), type: T.FIX, d: L('Швидкість зуму: −1 швидко ширше, 0 стоп, +1 швидко довше. Повзунок повертається в 0.', 'Zoom speed: −1 wide fast, 0 stop, +1 tele fast. Slider springs back to 0.'), fields: [R(L('Швидкість', 'Speed'), -1, 1, 0.05, { dec: 2, def: 0, spring: true })] },

  // ---- Video (1)
  { cat: 1, param: 0, name: L('Режим відео', 'Video mode'), type: T.I8, d: L('Частота кадрів, розмір і розгортка вихідного відео.', 'Frame rate, size and scan of the video output.'), fields: [
    N(L('Кадрів/с', 'Frame rate'), 1, 240, { def: 24 }), E('M-rate', [[0, L('звичайна', 'regular')], [1, 'M-rate (÷1.001)']]),
    E(L('Розмір', 'Dimensions'), [[0, 'NTSC'], [1, 'PAL'], [2, '720'], [3, '1080'], [4, '2K DCI'], [5, '2K 16:9'], [6, 'UHD'], [7, L('3K анаморфот', '3K anamorphic')], [8, '4K DCI'], [9, '4K 16:9'], [10, '4.6K 2.4:1'], [11, '4.6K']]),
    E(L('Розгортка', 'Scan'), [[0, L('прогресивна', 'progressive')], [1, L('черезрядкова', 'interlaced')]]), E(L('Колірний простір', 'Color space'), [[0, 'YUV']])] },
  { cat: 1, param: 1, name: L('Підсилення (до Camera 4.9)', 'Gain (up to Camera 4.9)'), type: T.I8, d: L('Застарілий спосіб задати підсилення; новіші камери — ISO.', 'Legacy gain; newer cameras use ISO.'), fields: [E(L('Підсилення', 'Gain'), [[1, '1×'], [2, '2×'], [4, '4×'], [8, '8×'], [16, '16×'], [32, '32×'], [64, '64×'], [128, '128×']])] },
  { cat: 1, param: 2, name: L('Баланс білого', 'White balance'), type: T.I16, d: L('Температура: менше число — картинка синіша, більше — жовтіша. Відтінок: мінус — зеленіша, плюс — рожевіша.', 'Temperature: a smaller number is bluer, a larger one yellower. Tint: minus is greener, plus is pinker.', 'Температура: меньше число — картинка синее, больше — желтее. Оттенок: минус — зеленее, плюс — розовее.'), fields: [R(L('Температура', 'Temperature'), 2500, 10000, 50, { unit: 'K', def: 5600 }), R(L('Відтінок', 'Tint', 'Оттенок'), -50, 50, 1, { def: 0 })] },
  { cat: 1, param: 3, name: L('Авто баланс білого', 'Auto white balance'), type: T.VOID, action: true, d: L('Камера сама виміряє й задасть баланс білого.', 'The camera measures and sets white balance.') },
  { cat: 1, param: 4, name: L('Останній авто баланс', 'Restore auto WB'), type: T.VOID, action: true, d: L('Повернути останній автоматичний баланс білого.', 'Use the latest auto white balance.') },
  { cat: 1, param: 5, name: L('Витримка (мкс)', 'Exposure (µs)'), type: T.I32, d: L('Час експозиції в мікросекундах.', 'Exposure time in microseconds.'), fields: [N(L('Час, мкс', 'Time, µs'), 1, 42000, { def: 10000 })] },
  { cat: 1, param: 6, name: L('Витримка (крок)', 'Exposure (ordinal)'), type: T.I16, d: L('Номер значення витримки зі списку камери.', 'Exposure value index in the camera list.'), fields: [N(L('Крок', 'Step'), 0, 200, { def: 0 })] },
  { cat: 1, param: 7, name: L('Динамічний діапазон', 'Dynamic range'), type: T.I8, d: L('Video — готова картинка: одразу для ефіру. Extended video — м’якша, краще тримає світлі місця. Film — сіра й бліда: її кольорують після зйомки.', 'Video is a finished picture, ready to air. Extended video is softer and keeps bright parts better. Film is grey and flat, meant for grading afterwards.', 'Video — готовая картинка: сразу для эфира. Extended video — мягче, лучше держит светлые места. Film — серая и бледная: её красят после съёмки.'), fields: [E(L('Режим', 'Mode'), [[0, 'Film'], [1, 'Video'], [2, 'Extended video']])] },
  { cat: 1, param: 8, name: L('Чіткість', 'Sharpening', 'Чёткость'), type: T.I8, d: L('Наскільки камера підкреслює краї предметів. Для обличчя краще «вимк.» або «низька».', 'How strongly the camera emphasises edges. For faces “off” or “low” looks better.', 'Насколько камера подчёркивает края предметов. Для лица лучше «выкл.» или «низкая».'), fields: [E(L('Рівень', 'Level'), [[0, L('вимк.', 'off')], [1, L('низька', 'low')], [2, L('середня', 'medium')], [3, L('висока', 'high')]])] },
  { cat: 1, param: 9, name: L('Формат запису', 'Recording format'), type: T.I16, d: L('Частота файлу й сенсора, роздільність і прапорці запису.', 'File/sensor frame rate, resolution and recording flags.'), fields: [
    N(L('Кадрів/с файлу', 'File fps'), 1, 240, { def: 24 }), N(L('Кадрів/с сенсора', 'Sensor fps'), 0, 240, { def: 24 }),
    N(L('Ширина, px', 'Width, px'), 0, 20000, { def: 4096 }), N(L('Висота, px', 'Height, px'), 0, 20000, { def: 2160 }),
    F(L('Прапорці', 'Flags'), [[0, L('M-rate файлу', 'file M-rate')], [1, L('M-rate сенсора', 'sensor M-rate')], [2, L('своя частота сенсора', 'sensor off-speed')], [3, L('черезрядкова', 'interlaced')], [4, L('кадрування', 'windowed')]])] },
  { cat: 1, param: 10, name: L('Автоекспозиція', 'Auto exposure mode'), type: T.I8, d: L('Що камера регулює автоматично.', 'What the camera adjusts automatically.'), fields: [E(L('Режим', 'Mode'), [[0, L('вручну', 'manual')], [1, L('діафрагма', 'iris')], [2, L('витримка', 'shutter')], [3, L('діафрагма + витримка', 'iris + shutter')], [4, L('витримка + діафрагма', 'shutter + iris')]])] },
  { cat: 1, param: 11, name: L('Кут затвора', 'Shutter angle'), type: T.I32, d: L('Кут затвора в градусах (180° — класичне «кіно»).', 'Shutter angle in degrees (180° is the classic look).'), fields: [R(L('Кут', 'Angle'), 11.25, 360, 0.1, { scale: 100, unit: '°', dec: 1, def: 180 })] },
  { cat: 1, param: 12, name: L('Витримка (1/x)', 'Shutter speed (1/x)'), type: T.I32, d: L('Витримка як дріб секунди: 50 — це 1/50 с.', 'Shutter speed as a fraction: 50 means 1/50 s.'), fields: [N('1/x', 24, 5000, { def: 50 })] },
  { cat: 1, param: 13, name: L('Підсилення, дБ', 'Gain, dB'), type: T.I8, d: L('Підсилення сигналу в децибелах.', 'Signal gain in decibels.'), fields: [R(L('Підсилення', 'Gain'), -128, 127, 1, { unit: 'dB', def: 0 })] },
  { cat: 1, param: 14, name: 'ISO', type: T.I32, d: L('Чутливість. У Pocket 4K «рідні» ISO — 400 і 3200.', 'Sensitivity. Pocket 4K native ISOs are 400 and 3200.'), fields: [N('ISO', 100, 25600, { def: 800 })] },
  { cat: 1, param: 15, name: L('LUT на дисплеї', 'Display LUT'), type: T.I8, d: L('Готове перетворення кольорів для екрана — наприклад, щоб сіра картинка Film виглядала звично. На запис не впливає.', 'A ready-made colour conversion for the screen, for example to make the grey Film picture look normal. Does not affect recording.', 'Готовое преобразование цветов для экрана — например, чтобы серая картинка Film выглядела привычно. На запись не влияет.'), fields: [E('LUT', [[0, L('немає', 'none')], [1, L('власна', 'custom')], [2, L('з Film у Video', 'Film → Video', 'из Film в Video')], [3, L('з Film в Extended', 'Film → Extended', 'из Film в Extended')]]), E(L('Увімкнена', 'Enabled'), OFF_ON)] },
  { cat: 1, param: 16, name: L('ND-фільтр', 'ND filter'), type: T.FIX, d: L('Сила вбудованого ND-фільтра (лише камери з ND, напр. 6K Pro).', 'Built-in ND strength (cameras with ND only, e.g. 6K Pro).'), fields: [R(L('Ступені', 'Stops'), 0, 15, 0.5, { dec: 1, def: 0 }), E(L('Показувати як', 'Display as'), [[0, L('ступені', 'stops')], [1, L('щільність', 'density')], [2, L('пропускання', 'transmittance')]])] },

  // ---- Audio (2)
  { cat: 2, param: 0, name: L('Рівень мікрофона', 'Mic level'), type: T.FIX, d: L('Підсилення вбудованого мікрофона.', 'Built-in microphone level.'), fields: [R(L('Рівень', 'Level'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 2, param: 1, name: L('Навушники', 'Headphone level'), type: T.FIX, d: L('Гучність у навушниках.', 'Headphone volume.'), fields: [R(L('Гучність', 'Volume'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 2, param: 2, name: L('Мікс програми в навушниках', 'Headphone program mix'), type: T.FIX, d: L('Частка програмного звуку в навушниках.', 'Share of program audio in headphones.'), fields: [R(L('Мікс', 'Mix'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 2, param: 3, name: L('Динамік', 'Speaker level'), type: T.FIX, d: L('Гучність вбудованого динаміка.', 'Built-in speaker volume.'), fields: [R(L('Гучність', 'Volume'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 2, param: 4, name: L('Тип входу', 'Input type'), type: T.I8, d: L('Звідки камера бере звук.', 'Audio source.'), fields: [E(L('Вхід', 'Input'), [[0, L('вбудований мікрофон', 'internal mic')], [1, L('лінійний', 'line')], [2, L('мікрофон, низький', 'mic, low')], [3, L('мікрофон, високий', 'mic, high')]])] },
  { cat: 2, param: 5, name: L('Рівні входів', 'Input levels'), type: T.FIX, d: L('Рівень запису для каналів 1 і 2.', 'Record level for channels 1 and 2.'), fields: [R(L('Канал 1', 'Channel 1'), 0, 1, 0.01, { dec: 2, def: 0.5 }), R(L('Канал 2', 'Channel 2'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 2, param: 6, name: L('Фантомне живлення', 'Phantom power'), type: T.VOID, boolVoid: true, d: L('+48 В для конденсаторних мікрофонів на XLR/mini-XLR.', '+48 V for condenser mics.'), fields: [B('+48 V')] },

  // ---- Output (3)
  { cat: 3, param: 0, name: L('Написи камери на виходах', 'Camera overlays on the outputs', 'Надписи камеры на выходах'), type: T.I16, d: L('Службові написи й рамки камери та виходи, де їх видно.', 'The camera’s own status text and guides, and the outputs that show them.', 'Служебные надписи и рамки камеры и выходы, где их видно.'), fields: [F(L('Оверлеї', 'Overlays'), [[0, L('статус', 'status')], [1, L('рамки', 'frame guides')], [2, L('чистий вихід', 'clean feed')]]), F(L('Де', 'Displays'), DISPLAYS)] },
  { cat: 3, param: 1, name: L('Рамки: стиль (Camera 3.x)', 'Frame guide style (Camera 3.x)'), type: T.I8, d: L('Старий спосіб вибору рамок кадру.', 'Legacy frame guide style.'), fields: [E(L('Стиль', 'Style'), [[0, 'HDTV'], [1, '4:3'], [2, '2.4:1'], [3, '2.39:1'], [4, '2.35:1'], [5, '1.85:1'], [6, L('третини', 'thirds')]])] },
  { cat: 3, param: 2, name: L('Рамки: непрозорість (Camera 3.x)', 'Frame guide opacity (Camera 3.x)'), type: T.FIX, d: L('Старий спосіб задати непрозорість рамок.', 'Legacy frame guide opacity.'), fields: [R(L('Непрозорість', 'Opacity'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 3, param: 3, name: L('Рамки й сітка', 'Guides and grid', 'Рамки и сетка'), type: T.I8, d: L('Рамки кадру, їх непрозорість, безпечна зона й сітка — на екрані самої камери.', 'Frame guides, their opacity, safe area and grid, on the camera’s own screen.', 'Рамки кадра, их непрозрачность, безопасная зона и сетка — на экране самой камеры.'), fields: [
    E(L('Рамки кадру', 'Frame guides'), [[0, L('вимк.', 'off')], [1, '2.4:1'], [2, '2.39:1'], [3, '2.35:1'], [4, '1.85:1'], [5, '16:9'], [6, '14:9'], [7, '4:3'], [8, '2:1'], [9, '4:5'], [10, '1:1']]),
    R(L('Непрозорість рамок, %', 'Guide opacity, %'), 0, 100, 1, { def: 50 }), R(L('Безпечна зона, %', 'Safe area, %'), 0, 100, 1, { def: 0 }),
    F(L('Сітка', 'Grid'), [[0, L('третини', 'thirds')], [1, L('перехрестя', 'crosshair')], [2, L('точка в центрі', 'centre dot')], [3, L('горизонт', 'horizon')]])] },

  // ---- Display (4)
  { cat: 4, param: 0, name: L('Яскравість дисплея', 'Display brightness'), type: T.FIX, d: L('Яскравість екрана камери.', 'Camera screen brightness.'), fields: [R(L('Яскравість', 'Brightness'), 0, 1, 0.01, { dec: 2, def: 1 })] },
  { cat: 4, param: 1, name: L('Інструменти експозиції й фокуса', 'Exposure and focus tools'), type: T.I16, d: L('Зебра, фокус-асист і псевдоколір. «Дисплеї» — на яких виходах їх увімкнути чи вимкнути; на решті все лишається, як було.', 'Zebra, focus assist and false colour. “Displays” are the outputs where they are switched on or off; the others stay as they were.', 'Зебра, фокус-ассист и ложный цвет. «Дисплеи» — на каких выходах их включить или выключить; на остальных всё остаётся, как было.'), fields: [F(L('Інструменти', 'Tools'), [[0, L('Зебра', 'Zebra')], [1, L('Фокус-асист', 'Focus assist')], [2, L('Псевдоколір', 'False color')]]), F(L('Дисплеї', 'Displays'), DISPLAYS)] },
  { cat: 4, param: 2, name: L('Рівень зебри', 'Zebra level'), type: T.FIX, d: L('Яскравість, з якої зебра позначає пересвіт.', 'Brightness at which zebra marks overexposure.'), fields: [R(L('Зебра', 'Zebra'), 0, 1, 0.01, { dec: 2, def: 1 })] },
  { cat: 4, param: 3, name: L('Фокус-асист: сила', 'Focus assist: strength', 'Фокус-ассист: сила'), type: T.FIX, d: L('Наскільки сильно камера підсвічує різкі краї.', 'How strongly the camera highlights sharp edges.', 'Насколько сильно камера подсвечивает резкие края.'), fields: [R(L('Сила', 'Strength', 'Сила'), 0, 1, 0.01, { dec: 2, def: 0.5 })] },
  { cat: 4, param: 4, name: L('Кольорові смуги', 'Color bars'), type: T.I8, d: L('Показати кольорові смуги на N секунд (0 — вимкнути).', 'Show colour bars for N seconds (0 — off).'), fields: [N(L('Секунд (0–30)', 'Seconds (0–30)'), 0, 30, { def: 0 })] },
  { cat: 4, param: 5, name: L('Фокус-асист: вигляд', 'Focus assist: look', 'Фокус-ассист: вид'), type: T.I8, d: L('Чим камера позначає різкі краї: вони яскравіші чи обведені кольором.', 'How the camera marks sharp edges: brighter, or outlined in colour.', 'Чем камера отмечает резкие края: они ярче или обведены цветом.'), fields: [E(L('Метод', 'Method'), [[0, L('чіткі краї яскравіші', 'peaking', 'резкие края ярче')], [1, L('кольорові лінії', 'coloured lines')]]), E(L('Колір', 'Colour'), [[0, L('червоний', 'red')], [1, L('зелений', 'green')], [2, L('синій', 'blue')], [3, L('білий', 'white')], [4, L('чорний', 'black')]])] },
  { cat: 4, param: 6, name: L('Програмний сигнал', 'Program return feed'), type: T.I8, d: L('Показати програмний сигнал на N секунд (0 — вимкнути).', 'Show the program feed for N seconds (0 — off).'), fields: [N(L('Секунд (0–30)', 'Seconds (0–30)'), 0, 30, { def: 0 })] },
  { cat: 4, param: 7, name: L('Джерело таймкоду', 'Timecode source'), type: T.I8, d: L('Що показувати як таймкод: кліп чи таймкод.', 'Clip or timecode.'), fields: [E(L('Джерело', 'Source'), [[0, L('кліп', 'clip')], [1, L('таймкод', 'timecode')]])] },

  // ---- Tally (5)
  { cat: 5, param: 0, name: L('Лампочка «в ефірі» (tally)', 'On-air lamp (tally)', 'Лампочка «в эфире» (tally)'), type: T.FIX, d: L('Яскравість червоних лампочок на камері — передньої й задньої разом.', 'Brightness of the red lamps on the camera, front and rear together.', 'Яркость красных лампочек на камере — передней и задней вместе.'), fields: [R(L('Яскравість', 'Brightness', 'Яркость'), 0, 1, 0.01, { dec: 2, def: 1 })] },
  { cat: 5, param: 1, name: L('Лампочка tally спереду', 'Front tally lamp', 'Лампочка tally спереди'), type: T.FIX, d: L('Яскравість передньої лампи.', 'Front lamp brightness.'), fields: [R(L('Спереду', 'Front'), 0, 1, 0.01, { dec: 2, def: 1 })] },
  { cat: 5, param: 2, name: L('Лампочка tally ззаду', 'Rear tally lamp', 'Лампочка tally сзади'), type: T.FIX, d: L('Яскравість задньої лампи (повністю не вимикається).', 'Rear lamp brightness (cannot be fully off).'), fields: [R(L('Ззаду', 'Rear'), 0, 1, 0.01, { dec: 2, def: 1 })] },

  // ---- Reference (6)
  { cat: 6, param: 0, name: L('Джерело синхронізації', 'Reference source'), type: T.I8, d: L('Звідки камера бере синхросигнал.', 'Where the camera takes reference from.'), fields: [E(L('Джерело', 'Source'), [[0, L('внутрішнє', 'internal')], [1, L('програма', 'program')], [2, L('зовнішнє', 'external')]])] },
  { cat: 6, param: 1, name: L('Зсув синхронізації', 'Reference offset'), type: T.I32, d: L('Зсув у пікселях.', 'Offset in pixels.'), fields: [N(L('Пікселі', 'Pixels'), -100000, 100000, { def: 0 })] },

  // ---- Configuration (7)
  { cat: 7, param: 0, name: L('Годинник камери', 'Real-time clock'), type: T.I32, special: 'rtc', d: L('Час і дата камери (UTC). Кнопка — взяти з комп’ютера.', 'Camera time and date (UTC). Button takes them from this computer.'), fields: [N(L('Час (BCD)', 'Time (BCD)'), 0, 0x23595999, { hidden: true }), N(L('Дата (BCD)', 'Date (BCD)'), 0, 0x99991231, { hidden: true })] },
  { cat: 7, param: 1, name: L('Мова камери', 'System language'), type: T.STR, d: L('Дволітерний код мови меню камери (uk, en…).', 'Two-letter camera menu language code (en, …).'), fields: [S(L('Код (ISO-639-1)', 'Code (ISO-639-1)'), 2)] },
  { cat: 7, param: 2, name: L('Часовий пояс', 'Timezone'), type: T.I32, special: 'timezone', d: L('Зсув від UTC у хвилинах.', 'Offset from UTC in minutes.'), fields: [N(L('Хвилин від UTC', 'Minutes from UTC'), -720, 840, { def: 0, step: 15 })] },
  { cat: 7, param: 3, name: L('Координати', 'Location'), type: T.I64, special: 'location', d: L('Географічні координати для метаданих.', 'Geographic location for metadata.'), fields: [N(L('Широта', 'Latitude'), 0, 0, { hidden: true }), N(L('Довгота', 'Longitude'), 0, 0, { hidden: true })] },

  // ---- Color correction (8)
  { cat: 8, param: 0, name: L('Тіні (Lift)', 'Shadows (Lift)', 'Тени (Lift)'), type: T.FIX, d: L('Темні ділянки картинки: їхній колір і яскравість.', 'Dark parts of the picture: their colour and brightness.', 'Тёмные участки картинки: их цвет и яркость.'), fields: RGBY(-2, 2, 0) },
  { cat: 8, param: 1, name: L('Середні тони (Gamma)', 'Midtones (Gamma)', 'Средние тона (Gamma)'), type: T.FIX, d: L('Ділянки середньої яскравості, наприклад обличчя: їхній колір і яскравість.', 'Parts of medium brightness, such as faces: their colour and brightness.', 'Участки средней яркости, например лица: их цвет и яркость.'), fields: RGBY(-4, 4, 0) },
  { cat: 8, param: 2, name: L('Світла (Gain)', 'Highlights (Gain)', 'Света (Gain)'), type: T.FIX, d: L('Світлі ділянки картинки: їхній колір і яскравість.', 'Bright parts of the picture: their colour and brightness.', 'Светлые участки картинки: их цвет и яркость.'), fields: RGBY(0, 16, 1) },
  { cat: 8, param: 3, name: L('Уся картинка (Offset)', 'Whole picture (Offset)', 'Вся картинка (Offset)'), type: T.FIX, d: L('Однаковий зсув кольору й яскравості для всієї картинки.', 'The same shift of colour and brightness for the whole picture.', 'Одинаковый сдвиг цвета и яркости для всей картинки.'), fields: RGBY(-8, 8, 0) },
  { cat: 8, param: 4, name: L('Контраст', 'Contrast'), type: T.FIX, d: L('Контраст — наскільки світле відрізняється від темного. Середина контрасту — яскравість, яка при цьому не змінюється.', 'Contrast is how far light differs from dark. The pivot is the brightness that stays unchanged.', 'Контраст — насколько светлое отличается от тёмного. Середина контраста — яркость, которая при этом не меняется.'), fields: [R(L('Середина контрасту', 'Contrast pivot', 'Середина контраста'), 0, 1, 0.01, { dec: 2, def: 0.5 }), R(L('Контраст', 'Contrast'), 0, 2, 0.01, { dec: 2, def: 1 })] },
  { cat: 8, param: 5, name: L('Збереження яскравості (Luma mix)', 'Luma mix', 'Сохранение яркости (Luma mix)'), type: T.FIX, d: L('Наскільки яскравість картинки зберігається, коли ви міняєте її колір кругами.', 'How much the brightness is kept when the colour wheels are moved.', 'Насколько яркость картинки сохраняется, когда вы меняете её цвет кругами.'), fields: [R(L('Збереження яскравості', 'Luma mix', 'Сохранение яркости'), 0, 1, 0.01, { dec: 2, def: 1 })] },
  { cat: 8, param: 6, name: L('Колір', 'Color'), type: T.FIX, d: L('Насиченість — сила всіх кольорів. Зсув кольорів — усі кольори разом переходять у сусідні (червоний — у жовтий і далі по колу).', 'Saturation is the strength of all colours. Hue shifts all colours to their neighbours (red to yellow and so on around the circle).', 'Насыщенность — сила всех цветов. Сдвиг цветов — все цвета вместе переходят в соседние (красный — в жёлтый и дальше по кругу).'), fields: [R(L('Зсув кольорів', 'Hue', 'Сдвиг цветов'), -1, 1, 0.01, { dec: 2, def: 0 }), R(L('Насиченість', 'Saturation'), 0, 2, 0.01, { dec: 2, def: 1 })] },
  { cat: 8, param: 7, name: L('Скинути кольорокорекцію', 'Reset color correction'), type: T.VOID, action: true, danger: true, d: L('Повернути всі параметри кольорокорекції до типових.', 'Reset all color correction to defaults.') },

  // ---- Media (10)
  { cat: 10, param: 0, name: L('Кодек', 'Codec'), type: T.I8, special: 'codec', d: L('Кодек і якість запису.', 'Recording codec and quality.'), fields: [E(L('Кодек', 'Codec'), [[0, 'CinemaDNG'], [1, 'DNxHD'], [2, 'ProRes'], [3, 'Blackmagic RAW']]), N(L('Якість', 'Quality'), 0, 15)] },
  { cat: 10, param: 1, name: L('Транспорт', 'Transport mode'), type: T.I8, d: L('Перегляд, відтворення або запис; швидкість і носії.', 'Preview, play or record; speed and media.'), fields: [
    E(L('Режим', 'Mode'), [[0, L('перегляд', 'preview')], [1, L('відтворення', 'play')], [2, L('запис', 'record')]]),
    N(L('Швидкість', 'Speed'), -127, 127, { def: 0 }),
    F(L('Прапорці', 'Flags'), [[0, L('повтор', 'loop')], [1, L('усі кліпи', 'play all')], [5, L('диск 1', 'disk 1')], [6, L('диск 2', 'disk 2')], [7, L('таймлапс', 'time-lapse')]]),
    E(L('Слот 1', 'Slot 1'), [[0, 'CFast'], [1, 'SD'], [2, 'SSD']]), E(L('Слот 2', 'Slot 2'), [[0, 'CFast'], [1, 'SD'], [2, 'SSD']])] },
  { cat: 10, param: 2, name: L('Відтворення', 'Playback control'), type: T.I8, d: L('Попередній або наступний кліп.', 'Previous or next clip.'), fields: [E(L('Кліп', 'Clip'), [[0, L('попередній', 'previous')], [1, L('наступний', 'next')]])] },
  { cat: 10, param: 5, name: L('Стрім', 'Stream'), type: T.VOID, boolVoid: true, d: L('Увімкнути трансляцію (камери зі стрімом).', 'Start streaming (cameras with streaming).'), fields: [B(L('Увімкнено', 'Enabled'))] },
  { cat: 10, param: 6, name: L('Стрім: інформація', 'Stream information'), type: T.VOID, boolVoid: true, d: L('Показувати відомості про трансляцію.', 'Show stream information.'), fields: [B(L('Увімкнено', 'Enabled'))] },
  { cat: 10, param: 7, name: L('Стрім: 3D LUT', 'Stream 3D LUT'), type: T.VOID, boolVoid: true, d: L('Застосовувати LUT до трансляції.', 'Apply LUT to the stream.'), fields: [B(L('Увімкнено', 'Enabled'))] },

  // ---- PTZ (11)
  { cat: 11, param: 0, name: L('Панорама / нахил', 'Pan / tilt velocity'), type: T.FIX, d: L('Швидкість поворотної голови: −1…+1, повертається в 0.', 'Pan/tilt head speed: −1…+1, springs to 0.'), fields: [R(L('Панорама', 'Pan'), -1, 1, 0.05, { dec: 2, def: 0, spring: true }), R(L('Нахил', 'Tilt'), -1, 1, 0.05, { dec: 2, def: 0, spring: true })] },
  { cat: 11, param: 1, name: L('Пресети положення', 'Memory preset'), type: T.I8, d: L('Запам’ятати або викликати положення (комірки 0–5).', 'Store or recall a position (slots 0–5).'), fields: [E(L('Команда', 'Command'), [[0, L('скинути', 'reset')], [1, L('запам’ятати', 'store')], [2, L('викликати', 'recall')]]), N(L('Комірка', 'Slot'), 0, 5, { def: 0 })] },
];

// ---- Категорія 12, хлопавка: за офіційним описом «Blackmagic Pocket Cinema Camera» → Developer Information (Camera Control Protocol 1.5),
// звірено на живій Pocket 4K 25.12.2026. До того позначки тут були вгадані, і неправильно: «WS» ставило CU, «приміщення» — вулицю, «день» — ніч,
// вид дубля був зсунутий на один. Номер дубля — 1…99 (нуля камера не бере); нова сцена сама починає дублі з 1.
// Категорії 9 в описі НЕМАЄ: розшифровано за даними справжньої Pocket 4K та офіційним REST API (inferred).
// Скорочення — ті, що показує сама камера (WS, MS…), тому лишаються в дужках після слова.
const SHOT_TYPES = [[-1, L('не вказано', 'not set', 'не указано')], [0, L('загальний (WS)', 'wide (WS)', 'общий (WS)')], [2, L('середній (MS)', 'medium (MS)', 'средний (MS)')], [4, L('середньо-крупний (MCU)', 'medium close-up (MCU)', 'средне-крупный (MCU)')],
  [1, L('крупний (CU)', 'close-up (CU)', 'крупный (CU)')], [3, L('дуже крупний (BCU)', 'big close-up (BCU)', 'очень крупный (BCU)')], [5, L('деталь (ECU)', 'extreme close-up (ECU)', 'деталь (ECU)')]];
const TAKE_TYPES = [[-1, L('звичайний', 'regular', 'обычный')], [0, L('дознімання (PU)', 'pickup (PU)', 'досъёмка (PU)')], [1, L('для ефектів (VFX)', 'effects (VFX)', 'для эффектов (VFX)')], [2, L('серія (SER)', 'series (SER)', 'серия (SER)')]];
PARAMS.push(
  { cat: 12, param: 0, name: L('Носій (Reel)', 'Reel', 'Носитель (Reel)'), type: T.I16, d: L('Номер картки чи диска. Вставили наступну — збільште на 1, щоб потім знати, з якої картки кліп.', 'Number of the card or disk. Insert the next one — add 1, so you know which card a clip came from.', 'Номер карты или диска. Вставили следующую — прибавьте 1, чтобы потом знать, с какой карты клип.'), fields: [N(L('Носій', 'Reel', 'Носитель'), 0, 999, { def: 1 }), { ...N('-', 0, 0, { def: 0 }), hidden: true }] },
  { cat: 12, param: 1, name: L('План, місце, час доби', 'Shot, place, time of day', 'План, место, время суток'), type: T.I8, d: L('Позначки сцени: наскільки крупно знято, у приміщенні чи надворі, вдень чи вночі.', 'Scene marks: how close the shot is, indoors or outdoors, day or night.', 'Пометки сцены: насколько крупно снято, в помещении или на улице, днём или ночью.'), fields: [E(L('План', 'Shot'), SHOT_TYPES), E(L('Місце', 'Location'), [[1, L('приміщення', 'interior')], [0, L('вулиця', 'exterior')]]), E(L('Час доби', 'Time of day', 'Время суток'), [[1, L('день', 'day')], [0, L('ніч', 'night')]])] },
  { cat: 12, param: 2, name: L('Сцена', 'Scene'), type: T.STR, d: L('Назва або номер сцени.', 'Scene name or number.'), fields: [S(L('Сцена', 'Scene'))] },
  { cat: 12, param: 3, name: L('Дубль', 'Take'), type: T.I8, d: L('Номер і тип дубля.', 'Take number and type.'), fields: [N(L('Номер', 'Number'), 1, 99, { def: 1 }), E(L('Тип', 'Type'), TAKE_TYPES)] },
  { cat: 12, param: 4, name: L('Вдалий дубль', 'Good take'), type: T.VOID, boolVoid: true, d: L('Позначка, за якою потім легко знайти найкращий дубль.', 'A mark that makes the best take easy to find later.', 'Пометка, по которой потом легко найти лучший дубль.'), fields: [B(L('Вдалий', 'Good', 'Удачный'))] },
  { cat: 12, param: 5, name: L('Камера (ID)', 'Camera ID'), type: T.STR, d: L('Позначення камери (A, B…).', 'Camera letter (A, B…).'), fields: [S(L('Камера', 'Camera'))] },
  { cat: 12, param: 6, name: L('Оператор', 'Operator'), type: T.STR, d: L('Ім’я оператора.', 'Camera operator.'), fields: [S(L('Оператор', 'Operator'))] },
  { cat: 12, param: 7, name: L('Режисер', 'Director'), type: T.STR, d: L('Ім’я режисера.', 'Director.'), fields: [S(L('Режисер', 'Director'))] },
  { cat: 12, param: 8, name: L('Проєкт', 'Project'), type: T.STR, d: L('Назва проєкту.', 'Project name.'), fields: [S(L('Проєкт', 'Project'))] },
  { cat: 12, param: 9, name: L('Об’єктив: тип', 'Lens type'), type: T.STR, d: L('Камера заповнює сама з електронного об’єктива.', 'Filled by the camera from an electronic lens.'), fields: [S(L('Тип', 'Type'))] },
  { cat: 12, param: 10, name: L('Об’єктив: діафрагма', 'Lens iris'), type: T.STR, d: L('Текстом для хлопавки: камера заповнює сама.', 'As slate text: filled by the camera.', 'Текстом для хлопушки: камера заполняет сама.'), fields: [S(L('Діафрагма', 'Iris'))] },
  { cat: 12, param: 11, name: L('Об’єктив: фокусна', 'Lens focal length'), type: T.STR, d: L('Текстом для хлопавки: камера заповнює сама.', 'As slate text: filled by the camera.', 'Текстом для хлопушки: камера заполняет сама.'), fields: [S(L('Фокусна', 'Focal length'))] },
  { cat: 12, param: 12, name: L('Об’єктив: дистанція', 'Lens distance'), type: T.STR, d: L('Відстань фокусування текстом.', 'Focus distance as text.'), fields: [S(L('Дистанція', 'Distance'))] },
  { cat: 12, param: 13, name: L('Об’єктив: фільтр', 'Lens filter'), type: T.STR, d: L('Фільтр на об’єктиві.', 'Filter on the lens.'), fields: [S(L('Фільтр', 'Filter'))] },
  { cat: 12, param: 14, name: L('Чиї це дані', 'Slate for', 'Чьи это данные'), type: T.I8, d: L('Чи стосуються дані наступного кліпу.', 'Whether the data is for the next clip.'), fields: [E(L('Дані', 'Data', 'Данные'), [[0, L('наступного кліпу', 'next clip')], [1, L('знятого кліпу', 'recorded clip', 'снятого клипа')]])] },
  { cat: 12, param: 15, name: L('Хлопавка: підпис камери', 'Slate label', 'Хлопушка: подпись камеры'), type: T.STR, readonly: true, d: L('Підпис, який показує камера.', 'Label shown by the camera.'), fields: [S(L('Підпис', 'Label'))] },
  { cat: 9, param: 0, name: L('Батарея', 'Battery'), type: T.I16, inferred: true, readonly: true, d: L('Напруга, заряд і прапорці батареї камери.', 'Camera battery voltage, charge and flags.'), fields: [N(L('Напруга, мВ', 'Voltage, mV'), 0, 99999), N(L('Заряд, %', 'Charge, %'), 0, 100), N(L('Прапорці', 'Flags'), 0, 65535)] },
);

// Варіанти якості залежать від кодека (10.0, поле 1)
export const CODEC_VARIANTS = {
  0: [[0, L('без стиснення', 'uncompressed')], [1, L('3:1 з втратами', 'lossy 3:1')], [2, L('4:1 з втратами', 'lossy 4:1')]],
  1: [],
  2: [[0, 'HQ'], [1, '422'], [2, 'LT'], [3, 'Proxy'], [4, '444'], [5, '444 XQ']],
  3: [[0, 'Q0'], [7, 'Q1'], [8, 'Q3'], [1, 'Q5'], [2, '3:1'], [3, '5:1'], [4, '8:1'], [5, '12:1']],
};

export const paramKey = (cat, param) => `${cat}.${param}`;
export const PARAM_BY_KEY = new Map(PARAMS.map((p) => [paramKey(p.cat, p.param), p]));

export function fieldToUi(field, raw) {
  if (field.conv === 'fnumber') return fnumberFromAV(raw);
  if (field.scale) return raw / field.scale;
  return raw;
}
export function fieldFromUi(field, ui) {
  if (field.conv === 'fnumber') return avFromFnumber(ui);
  if (field.scale) return Math.round(ui * field.scale);
  return ui;
}

// ---------- Сумісність камер (міст шукає будь-яку камеру із сервісом Blackmagic Camera Service) ----------
// tested — перевірено з цим мостом; official — Bluetooth-керування за даними Blackmagic (застосунок Blackmagic Camera
// Control: «any Blackmagic Design camera that features Bluetooth control capability»; названі Pocket Cinema Camera, URSA Mini
// Pro, URSA Broadcast, в історії версій — Pocket 6K G2, URSA Broadcast G2, Cinema Camera 6K); likely — Bluetooth є, не підтверджено.
export const COMPAT = [
  { name: 'Pocket Cinema Camera 4K', re: /pocket cinema camera 4k/i, status: 'tested', note: L('перевірено з мостом: керування, стан, запис, хлопавка, батарея', 'tested with the bridge: control, state, recording, slate, battery', 'проверено с мостом: управление, состояние, запись, хлопушка, батарея') },
  { name: 'Pocket Cinema Camera 6K / 6K G2 / 6K Pro', re: /pocket cinema camera 6k/i, status: 'official', note: L('за даними Blackmagic; ND-фільтр (1.16) — лише 6K Pro', 'per Blackmagic; ND filter (1.16) on 6K Pro only') },
  { name: 'Cinema Camera 6K', re: /(^|blackmagic )cinema camera 6k/i, status: 'official', note: L('за даними Blackmagic (Camera Control 1.2)', 'per Blackmagic (Camera Control 1.2)') },
  { name: 'URSA Mini Pro 4.6K / G2 / 12K', re: /ursa mini pro/i, status: 'official', note: L('за даними Blackmagic; живлення вкл/викл по Bluetooth працює саме тут', 'per Blackmagic; Bluetooth power on/off works here') },
  { name: 'URSA Broadcast / URSA Broadcast G2', re: /ursa broadcast/i, status: 'official', note: L('за даними Blackmagic', 'per Blackmagic') },
  { name: 'PYXIS 6K, URSA Cine', re: /pyxis|ursa cine/i, status: 'likely', note: L('Bluetooth у камері є, сумісність не підтверджена', 'has Bluetooth, compatibility not confirmed') },
];
export const COMPAT_NONE = L('Без Bluetooth і з мостом не працюють: Studio Camera, Micro Studio / Micro Cinema Camera (S.Bus/PWM), перша Pocket Cinema Camera (2013), Production Camera 4K, URSA (2014).',
  'No Bluetooth, not supported: Studio Camera, Micro Studio / Micro Cinema Camera (S.Bus/PWM), original Pocket Cinema Camera (2013), Production Camera 4K, URSA (2014).');
export function compatFor(model) {
  const m = String(model || '');
  return COMPAT.find((c) => c.re.test(m)) || null;
}
