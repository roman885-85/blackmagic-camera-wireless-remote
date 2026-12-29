// Інтерфейс BMPCC Control: розділи (бічна панель, на телефоні — нижня), «Пульт» із плитками, картки параметрів
// за розкладкою layout.js, довідка. Мови: українська, русский, English (i18n.js; переклад таблиці — ru.js).
// Правило показу: параметр, якого камера не повідомляє, позначено «не підтримується» з поясненням, а керування
// приховано (перемикач «Дозволити всі команди» відкриває його для досвідчених).
import {
  L, PARAM_BY_KEY, CODEC_VARIANTS, COMPAT, COMPAT_NONE, compatFor, fieldToUi, fieldFromUi, fnumberFromAV, avFromFnumber,
  decodeTimecode, bcdToString, toBcd, encodeCoord, decodeCoord, toHex, fromHex, parseStream, LANGS,
} from './protocol.js';
import { SECTIONS, BOTTOM_IDS, ALT_FORMS } from './layout.js';
import { t, tr, setLang, lang, errText, HELP } from './i18n.js';
import { normalizeBase } from './camera.js';
import { autoFind } from './discover.js';
import { Drive } from './drive.js';
import { Unit, Updater, rocker, unitCard, unitDialog, updateCard } from './unit.js';

// ---------- дрібниці ----------
export function h(tag, props = {}, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else if (k === 'value' || k === 'checked' || k === 'disabled' || k === 'selected') el[k] = v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat()) if (kid !== undefined && kid !== null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return el;
}

const ICONS = {
  dash: 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z',
  camera: 'M3 8h4l2-3h6l2 3h4v11H3zM12 16.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7z',
  lens: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 7.5a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9z',
  monitor: 'M3 5h18v12H3zM8 21h8M12 17v4',
  audio: 'M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21',
  color: 'M12 3.5s6 6.4 6 10.5a6 6 0 0 1-12 0c0-4.1 6-10.5 6-10.5z',
  media: 'M3 6h18v12H3zM10 9.2v5.6l4.8-2.8z',
  system: 'M12 8.5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7zM12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1',
  help: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM9.6 9.3a2.5 2.5 0 1 1 3.4 2.3c-.6.3-1 .8-1 1.5v.6M12 17h.01',
  more: 'M5 12h.01M12 12h.01M19 12h.01',
  ptz: 'M12 3v18M3 12h18M12 3 9.5 5.5M12 3l2.5 2.5M12 21l-2.5-2.5M12 21l2.5-2.5M3 12l2.5-2.5M3 12l2.5 2.5M21 12l-2.5-2.5M21 12l-2.5 2.5',
  power: 'M12 3v8M6.4 6.6a8 8 0 1 0 11.2 0',
};
/** Назва протоколу голови від моста: «канал» у ній — мовою сторінки. */
const protoName = (s) => (s.protocol ? s.protocol.name.replace('канал', t('ptz_ch').toLowerCase()) : t('ptz_noproto'));
function icon(name, size = 20) {
  const NS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(NS, 'svg');
  const attrs = { viewBox: '0 0 24 24', width: size, height: size, fill: 'none', stroke: 'currentColor', 'stroke-width': name === 'more' ? 3.2 : 1.9, 'stroke-linecap': 'round', 'stroke-linejoin': 'round' };
  for (const [k, v] of Object.entries(attrs)) svg.setAttribute(k, v);
  const p = document.createElementNS(NS, 'path');
  p.setAttribute('d', ICONS[name] || '');
  svg.append(p);
  return svg;
}

// Коротке «Надіслано» — 3 с, пояснення на кілька рядків — поки його прочитають; натиснули — прочитано.
export function toast(msg, isErr = false, ms = Math.min(12000, Math.max(3200, 1500 + 50 * String(msg).length))) {
  const box = document.getElementById('toast');
  const el = h('div', { class: 'toast' + (isErr ? ' err' : ''), onclick: () => el.remove() }, msg);
  box.append(el);
  setTimeout(() => el.remove(), ms);
}

// Бігучий рядок: якщо текст не влазить, він плавно їздить туди-назад (CSS .mq.run), інакше стоїть.
const mqQueue = new Set();
let mqRaf = 0;
function mq(tag, cls, text = '') { return h(tag, { class: (cls ? cls + ' ' : '') + 'mq' }, h('span', {}, text)); }
function mqSet(el, text) { const s = el.firstChild; if (s.textContent !== text) { s.textContent = text; el.title = text; mqCheck(el); } }
function mqCheck(el) { mqQueue.add(el); if (!mqRaf) mqRaf = requestAnimationFrame(mqFlush); }
function mqFlush() {
  mqRaf = 0;
  for (const el of mqQueue) {
    const over = el.firstChild.scrollWidth - el.clientWidth;
    if (over > 2 && el.clientWidth > 0) {
      el.style.setProperty('--mq', -over + 'px');
      el.style.setProperty('--mqt', Math.max(4, over / 22 + 3).toFixed(1) + 's');
      el.classList.add('run');
    } else el.classList.remove('run');
  }
  mqQueue.clear();
}
const mqAll = (root) => root.querySelectorAll('.mq').forEach(mqCheck);

const fmtNum = (v, dec) => (Number.isFinite(v) ? v.toFixed(dec ?? (Number.isInteger(v) ? 0 : 2)) : '—');
const fnum = (f) => 'f/' + (f < 10 ? (Math.round(f * 10) / 10).toString() : f.toFixed(0));
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const mmss = (n) => `${String(Math.floor(n / 60)).padStart(2, '0')}:${String(n % 60).padStart(2, '0')}`;
const host = (b) => (b || '').replace(/^https?:\/\//, '');

let REFRESH = () => {};
const safe = (fn) => async (...a) => { try { await fn(...a); } catch (e) { toast(errText(e), true); } };

function fieldText(f, raw) {
  if (raw === undefined || raw === null) return '—';
  if (f.k === 'range') {
    if (f.conv === 'fnumber') return fnum(fnumberFromAV(raw));
    return fmtNum(fieldToUi(f, raw), f.dec) + (f.unit ? (f.unit === '°' ? '°' : ' ' + f.unit) : '');
  }
  if (f.k === 'enum') { const o = f.options.find(([v]) => v === raw); return o ? tr(o[1]) : t('value_n', raw); }
  return String(raw);
}

// «Тримати»: натиснули — down(), відпустили — up(). up() обов’язковий і тоді, коли відпускання не прийде: вікно
// втратило фокус, сторінку сховали, кнопку вимкнули, сховали чи перемалювали (інакше дія тривала далі — «залипання»,
// 05.12.2026).
function press(el, down, up) {
  let on = false, id = 0, watch = 0;
  const end = () => {
    if (!on) return;
    on = false;
    clearInterval(watch);
    window.removeEventListener('blur', end); window.removeEventListener('pointerup', mine, true); document.removeEventListener('visibilitychange', end);
    up();
  };
  const mine = (e) => { if (e.pointerId === id) end(); };    // лише той самий палець: другий на іншій кнопці не заважає
  el.addEventListener('pointerdown', (e) => {
    if (on || el.disabled || e.button > 0) return;
    e.preventDefault();
    on = true; id = e.pointerId;
    watch = setInterval(() => { if (!el.isConnected || el.disabled || !el.getClientRects().length) end(); }, 100);
    window.addEventListener('blur', end); window.addEventListener('pointerup', mine, true); document.addEventListener('visibilitychange', end);
    down();
  });
  ['pointerup', 'pointerleave', 'pointercancel'].forEach((ev) => el.addEventListener(ev, mine));
}

// права кнопка миші або довге натискання (iOS подію contextmenu не шле) — меню; саме натискання після нього не спрацьовує
function menuOn(el, open) {
  let timer = 0, done = false;
  const show = () => { clearTimeout(timer); if (done) return; done = true; open(); };
  el.addEventListener('pointerdown', (e) => { done = false; clearTimeout(timer); if (e.button === 0) timer = setTimeout(show, 550); });
  ['pointerup', 'pointerleave', 'pointercancel'].forEach((ev) => el.addEventListener(ev, () => clearTimeout(timer)));
  el.addEventListener('contextmenu', (e) => { e.preventDefault(); show(); });
  el.addEventListener('click', (e) => { if (done) { e.stopImmediatePropagation(); e.preventDefault(); done = false; } }, true);
}

// кнопка з автоповтором при утриманні
function hold(btn, fn) {
  btn._step = fn;                                    // те саме з клавіатури (←→ у блоці «налаштування»)
  let t1, t2;
  press(btn, () => { fn(); t1 = setTimeout(() => { t2 = setInterval(fn, 130); }, 450); }, () => { clearTimeout(t1); clearInterval(t2); });
}

function listStep(list, cur, dir) {
  if (dir > 0) { for (const v of list) if (v > cur + 1e-9) return v; return list[list.length - 1]; }
  for (let i = list.length - 1; i >= 0; i--) if (list[i] < cur - 1e-9) return list[i];
  return list[0];
}

// Значення в рамці, яке можна клацнути й ввести число
const setVal = (el, text) => { if (!el.querySelector('input')) el.textContent = text; };
function editableVal(el, { get, commit, step }) {
  el.title = t('click_to_type');
  el.addEventListener('click', () => {
    if (el.querySelector('input')) return;
    const inp = h('input', { type: 'number', step: step || 'any', value: get() });
    el.replaceChildren(inp);
    inp.focus();
    inp.select();
    let done = false;
    const fin = (ok) => {
      if (done) return;
      done = true;
      const x = Number(inp.value);
      el.textContent = '…';
      if (ok && inp.value !== '' && Number.isFinite(x)) commit(x);
      REFRESH();
    };
    inp.addEventListener('keydown', (e) => { if (e.key === 'Enter') fin(true); else if (e.key === 'Escape') fin(false); });
    inp.addEventListener('blur', () => fin(true));
  });
}

// ---------- елементи керування за полями таблиці (кожен реєструє update() в ups) ----------
const curField = (cam, p, fi) => { const v = cam.val(p.cat, p.param); return v && v[fi] !== undefined ? v[fi] : null; };

function rangeCtl(cam, p, fi, ups) {
  const lim = fieldLim(p, fi);
  const f = { ...p.fields[fi], min: lim.min, max: lim.max, step: lim.step };   // межі цієї камери поверх протоколу
  const snap = (u) => (lim.values ? lim.values.reduce((b, x) => (Math.abs(x - u) < Math.abs(b - u) ? x : b), lim.values[0]) : u);
  const isF = f.conv === 'fnumber';
  const toUi = (raw) => (isF ? raw : fieldToUi(f, raw));
  const fromUi = (v) => (isF ? v : fieldFromUi(f, v));
  const slider = h('input', { type: 'range', min: f.min, max: f.max, step: f.step });
  const val = h('span', { class: 'val' }, '—');
  let drag = false;
  const send = (raw) => cam.setField(p.cat, p.param, fi, raw);
  const end = () => { if (!drag) return; drag = false; if (f.spring) { slider.value = 0; send(0); } };
  slider.addEventListener('pointerdown', () => { drag = true; window.addEventListener('pointerup', end, { once: true }); });
  ['pointerup', 'pointercancel', 'lostpointercapture'].forEach((ev) => slider.addEventListener(ev, end));
  slider.addEventListener('input', () => { const raw = fromUi(snap(Number(slider.value))); setVal(val, fieldText(f, raw)); send(raw); });
  editableVal(val, {
    get: () => { const r = curField(cam, p, fi); return r === null ? '' : isF ? +fnumberFromAV(r).toFixed(1) : +toUi(r).toFixed(f.dec ?? 3); },
    commit: (x) => {
      const raw = isF ? avFromFnumber(Math.max(0.5, x)) : fromUi(x);
      const lo = isF ? f.min : fromUi(f.min), hi = isF ? f.max : fromUi(f.max);
      send(clamp(raw, Math.min(lo, hi), Math.max(lo, hi)));
    },
  });
  ups.push(() => {
    const r = curField(cam, p, fi);
    setVal(val, fieldText(f, r));
    val.classList.toggle('unk', r === null);
    if (drag) return;
    const raw = r === null ? (f.def !== undefined ? (isF ? avFromFnumber(f.def) : fromUi(f.def)) : fromUi(f.min)) : r;
    slider.value = toUi(raw);
  });
  return h('div', { class: 'ctl' }, slider, val);
}

function enumCtl(cam, p, fi, ups, optsFn) {
  const f = p.fields[fi];
  const opts0 = optsFn ? optsFn() : f.options;
  const short = !optsFn && opts0.length <= 4 && opts0.reduce((n, [, l]) => n + String(tr(l)).length, 0) <= 30;
  if (short) {
    const btns = opts0.map(([v, l]) => [v, h('button', { onclick: () => cam.setField(p.cat, p.param, fi, v) }, tr(l))]);
    ups.push(() => { const c = curField(cam, p, fi); btns.forEach(([v, b]) => b.classList.toggle('on', v === c)); });
    return h('div', { class: 'ctl' }, h('div', { class: 'seg' }, btns.map(([, b]) => b)));
  }
  const sel = h('select');
  const build = (c) => {
    const opts = optsFn ? optsFn() : f.options;
    const key = lang() + opts.map((o) => o[0]).join(',') + '|' + (c === null ? 'n' : opts.some(([v]) => v === c) ? '' : c);
    if (sel.dataset.key === key) return;
    sel.dataset.key = key;
    sel.replaceChildren();
    if (c === null) sel.append(h('option', { value: '', disabled: true }, '— ' + t('no_data') + ' —'));
    else if (!opts.some(([v]) => v === c)) sel.append(h('option', { value: String(c) }, t('value_n', c)));
    opts.forEach(([v, l]) => sel.append(h('option', { value: String(v) }, tr(l))));
  };
  sel.addEventListener('change', () => { if (sel.value !== '') cam.setField(p.cat, p.param, fi, Number(sel.value)); });
  ups.push(() => {
    const c = curField(cam, p, fi);
    build(c);
    if (document.activeElement !== sel) sel.value = c === null ? '' : String(c);
  });
  return h('div', { class: 'ctl' }, sel);
}

function boolCtl(cam, p, fi, ups) {
  const inp = h('input', { type: 'checkbox' });
  inp.addEventListener('change', () => cam.setField(p.cat, p.param, fi, inp.checked ? 1 : 0));
  ups.push(() => { inp.checked = !!curField(cam, p, fi); });
  return h('div', { class: 'ctl' }, h('label', { class: 'switch' }, inp, h('span')));
}

function flagsCtl(cam, p, fi, ups) {
  const f = p.fields[fi];
  const mask = () => (curField(cam, p, fi) ?? 0) & 0xFFFF;
  const chips = f.bits.map(([bit, l]) => [bit, h('button', { class: 'chip', onclick: () => cam.setField(p.cat, p.param, fi, mask() ^ (1 << bit)) }, tr(l))]);
  ups.push(() => { const m = mask(); chips.forEach(([bit, c]) => c.classList.toggle('on', !!(m & (1 << bit)))); });
  return h('div', { class: 'ctl' }, h('div', { class: 'chips' }, chips.map(([, c]) => c)));
}

function intCtl(cam, p, fi, ups) {
  const lim = fieldLim(p, fi);
  const f = { ...p.fields[fi], min: lim.min, max: lim.max };          // межі цієї камери поверх протоколу
  const step = lim.step || f.step || 1;
  const send = (x) => cam.setField(p.cat, p.param, fi, clamp(Math.round(x), f.min, f.max));
  const stepBy = (d) => { const c = curField(cam, p, fi); if (c === null) return; if (lim.values) cam.setField(p.cat, p.param, fi, listStep(lim.values, c, d)); else send(c + d * step); };
  if (lim.values || f.max - f.min <= 1500) {
    const val = h('span', { class: 'val' }, '—');
    const mi = h('button', {}, '−'), pl = h('button', {}, '+');
    hold(mi, () => stepBy(-1));
    hold(pl, () => stepBy(1));
    editableVal(val, { get: () => curField(cam, p, fi) ?? '', commit: send, step });
    ups.push(() => {
      const c = curField(cam, p, fi);
      setVal(val, c === null ? '—' : String(c) + (f.unit ? ' ' + f.unit : ''));
      val.classList.toggle('unk', c === null);
      mi.disabled = pl.disabled = c === null;
    });
    return h('div', { class: 'ctl' }, h('div', { class: 'step' }, mi, val, pl));
  }
  const inp = h('input', { type: 'number', min: f.min, max: f.max, step, placeholder: '—', style: 'flex:1;max-width:190px' });
  inp.addEventListener('change', () => { const x = Number(inp.value); if (inp.value !== '' && Number.isFinite(x)) send(x); });
  ups.push(() => { const c = curField(cam, p, fi); if (document.activeElement !== inp) inp.value = c === null ? '' : String(c); });
  return h('div', { class: 'ctl' }, inp, f.unit ? h('span', { class: 'sub' }, f.unit) : null);
}

function textCtl(cam, p, ups) {
  const f = p.fields[0];
  const inp = h('input', { type: 'text', class: 'txt', maxlength: f.max || 32, spellcheck: 'false', placeholder: '—' });
  inp.addEventListener('change', () => cam.set(p.cat, p.param, inp.value));
  ups.push(() => { const v = cam.val(p.cat, p.param); if (document.activeElement !== inp) inp.value = typeof v === 'string' ? v : ''; });
  return h('div', { class: 'ctl' }, inp);
}

function fieldCtl(cam, p, fi, ups) {
  const k = p.fields[fi].k;
  if (k === 'range') return rangeCtl(cam, p, fi, ups);
  if (k === 'enum') return enumCtl(cam, p, fi, ups);
  if (k === 'bool') return boolCtl(cam, p, fi, ups);
  if (k === 'flags') return flagsCtl(cam, p, fi, ups);
  if (k === 'text') return textCtl(cam, p, ups);
  return intCtl(cam, p, fi, ups);
}

// Інші форми того самого значення, які камера повідомляє (ALT_FORMS)
function altKnown(cam, p) {
  const key = `${p.cat}.${p.param}`;
  const g = ALT_FORMS.find((x) => x.includes(key));
  return g ? g.filter((k) => k !== key && cam.decoded.has(k)).map((k) => PARAM_BY_KEY.get(k)) : [];
}
export const fRow = (label, ctl) => h('div', { class: 'f' + (label ? '' : ' single') }, label ? h('div', { class: 'lab' }, label) : null, ctl);
const codecOpts = (cam) => { const o = CODEC_VARIANTS[(cam.val(10, 0) || [3])[0]] || []; return o.length ? o : [[0, '—']]; };

// ---------- рядок параметра ----------
// Видно в ефірі (перевірено на HDMI живої камери 23.12.2026)
const ON_AIR = { '4.4': 'onair_note', '4.6': 'onair_note', '3.0': 'onair_note', '4.1': 'onair_tools' };
// Команди виконує, але не повідомляє, що в неї стоїть: керування показуємо завжди (решту мовчазних — лише «Дозволити всі команди»)
const SILENT = new Set([2, 3, 4, 5, 8]);
function paramRow(cam, p, ups, ctx) {
  const row = h('div', { class: 'prm' });
  const stale = h('span', { class: 'ptag stale' }, t('stale'));
  const silent = SILENT.has(p.cat);
  const unrep = h('span', { class: 'ptag na', title: t('unsupported') }, t('not_reported'));
  const altTag = h('span', { class: 'ptag' }, t('alt_form'));
  const key = h('span', { class: 'pkey' }, `${p.cat}.${p.param}`);
  const q = h('button', { class: 'qbtn', title: t('what_is'), onclick: () => { row.classList.toggle('help'); q.classList.toggle('on'); } }, '?');
  row.append(h('div', { class: 'phead' }, mq('span', 'pname', tr(p.name)), stale, unrep, altTag, key, q));
  const air = ON_AIR[`${p.cat}.${p.param}`];
  if (air) row.append(h('div', { class: 'sub', style: 'color:#c9a75a;margin-top:4px' }, t(air)));
  const desc = h('div', { class: 'pdesc' }, tr(p.d) || '');
  if (p.inferred) desc.append(h('br'), h('i', {}, t('inferred')));
  const note = h('div', { class: 'note', style: 'margin-top:4px' });
  desc.append(note);
  row.append(desc);
  const fields = h('div', { class: 'fields' });
  if (p.action) {
    fields.append(h('div', { class: 'actions', style: 'margin-top:6px' }, h('button', {
      class: p.danger ? 'danger' : '',
      onclick: safe(async () => {
        if (p.danger && !confirm(t('confirm', tr(p.name)))) return;
        await cam.trigger(p.cat, p.param);
        toast(t('sent'));
      }),
    }, t('run'))));
  } else if (p.readonly) {
    const kv = h('dl', { class: 'kv', style: 'margin-top:6px' });
    ups.push(() => {
      const v = cam.val(p.cat, p.param);
      kv.replaceChildren(...p.fields.flatMap((f, i) => {
        const raw = typeof v === 'string' ? (i === 0 ? v : '') : v ? v[i] : undefined;
        return [h('dt', {}, tr(f.name)), h('dd', {}, raw === undefined || raw === null || raw === '' ? '—' : String(raw))];
      }));
    });
    fields.append(kv, h('div', { class: 'sub' }, t('readonly')));
  } else if (p.special === 'codec') {
    fields.append(fRow(t('codec'), enumCtl(cam, p, 0, ups)), fRow(t('quality'), enumCtl(cam, p, 1, ups, () => codecOpts(cam))));
  } else {
    const vis = p.fields.map((f, i) => [f, i]).filter(([f]) => !f.hidden);
    for (const [f, i] of vis) fields.append(fRow(vis.length > 1 ? tr(f.name) : null, fieldCtl(cam, p, i, ups)));
  }
  special(cam, p, fields, ups);
  row.append(fields);
  ups.push(() => {
    const known = cam.known(p.cat, p.param);
    const alts = known || p.action ? [] : altKnown(cam, p);
    const na = !p.action && !known && !alts.length;
    row.classList.toggle('na', na && !silent && !ctx.adv);
    unrep.style.display = na && !silent ? '' : 'none';
    altTag.style.display = alts.length ? '' : 'none';
    note.style.display = na || alts.length ? '' : 'none';
    if (alts.length) note.textContent = t('alt_note', alts.map((a) => tr(a.name)).join(', '));
    stale.style.display = known && cam.stale(p.cat, p.param) ? '' : 'none';
    key.style.display = ctx.adv ? '' : 'none';
    if (!alts.length) note.textContent = cam.decoded.size ? t(silent ? 'silent_note' : 'unsupported') : t('no_data_cam');
  });
  return row;
}

function special(cam, p, box, ups) {
  if (p.special === 'rtc') {
    const info = h('div', { class: 'sub' });
    ups.push(() => {
      const v = cam.val(7, 0);
      const d = v && v[1] ? (v[1] >>> 0).toString(16).padStart(8, '0').replace(/(\d{4})(\d\d)(\d\d)/, '$1-$2-$3') : '';
      info.textContent = v ? t('clock_now', `${bcdToString(v[0])} · ${d}`) : '';
    });
    box.append(info, h('div', { class: 'actions' }, h('button', {
      onclick: () => {
        const d = new Date(), z = (n, w = 2) => String(n).padStart(w, '0');
        cam.set(7, 0, [toBcd(`${z(d.getUTCHours())}${z(d.getUTCMinutes())}${z(d.getUTCSeconds())}00`), toBcd(`${z(d.getUTCFullYear(), 4)}${z(d.getUTCMonth() + 1)}${z(d.getUTCDate())}`)]);
        toast(t('clock_done'));
      },
    }, t('sync_clock'))));
  } else if (p.special === 'timezone') {
    box.append(h('div', { class: 'actions' }, h('button', { onclick: () => { cam.set(7, 2, [-new Date().getTimezoneOffset()]); toast(t('sent')); } }, t('tz_here'))));
  } else if (p.special === 'location') {
    const lat = h('input', { type: 'number', step: 'any', placeholder: t('lat'), style: 'flex:1;min-width:0' });
    const lon = h('input', { type: 'number', step: 'any', placeholder: t('lon'), style: 'flex:1;min-width:0' });
    const info = h('div', { class: 'sub' });
    ups.push(() => {
      const v = cam.val(7, 3);
      info.textContent = v && v.length >= 2 ? t('loc_now', `${decodeCoord(v[0], true).toFixed(5)}, ${decodeCoord(v[1], false).toFixed(5)}`) : '';
    });
    box.append(info, h('div', { class: 'actions' }, lat, lon, h('button', {
      onclick: () => {
        const a = Number(lat.value), b = Number(lon.value);
        if (lat.value === '' || lon.value === '' || !Number.isFinite(a) || !Number.isFinite(b) || Math.abs(a) > 90 || Math.abs(b) > 180) { toast(t('loc_bad'), true); return; }
        cam.set(7, 3, [encodeCoord(a, true), encodeCoord(b, false)]);
        toast(t('sent'));
      },
    }, t('loc_write'))));
  }
}

// ---------- розділ із картками ----------
function colorGrid(cam, keys, ups) {
  const g = h('div', { class: 'cgrid' }, h('div'), ...['R', 'G', 'B', 'Y'].map((x) => h('div', { class: 'ch', title: x === 'Y' ? t('luma') : '' }, x)));
  for (const k of keys) {
    const p = PARAM_BY_KEY.get(k);
    g.append(h('div', { class: 'rn', title: tr(p.d) }, tr(p.name)));
    p.fields.forEach((f, i) => {
      const s = h('input', { type: 'range', min: f.min, max: f.max, step: f.step });
      const cv = h('div', { class: 'cv' }, '—');
      s.addEventListener('input', () => { cv.textContent = Number(s.value).toFixed(2); cam.setField(p.cat, p.param, i, Number(s.value)); });
      s.addEventListener('dblclick', () => cam.setField(p.cat, p.param, i, f.def));
      ups.push(() => {
        const r = curField(cam, p, i);
        cv.textContent = r === null ? '—' : r.toFixed(2);
        if (document.activeElement !== s) s.value = r ?? f.def;
      });
      g.append(h('div', { class: 'cell' }, s, cv));
    });
  }
  // корекцію кольору камера виконує, хоч і не повідомляє, що в неї стоїть: повзунки працюють завжди
  return h('div', {}, g, h('div', { class: 'sub', style: 'margin-top:10px' }, t('dbl_reset')));
}

function sectionCards(cam, sec, ups, ctx, wrap) {
  for (const c of sec.cards) {
    const card = h('section', { class: 'card' }, h('h2', {}, tr(c.name)));
    if (c.grid) card.append(colorGrid(cam, c.grid, ups));
    else c.keys.forEach((k) => card.append(paramRow(cam, PARAM_BY_KEY.get(k), ups, ctx)));
    wrap.append(card);
  }
}

// ---------- діалоги ----------
export function modal(title, body, buttons) {
  const m = h('div', { class: 'modal', onclick: (e) => { if (e.target === m) m.remove(); } },
    h('div', { class: 'box' }, h('h2', {}, title), body, h('div', { class: 'row' }, buttons(() => m.remove()))));
  document.body.append(m);
  return m;
}
// groups: [[заголовок | null, [[значення, підпис], ...]], ...]
function pickModal(title, groups, cur, onPick, extra) {
  const body = h('div', {});
  let m = null;
  for (const [head, items] of groups) {
    if (head) body.append(h('div', { class: 'sub', style: 'margin:12px 0 6px' }, head));
    body.append(h('div', { class: 'pickgrid' }, items.map(([v, l]) => h('button', { class: v === cur ? 'on' : '', onclick: () => { onPick(v); m.remove(); } }, l))));
  }
  if (extra) body.append(extra);
  m = modal(title, body, (close) => [h('button', { onclick: close }, t('close'))]);
  return m;
}

// ---------- «Пульт» ----------
// Назви роздільностей, як у меню камер Blackmagic (ширина×висота → назва)
const RES_NAMES = {'2688x1512': '2.6K 16:9', '2880x2160': '2.8K Ana', '2868x1512': '2.8K 17:9', '3728x3104': '3.7K Ana', '5744x3024': '5.7K 17:9', '4096x1720': '4K 2.4:1', '6144x2560': '6K 2.4:1', '6144x3456': '6K', '1920x1080': 'HD', '2048x1080': '2K DCI', '2048x1152': '2K 16:9', '3072x2560': '3K Ana', '3840x2160': 'Ultra HD', '4096x2160': '4K DCI', '4096x2304': '4K 16:9', '4608x1920': '4.6K 2.4:1', '4608x2592': '4.6K'};
const resName = (w, h) => RES_NAMES[`${w}x${h}`] || `${w}×${h}`;
// частота кадрів: прапорець 1 у 1.9 — «на 0,1 % менша» (24 → 23.98, 30 → 29.97, 60 → 59.94)
const rateName = (f, flags) => (flags & 1 && f > 1 ? (f / 1.001).toFixed(2) : String(f));
// 9.0 — [напруга мВ, заряд %, прапорці]; біт 1 прапорців — зовнішнє живлення (тоді «100 %» — не про батарею)
function power(cam) {
  const v = cam.val(9, 0);
  if (!v || v.length < 2) return null;
  const mains = !!((v[2] || 0) & 2), volts = (v[0] / 1000).toFixed(1);
  // short — для вузької шапки на телефоні: значок (вилка чи батарея) і одне число
  return { mains, percent: v[1], short: mains ? `${volts} ${t('volt')}` : `${v[1]} %`,
    text: mains ? t('p_mains', volts) + (v[1] < 100 ? ` · ${t('k_batt').toLowerCase()} ${v[1]} %` : '') : `${v[1]} % · ${volts} ${t('volt')}` };
}
// 9.1 — гнізда носіїв: усі 0 — записувати нікуди
const noCard = (cam) => { const v = cam.val(9, 1); return !!(v && v.length && [...v].every((x) => x === 0)); };
const ISO_LIST = [100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600];
const ANGLE_LIST = [5, 11.25, 15, 22.5, 30, 45, 60, 72, 90, 120, 144, 172.8, 180, 216, 270, 324, 360];
// Межі підключеної камери — з моста (/api/limits): база моделей за офіційними посібниками Blackmagic + об’єктив, який
// міст читає з камери (назва, фокусна, межі діафрагми — визначає сам при новому об’єктиві). Поки немає — як Pocket 4K.
const LIM = { rev: 0, title: '', verified: false, iso: [], gain: [], kelvin: [2500, 10000, 50], tint: [-50, 50], shutter: [24, 5000],
  angle: [5, 360], fps: [24, 25, 30, 50, 60], sensorFpsMax: 240, nd: [], lens: { name: '', focal: 0, av: [3, 8.92], f: [2.8, 22], known: false, probing: false } };
// Фокус A/B/C, сцени, блокування — з моста (/api/camx)
const CX = { focus: { pos: null, slots: [null, null, null], t: 1.5, moving: false }, scenes: Array.from({ length: 10 }, () => [0, 0]), lockRec: false, locked: false };
const isoList = () => (LIM.iso.length ? LIM.iso : ISO_LIST);
const speedList = () => SPEED_LIST.filter((x) => x >= LIM.shutter[0] && x <= LIM.shutter[1]);
const angleList = () => ANGLE_LIST.filter((a) => a >= LIM.angle[0] - 1e-6 && a <= LIM.angle[1]);
const kelvinStep = (k, d) => clamp((d > 0 ? Math.floor(k / LIM.kelvin[2]) + 1 : Math.ceil(k / LIM.kelvin[2]) - 1) * LIM.kelvin[2], LIM.kelvin[0], LIM.kelvin[1]);
const fstopList = () => {
  if (!LIM.lens.known) return FSTOPS;
  const [lo, hi] = LIM.lens.f;
  return [lo, ...FSTOPS.filter((f) => f > lo + 0.15 && f < hi - 0.15), hi];
};
// Межі поля параметра для ЦІЄЇ камери (поверх меж протоколу) — для всіх редакторів: {min, max, step, values}
function fieldLim(p, fi) {
  const f = p.fields[fi], k = `${p.cat}.${p.param}:${fi}`;
  const r = (min, max, step = f.step, values = null) => ({ min, max, step, values });
  switch (k) {
    case '1.14:0': return LIM.iso.length ? r(LIM.iso[0], LIM.iso[LIM.iso.length - 1], 1, LIM.iso) : r(f.min, f.max);
    case '1.13:0': return LIM.gain.length ? r(LIM.gain[0], LIM.gain[LIM.gain.length - 1], 2, LIM.gain) : r(f.min, f.max);
    case '1.2:0': return r(LIM.kelvin[0], LIM.kelvin[1], LIM.kelvin[2]);
    case '1.2:1': return r(LIM.tint[0], LIM.tint[1], 1);
    case '1.11:0': return r(LIM.angle[0], LIM.angle[1]);
    case '1.12:0': return r(LIM.shutter[0], LIM.shutter[1], 1);
    case '1.9:0': return r(LIM.fps[0], LIM.fps[LIM.fps.length - 1], 1, LIM.fps);
    case '1.9:1': return r(f.min, LIM.sensorFpsMax, 1);
    case '1.16:0': return LIM.nd.length ? r(LIM.nd[0], LIM.nd[LIM.nd.length - 1], 2, LIM.nd) : r(f.min, f.max);
    default: return r(f.min, f.max);
  }
}
const SPEED_LIST = [24, 25, 30, 33, 40, 48, 50, 60, 75, 90, 100, 120, 125, 150, 160, 180, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000];
const FSTOPS = [1.4, 1.8, 2, 2.8, 3.5, 4, 4.5, 5.6, 6.3, 8, 11, 16, 22];
// Діафрагма — через нормовану 0.3 (0 — відкрита, 1 — закрита; лінійна за AV): частина об’єктивів f-число (0.2) ігнорує
// (LUMIX 35-100 на Pocket 4K, 01.12.2026). Межі AV об’єктива вчимося з пар «надіслане 0.3 → повідомлене 0.2»; до того —
// типові f/2.8–f/22. Доводить до заданого Camera.irisTo: об’єктив ходить щаблями й на ціль, ближчу за щабель, не рушає.
const irisM = { lo: 3.0, hi: 8.92 };
function irisLearn(cam) {                       // межі об’єктива — з моста (визначені); інакше — з крайніх положень 0 і 1
  if (LIM.lens.known) { irisM.lo = LIM.lens.av[0]; irisM.hi = LIM.lens.av[1]; return; }
  const av = cam.val(0, 2), n = cam.val(0, 3);
  if (!av || !n) return;
  if (n[0] <= 0.02) irisM.lo = av[0];
  if (n[0] >= 0.98) irisM.hi = av[0];
}
function irisStep(cam, d) {
  irisLearn(cam);
  const a = cam.irisShown(), v = cam.val(0, 2);
  if (cam.known(0, 3)) cam.irisTo((a ?? irisM.lo + cam.val(0, 3)[0] * (irisM.hi - irisM.lo)) + d / 3, irisM);
  else if (v) cam.set(0, 2, [clamp(Math.round(v[0] * 3) / 3 + d / 3, -1, 16)]);
}
function irisSetF(cam, f) {
  irisLearn(cam);
  if (cam.known(0, 3)) cam.irisTo(avFromFnumber(f), irisM);
  else cam.set(0, 2, [avFromFnumber(f)]);
}
const KELVINS = [2500, 2800, 3000, 3200, 3600, 4000, 4500, 5000, 5600, 6000, 6500, 7000, 7500, 8000, 9000, 10000];
const WB_PRESETS = [[L('Лампа розжарювання', 'Tungsten', 'Лампа накаливания'), 3200], [L('Люмінесцентне', 'Fluorescent', 'Люминесцентный'), 4000],
  [L('Змішане світло', 'Mixed light', 'Смешанный свет'), 4500], [L('Денне світло', 'Daylight', 'Дневной свет'), 5600],
  [L('Хмарно', 'Cloudy', 'Облачно'), 6500], [L('Тінь', 'Shade', 'Тень'), 7500]];
const angleText = (a) => (Math.round(a * 10) / 10).toString() + '°';

function tile(ups, o) {
  const lab = mq('span', '', '');
  lab.style.minWidth = '0';
  const v = h('div', { class: 'tile-v' }, '—');
  const s = h('div', { class: 'tile-s' });
  const minus = h('button', { title: '−' }, '−'), plus = h('button', { title: '+' }, '+');
  hold(minus, () => o.step(-1));
  hold(plus, () => o.step(1));
  if (o.pick) { v.style.cursor = 'pointer'; v.title = t('pick'); v.addEventListener('click', o.pick); }
  ups.push(() => {
    mqSet(lab, o.label());
    v.textContent = o.value();
    v.classList.toggle('stale', !!(o.stale && o.stale()));
    s.textContent = o.sub ? o.sub() : '';
    minus.disabled = plus.disabled = !o.enabled();
  });
  return h('div', { class: 'tile' }, h('div', { class: 'tile-h' }, lab, h('span', { class: 'sp' }), ...(o.head || [])), v, s, h('div', { class: 'tile-f' }, minus, plus));
}

// opts.parts — віддати окремо плитки й картки (без «Стану»): так «Поворотна голова» показує ті самі панелі камери
function dashPage(cam, bridge, ups, ctx, opts = {}) {
  const kindSub = (c, p) => (cam.known(c, p) ? (cam.stale(c, p) ? t('stale') : '') : cam.decoded.size ? t('not_reported') : t('no_data'));
  const shutKind = () => cam.shutterKind || (cam.known(1, 12) ? 'speed' : cam.known(1, 11) ? 'angle' : 'speed');
  const fps = () => { const v = cam.val(1, 9); return v && v[0] ? v[0] : null; };
  const smallBtn = (label, fn) => h('button', { onclick: safe(fn) }, label);

  const isoPick = () => pickModal('ISO', [[null, isoList().map((x) => [x, String(x)])]], (cam.val(1, 14) || [])[0], (x) => cam.set(1, 14, [x]));
  const shutPick = () => {
    const a = cam.val(1, 11), s = cam.val(1, 12);
    const cur = shutKind() === 'angle' ? (a ? 'a' + a[0] / 100 : null) : (s ? 's' + s[0] : null);
    pickModal(t('shutter'), [[t('angle'), angleList().map((x) => ['a' + x, angleText(x)])], [t('speed'), speedList().map((x) => ['s' + x, '1/' + x])]], cur, (v) => {
      if (v[0] === 'a') cam.set(1, 11, [Math.round(Number(v.slice(1)) * 100)]);
      else cam.set(1, 12, [Number(v.slice(1))]);
    });
  };
  const irisPick = () => {
    const a = cam.irisShown();
    const fl = fstopList();
    const cur = a !== null ? fl.reduce((b, f) => (Math.abs(f - fnumberFromAV(a)) < Math.abs(b - fnumberFromAV(a)) ? f : b), fl[0]) : null;
    const lens = h('div', { class: 'sub', style: 'margin-top:12px' }, (LIM.lens.name ? LIM.lens.name + ' · ' : '') +
      (LIM.lens.known ? `${fnum(LIM.lens.f[0])}–${fnum(LIM.lens.f[1])}` : t('lens_typical')));
    const probeB = h('button', { onclick: safe(async () => { await bridge.limits(true); toast(t('lens_probing')); }) }, t('lens_probe'));
    pickModal(t('iris'), [[null, fl.map((f) => [f, fnum(f)])]], cur, (f) => irisSetF(cam, f), h('div', {}, lens, h('div', { class: 'actions' }, probeB)));
  };
  const wbPick = () => {
    const tintVal = h('span', { class: 'val' }, '—');
    const tm = h('button', {}, '−'), tp = h('button', {}, '+');
    const tintStep = (d) => { const v = cam.val(1, 2); if (v) cam.setField(1, 2, 1, clamp(v[1] + d, LIM.tint[0], LIM.tint[1])); };
    hold(tm, () => tintStep(-1));
    hold(tp, () => tintStep(1));
    ups.push(() => { const v = cam.val(1, 2); tintVal.textContent = v ? (v[1] > 0 ? '+' : '') + v[1] : '—'; tm.disabled = tp.disabled = !v; });
    const extra = h('div', { style: 'margin-top:14px' }, fRow('Tint', h('div', { class: 'ctl' }, h('div', { class: 'step' }, tm, tintVal, tp))));
    const cur = (cam.val(1, 2) || [])[0];
    pickModal(t('wb'), [[t('presets'), WB_PRESETS.map(([n, k]) => [k, `${tr(n)} · ${k} K`])], [t('kelvin'), KELVINS.filter((k) => k >= LIM.kelvin[0] && k <= LIM.kelvin[1]).map((k) => [k, k + ' K'])]], cur, (k) => cam.setField(1, 2, 0, k), extra);
    REFRESH();
  };

  const tiles = h('div', { class: 'tiles' },
    tile(ups, {
      label: () => 'ISO',
      value: () => { const v = cam.val(1, 14); return v ? String(v[0]) : '—'; },
      sub: () => kindSub(1, 14) || (isoList().length ? `${isoList()[0]}–${isoList()[isoList().length - 1]}` : ''), stale: () => cam.stale(1, 14), enabled: () => !!cam.val(1, 14),
      step: (d) => { const v = cam.val(1, 14); if (v) cam.set(1, 14, [listStep(isoList(), v[0], d)]); },
      pick: isoPick, head: [smallBtn(t('pick'), isoPick)],
    }),
    tile(ups, {
      label: () => (shutKind() === 'angle' ? t('angle') : t('shutter')),
      value: () => {
        if (shutKind() === 'angle') { const v = cam.val(1, 11); return v ? angleText(v[0] / 100) : '—'; }
        const v = cam.val(1, 12); return v ? '1/' + v[0] : '—';
      },
      sub: () => {
        const k = shutKind() === 'angle' ? 11 : 12;
        const base = kindSub(1, k);
        if (base || !fps()) return base;
        if (k === 11) { const v = cam.val(1, 11); return v ? '≈ 1/' + Math.round((360 * fps()) / (v[0] / 100)) : ''; }
        const v = cam.val(1, 12); return v ? '≈ ' + angleText((360 * fps()) / v[0]) : '';
      },
      stale: () => cam.stale(1, shutKind() === 'angle' ? 11 : 12),
      enabled: () => !!cam.val(1, shutKind() === 'angle' ? 11 : 12),
      step: (d) => {
        if (shutKind() === 'angle') { const v = cam.val(1, 11); if (v) cam.set(1, 11, [Math.round(listStep(angleList(), v[0] / 100, d) * 100)]); }
        else { const v = cam.val(1, 12); if (v) cam.set(1, 12, [listStep(speedList(), v[0], d)]); }
      },
      pick: shutPick, head: [smallBtn(t('pick'), shutPick)],
    }),
    tile(ups, {
      label: () => t('iris'),
      value: () => { const a = cam.irisShown(); if (a !== null) return fnum(fnumberFromAV(a)); const n = cam.val(0, 3); return n ? Math.round(n[0] * 100) + ' %' : '—'; },
      sub: () => (cam.known(0, 2) || cam.known(0, 3) ? (cam.stale(0, 2) ? t('stale') : LIM.lens.probing ? t('lens_probing') : LIM.lens.known ? `${fnum(LIM.lens.f[0])}–${fnum(LIM.lens.f[1])}` : '') : cam.decoded.size ? t('not_reported') : t('no_data')),
      stale: () => cam.stale(0, 2), enabled: () => !!cam.val(0, 2) || !!cam.val(0, 3),
      step: (d) => {
        irisStep(cam, d);
      },
      pick: irisPick, head: [smallBtn(t('auto'), async () => { await cam.trigger(0, 5); toast(t('auto_iris_sent')); })],
    }),
    tile(ups, {
      label: () => t('wb'),
      value: () => { const v = cam.val(1, 2); return v ? v[0] + ' K' : '—'; },
      sub: () => { const v = cam.val(1, 2); return v && !cam.stale(1, 2) ? t('tint', (v[1] > 0 ? '+' : '') + v[1]) : kindSub(1, 2); },
      stale: () => cam.stale(1, 2), enabled: () => !!cam.val(1, 2),
      step: (d) => { const v = cam.val(1, 2); if (!v) return; cam.setField(1, 2, 0, kelvinStep(v[0], d)); },
      pick: wbPick, head: [smallBtn(t('auto'), async () => { await cam.trigger(1, 3); toast(t('auto_wb_sent')); })],
    }));

  const cards = h('div', { class: 'cards' });
  const card = (title, ...kids) => cards.append(h('section', { class: 'card' }, h('h2', {}, title), ...kids));

  // --- Фокус і зум ---
  const fstep = (label, d) => { const b = h('button', { title: label }, label); hold(b, () => cam.offset(0, 0, [d]).catch((e) => toast(errText(e), true))); return b; };
  const zbtn = (label, speed) => {
    const b = h('button', {}, label);
    press(b, () => cam.set(0, 9, [speed]), () => cam.set(0, 9, [0]));
    return b;
  };
  // Pocket 4K положення фокуса не повідомляє, зате об’єктив дає дистанцію текстом (12.12) — її й показуємо.
  // Тоді замість повзунка «абсолютного» положення — повзунок-джог: тримаєте відхиленим — фокус плавно їде (відносні
  // команди), відпустили — повертається в центр і стоїть. Перевірено 30.11: +0,05 → 183 → 195 мм.
  const fdist = h('span', { class: 'val', style: 'min-width:92px' }, '—');
  const jog = h('input', { type: 'range', min: -1, max: 1, step: 0.01, value: 0, class: 'jog', title: t('jog_hint') });
  let jogT = 0;
  const jogEnd = () => { clearInterval(jogT); jogT = 0; jog.value = 0; };
  jog.addEventListener('pointerdown', () => {
    clearInterval(jogT);
    jogT = setInterval(() => {
      if (!jog.isConnected || document.hidden) { jogEnd(); return; }      // сторінку сховали чи блок перемалювали
      const v = Number(jog.value); if (Math.abs(v) > 0.06) cam.offset(0, 0, [Math.sign(v) * 0.045 * v * v]).catch(() => {});
    }, 110);
    window.addEventListener('pointerup', jogEnd, { once: true });
  });
  ['pointerup', 'pointercancel', 'lostpointercapture', 'blur'].forEach((ev) => jog.addEventListener(ev, jogEnd));
  const absRow = fRow(t('focus'), rangeCtl(cam, PARAM_BY_KEY.get('0.0'), 0, ups));
  const jogRow = fRow(t('focus'), h('div', { class: 'ctl' }, jog, fdist));
  const focal = h('div', { class: 'sub', style: 'margin-top:8px' });
  const fnote = h('div', { class: 'sub', style: 'margin-top:6px' }, t('focus_rel'));
  const znote = h('div', { class: 'note' }, t('zoom_na'));
  ups.push(() => {
    const f = cam.val(0, 7);
    focal.textContent = f && f[0] ? t('focal', f[0]) : '';
    const known = cam.known(0, 0);
    absRow.style.display = 'none';                       // замість нього — «Положення» (працює й без звіту камери)
    jogRow.style.display = '';
    fnote.style.display = known ? 'none' : '';
    const d = cam.val(12, 12);
    fdist.textContent = typeof d === 'string' && d ? d : '—';
    fdist.title = t('focus_dist');
    znote.style.display = cam.known(0, 8) || cam.known(0, 9) ? 'none' : '';
  });
  // Положення (оцінка моста; Pocket 4K фокус не повідомляє) і A/B/C: натиснути — плавно перейти, тримати — запам’ятати
  const posIn = h('input', { type: 'range', min: 0, max: 1, step: 0.005 });
  const posV = h('span', { class: 'val' }, '—');
  let posDrag = false, posWant = null, posBusy = false;
  const cxOp = async (q, ok) => { try { Object.assign(CX, await bridge.camx(q)); if (ok) toast(ok); REFRESH(); } catch (e) { toast(errText(e), true); } };
  // положення: по одному запиту, завжди найновіше; без відповіді — ще раз, якщо новішого немає
  const posSend = async (v) => {
    posWant = v;
    if (posBusy) return;
    posBusy = true;
    try {
      for (let bad = 0; posWant !== null;) {
        const x = posWant; posWant = null;
        try { Object.assign(CX, await bridge.camx({ focus: 'set', v: x })); bad = 0; REFRESH(); } catch (e) {
          if (/^e_(cam|locked|rej|nobase)/.test(e.message) || ++bad > 4) { toast(errText(e), true); return; }
          if (posWant === null) posWant = x;
        }
        await new Promise((r) => setTimeout(r, 60));
      }
    } finally { posBusy = false; }
  };
  posIn.addEventListener('pointerdown', () => { posDrag = true; });
  ['pointerup', 'pointercancel'].forEach((ev) => posIn.addEventListener(ev, () => { posDrag = false; posSend(posIn.value); }));
  posIn.addEventListener('input', () => { posV.textContent = Number(posIn.value).toFixed(2); posSend(posIn.value); });
  const posRow = fRow(t('focus_pos'), h('div', { class: 'ctl' }, posIn, posV));
  const abcB = [0, 1, 2].map((i) => {
    const b = h('button', { class: 'abc' }, 'ABC'[i]);
    let tm = 0, long = false;
    b.addEventListener('pointerdown', () => { long = false; tm = setTimeout(() => { long = true; cxOp({ focus: 'store', slot: i }, t('focus_stored', 'ABC'[i])); }, 600); });
    ['pointerup', 'pointerleave', 'pointercancel'].forEach((ev) => b.addEventListener(ev, () => clearTimeout(tm)));
    b.addEventListener('click', () => { if (long) return; if (CX.focus.slots[i] === null) toast(t('focus_abc_hint')); else cxOp({ focus: 'go', slot: i }); });
    return b;
  });
  const tV = h('span', { class: 'val' }, '');
  const tStep = (d) => cxOp({ focus: 't', v: Math.min(10, Math.max(0.2, Math.round((CX.focus.t + d) * 10) / 10)) });
  const abcRow = h('div', { class: 'abcrow' }, ...abcB, h('span', { class: 'sub' }, t('focus_abc_t')),
    h('div', { class: 'step', title: t('focus_abc_t') }, h('button', { onclick: () => tStep(-0.5) }, '−'), tV, h('button', { onclick: () => tStep(0.5) }, '+')));
  ups.push(() => {
    const F = CX.focus;
    if (!posDrag) { posIn.value = F.pos ?? 0.5; posV.textContent = F.pos === null ? '—' : F.pos.toFixed(2); }
    posIn.classList.toggle('unk', F.pos === null);
    abcB.forEach((b, i) => { const v = F.slots[i]; b.classList.toggle('set', v !== null); b.textContent = 'ABC'[i] + (v !== null ? ' ' + v.toFixed(2) : ''); b.disabled = !ctx.camOk(); });
    tV.textContent = F.t.toFixed(1) + ' ' + t('sec');
    posIn.disabled = !ctx.camOk();
  });
  card(t('focus_zoom'),
    posRow, jogRow,
    // −− / − / + / ++ — як у програмах і клавішах ↑↓ (Shift — грубо): 0,03 і 0,005; тримати — автоповтор
    h('div', { class: 'rowbtns' }, fstep('−−', -0.03), fstep('−', -0.005),
      h('button', { class: 'primary', title: t('autofocus'), onclick: safe(async () => { await cam.trigger(0, 1); toast(t('af_sent')); }) }, 'AF'),
      fstep('+', 0.005), fstep('++', 0.03)),
    abcRow,
    fnote,
    h('div', { class: 'zoomrow' }, zbtn(t('wide'), -0.5), zbtn(t('tele'), 0.5)),
    focal, znote);

  // --- Пресети камери 1–10 (у мості): натиснути — повернути; порожня — зберегти поточні значення камери групами;
  // тримати заповнену — перезаписати чи стерти
  const SCENE_G = { 1: () => t('scene_g1'), 2: () => t('scene_g2'), 4: () => t('scene_g4'), 8: () => t('scene_g8'), 16: () => t('scene_g16'), 32: () => t('scene_g32'), 64: () => t('scene_g64') };
  const sceneDlg = (i) => {
    const cur = CX.scenes[i] || [0, 0];
    // без вибору — експозиція й баланс: формат запису міняє і картинку в ефірі, його — свідомо; ND — лише де він є
    const boxes = [1, 2, 4, 8, 16, 32, 64].filter((g) => g !== 4 || LIM.nd.length).map((g) => { const c = h('input', { type: 'checkbox' }); c.checked = !!((cur[1] || 3) & g); return [g, c]; });
    modal(t('scene_save', i + 1), h('div', {}, h('div', { class: 'sub' }, t('scene_groups')),
      ...boxes.map(([g, c]) => h('label', { class: 'chk' }, c, SCENE_G[g]())), h('div', { class: 'sub', style: 'margin-top:8px' }, t('scene_silent'))),
    (close) => [
      ...(cur[0] ? [h('button', { class: 'danger', onclick: async () => { close(); await cxOp({ scene: 'clear', i }); } }, t('scene_clear'))] : []),
      h('button', { onclick: close }, t('close')),
      h('button', { class: 'primary', onclick: async () => { const m = boxes.reduce((a, [g, c]) => a | (c.checked ? g : 0), 0); close(); if (m) { const extra = cam.presetExtra(m); await cxOp({ scene: 'save', i, groups: m, ...(extra ? { extra } : {}) }, t('saved')); } } }, t('save'))]);
  };
  const sceneLoad = async (i) => { delete CX.loaded; await cxOp({ scene: 'load', i }, t('scene_loaded', i + 1)); if (CX.loaded) cam.presetApply(CX.loaded); };
  const sceneBtns = Array.from({ length: 10 }, (_, i) => {
    const b = h('button', { class: 'bank' }, h('b', {}, String(i + 1)), h('i'));
    let tm = 0, long = false;
    b.addEventListener('pointerdown', () => { long = false; tm = setTimeout(() => { long = true; sceneDlg(i); }, 600); });
    ['pointerup', 'pointerleave', 'pointercancel'].forEach((ev) => b.addEventListener(ev, () => clearTimeout(tm)));
    b.addEventListener('click', () => { if (long) return; if ((CX.scenes[i] || [0])[0]) sceneLoad(i); else sceneDlg(i); });
    return b;
  });
  ups.push(() => sceneBtns.forEach((b, i) => { const n = (CX.scenes[i] || [0])[0]; b.classList.toggle('has', n > 0); b.lastChild.textContent = n ? '●' : ''; b.disabled = !ctx.camOk(); }));
  const sceneRow = h('div', { class: 'banks scenes' }, h('span', { class: 'lab' }, t('scenes')), sceneBtns);
  card(t('scenes'), sceneRow, h('div', { class: 'sub', style: 'margin-top:8px' }, t('scene_hint')));

  // --- Запис ---
  const recB = h('button', { class: 'recbig', onclick: safe(async () => { const on = !cam.recording; await cam.record(on); toast(on ? t('rec_sent_on') : t('rec_sent_off')); }) });
  const fmt = h('div', { class: 'fmt' });
  const cardNote = h('div', { class: 'note', style: 'display:none' }, t('no_card'));
  ups.push(() => {
    const on = cam.recording;
    recB.classList.toggle('on', on);
    recB.textContent = on ? `${t('rec_stop')} · ${mmss(cam.recordingSeconds)}` : t('rec_start');
    recB.disabled = !ctx.camOk();
    const v = cam.val(1, 9);
    fmt.textContent = v && v.length >= 4 ? `${resName(v[2], v[3])} · ${t('fps', rateName(v[0], v[4]))}${v[1] && v[1] !== v[0] ? ' · ' + t('sensor', v[1]) : ''}` : '—';
    cardNote.style.display = !on && ctx.camOk() && noCard(cam) ? '' : 'none';
  });
  const codecP = PARAM_BY_KEY.get('10.0');
  card(t('record'), recB, cardNote, h('div', { class: 'sub', style: 'margin-top:8px' }, t('rec_note')), fmt,
    fRow(t('codec'), enumCtl(cam, codecP, 0, ups)),
    fRow(t('quality'), enumCtl(cam, codecP, 1, ups, () => codecOpts(cam))),
    fRow(t('dr'), enumCtl(cam, PARAM_BY_KEY.get('1.7'), 0, ups)),
    fRow(t('lut'), enumCtl(cam, PARAM_BY_KEY.get('1.15'), 0, ups)),
    fRow(t('sharp'), enumCtl(cam, PARAM_BY_KEY.get('1.8'), 0, ups)));

  // --- Підказки на екрані самої камери (в ефір не йдуть — див. Camera.setLcdTools) ---
  const tbtn = (bit, label) => {
    const b = h('button', { onclick: safe(() => cam.setLcdTools(cam.lcdTools() ^ (1 << bit))) }, label);
    ups.push(() => b.classList.toggle('on', !!(cam.lcdTools() & (1 << bit))));
    return b;
  };
  const tnote = h('div', { class: 'note' }, t('tools_note'));
  const ov = PARAM_BY_KEY.get('3.3');
  card(t('monitor'), h('div', { class: 'toggles' }, tbtn(0, t('zebra')), tbtn(1, t('fa')), tbtn(2, t('fc'))), tnote,
    fRow(t('guides'), enumCtl(cam, ov, 0, ups)), fRow(t('grid'), flagsCtl(cam, ov, 3, ups)));

  // --- Стан ---
  if (opts.parts) return { tiles, cards: [...cards.children] };
  cards.append(statusCard(cam, bridge, ups, ctx, true));
  return h('div', {}, tiles, cards);
}

const STATUS_BITS = [[1, 'st_power'], [2, 'st_conn'], [4, 'st_paired'], [8, 'st_ver'], [0x10, 'st_payload'], [0x20, 'st_ready']];
function statusCard(cam, bridge, ups, ctx, withShortcuts) {
  const kv = h('dl', { class: 'kv' });
  ups.push(() => {
    const i = bridge.info || {};
    const st = i.status;
    const flags = st == null ? '—' : STATUS_BITS.filter(([b]) => st & b).map(([, k]) => t(k)).join(', ') || t('st_off');
    const model = i.model || i.camera || '';
    const c = model ? compatFor(model) : null;
    const pw = power(cam);
    kv.replaceChildren(...[
      [t('k_bridge'), bridge.online ? [i.name ? i.name + '.local' : '', i.ip || host(bridge.base)].filter(Boolean).join(' · ') : t('no_bridge')],
      [t('k_link'), t('ble_' + (i.ble || 'idle'))],
      [t('k_camera'), model || '—'],
      [t('k_compat'), model ? h('span', { class: 'compat ' + (c ? c.status : 'unknown') }, t(c ? 'c_' + c.status : 'c_unknown')) : '—'],
      [t('k_proto'), i.proto || '—'],
      [t('k_state'), flags],
      [t('k_power'), pw ? pw.text : '—'],
      [t('k_params'), String(cam.decoded.size)],
    ].flatMap(([k, v]) => [h('dt', {}, k), h('dd', {}, v)]));
  });
  // фото моделі, межі з бази моделей (офіційні посібники) і об’єктив, який міст прочитав з камери
  const camImg = h('img', { class: 'camphoto', alt: '' });
  camImg.addEventListener('error', () => { camImg.style.display = 'none'; });
  const limEl = h('div', { class: 'sub' });
  ups.push(() => {
    const ok = ctx.camOk() && LIM.id && LIM.id !== 'generic';
    const src = ok ? `${bridge.base}/cams/${LIM.id}.png` : '';
    if (camImg.dataset.src !== src) { camImg.dataset.src = src; camImg.style.display = src ? 'block' : 'none'; if (src) camImg.src = src; }
    if (!ctx.camOk()) { limEl.textContent = ''; return; }
    const sp = speedList();
    const parts = [LIM.iso.length ? `ISO ${LIM.iso[0]}–${LIM.iso[LIM.iso.length - 1]}` : LIM.gain.length ? `${LIM.gain[0]}…${LIM.gain[LIM.gain.length - 1]} dB` : '',
      `${LIM.kelvin[0]}–${LIM.kelvin[1]} K`, sp.length ? `1/${sp[0]}–1/${sp[sp.length - 1]}` : '', `${angleText(LIM.angle[0])}–${angleText(LIM.angle[1])}`,
      LIM.nd.length ? 'ND ' + LIM.nd.join('/') : ''].filter(Boolean).join(' · ') + (LIM.verified ? '' : ' · ' + t('q_unverified'));
    const L = LIM.lens;
    limEl.textContent = parts + (L.name ? '\n' + t('lens_line', L.name, L.focal ? L.focal + ' mm' : '—', L.probing ? t('lens_probing') : L.known ? `${fnum(L.f[0])}–${fnum(L.f[1])}` : t('lens_typical')) : '');
  });
  const lockIn = h('input', { type: 'checkbox' });
  lockIn.addEventListener('change', async () => { try { Object.assign(CX, await bridge.camx({ lock: lockIn.checked ? 1 : 0 })); } catch (e) { toast(errText(e), true); } });
  ups.push(() => { lockIn.checked = !!CX.lockRec; });
  const lockRow = h('label', { class: 'chipt', style: 'margin-top:10px', title: t('lock_rec_note') }, h('span', { class: 'switch' }, lockIn, h('span')), t('lock_rec'));
  return h('section', { class: 'card' }, h('h2', {}, t('status')), h('div', { class: 'camrow' }, camImg, h('div', { class: 'grow' }, kv, limEl)), lockRow,
    h('div', { class: 'actions' },
      h('button', { onclick: safe(async () => { await bridge.resync(); toast(t('refreshed')); }) }, t('refresh')),
      h('button', { onclick: () => ctx.powerDialog() }, t('power'))),
    withShortcuts ? h('div', { class: 'sub', style: 'margin-top:10px' }, t('shortcuts')) : null);
}

// ---------- «Система»: міст, параметри поза документацією, консоль, журнал ----------
function bridgeCard(bridge, ups, ctx) {
  const kv = h('dl', { class: 'kv' });
  ups.push(() => {
    const i = bridge.info || {};
    kv.replaceChildren(...[
      [t('k_name'), i.name ? i.name + '.local' : '—'], ['IP', i.ip || '—'], [t('addr'), host(bridge.base) || t('addr_unset')],
      [t('k_online'), bridge.online ? t('yes') : t('no')],
    ].flatMap(([k, v]) => [h('dt', {}, k), h('dd', {}, v)]));
  });
  return h('section', { class: 'card' }, h('h2', {}, t('k_bridge')), kv,
    h('div', { class: 'actions' }, h('button', { onclick: () => ctx.settingsDialog() }, t('conn_title'))),
    h('div', { class: 'sub', style: 'margin-top:8px' }, t('bridge_note')));
}

function otherCards(cam, bridge, ups, log, wrap) {
  const tbody = h('tbody');
  ups.push(() => {
    const rows = [];
    for (const [k, d] of cam.decoded) {
      if (PARAM_BY_KEY.has(k)) continue;
      rows.push(h('tr', {}, h('td', {}, k), h('td', {}, String(d.type)), h('td', {}, Array.isArray(d.values) ? d.values.join(', ') : String(d.values)), h('td', {}, d.hex)));
    }
    tbody.replaceChildren(...(rows.length ? rows : [h('tr', {}, h('td', { colspan: 4 }, t('none_undoc')))]));
  });
  wrap.append(h('section', { class: 'card' }, h('h2', {}, t('undoc')),
    h('table', { class: 'raw' }, h('thead', {}, h('tr', {}, ...[t('param'), t('type'), t('values'), 'Hex'].map((x) => h('th', {}, x)))), tbody)));

  const input = h('input', { type: 'text', style: 'flex:1;min-width:0', placeholder: 'ff 08 00 00 01 0e 03 00 80 0c 00 00', spellcheck: 'false' });
  const send = safe(async () => {
    const bytes = fromHex(input.value);
    const cmds = parseStream(bytes);
    if (!bytes.length || !cmds.length) throw new Error('e_packet');
    await cam.sendHex(input.value);
    toast(t('sent_n', cmds.length));
  });
  input.addEventListener('keydown', (e) => { if (e.key === 'Enter') send(); });
  const logEl = h('pre', { class: 'log' });
  ups.push(() => { logEl.textContent = log.join('\n'); logEl.scrollTop = logEl.scrollHeight; });
  wrap.append(h('section', { class: 'card' }, h('h2', {}, t('console')),
    h('div', { class: 'actions', style: 'margin-top:0' }, input, h('button', { class: 'primary', onclick: send }, t('send'))),
    h('div', { class: 'sub', style: 'margin-top:8px' }, t('pkt_fmt')),
    h('h2', { style: 'margin-top:16px' }, t('log')), logEl));
}

// ---------- «Поворотна голова»: радіомодуль nRF24 на мосту ----------
// Стан опитується раз на секунду, поки розділ відкритий. Джойстик шле швидкості кожні 200 мс, поки його тримають
// (міст сам зупиняє голову, якщо команди перестали приходити: «мертва рука» 0,6 с).
// Модуль nRF24L01+ mini (Si24R1, 8 виводів у ряд): 1 +3.3V, 2 GND, 3 CE, 4 CSN, 5 SCK, 6 MOSI, 7 MISO, 8 IRQ.
const WIRES = [['P3-1 · MOSI · IO23', '6 · MOSI'], ['P3-2 · MISO · IO19', '7 · MISO'], ['P3-3 · SCK · IO18', '5 · SCK'], ['P3-4 · CS · IO27', '4 · CSN'],
  ['P4-1 · 3V3', '1 · +3.3V + 3 · CE'], ['P4-4 · GND', '2 · GND'], ['P4-2 · IO35', '8 · IRQ']];

function ptzCards(bridge, prefs, ctx) {
  const unit = ctx.unit;
  const st = { s: null, err: '' };
  const draws = [];
  const redraw = () => draws.forEach((f) => f());
  const card = (title, ...kids) => h('section', { class: 'card' }, h('h2', {}, title), ...kids);

  // --- стан модуля
  const dot = h('span', { class: 'dot', style: 'display:inline-block;vertical-align:middle;margin-right:8px' });
  const head = h('div', { style: 'font-weight:650;margin-bottom:8px' }, dot, h('span'));
  const kv = h('dl', { class: 'kv' });
  const note = h('div', { class: 'note' });
  draws.push(() => {
    const s = st.s;
    head.lastChild.textContent = !s ? (st.err ? errText(st.err) : t('ptz_loading')) : s.present ? (s.ready ? t('ptz_ready') : t('ptz_found')) : t('ptz_absent');
    dot.className = 'dot ' + (s && s.ready ? 'ok' : s && s.present ? 'warn' : '');
    if (!s) { kv.replaceChildren(); note.textContent = st.err === 'e_ptz_fw' ? t('e_ptz_fw') : ''; return; }
    const r = s.radio;
    kv.replaceChildren(...[
      [t('ptz_proto'), protoName(s)],
      [t('ptz_radio'), `${t('ptz_ch')} ${r.ch} · ${2400 + r.ch} MHz · ${r.rate} · ${r.addr.toUpperCase()}`],
      [t('ptz_sent'), `${s.tx.ok} ✓ · ${s.tx.noack} ${t('ptz_noack')} · ${s.tx.fail} ✗`],
      [t('ptz_last'), s.tx.last || '—'],
    ].flatMap(([k, v]) => [h('dt', {}, k), h('dd', {}, v)]));
    note.textContent = !s.present ? t('ptz_absent_note') : !s.protocol ? t('ptz_noproto_note') : '';
  });
  // схема підключення — лише в «Довідці» (побажання: у робочому розділі вона не потрібна)
  const statusEl = card(t('ptz_status'), head, kv, note);

  // --- керування: джойстик (панорама — по горизонталі, нахил — по вертикалі), швидкість, стоп.
  // Плавно (побажання: «опция плавного управления — с нарастанием скорости и затуханием, с настройкой силы и уровня»):
  // швидкість іде до заданої за «наростання» с, після відпускання гасне за «затухання» с, «м’якість» згладжує початок і
  // кінець; кільце показує швидкість, що реально йде на голову. Налаштування — лише за ⚙. «Стоп» зупиняє одразу.
  const knob = h('div', { class: 'knob' });
  const ghost = h('div', { class: 'ghost' });
  const pad = h('div', { class: 'pad', title: t('ptz_pad_hint') }, h('div', { class: 'cross' }), ghost, knob);
  const speed = h('input', { type: 'range', min: 10, max: 100, step: 5, value: prefs.get('ptzSpeed') || 60 });
  const speedV = h('span', { class: 'val' }, '');
  const sm = { on: prefs.get('ptzSmooth') === true, up: Number(prefs.get('ptzRampUp')) || 0.8, down: Number(prefs.get('ptzRampDown')) || 0.6, soft: prefs.get('ptzSoft') ?? 50 };
  let cur = { x: 0, y: 0 }, active = false, released = false, last = 0;
  const lin = { x: 0, y: 0 }, out = { x: 0, y: 0 };
  const k = () => Number(speed.value) / 100;
  const place = (e) => {
    const r = pad.getBoundingClientRect();
    let x = ((e.clientX - r.left) / r.width) * 2 - 1, y = ((e.clientY - r.top) / r.height) * 2 - 1;
    const m = Math.hypot(x, y);
    if (m > 1) { x /= m; y /= m; }
    cur = { x, y };
    knob.style.transform = `translate(${x * r.width * 0.42}px, ${y * r.height * 0.42}px)`;
  };
  const showGhost = () => {
    const r = pad.getBoundingClientRect(), s0 = Math.max(0.1, k());
    const on = sm.on && (out.x !== 0 || out.y !== 0);
    ghost.style.opacity = on ? '1' : '0';
    if (on) ghost.style.transform = `translate(${clamp(out.x / s0, -1, 1) * r.width * 0.42}px, ${clamp(-out.y / s0, -1, 1) * r.height * 0.42}px)`;
  };
  // Потік команд — drive.js: голова й кільця об’єктива одним запитом, поки щось тримають; «стоп» повторюється, поки не дійде.
  const drive = new Drive(bridge, { apart: () => !!(st.s && st.s.fz && st.s.fz.apart), onError: (e) => toast(t('ptz_err_' + e) || e, true) });
  const calm = () => { released = false; lin.x = lin.y = out.x = out.y = 0; showGhost(); };
  const hush = (one) => { calm(); return drive.hush(one); };            // перед пуском програми
  const halt = () => { calm(); drive.headOff(); };
  // швидкість голови цієї миті (питає потік, кожні 120 мс): ті самі формули, що й у програмах; null — доїхала
  const stepMove = () => {
    const now = performance.now(), dt = last ? Math.min(0.3, (now - last) / 1000) : 0;
    last = now;
    const tx = released ? 0 : cur.x * k(), ty = released ? 0 : -cur.y * k();
    if (!sm.on) { out.x = lin.x = tx; out.y = lin.y = ty; }
    else {
      const lim = (c, tg) => { const up = Math.abs(tg) > Math.abs(c) && (c === 0 || Math.sign(c) === Math.sign(tg)); const r = dt / Math.max(0.05, up ? sm.up : sm.down); return c + clamp(tg - c, -r, r); };
      lin.x = lim(lin.x, tx); lin.y = lim(lin.y, ty);
      const tau = sm.soft / 100 * 0.35 * Math.max(sm.up, sm.down), a = tau < 0.01 ? 1 : 1 - Math.exp(-dt / tau);
      out.x += (lin.x - out.x) * a; out.y += (lin.y - out.y) * a;
      if (released && lin.x === 0 && lin.y === 0 && Math.abs(out.x) < 0.02 && Math.abs(out.y) < 0.02) { out.x = 0; out.y = 0; }
    }
    showGhost();
    if (released && out.x === 0 && out.y === 0) { calm(); return null; }
    return { x: out.x, y: out.y };
  };
  const go = () => { active = true; released = false; if (drive.step !== stepMove) { last = 0; drive.headOn(stepMove); } };
  // клавіатура: стрілки (і діагоналі) — як джойстик на повному відхиленні; відпустили — як відпустили джойстик
  const keyMove = (x, y) => {
    const r = pad.getBoundingClientRect();
    cur = { x, y };
    knob.style.transform = `translate(${x * r.width * 0.42}px, ${y * r.height * 0.42}px)`;
    if (pad.classList.contains('off')) return;
    go();
  };
  const release = () => {
    if (!active) return;
    active = false;
    cur = { x: 0, y: 0 };
    knob.style.transform = '';
    if (sm.on && drive.step) released = true; else halt();
  };
  pad.addEventListener('pointerdown', (e) => {
    if (pad.classList.contains('off')) return;
    e.preventDefault();
    pad.setPointerCapture(e.pointerId);
    place(e);
    go();                                                                      // частіше за «мертву руку» моста
  });
  pad.addEventListener('pointermove', (e) => { if (active) place(e); });
  ['pointerup', 'pointercancel', 'lostpointercapture'].forEach((ev) => pad.addEventListener(ev, release));
  speed.addEventListener('input', () => { prefs.set('ptzSpeed', Number(speed.value)); speedV.textContent = speed.value + ' %'; });
  speedV.textContent = speed.value + ' %';
  // плавність: перемикач і сховані налаштування з графіком профілю швидкості
  const smB = h('button', { class: 'chip' }, '〰 ' + t('ptz_smooth'));
  const gearB = h('button', { class: 'chip', title: t('ptz_smooth_set') }, '⚙');
  const curve = h('canvas', { width: 240, height: 120, class: 'rampcv' });
  const stepper = (key, label, get, set) => {
    const v = h('span', { class: 'v' });
    const paint = () => { v.textContent = get(); };
    paint();
    return [fRow(label, h('div', { class: 'step' }, h('button', { onclick: () => { set(-1); paint(); drawCurve(); } }, '−'), v, h('button', { onclick: () => { set(1); paint(); drawCurve(); } }, '+'))), paint];
  };
  const sec1 = (x) => x.toFixed(1) + ' ' + t('sec');
  const [r1] = stepper('up', t('ramp_up'), () => sec1(sm.up), (d) => { sm.up = clamp(Math.round((sm.up + d * 0.1) * 10) / 10, 0.1, 5); prefs.set('ptzRampUp', sm.up); });
  const [r2] = stepper('down', t('ramp_down'), () => sec1(sm.down), (d) => { sm.down = clamp(Math.round((sm.down + d * 0.1) * 10) / 10, 0.1, 5); prefs.set('ptzRampDown', sm.down); });
  const [r3] = stepper('soft', t('ramp_soft'), () => sm.soft + ' %', (d) => { sm.soft = clamp(sm.soft + d * 10, 0, 100); prefs.set('ptzSoft', sm.soft); });
  const rampBox = h('div', { class: 'ramp' }, h('div', {}, r1, r2, r3), curve);
  function drawCurve() {
    const c = curve.getContext('2d'), W = curve.width, H = curve.height, n = 60, pd = 10;
    const hold = sm.up + 0.6, tau = sm.soft / 100 * 0.35 * Math.max(sm.up, sm.down), total = hold + sm.down + 0.6 + tau * 3, dt = total / n;
    const a = tau < 0.01 ? 1 : 1 - Math.exp(-dt / tau);
    let l = 0, o = 0;
    c.clearRect(0, 0, W, H);
    c.strokeStyle = '#2a3140'; c.beginPath(); c.moveTo(pd, H - pd); c.lineTo(W - pd, H - pd); c.stroke();
    c.strokeStyle = getComputedStyle(document.documentElement).getPropertyValue('--accent') || '#2dd4bf'; c.lineWidth = 2.5; c.beginPath();
    for (let i = 0; i < n; i++) {
      const tg = i * dt < hold ? 1 : 0, r = dt / Math.max(0.05, tg > l ? sm.up : sm.down);
      l += clamp(tg - l, -r, r); o += (l - o) * a;
      const x = pd + (W - 2 * pd) * i / (n - 1), y = H - pd - (H - 2 * pd) * o;
      if (i) c.lineTo(x, y); else c.moveTo(x, y);
    }
    c.stroke();
  }
  let rampOpen = false;
  const paintSmooth = () => {
    smB.classList.toggle('on', sm.on);
    gearB.style.display = sm.on ? '' : 'none';
    gearB.classList.toggle('on', rampOpen);
    rampBox.style.display = sm.on && rampOpen ? '' : 'none';
    pad.parentElement?.classList.toggle('ramp-open', sm.on && rampOpen);
    if (sm.on && rampOpen) drawCurve();
  };
  smB.addEventListener('click', () => { sm.on = !sm.on; prefs.set('ptzSmooth', sm.on); if (!sm.on) rampOpen = false; paintSmooth(); });
  gearB.addEventListener('click', () => { rampOpen = !rampOpen; paintSmooth(); });
  paintSmooth();
  // Качельки зуму й фокуса — кільця блока FZ-1 (чи модуль зуму v1, чи зум самої голови): чим далі, тим швидше. Обидві й голову
  // можна вести разом. Блок від прошивки 3 сам знає найбільшу швидкість осі, решті — частка «Швидкості».
  const gain = () => (unit.fw >= 3 ? 1 : k());
  const rock = (axis, label, left, right, hint) => rocker({ label, left, right, hint, onMove: (v) => drive.lens(axis, v * gain()), onEnd: () => drive.lens(axis, 0) });
  const rz = rock('zoom', t('zoom'), 'W', 'T', t('fz_track_z')), rf = rock('focus', t('focus'), t('fz_near'), t('fz_far'), t('fz_track_f'));
  const zoomRow = h('div', { class: 'zoomrow rocks' }, rz.box, rf.box);   // зум — коли є чим (у YT1500Pro зуму немає)
  const fzNote = h('div', { class: 'sub fznote' });
  const fzSet = h('button', { class: 'chip', title: t('fz_title'), 'aria-label': t('fz_title'), onclick: () => ctx.unitDialog() }, '⚙');
  const fzLine = h('div', { class: 'fzline' }, fzNote, fzSet);
  const ctlNote = h('div', { class: 'note' });
  draws.push(() => {
    const s = st.s;
    const ready = !!(s && s.ready);
    const fz = s && s.fz && s.fz.present ? s.fz : null, drives = fz && !unit.loader;
    pad.classList.toggle('off', !ready);
    const z = drives ? unit.axis(0) : !!(ready && s.protocol && s.protocol.zoom), f1 = !!drives && unit.axis(1);
    if (rz.box.hidden === z) { rz.box.hidden = !z; if (!z) rz.stop(); }
    if (rf.box.hidden === f1) { rf.box.hidden = !f1; if (!f1) rf.stop(); }
    zoomRow.hidden = !z && !f1; zoomRow.classList.toggle('one', z !== f1);
    fzLine.hidden = !fz;
    if (fz) { const bad = unit.trouble; fzNote.textContent = bad || (fz.age == null ? 'FZ-1' : unit.line); fzNote.title = fzNote.textContent; fzNote.classList.toggle('warn', !!bad); }
    controlEl.classList.toggle('has-fz', !!fz);
    ctlNote.textContent = !s || !s.present ? t('ptz_ctl_absent') : !s.protocol && !fz ? t('ptz_ctl_noproto') : '';
    ctlNote.style.display = ctlNote.textContent ? '' : 'none';
  });
  // вікно втратило фокус чи сторінку сховали (інша програма, дзвінок) — відпускаємо, як відпустили б самі
  const away = () => { release(); };
  const hid = () => { if (document.hidden) release(); };
  window.addEventListener('blur', away); document.addEventListener('visibilitychange', hid);
  ctx.onLeave(() => { window.removeEventListener('blur', away); document.removeEventListener('visibilitychange', hid); active = false; drive.leave(); });   // нічого не тримали — програма голови їде далі
  const stopAll = () => { active = false; cur = { x: 0, y: 0 }; knob.style.transform = ''; calm(); drive.stopAll(); };       // «Стоп» — усьому: голові, програмі, кільцям
  const progB = h('button', { class: 'chip' }, t('prog_btn'));
  const posEl = h('span', { class: 'sub ptzpos' });       // замість назви блока й не вище за кнопки: пульт під пальцем не зсувається
  const ctlHead = h('div', { class: 'card-h' }, h('h2', {}, t('ptz_control')), h('span', { class: 'sp' }), posEl, smB, gearB, progB);
  const controlEl = h('section', { class: 'card ptzctl' }, ctlHead, rampBox, pad,
    h('div', { class: 'speedrow' }, h('span', { class: 'lab' }, t('ptz_speed')), speed, speedV,
      h('button', { class: 'danger', onclick: () => stopAll() }, t('ptz_stop'))),
    zoomRow, fzLine, ctlNote);

  // --- радіоканал (поки протоколу немає — для перевірки зв’язку; потім параметри задасть протокол)
  const f = {
    ch: h('input', { type: 'number', min: 0, max: 125, step: 1, style: 'max-width:110px' }),
    addr: h('input', { type: 'text', class: 'txt', maxlength: 14, spellcheck: 'false', placeholder: 'E7E7E7E7E7' }),
    payload: h('input', { type: 'number', min: 0, max: 32, step: 1, style: 'max-width:110px' }),
    ack: h('input', { type: 'checkbox' }),
    proto: h('select'),
    zoom: h('input', { type: 'checkbox' }),                              // модуль зуму на об’єктив (nRF24)
    zaddr: h('input', { type: 'text', class: 'txt', maxlength: 14, spellcheck: 'false', placeholder: '425A4F4F4D' }),
  };
  const seg = (opts) => {
    let val = null;
    const btns = opts.map(([v, l]) => [v, h('button', { onclick: () => { val = v; paint(); dirty = true; } }, l)]);
    const paint = () => btns.forEach(([v, b]) => b.classList.toggle('on', v === val));
    return { el: h('div', { class: 'seg' }, btns.map(([, b]) => b)), get: () => val, set: (v) => { val = v; paint(); } };
  };
  const rate = seg([['250k', '250k'], ['1M', '1M'], ['2M', '2M']]);
  const pwr = seg([[0, '−18'], [1, '−12'], [2, '−6'], [3, '0 dBm']]);
  const crc = seg([[0, t('crc_off')], [1, '1 B'], [2, '2 B']]);
  let dirty = false, filled = false;
  Object.values(f).forEach((el) => el.addEventListener('input', () => { dirty = true; }));
  f.ack.addEventListener('change', () => { dirty = true; });
  f.zoom.addEventListener('change', () => { dirty = true; zRow.style.display = f.zoom.checked ? '' : 'none'; });
  draws.push(() => {
    const s = st.s;
    if (!s || (dirty && filled)) return;
    const r = s.radio;
    f.ch.value = r.ch; f.addr.value = r.addr.toUpperCase(); f.payload.value = r.payload; f.ack.checked = !!r.ack;
    const zd = s.zoomDev || {};
    f.zoom.checked = !!zd.on; f.zaddr.value = (zd.addr || '').toUpperCase(); zRow.style.display = zd.on ? '' : 'none';
    zNote.textContent = s.fz && s.fz.present ? t('fz_found', s.fz.ok || 0, s.fz.noack || 0) : zd.on ? t('zoom_note', zd.ok || 0, zd.noack || 0) : '';
    rate.set(r.rate); pwr.set(r.pwr); crc.set(r.crc);
    const key = JSON.stringify(s.protocols) + (s.protocol ? s.protocol.id : '');
    if (f.proto.dataset.key !== key) {
      f.proto.dataset.key = key;
      f.proto.replaceChildren(h('option', { value: '' }, t('ptz_none')), ...s.protocols.map((p) => h('option', { value: p.id }, p.name)));
      f.proto.value = s.protocol ? s.protocol.id : '';
    }
    filled = true;
    dirty = false;
  });
  const save = safe(async () => {
    const { body } = await bridge.ptzConfig({ ch: f.ch.value, rate: rate.get(), pwr: pwr.get(), addr: f.addr.value.replace(/\s+/g, ''),
      payload: f.payload.value, crc: crc.get(), ack: f.ack.checked ? 1 : 0, proto: f.proto.value,
      zoom: f.zoom.checked ? 1 : 0, ...(f.zoom.checked && f.zaddr.value ? { zaddr: f.zaddr.value.replace(/\s+/g, '') } : {}) });
    if (body.ok === false) throw new Error(body.error);
    st.s = body; dirty = false; filled = false; redraw();
    toast(t('saved'));
  });
  const zRow = fRow(t('zoom_addr'), h('div', { class: 'ctl' }, f.zaddr));
  const zNote = h('div', { class: 'sub' });
  const radioEl = card(t('ptz_radio_title'),
    fRow(t('ptz_protocol_sel'), h('div', { class: 'ctl' }, f.proto)),
    fRow(t('ptz_ch'), h('div', { class: 'ctl' }, f.ch, h('span', { class: 'sub' }, '0…125 → 2400…2525 MHz'))),
    fRow(t('ptz_rate'), h('div', { class: 'ctl' }, rate.el)),
    fRow(t('ptz_pwr'), h('div', { class: 'ctl' }, pwr.el)),
    fRow(t('ptz_addr'), h('div', { class: 'ctl' }, f.addr)),
    fRow(t('ptz_payload'), h('div', { class: 'ctl' }, f.payload, h('span', { class: 'sub' }, t('ptz_payload_hint')))),
    fRow('CRC', h('div', { class: 'ctl' }, crc.el)),
    fRow(t('ptz_ack'), h('div', { class: 'ctl' }, h('label', { class: 'switch' }, f.ack, h('span')))),
    fRow(t('zoom_dev'), h('div', { class: 'ctl' }, h('label', { class: 'switch' }, f.zoom, h('span')))), zRow, zNote,
    h('div', { class: 'actions' }, h('button', { class: 'primary', onclick: save }, t('save'))),
    h('div', { class: 'sub', style: 'margin-top:8px' }, t('ptz_radio_note')));

  // --- пакети й ефір: надіслати пакет, приймач, сканер каналів
  const raw = h('input', { type: 'text', style: 'flex:1;min-width:0', spellcheck: 'false', placeholder: 'A5 01 7F 00 …' });
  const sendRaw = safe(async () => {
    const { body } = await bridge.ptzRaw(raw.value);
    if (body.ok === false && body.error) throw new Error(body.error === 'no_module' ? t('ptz_absent') : body.error);
    toast(t('ptz_raw_res', t('ptz_res_' + body.result)));
  });
  raw.addEventListener('keydown', (e) => { if (e.key === 'Enter') sendRaw(); });
  const listen = h('input', { type: 'checkbox' });
  const rxLog = h('pre', { class: 'log', style: 'max-height:180px' });
  let rxSeq = 0, rxLines = [];
  listen.addEventListener('change', safe(async () => { const { body } = await bridge.ptzListen(listen.checked); st.s = body; redraw(); }));
  const bars = h('div', { class: 'scanbars' });
  const scanInfo = h('div', { class: 'sub' }, t('ptz_scan_hint'));
  const scanBtn = h('button', {
    onclick: safe(async () => {
      scanBtn.disabled = true;
      scanInfo.textContent = t('ptz_scanning');
      try {
        const { body } = await bridge.ptzScan(4);
        if (!body.present) throw new Error(t('ptz_absent'));
        const max = Math.max(1, ...body.counts);
        bars.replaceChildren(...body.counts.map((c, i) => h('i', { style: `height:${Math.round((c / max) * 100)}%`, title: `${i} · ${2400 + i} MHz · ${c}/${body.sweeps}`, class: [12, 37, 62].includes(i) ? 'wifi' : '' })));
        scanInfo.textContent = t('ptz_scan_hint');
      } finally { scanBtn.disabled = false; }
    }),
  }, t('ptz_scan'));
  draws.push(() => { const s = st.s; listen.checked = !!(s && s.listen); listen.disabled = !(s && s.present); scanBtn.disabled = scanBtn.disabled || !(s && s.present); raw.disabled = !(s && s.present); });
  const packetsEl = card(t('ptz_packets'),
    h('div', { class: 'actions', style: 'margin-top:0' }, raw, h('button', { class: 'primary', onclick: sendRaw }, t('send'))),
    h('div', { class: 'sub', style: 'margin-top:6px' }, t('ptz_raw_hint')),
    h('label', { class: 'chipt', style: 'margin-top:12px' }, h('span', { class: 'switch' }, listen, h('span')), t('ptz_listen')),
    rxLog,
    h('div', { class: 'actions' }, scanBtn), bars, scanInfo);

  // --- опитування
  let polling = false, fails = 0, okAt = 0;
  const poll = async () => {
    if (polling) return;                      // попереднє ще чекає відповіді — не накопичуємо запитів
    polling = true;
    try { await pollOnce(); } finally { polling = false; }
  };
  const pollOnce = async () => {
    try { st.s = (await bridge.ptzState()).body; st.err = ''; fails = 0; okAt = Date.now(); unit.note(st.s.fz); } catch (e) {
      // один-два пропущені опитування — не обрив: тримаємо останній стан (раніше перша ж невдача гасила пульт)
      fails++;
      if (!st.s || (fails >= 3 && Date.now() - okAt > 4000)) { st.err = e.message; st.s = null; }
    }
    if (st.s && st.s.listen && st.s.rxSeq !== rxSeq) {
      try {
        const { body } = await bridge.ptzRx(rxSeq);
        for (const [q, ms, hex] of body.items) rxLines.push(`${(ms / 1000).toFixed(3)}  ${hex.match(/../g).join(' ')}`);
        rxLines = rxLines.slice(-60);
        rxSeq = body.seq;
        rxLog.textContent = rxLines.join('\n');
        rxLog.scrollTop = rxLog.scrollHeight;
      } catch { /* наступного разу */ }
    }
    if (!rxLines.length) rxLog.textContent = st.s && st.s.listen ? t('ptz_rx_empty') : t('ptz_rx_off');
    redraw();
  };
  poll();
  const pt = setInterval(() => { if (!document.hidden) poll(); }, 1000);
  ctx.onLeave(() => clearInterval(pt));
  // ---- рух за програмою: банки 1–10, точки, пуск — усе зберігає й виконує міст (спільне для веба й програм).
  // Перша точка банку — ПОЧАТОК: «Пуск» спершу ставить голову в нього, далі веде через решту; час переїздів (eta) рахує міст.
  // Веб картинки камери не бачить, тому звідси голова їде лише за розрахунком — про це сказано в підказці та під час пуску.
  // lost — щойно видалена програма {bank, pts}: її можна повернути, поки в цей номер не записали нового й сторінку не закрили
  const pg = { open: false, bank: 0, pts: [], eta: [], edit: -1, adv: false, err: null, told: false, busy: false, lost: null, onToggle: () => {} };
  const S = () => st.s || {};
  const prog = () => S().prog || { bank: -1, step: -1, n: 0, loop: false, phase: 'idle', left: 0, err: '', banks: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0] };
  const run = () => prog().bank >= 0;
  const perr = (c) => { const k = 'ptz_err_' + String(c).replace(/\W+/g, '_'), s = t(k); return s === k ? String(c) : s; };   // код помилки моста — словами
  const takeBank = (body) => { pg.pts = body.points || []; pg.eta = body.eta || []; };
  const loadPts = async (b = pg.bank) => { try { const { body } = await bridge.ptz('/bank', { bank: b }); if (b === pg.bank) { takeBank(body); drawProg(); } } catch { /* наступного разу */ } };
  const pointOp = safe(async (op, i, extra = {}) => {
    const { status, body } = await bridge.ptzPoint({ bank: pg.bank, op, ...(i !== undefined ? { i } : {}), ...extra }, pg.pts);
    if (status !== 200 || body.ok === false) throw new Error(body.error ? perr(body.error) : 'e_net');
    if (op === 'add' && pg.lost?.bank === pg.bank) pg.lost = null;
    takeBank(body); drawProg();
    st.s = (await bridge.ptzState()).body; redraw();
  });
  // ---- видалити програму цілком і повернути її. (Побажання 25.12.2026: «в программе головы нет кнопки для удаления программ» — була лише
  // «Очистити банк» під ⚙.)
  const askPoint = async (q, was) => { const { status, body } = await bridge.ptzPoint(q, was); if (status !== 200 || body.ok === false) throw new Error(body.error ? perr(body.error) : 'e_net'); return body; };
  const after = async (b) => { if (b === pg.bank) { pg.edit = -1; await loadPts(b); } st.s = (await bridge.ptzState()).body; redraw(); drawProg(); };
  const wipe = safe(async (b) => {
    if (run() && prog().bank === b) stopRun();
    const was = (await bridge.ptz('/bank', { bank: b })).body.points || [];
    await askPoint({ bank: b, op: 'clear' }, was);
    if (was.length) pg.lost = { bank: b, pts: was };
    toast(t('prog_wiped', b + 1));
    await after(b);
  });
  const unwipe = safe(async () => {
    const l = pg.lost;
    if (!l) return;
    let now = (await askPoint({ bank: l.bank, op: 'clear' }, [])).points || [];
    for (const [pan, tilt, speed, accel, smooth, hold, time = 0] of l.pts) now = (await askPoint({ bank: l.bank, op: 'add', pan, tilt, speed, accel, smooth, hold, time }, now)).points || [];
    pg.lost = null;
    toast(t('prog_unwiped', l.bank + 1));
    await after(l.bank);
  });
  const inside = (n) => t(n > 1 ? 'prog_in_run' : n ? 'prog_in_place' : 'prog_in_none', n);
  const askWipe = (b, n) => modal(t('prog_wipe_q', b + 1), h('div', {}, h('p', {}, inside(n)), h('p', { class: 'sub' }, t('prog_wipe_note'))),
    (close) => [h('button', { onclick: close }, t('cancel')), h('button', { class: 'danger', onclick: () => { close(); wipe(b); } }, t('prog_wipe_yes'))]);
  const progMenu = (b) => {
    const n = (prog().banks || [])[b] || 0, lost = pg.lost?.bank === b;
    if (!n && !lost) { openBank(b); return; }
    const m = modal(t('prog_name', b + 1), h('div', { class: 'pmenu' }, h('p', {}, inside(n)),
      lost ? h('button', { class: 'primary', onclick: () => { m.remove(); unwipe(); } }, t('prog_unwipe')) : null,
      h('button', { onclick: () => { m.remove(); openBank(b); } }, '✎ ' + t('prog_open')),
      n ? h('button', { class: 'danger', onclick: () => { m.remove(); wipe(b); } }, t('prog_wipe', b + 1)) : null,
      n ? h('p', { class: 'sub' }, t('prog_wipe_note')) : null), (close) => [h('button', { onclick: close }, t('close'))]);
  };
  const openBank = (b) => { pg.bank = b; pg.edit = -1; loadPts(b); pg.onToggle(true); };
  let runs = 0;
  const runOp = safe(async (params) => {
    const my = drive.epoch, no = ++runs, mine = () => drive.epoch === my && no === runs;
    const one = prog().link === 1;
    await hush(one);
    if (!mine()) return;
    const { status, body } = await bridge.ptzRun(params, mine, one).catch((e) => { if (mine()) throw e; return {}; });
    if (!mine()) { if (no === runs && !drive.step) stopRun(); return; }       // «Стоп» випередив цей «Пуск», а він усе ж міг дійти
    if (status !== 200 || body.ok === false) throw new Error(perr(body.error));
    st.s = body; redraw();
    if (!pg.told) { pg.told = true; toast(t('prog_blind'), false, 7000); }       // раз за сеанс: звідси — лише за розрахунком
  });
  const stopRun = () => { drive.halt(st.s && st.s.fz && st.s.fz.apart ? 'head' : ''); };      // кільця, які саме тримають, їдуть далі
  const setLoop = safe(async (on) => { st.s = (await bridge.ptzDo('/loop', { on: on ? 1 : 0 })).body; redraw(); });
  const deg = (v) => (v > 0.05 ? '+' : '') + v.toFixed(1) + '°';
  const secs = (v) => String(v >= 10 ? Math.round(v) : Math.round(v * 10) / 10);
  const phaseText = (P) => {                              // що голова робить просто зараз — словами
    const left = Math.max(0, Math.ceil(P.left || 0));
    if (P.phase === 'hold') return t('prog_ph_hold', left);
    if (P.phase === 'align') return t('prog_ph_align');
    return P.phase === 'move' && left > 0 ? t('prog_ph_move', left) : t('prog_ph_move0');
  };
  const runText = (P) => (P.n <= 1 ? t('prog_run_place', P.bank + 1) : P.step === 0 && P.phase !== 'hold' ? t('prog_run_start', P.bank + 1)
    : t('prog_step', P.bank + 1, P.step + 1, P.n)) + ' · ' + phaseText(P);
  const bankCell = (i, onPick) => {
    const n = h('i'), b = h('button', { class: 'bank', onclick: () => onPick(i) }, h('b', {}, String(i + 1)), n);
    return { b, paint: (active, count, running, step) => { b.classList.toggle('on', active); b.classList.toggle('has', count > 0); b.classList.toggle('run', running);
      n.textContent = running ? (count > 1 ? `${step + 1}/${count}` : '■') : count > 1 ? '▶ ' + count : count ? '⌖' : ''; } };    // ⌖ — одне місце
  };
  const pBanks = Array.from({ length: 10 }, (_, i) => bankCell(i, (b) => { pg.bank = b; pg.edit = -1; loadPts(b); drawProg(); }));
  const ptsBox = h('div', { class: 'pts' });
  const howEl = h('div', { class: 'sub' });
  const errEl = h('div', { class: 'sub perr' });
  const addB = h('button', { class: 'primary', onclick: () => { pg.edit = -1; pointOp('add'); } });
  const runB = h('button', { onclick: () => (run() ? stopRun() : runOp({ bank: pg.bank })) });
  const loopB = h('button', { onclick: () => setLoop(!prog().loop) }, '⟳ ' + t('prog_loop'));
  const gearP = h('button', { class: 'chip', title: t('prog_adv_t'), onclick: () => { pg.adv = !pg.adv; drawProg(); } }, '⚙');
  const wipeB = h('button', { class: 'danger wipe', onclick: () => askWipe(pg.bank, pg.pts.length) });
  const backB = h('button', { class: 'primary', onclick: () => unwipe() }, t('prog_unwipe'));
  // ⚙ — сховане: пояснення, де голова за розрахунком, швидкості, «без ривка на діагоналях», нуль. Будується один раз:
  // стан моста приходить щосекунди, і перемальовування з нуля зривало б натискання.
  const calTo = safe(async (q) => { pg.busy = true; try { st.s = (await bridge.ptzDo('/cal', q)).body; } finally { pg.busy = false; } redraw(); loadPts(); });
  const advPos = h('div', {}), advSpeeds = h('div', { class: 'sub' });
  const idleIn = h('input', { type: 'checkbox' });
  idleIn.addEventListener('change', () => calTo({ idle: idleIn.checked ? 1 : 0 }));
  const advBox = h('div', { class: 'padv' }, h('div', { class: 'sub' }, t('prog_adv_note')), advPos, advSpeeds,
    h('label', { class: 'chipt', title: t('prog_idle_h') }, h('span', { class: 'switch' }, idleIn, h('span')), t('prog_idle_l')),
    h('div', { class: 'sub' }, t('prog_idle_h')),
    h('div', { class: 'actions' }, h('button', { onclick: safe(async () => { st.s = (await bridge.ptzDo('/zero', null)).body; redraw(); }) }, t('prog_reset')),
      h('button', { onclick: () => calTo({ reset: 1 }) }, t('prog_speeds_reset'))));
  const progPanel = h('section', { class: 'card ptzprog' },
    h('div', { class: 'card-h' }, h('h2', {}, t('prog_title')), h('span', { class: 'sp' }), gearP, h('button', { class: 'chip', onclick: () => pg.onToggle(false) }, t('prog_done'))),
    h('div', { class: 'banks' }, h('span', { class: 'lab' }, t('prog_bank')), pBanks.map((x) => x.b)),
    howEl, errEl, advBox, ptsBox, backB, h('div', { class: 'pact' }, addB, runB, loopB, wipeB));
  const stepRow = (label, val, onStep) => {
    const mi = h('button', {}, '−'), pl = h('button', {}, '+');
    mi.addEventListener('click', () => onStep(-1)); pl.addEventListener('click', () => onStep(1));
    return h('div', { class: 'f' }, h('div', { class: 'lab' }, label), h('div', { class: 'step' }, mi, h('span', { class: 'val' }, val), pl));
  };
  // список точок займає рівно те місце, що лишилось: на «Управлінні» все вміщається без прокрутки, хоч би на скільки рядків розлились тексти
  const fitPts = () => {
    const m = ptsBox.closest('main'), b = pg.adv ? advBox : ptsBox;
    if (!m || !b.getClientRects().length) return;
    const over = () => Math.max(m.scrollHeight - m.clientHeight, document.documentElement.scrollHeight - innerHeight), y = b.scrollTop;
    b.style.maxHeight = '';
    const o = over();
    if (o > 0) { b.style.maxHeight = Math.max(70, b.clientHeight - o) + 'px'; if (over() >= o) b.style.maxHeight = ''; }      // не допомогло — справа не в списку
    b.scrollTop = y;
  };
  window.addEventListener('resize', fitPts);
  ctx.onLeave(() => window.removeEventListener('resize', fitPts));
  function drawProg() {
    requestAnimationFrame(fitPts);
    const P = prog(), r = run(), n = pg.pts.length, many = n > 1;
    pBanks.forEach((x, i) => x.paint(i === pg.bank, (P.banks || [])[i] || 0, r && P.bank === i, P.step));
    gearP.classList.toggle('on', pg.adv);
    addB.textContent = '＋ ' + t(n ? 'prog_add' : 'prog_add_first');
    runB.textContent = r ? t('ptz_stop') : '▶ ' + t(n === 1 ? 'prog_go1' : 'prog_run');
    runB.className = r ? 'danger' : '';
    runB.disabled = !r && !n;
    addB.disabled = r;
    loopB.classList.toggle('on', !!P.loop);
    wipeB.textContent = t('prog_wipe', pg.bank + 1);
    wipeB.disabled = !n;
    backB.style.display = pg.lost?.bank === pg.bank ? '' : 'none';
    // підказка: порожній банк — як записати; одне місце — що це; програма — скільки триває і що звідси лише за розрахунком
    const stay = pg.pts.reduce((a, p) => a + (p[5] || 0), 0), go = pg.eta.slice(1).reduce((a, v) => a + v, 0) + stay;
    howEl.textContent = !n ? t('prog_how') : !many ? t('prog_one_hint')
      : (pg.eta.length === n ? (P.loop ? t('prog_total_loop', secs(go + pg.eta[0])) : t('prog_total', secs(go))) + '. ' : '') + t('prog_blind_s');
    errEl.textContent = !r && P.err ? perr(P.err) : '';
    errEl.style.display = errEl.textContent ? '' : 'none';
    howEl.style.display = pg.adv ? 'none' : '';
    advBox.style.display = pg.adv ? '' : 'none';
    ptsBox.style.display = pg.adv ? 'none' : '';
    if (pg.adv) {
      const pos = S().pos || [0, 0], cal = S().cal || [0, 0], M = S().motion || {};
      advPos.textContent = t('prog_pos_now', deg(pos[0]), deg(pos[1]));
      advSpeeds.textContent = t('prog_speeds', cal[0], cal[1], M.taught || 0);
      if (!pg.busy) idleIn.checked = !!M.idle;
      return;
    }
    ptsBox.replaceChildren(...pg.pts.flatMap(([pan, tilt, sp, ac, sm, hd, tm = 0], i) => {
      const road = many ? pg.eta[i] : undefined, first = i === 0;
      const pause = hd > 0 ? t('prog_pause', hd) : t('prog_pause0');
      const sub = !many ? t('prog_place_name') : first ? t('prog_start_name') + (P.loop && road ? ' · ' + t('prog_back', secs(road)) : '') + ' · ' + pause
        : (road ? t('prog_road', secs(road)) + ' · ' : '') + pause;
      const row = h('div', { class: 'pt' + (r && P.bank === pg.bank && P.step === i ? ' run' : '') + (pg.edit === i ? ' ed' : '') },
        h('b', {}, String(i + 1)), h('div', { class: 'grow' }, h('div', {}, `≈ ${deg(pan)} · ${deg(tilt)}`), h('div', { class: 'sub' }, sub)),
        h('button', { title: t(first && many ? 'prog_first' : 'prog_go'), disabled: r, onclick: () => runOp({ bank: pg.bank, step: i, only: 1 }) }, '▶'),
        h('button', { title: t('prog_edit_t'), class: pg.edit === i ? 'on' : '', onclick: () => { pg.edit = pg.edit === i ? -1 : i; drawProg(); } }, '✎'),
        h('button', { title: t('prog_del'), onclick: () => { pg.edit = -1; pointOp('del', i); } }, '✕'));
      if (pg.edit !== i) return [row];
      const set = (k, v) => pointOp('set', i, { [k]: v });
      // час переїзду: «≈» — його порахував міст зі швидкості; заданий руками — без «≈» (швидкість тоді підбирає міст)
      const timeRow = road === undefined ? [] : [stepRow(t(first ? 'prog_time0_l' : 'prog_time_l'), (tm > 0 ? '' : '≈ ') + secs(tm > 0 ? tm : road) + ' ' + t('sec'),
        (d) => set('time', clamp((Math.floor((tm > 0 ? tm : road) * 2) + d) / 2, 0.5, 600)))];
      const ed = h('div', { class: 'ped' }, ...timeRow,
        stepRow(t('prog_speed_l'), sp + ' %', (d) => pointOp('set', i, { speed: clamp(sp + d * 10, 10, 100), time: 0 })),
        stepRow(t('prog_accel_l'), ac + ' ' + t('sec'), (d) => set('accel', clamp(Math.round((ac + d * 0.5) * 10) / 10, 0, 10))),
        stepRow(t('prog_smooth_l'), sm + ' %', (d) => set('smooth', clamp(sm + d * 10, 0, 100))),
        stepRow(t('prog_hold_l'), hd + ' ' + t('sec'), (d) => set('hold', clamp(Math.round((hd + d * 0.5) * 10) / 10, 0, 600))),
        h('div', { class: 'actions' }, h('button', { style: 'flex:1', onclick: () => pointOp('here', i) }, t('prog_here')),
          h('button', { disabled: i === 0, onclick: () => { pg.edit = i - 1; pointOp('up', i); } }, '↑'),
          h('button', { disabled: i === pg.pts.length - 1, onclick: () => { pg.edit = i + 1; pointOp('down', i); } }, '↓'),
          h('button', { class: 'primary', onclick: () => { pg.edit = -1; drawProg(); } }, t('prog_done'))));
      return [row, ed];
    }));
  }
  // ряд банків — завжди під рядком модуля: банк із програмою — пуск одним натисканням (повторно — стоп), порожній — запис
  const barBanks = Array.from({ length: 10 }, (_, i) => bankCell(i, (b) => {
    const P = prog();
    if (run() && P.bank === b) stopRun();
    else if ((P.banks || [])[b]) runOp({ bank: b });
    else openBank(b);
  }));
  barBanks.forEach((x, i) => { x.b.title = t('prog_bar_h'); menuOn(x.b, () => progMenu(i)); });
  const barLoop = h('button', { class: 'chip', title: t('prog_loop'), onclick: () => setLoop(!prog().loop) }, '⟳');
  const bankBar = h('div', { class: 'banks bar' }, h('span', { class: 'lab' }, t('prog_bar')), barBanks.map((x) => x.b), barLoop);
  draws.push(() => {
    const P = prog(), r = run();
    barBanks.forEach((x, i) => x.paint(false, (P.banks || [])[i] || 0, r && P.bank === i, P.step));
    barLoop.classList.toggle('on', !!P.loop);
    progB.classList.toggle('on', pg.open);
    const pos = S().pos;
    posEl.textContent = posEl.title = r ? runText(P) : pg.open && pos ? `≈ ${deg(pos[0])} · ${deg(pos[1])}` : '';
    posEl.parentElement?.classList.toggle('says', !!posEl.textContent);
    // програма щойно зупинилась сама (голова не доїхала або не відповідає) — сказати одразу, а не лише в панелі
    if (st.s) { if (pg.err !== null && P.err && P.err !== pg.err) toast(perr(P.err), true, 7000); pg.err = P.err || ''; }
    if (pg.open) drawProg();
  });
  progB.addEventListener('click', () => pg.onToggle(!pg.open));
  loadPts(0);
  const progKeys = { open: () => pg.open, add: () => { if (!run()) pointOp('add'); } };

  const lineDot = h('span', { class: 'dot' });
  const lineT = h('div', { class: 'lt' }), lineS = h('div', { class: 'sub' });
  draws.push(() => {
    const s = st.s;
    lineDot.className = 'dot ' + (s && s.ready ? 'ok' : s && s.present ? 'warn' : '');
    lineT.textContent = !s ? (st.err ? errText(st.err) : t('ptz_loading')) : s.present ? (s.ready ? t('ptz_ready') : t('ptz_found')) : t('ptz_absent');
    lineS.textContent = s ? `${protoName(s)} · TX ${s.tx.ok} ✓ · ${s.tx.noack} ${t('ptz_noack')} · ${s.tx.fail} ✗` : '';
  });
  const lineEl = (onRadio) => h('section', { class: 'card ptzline' }, h('div', { class: 'lrow' }, lineDot, h('div', { class: 'grow' }, lineT, lineS), h('button', { onclick: onRadio }, t('ptz_radio_btn'))), bankBar);
  const keys = { move: keyMove, release: () => release(), stop: stopAll };
  return { statusEl, controlEl, radioEl, packetsEl, lineEl, keys, progPanel, pg, progKeys };
}

// Схема підключення радіомодуля — карткою (лише в «Довідці», вигляд однаковий)
function wiringBlock(id) {
  const tb = h('tbody', {}, WIRES.map(([a, b], i) => h('tr', { class: i === WIRES.length - 1 ? 'opt' : '' }, h('td', {}, a), h('td', {}, '→'), h('td', {}, b))));
  return h('section', { class: 'card wiringcard', id },
    h('h2', {}, t('ptz_wiring')),
    h('div', { class: 'sub', style: 'margin-bottom:8px' }, t('ptz_wiring_p')),
    h('img', { src: 'wiring-nrf24.svg', alt: t('ptz_wiring'), class: 'wiring' }),
    h('table', { class: 'wires' }, h('thead', {}, h('tr', {}, h('th', {}, t('w_board')), h('th', {}), h('th', {}, t('w_module')))), tb),
    h('ul', { class: 'wnotes' }, ['w0', 'w1', 'w2', 'w3', 'w4', 'w5', 'w6'].map((x) => h('li', {}, t(x)))));
}

// ---------- довідка ----------
function helpPage() {
  const box = h('div', { class: 'help' });
  for (const s of HELP[lang()] || HELP.uk) {
    box.append(h('h2', {}, s.h));
    s.p.forEach((x) => box.append(h('p', {}, x)));
  }
  box.append(wiringBlock('wiring'));
  box.append(h('h2', {}, t('h_compat')), h('p', {}, t('h_compat_p')));
  const tb = h('tbody');
  COMPAT.forEach((c) => tb.append(h('tr', {}, h('td', {}, c.name), h('td', {}, h('span', { class: 'compat ' + c.status }, t('c_' + c.status))), h('td', {}, tr(c.note)))));
  box.append(h('table', {}, h('thead', {}, h('tr', {}, h('th', {}, t('k_camera')), h('th', {}, t('k_compat')), h('th', {}, t('notes')))), tb), h('p', { class: 'sub' }, tr(COMPAT_NONE)));
  box.append(h('h2', {}, t('h_params')), h('p', {}, t('h_params_p')));
  for (const s of SECTIONS) {
    if (!s.cards) continue;
    const rows = h('tbody');
    for (const c of s.cards) for (const k of [...(c.keys || []), ...(c.grid || [])]) {
      const p = PARAM_BY_KEY.get(k);
      const marks = [p.readonly ? t('m_ro') : '', p.inferred ? t('m_inf') : '', p.action ? t('m_btn') : ''].filter(Boolean).join(', ');
      rows.append(h('tr', {}, h('td', {}, h('code', {}, k)), h('td', {}, tr(p.name), marks ? h('div', { class: 'sub' }, marks) : null), h('td', {}, tr(p.d) || '')));
    }
    box.append(h('h3', { style: 'margin:18px 0 6px;font-size:15px' }, tr(s.name)), h('table', {}, rows));
  }
  return box;
}

// ---------------------------------------------------------------------------------------------
// Збирання інтерфейсу. Мову можна змінити будь-коли — тоді все перебудовується.
export function mountApp(root, { bridge, cam, prefs, native }) {
  const log = [];
  const addLog = (s) => { log.push(`${new Date().toLocaleTimeString()}  ${s}`); if (log.length > 300) log.shift(); };
  const ctx = {
    adv: !!prefs.get('adv'),
    tools: 0,
    camOk: () => bridge.online && (bridge.info || {}).ble === 'connected',
    powerDialog: () => powerDialog(),
    leave: [],
    go: (id, anchor) => { select(id); if (anchor) setTimeout(() => { const el = document.getElementById(anchor); if (el) el.scrollIntoView({ block: 'start' }); }, 60); },
    onLeave(fn) { this.leave.push(fn); },
    settingsDialog: (first) => settingsDialog(first),
    unitDialog: () => unitDialog(unit, ups),
  };
  const unit = ctx.unit = new Unit(bridge, () => REFRESH());
  const updater = new Updater(bridge, unit, () => REFRESH());
  setLang(prefs.get('lang') || 'uk');
  let ups = [];
  let current = prefs.get('tab') || 'dash';
  if (!SECTIONS.some((s) => s.id === current)) current = 'dash';
  let E = {};          // елементи каркаса поточної мови

  function build() {
    document.title = 'BMPCC Control';
    const dot = h('span', { class: 'dot' });
    const t1 = mq('div', 't1'), t2 = mq('div', 't2');
    const tc = h('div', { class: 'tc off' }, '--:--:--:--');
    const batt = h('div', { class: 'batt', title: t('k_power') });
    const fz = h('button', { class: 'fzchip', hidden: true, onclick: () => ctx.unitDialog() }, h('i'), h('b', {}, 'FZ-1'), h('span'));
    const rec = h('button', { class: 'rec', onclick: safe(async () => { await cam.record(!cam.recording); }) }, '● REC');
    const langB = h('button', { class: 'langbtn', title: 'Мова · Язык · Language', onclick: () => changeLang(LANGS[(LANGS.indexOf(lang()) + 1) % LANGS.length]) }, t('lang_code'));
    const pwr = h('button', { class: 'iconbtn', title: t('power'), onclick: () => powerDialog() }, icon('power'));
    const cfg = h('button', { class: 'iconbtn', title: t('conn_title'), onclick: () => settingsDialog() }, icon('system'));
    const thumb = h('img', { class: 'camthumb', alt: '' });                 // мініатюра підключеної камери (малюнок моделі)
    thumb.addEventListener('error', () => { thumb.style.display = 'none'; });
    const top = h('header', { class: 'top' }, h('div', { class: 'conn' }, dot, thumb, h('div', { class: 'titles' }, t1, t2)), fz, batt, tc, rec, langB, pwr, cfg);
    const banner = h('div', { class: 'banner', style: 'display:none' });
    const side = h('nav', { class: 'side' });
    const bottom = h('nav', { class: 'bottom' });
    const main = h('main');
    const navEls = new Map();
    for (const s of SECTIONS) {
      if (s.id === 'help') side.append(h('div', { class: 'navsep' }));
      const el = h('button', { class: 'navi', onclick: () => select(s.id) }, icon(s.icon), h('span', { class: 'lbl' }, tr(s.name)));
      navEls.set(s.id, [el]);
      side.append(el);
    }
    for (const id of BOTTOM_IDS) {
      const s = SECTIONS.find((x) => x.id === id);
      const el = h('button', { class: 'navi', onclick: () => select(id) }, icon(s.icon, 22), h('span', { class: 'lbl' }, tr(s.name)));
      navEls.get(id).push(el);
      bottom.append(el);
    }
    const moreB = h('button', { class: 'navi', onclick: moreSheet }, icon('more', 22), h('span', { class: 'lbl' }, t('more')));
    bottom.append(moreB);
    root.replaceChildren(top, banner, side, main, bottom);
    E = { dot, t1, t2, tc, batt, rec, pwr, banner, main, navEls, moreB, thumb, fz };
  }

  function changeLang(l) {
    setLang(l);
    prefs.set('lang', lang());
    build();
    select(current);
  }

  function moreSheet() {
    const list = h('div', { style: 'display:flex;flex-direction:column;gap:4px' });
    const m = modal(t('more'), list, (close) => [h('button', { onclick: close }, t('close'))]);
    SECTIONS.filter((s) => !BOTTOM_IDS.includes(s.id)).forEach((s) => list.append(h('button', {
      class: 'navi' + (s.id === current ? ' active' : ''), style: 'height:48px', onclick: () => { m.remove(); select(s.id); },
    }, icon(s.icon), h('span', { class: 'lbl' }, tr(s.name)))));
  }

  function select(id) {
    ctx.leave.splice(0).forEach((fn) => { try { fn(); } catch (e) { console.error(e); } });   // таймери попереднього розділу
    current = id;
    prefs.set('tab', id);
    E.navEls.forEach((els, k) => els.forEach((el) => el.classList.toggle('active', k === id)));
    E.moreB.classList.toggle('active', !BOTTOM_IDS.includes(id));
    ups = [];
    const sec = SECTIONS.find((s) => s.id === id);
    const headRow = h('div', { class: 'page-h' }, h('h1', {}, tr(sec.name)), h('span', { class: 'sp' }));
    let body;
    if (id === 'dash') body = dashPage(cam, bridge, ups, ctx);
    else if (id === 'help') body = helpPage();
    else {
      const adv = h('input', { type: 'checkbox', checked: ctx.adv });
      adv.addEventListener('change', () => { ctx.adv = adv.checked; prefs.set('adv', ctx.adv); REFRESH(); });
      headRow.append(h('label', { class: 'chipt', title: t('adv_hint') }, h('span', { class: 'switch' }, adv, h('span')), t('adv')));
      body = h('div', { class: 'cards' });
      if (sec.ptz) {
        headRow.classList.add('ptz-h');   // телефон боком: заголовок ховається, висота — пульту
        // Усе в одному вікні без прокрутки (побажання: «в веб интерфейсе тоже все должно вмещаться без скроллинга»):
        // ліворуч — голова (джойстик за висотою вікна), праворуч — плитки експозиції, фокус, рядок модуля; радіо, пакети,
        // сканер і PTZ через камеру — у вікні «Радіо…» (у робочому екрані лише те, чим керують)
        const d = dashPage(cam, bridge, ups, ctx, { parts: true });
        const p = ptzCards(bridge, prefs, ctx);
        const camCards = h('div', { class: 'cards' });
        sectionCards(cam, sec, ups, ctx, camCards);
        const openRadio = () => modal(t('ptz_radio_win'), h('div', { class: 'mstack' }, p.statusEl, p.radioEl, p.packetsEl, ...camCards.children),
          (close) => [h('button', { onclick: close }, t('close'))]);
        // телефон: вкладки «Голова / Камера» (обидві колонки в один екран не вміщаються)
        const side = h('div', { class: 'ptzside' }, d.tiles, d.cards[0]);
        const grid = h('div', { class: 'ptzgrid' }, p.controlEl, side, p.progPanel, p.lineEl(openRadio));
        // вкладки телефона: 0 — голова (+ модуль і банки), 1 — камера, 2 — програма (на широкому екрані — кнопка «Програма»)
        const setTab = (i) => {
          grid.classList.toggle('show-cam', i === 1); grid.classList.toggle('show-prog', i === 2);
          prefs.set('ptzTab', i); tabB.forEach((b, j) => b.classList.toggle('on', j === i));
        };
        const tabB = [t('ptz_tab_head'), t('ptz_tab_cam'), t('ptz_tab_prog')].map((l, i) => h('button', { onclick: () => { setTab(i); p.pg.open = i === 2; grid.classList.toggle('prog-open', p.pg.open); } }, l));
        p.pg.onToggle = (on) => { p.pg.open = on; grid.classList.toggle('prog-open', on); if (window.innerWidth <= 980) setTab(on ? 2 : 0); };
        const t0 = [0, 1, 2].includes(prefs.get('ptzTab')) ? prefs.get('ptzTab') : 0;
        setTab(t0); if (t0 === 2) p.pg.onToggle(true);
        // вікно стало вузьким (планшет повернули), а програма відкрита — це вкладка «Програма»
        const narrow = matchMedia('(max-width: 980px)'), turned = () => { if (narrow.matches && p.pg.open) setTab(2); };
        narrow.addEventListener('change', turned); ctx.onLeave(() => narrow.removeEventListener('change', turned));
        body = h('div', {}, h('div', { class: 'seg ptztabs' }, tabB), grid);
        // Клавіатура (як у програмах): клацнули блок або Tab — він виділений рамкою й керується стрілками.
        // Голова — стрілки (діагоналі теж); фокус — ↑↓ точно, Shift — грубо; налаштування — ↑↓ плитка, ←→ значення.
        // Пробіл / Esc — стоп голови, F — автофокус, W — автобаланс, I — авто-діафрагма, R — запис.
        const blocks = { head: p.controlEl, focus: d.cards[0], quick: d.tiles };
        const tiles = [...d.tiles.children];
        let act = 'head', qSel = 0;
        const paintBlocks = () => {
          Object.entries(blocks).forEach(([id, el]) => el.classList.toggle('blk-on', id === act));
          tiles.forEach((tl, i) => tl.classList.toggle('tile-sel', act === 'quick' && i === qSel));
        };
        Object.entries(blocks).forEach(([id, el]) => el.addEventListener('pointerdown', () => { if (act !== id) dropKeys(); act = id; paintBlocks(); }, true));
        paintBlocks();
        const held = new Set();
        const dropKeys = () => { if (held.size) { held.clear(); p.keys.release(); } };   // відпускання клавіш уже не прийде
        const headVec = () => {
          const x = (held.has('arrowright') ? 1 : 0) - (held.has('arrowleft') ? 1 : 0), y = (held.has('arrowdown') ? 1 : 0) - (held.has('arrowup') ? 1 : 0);
          if (!x && !y) p.keys.release(); else { const m = Math.hypot(x, y); p.keys.move(x / m, y / m); }
        };
        const isArrow = (k) => k.startsWith('arrow');
        const onDown = (e) => {
          if (e.metaKey) dropKeys();                          // на Mac із затиснутим ⌘ keyup стрілок не приходить
          if (e.target && ['INPUT', 'SELECT', 'TEXTAREA'].includes(e.target.tagName) && !(e.target.type === 'range' && (e.key === ' ' || e.key === 'Escape'))) return;
          if (e.metaKey || e.ctrlKey || e.altKey || document.querySelector('.modal')) return;
          const k = e.key.toLowerCase();
          const fire = (fn) => { e.preventDefault(); e.stopImmediatePropagation(); Promise.resolve(fn()).catch((err) => toast(errText(err), true)); };
          if (k === ' ' || k === 'escape') return fire(() => { held.clear(); p.keys.stop(); });
          if (k === 'tab') return fire(() => { dropKeys(); act = { head: 'focus', focus: 'quick', quick: 'head' }[act]; paintBlocks(); });
          if (k === 'enter' && p.progKeys.open()) return fire(() => p.progKeys.add());
          if (k === 'f' || k === 'а') return fire(() => cam.trigger(0, 1).then(() => toast(t('af_sent'))));
          if (k === 'w' || k === 'ц') return fire(() => cam.trigger(1, 3).then(() => toast(t('sent'))));
          if (k === 'i' || k === 'ш') return fire(() => cam.trigger(0, 5).then(() => toast(t('auto_iris_sent'))));
          if (!isArrow(k)) return;
          if (act === 'head') return fire(() => { if (e.repeat && held.has(k)) return; held.add(k); headVec(); });
          if (act === 'focus') return fire(() => cam.offset(0, 0, [(k === 'arrowup' || k === 'arrowright' ? 1 : -1) * (e.shiftKey ? 0.03 : 0.005)]));
          if (act === 'quick') return fire(() => {
            if (k === 'arrowup' || k === 'arrowdown') { qSel = (qSel + (k === 'arrowdown' ? 1 : tiles.length - 1)) % tiles.length; paintBlocks(); return; }
            const bs = tiles[qSel].querySelectorAll('.tile-f button');
            const b = bs[k === 'arrowleft' ? 0 : 1];
            if (b && !b.disabled && b._step) b._step();
          });
        };
        // відпускання стрілки, якою вели голову, враховуємо завжди — навіть якщо активним уже став інший блок
        const onUp = (e) => { const k = e.key.toLowerCase(); if (isArrow(k) && held.delete(k)) { e.stopImmediatePropagation(); headVec(); } };
        const onBlur = () => dropKeys();                      // вікно втратило фокус — не «залипати»
        document.addEventListener('keydown', onDown, true);
        document.addEventListener('keyup', onUp, true);
        window.addEventListener('blur', onBlur);
        ctx.onLeave(() => { document.removeEventListener('keydown', onDown, true); document.removeEventListener('keyup', onUp, true); window.removeEventListener('blur', onBlur); });
        headRow.append(h('span', { class: 'keyhint' }, t('keys_hint_web')));
        p.pg.onToggle(p.pg.open);
        headRow.querySelector('.chipt')?.remove();          // «Експерт» тут нічого не додає
      } else {
        if (sec.bridge) body.append(bridgeCard(bridge, ups, ctx), updateCard(updater, ups, (f) => ctx.onLeave(f)), unitCard(unit, ups), statusCard(cam, bridge, ups, ctx, false));
        sectionCards(cam, sec, ups, ctx, body);
        if (sec.other) otherCards(cam, bridge, ups, log, body);
        const quiet = sec.cards.every((c) => (c.keys || c.grid).every((k) => SILENT.has(Number(k.split('.')[0]))));     // «Монітор», «Звук», «Колір»
        body = h('div', {}, h('div', { class: 'sub', style: 'margin:-6px 0 14px' }, t(quiet ? 'silent_page' : 'page_hint')), body);
      }
    }
    E.main.replaceChildren(headRow, body);
    E.main.scrollTop = 0;
    refresh();
    requestAnimationFrame(() => mqAll(E.main));
  }

  let raf = 0;
  function refresh() { cancelAnimationFrame(raf); raf = requestAnimationFrame(() => { ups.forEach((u) => u()); header(); }); }
  REFRESH = refresh;

  function header() {
    const i = bridge.info || {};
    const hst = host(bridge.base) || t('addr_unset');
    const camOk = ctx.camOk();
    const pw = power(cam);
    const pwKey = pw ? (pw.mains ? 'm' : 'b') + pw.text : '';
    if (E.batt.dataset.k !== pwKey) {
      E.batt.dataset.k = pwKey;
      E.batt.replaceChildren(...(pw ? [pw.mains ? '🔌 ' : '🔋 ', h('span', { class: 'pw-full' }, pw.text), h('span', { class: 'pw-short' }, pw.short)] : []));
      E.batt.title = pw ? `${t('k_power')}: ${pw.text}` : t('k_power');
    }
    E.batt.classList.toggle('low', !!(pw && !pw.mains && pw.percent <= 20));
    E.fz.hidden = !unit.on;
    if (unit.on) { const bad = unit.trouble; E.fz.lastChild.textContent = unit.modeText; E.fz.classList.toggle('warn', !!bad); E.fz.title = bad || t('fz_top_h'); }
    E.dot.className = 'dot ' + (camOk ? 'ok' : bridge.online ? 'warn' : '');
    const thumbSrc = camOk && LIM.id && LIM.id !== 'generic' ? `${bridge.base}/cams/${LIM.id}.png` : '';
    if (E.thumb.dataset.src !== thumbSrc) { E.thumb.dataset.src = thumbSrc; E.thumb.style.display = thumbSrc ? 'block' : 'none'; if (thumbSrc) E.thumb.src = thumbSrc; }
    mqSet(E.t1, bridge.online ? (i.model || i.camera || t('camera')) : t('no_bridge'));
    const bname = i.name ? `${i.name}.local (${i.ip || hst})` : hst;
    mqSet(E.t2, bridge.online ? t('bridge_cam', bname, t('ble_' + (i.ble || 'idle'))) + (bridge.failures ? ' · ' + t('slow_link') : '') : hst);
    const code = i.tc ? decodeTimecode(i.tc) : null;    // Pocket 4K шле ff0800ff = «таймкоду немає» — тоді не показуємо
    const on = cam.recording;
    E.tc.textContent = code || (on ? `REC ${mmss(cam.recordingSeconds)}` : '--:--:--:--');
    E.tc.classList.toggle('off', !code && !on);
    E.rec.classList.toggle('on', on);
    E.rec.textContent = on ? t('stop') : t('rec');
    E.rec.disabled = !camOk;
    E.pwr.disabled = !camOk;
    let msg = '', bad = false;
    if (!bridge.online && bridge.finding) msg = t('b_finding', t(bridge.finding, ...(bridge.findingArgs || [])));
    else if (!bridge.base) msg = t('b_nobase');
    else if (!bridge.online) { msg = t('b_offline', hst); bad = true; }
    else if (i.ble === 'waiting_pin') msg = t('b_pin');
    else if (i.ble !== 'connected' && String(i.error || '').startsWith('Pairing failed')) msg = t('b_pin_bad');
    else if (i.ble !== 'connected' && String(i.error || '').startsWith('Camera sends no data')) msg = t('b_again');      // міст помітив, що камера мовчить, і лагодить зв’язок сам
    else if (i.ble !== 'connected') msg = t('b_nocam', t('ble_' + (i.ble || 'idle')));
    const pin = bridge.online && i.ble === 'waiting_pin';
    const key = `${bad}|${pin}|${msg}`;
    if (E.banner.dataset.key === key) return;            // header() викликається щосекунди й частіше: кнопку під пальцем не перемальовуємо
    E.banner.dataset.key = key;
    E.banner.style.display = msg ? '' : 'none';
    E.banner.replaceChildren(h('span', {}, msg), ...(pin ? [h('button', { class: 'primary', onclick: pinDialog }, t('pin_go'))] : []));
    E.banner.className = 'banner' + (bad ? ' bad' : '');
  }

  // Камера показала PIN: 6 цифр можна ввести й тут, а не лише на екрані моста
  function pinDialog() {
    const inp = h('input', { type: 'text', inputmode: 'numeric', maxlength: '6', autocomplete: 'off', style: 'width:100%;font-size:24px;letter-spacing:6px' });
    const send = safe(async () => { if (!/^\d{6}$/.test(inp.value)) return; await bridge.submitPin(inp.value); m.remove(); toast(t('pin_sent')); });
    const ok = h('button', { class: 'primary', disabled: true, onclick: send }, t('pin_ok'));
    inp.addEventListener('input', () => { inp.value = inp.value.replace(/\D/g, '').slice(0, 6); ok.disabled = inp.value.length !== 6; });
    inp.addEventListener('keydown', (e) => { if (e.key === 'Enter') send(); });
    const m = modal(t('pin_title'), h('div', {}, h('p', { class: 'sub' }, t('pin_note')), inp), (close) => [h('button', { onclick: close }, t('cancel')), ok]);
    inp.focus();
  }

  function powerDialog() {
    modal(t('power'), h('p', { class: 'sub' }, t('power_text')), (close) => [
      h('button', { onclick: close }, t('cancel')),
      h('button', { onclick: safe(async () => { await bridge.power(true); close(); toast(t('power_sent')); }) }, t('on')),
      h('button', { class: 'danger', onclick: safe(async () => { await bridge.power(false); close(); toast(t('power_sent')); }) }, t('off')),
    ]);
  }

  function settingsDialog(firstRun = false) {
    const addr = h('input', { type: 'text', value: host(bridge.base), placeholder: 'bmpcc.local · 192.168.1.50', style: 'width:100%', spellcheck: 'false' });
    const status = h('div', { class: 'sub', style: 'min-height:20px;margin-top:8px' }, firstRun ? t('b_nobase') : '');
    const abort = { aborted: false };
    const find = h('button', {
      onclick: safe(async () => {
        abort.aborted = false;
        status.textContent = t('searching');
        const r = await autoFind({ hints: [prefs.get('host'), addr.value].filter(Boolean), native, signal: abort, onStatus: (s, ...a) => { status.textContent = t('b_finding', t(s, ...a)); } });
        if (r) { addr.value = host(r.base); status.textContent = t('found', addr.value, r.info.model || r.info.camera || t('cam_none')); }
        else status.textContent = t('f_none');
      }),
    }, t('find'));
    const langSeg = h('div', { class: 'seg' }, LANGS.map((l) => h('button', { class: l === lang() ? 'on' : '', onclick: () => { m.remove(); changeLang(l); settingsDialog(); } }, t('lang_name_' + l))));
    const m = modal(t('conn_title'), h('div', {},
      h('label', { class: 'sub' }, t('addr')), addr, status,
      h('div', { class: 'actions' }, find),
      h('p', { class: 'sub' }, t('conn_hint')),
      h('div', { class: 'f' }, h('div', { class: 'lab' }, t('language')), h('div', { class: 'ctl' }, langSeg))),
    (close) => [
      h('button', { onclick: () => { abort.aborted = true; close(); } }, t('close')),
      h('button', {
        class: 'primary',
        onclick: () => {
          const b = normalizeBase(addr.value);
          if (!b) { status.textContent = t('addr_need'); return; }
          abort.aborted = true;
          prefs.set('host', b);
          bridge.setBase(b);
          close();
        },
      }, t('connect')),
    ]);
  }

  // ---- події (один раз; працюють з поточними E/ups) ----
  cam.on('change', (keys) => {
    if (keys) for (const k of keys) {
      const d = cam.decoded.get(k);
      if (d && !k.startsWith('9.')) addLog(`${k} = ${Array.isArray(d.values) ? d.values.join(', ') : d.values}`);
    }
    refresh();
  });
  bridge.on('info', () => refresh());
  bridge.on('finding', refresh);
  bridge.on('online', (v) => { addLog(v ? t('log_online') : t('log_offline')); refresh(); });
  bridge.on('error', (m) => { toast(errText(m), true); addLog('! ' + errText(m)); });
  bridge.on('sent', (b) => addLog('→ ' + toHex(b)));
  setInterval(() => { if (!document.hidden) refresh(); }, 1000);
  // повільна відповідь не накопичує однакових запитів (вони займали всі з’єднання браузера, і «стоп» голови чекав)
  const single = (fn) => { let busy = false; return async () => { if (busy) return; busy = true; try { await fn(); } finally { busy = false; } }; };
  const loadLimits = single(async () => {
    if (!bridge.online) return;
    try { const L = await bridge.limits(); const changed = L.rev !== LIM.rev || L.model !== LIM.model; Object.assign(LIM, L); if (changed) REFRESH(); } catch { /* стара прошивка — межі за замовчуванням */ }
  });
  loadLimits();
  setInterval(() => { if (!document.hidden) loadLimits(); }, 5000);
  const loadCx = single(async () => { if (!bridge.online) return; try { Object.assign(CX, await bridge.camx()); REFRESH(); } catch { /* стара прошивка */ } });
  loadCx();
  setInterval(() => { if (!document.hidden) loadCx(); }, 2000);
  bridge.on('online', (v) => { if (v) loadLimits(); });
  bridge.on('reset', () => setTimeout(() => { loadLimits(); loadCx(); if (updater.ver) updater.refresh(); }, 0));   // нова сесія камери чи перезапуск моста: усе прочитане — старе
  window.addEventListener('resize', () => mqAll(document));

  // гарячі клавіші
  document.addEventListener('keydown', (e) => {
    if (e.target && ['INPUT', 'SELECT', 'TEXTAREA'].includes(e.target.tagName)) return;
    if (e.metaKey || e.ctrlKey || e.altKey || document.querySelector('.modal')) return;
    const k = e.key.toLowerCase();
    const act = {
      r: () => cam.record(!cam.recording), 'к': () => cam.record(!cam.recording),
      a: () => cam.trigger(0, 1), 'ф': () => cam.trigger(0, 1),
      arrowleft: () => cam.offset(0, 0, [-0.02]),
      arrowright: () => cam.offset(0, 0, [0.02]),
      arrowup: () => irisStep(cam, -1),
      arrowdown: () => irisStep(cam, 1),
      '[': () => { const v = cam.val(1, 14); if (v) cam.set(1, 14, [listStep(isoList(), v[0], -1)]); },
      ']': () => { const v = cam.val(1, 14); if (v) cam.set(1, 14, [listStep(isoList(), v[0], 1)]); },
    }[k];
    if (act) { e.preventDefault(); Promise.resolve(act()).catch((err) => toast(errText(err), true)); }
  });

  build();
  select(current);
  if (!bridge.base) setTimeout(() => settingsDialog(true), 300);
  return { select, settingsDialog, changeLang };
}
