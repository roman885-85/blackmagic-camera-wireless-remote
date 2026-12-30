// Блок FZ-1 (зум і фокус моторами) і оновлення прошивок: стан блока, його налаштування (зберігає сам блок), качельки, картка
// «Оновлення». Те саме, що в програмах: ui/Fz.kt, ui/Update.kt, core/Updates.kt.
import { t, errText, S } from './i18n.js';
import { h, toast, modal, fRow } from './ui.js';

const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const pause = (ms) => new Promise((r) => setTimeout(r, ms));
/** Код помилки моста — словами: [head] + код, інакше як є. */
const say = (head, e) => { const m = (e && e.message) || String(e); return S[head + m] ? t(head + m) : errText(m); };

// ---------------------------------------------------------------- стан блока
/** Відхилення качельки → швидкість: біля центра — повільно й точно, на краю — вся. */
export const lensCurve = (x) => { const a = Math.abs(x); return a <= 0.04 ? 0 : Math.sign(x) * ((Math.min(a, 1) - 0.04) / 0.96) ** 1.8; };
// розгін від нуля до найбільшої швидкості, с, — ступені плавності 0…10 блока; 0 — лише прискорення
const SMOOTH = [0, 0.4, 0.5, 0.65, 0.8, 1, 1.3, 1.7, 2.2, 3, 4];

export class Unit {
  constructor(bridge, changed) {
    this.b = bridge; this.changed = changed;
    this.d = null; this.at = 0; this.silent = false;      // silent — прошивка моста без /api/fz
    this.was = null;                                      // що вже сказали: 0 — блока немає, 1–3 — режим, 9 — чекає прошивку
    this.want = new Map(); this.sending = false;
    bridge.on('online', (v) => { if (v) this.silent = false; });
    bridge.on('reset', () => { this.at = 0; this.silent = false; });      // міст перезапустився — може, вже з новою прошивкою
    setInterval(() => { if (!document.hidden && bridge.online && !this.silent && Date.now() - this.at > 3600) this.ask(); }, 1000);
  }
  async ask() {
    if (this.asking) return;
    this.asking = true; this.at = Date.now();
    try { this.note(await this.b.fz()); } catch (e) { if (e.message === 'old_bridge') this.silent = true; } finally { this.asking = false; }
  }
  /** Стан блока з /api/fz чи з /api/ptz (там той самий розділ fz). */
  note(d) {
    if (!d) return;
    this.d = d; this.at = Date.now();
    const now = !this.on ? 0 : this.loader ? 9 : this.fw ? this.mode + 1 : null;       // щойно знайшли — режим ще в дорозі
    if (now !== null && now !== this.was) {
      const first = this.was === null; this.was = now;
      if (now === 0) { if (!first) toast(t('fz_lost'), true); }
      else toast(t('fz_said', this.modeText), now === 9);
    }
    this.changed();
  }
  /** Блок на зв’язку. */
  get on() { return !!(this.b.online && this.d && this.d.present); }
  get info() { return (this.d && this.d.info) || {}; }
  /** Чекає прошивку (завантажувач): кільцями не керує. */
  get loader() { return !!(this.on && 'boot' in this.d); }
  get fw() { return Number(this.info.fw ?? (this.d && this.d.fw) ?? 0); }
  get version() { return this.info.ver || ''; }
  /** Чи крутить блок це кільце: 0 — зум, 1 — фокус. */
  axis(i) { const a = this.d && this.d.axes; return !Array.isArray(a) || a[i] !== false; }
  /** 0 — фокус і зум, 1 — лише фокус, 2 — лише зум. */
  get mode() { return this.axis(0) && this.axis(1) ? 0 : this.axis(1) ? 1 : 2; }
  get modeText() { return this.loader ? t('fz_loader') : t('fz_mode_' + this.mode); }
  /** Щось заважає роботі — на це треба глянути. */
  get trouble() {
    const d = this.d;
    if (!this.on || d.age == null) return '';
    if (this.loader) return t('fz_loader');
    if (!d.vinOk) return t('fz_novin');
    if (d.drv && d.drv.some((ok, i) => ok !== true && this.axis(i))) return t('fz_drv');
    return d.locked ? t('fz_locked') : !d.trusted ? t('fz_check') : '';
  }
  /** Де стоять кільця — рядком; вісь, вимкнену режимом, не згадуємо. */
  get line() {
    const pct = (v) => (v == null ? t('fz_nolim') : Math.round(v * 100) + ' %');
    return ['FZ-1', this.axis(0) && t('fz_st_z', pct(this.d.zoom)), this.axis(1) && t('fz_st_f', pct(this.d.focus))].filter(Boolean).join(' · ');
  }
  get canSet() { return this.on && this.fw >= 3 && !this.loader; }
  /** Блок уміє реверс моторів (прошивка від 3.1.0, міст від 2.2.14). */
  get canTurn() { return Array.isArray(this.info.reverse); }

  // ---- налаштування: показуємо задане одразу, шлемо не частіше 5 разів/с, чекаємо, поки блок підтвердить
  real(key) {
    const i = this.info;
    switch (key) {
      case 'smoothZoom': return i.smooth && i.smooth[0]; case 'smoothFocus': return i.smooth && i.smooth[1];
      case 'speedZoom': return i.vmax && i.vmax[0]; case 'speedFocus': return i.vmax && i.vmax[1];
      case 'reverseZoom': return this.canTurn ? Number(i.reverse[0]) : null; case 'reverseFocus': return this.canTurn ? Number(i.reverse[1]) : null;
      default: return i[key];
    }
  }
  value(key) {
    const r = this.real(key), w = this.want.get(key);
    return !w || w.v === r || (w.sent && Date.now() - w.at > 6000) ? r : w.v;
  }
  /** Повний хід осі між межами, кроків мотора (0 — межі не задані). */
  span(ax) { return Number((this.info.span || [])[ax] || 0); }
  async set(key, v) {
    this.want.set(key, { v, at: Date.now(), sent: false });
    this.changed();
    if (this.sending) return;
    this.sending = true;
    try {
      for (let calm = 0; ;) {
        const list = [...this.want].filter(([, w]) => !w.sent);
        if (!list.length) {
          if (calm++ < 4) { await pause(170); continue; }
          try { this.note(await this.b.fz()); } catch { /* наступного разу */ }        // блок уже записав — показати його слово
          if ([...this.want.values()].some((w) => !w.sent)) { calm = 0; continue; }      // а поки питали, задали ще
          break;
        }
        calm = 0;
        try {
          await this.b.fz(Object.fromEntries(list.map(([k, w]) => [k, w.v])));
          for (const [k, w] of list) if (this.want.get(k) === w) this.want.set(k, { v: w.v, at: Date.now(), sent: true });
        } catch (e) {
          for (const [k, w] of list) if (this.want.get(k) === w) this.want.delete(k);
          toast(say('fze_', e), true); this.changed();
        }
        await pause(200);
      }
    } finally { this.sending = false; }
  }
}

// ---------------------------------------------------------------- качелька з пружиною
/** Повзунок, що вертається в центр: чим далі відхилили, тим швидше; відпустили — стоп. Справжній input[type=range] — тож пальцем,
 *  мишею й з клавіатури (стрілки — половина швидкості, із Shift — уся) працює однаково. */
export function rocker({ label, left, right, hint, onMove, onEnd }) {
  const el = h('input', { type: 'range', min: -1, max: 1, step: 0.01, value: 0, class: 'rock', 'aria-label': label, title: hint });
  const box = h('div', { class: 'rockbox' }, el, h('span', { class: 'l' }, left), h('span', { class: 'r' }, right));
  let on = false, id = null, watch = 0, raf = 0;
  const tell = () => { const v = lensCurve(Number(el.value)); el.setAttribute('aria-valuetext', v ? `${v < 0 ? left : right} ${Math.round(Math.abs(v) * 100)} %` : t('rock_rest')); return v; };
  const back = () => {                                                       // м’яко в центр; рух уже спинено
    cancelAnimationFrame(raf);
    const v0 = Number(el.value), t0 = performance.now();
    if (matchMedia('(prefers-reduced-motion: reduce)').matches) { el.value = 0; tell(); return; }
    const go = () => { const p = Math.min(1, (performance.now() - t0) / 170); el.value = v0 * (1 - p) ** 2; if (p < 1 && !on) raf = requestAnimationFrame(go); else if (!on) { el.value = 0; tell(); } };
    raf = requestAnimationFrame(go);
  };
  const end = () => {
    if (!on) return;
    on = false; id = null; clearInterval(watch);
    window.removeEventListener('blur', end); window.removeEventListener('pointerup', mine, true); document.removeEventListener('visibilitychange', end);
    onEnd(); back();
  };
  const mine = (e) => { if (e.pointerId === id) { end(); el.blur(); } };           // лише той самий палець; клавіші — знову сторінці
  const begin = () => {
    cancelAnimationFrame(raf); on = true;
    clearInterval(watch); watch = setInterval(() => { if (!el.isConnected || el.disabled || !el.getClientRects().length) end(); }, 100);
    window.addEventListener('blur', end); window.addEventListener('pointerup', mine, true); document.addEventListener('visibilitychange', end);
  };
  el.addEventListener('pointerdown', (e) => { if (el.disabled || e.button > 0 || (on && id !== null)) return; id = e.pointerId; begin(); });
  el.addEventListener('input', () => { if (on) onMove(tell()); else el.value = 0; });
  ['pointerup', 'pointercancel', 'touchend', 'touchcancel', 'change'].forEach((ev) => el.addEventListener(ev, () => { if (id !== null) { end(); el.blur(); } }));
  el.addEventListener('blur', end);
  const DIR = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1, PageDown: -2, PageUp: 2, Home: -2, End: 2 };
  el.addEventListener('keydown', (e) => {
    const d = DIR[e.key];
    if (!d || el.disabled) return;
    e.preventDefault(); e.stopPropagation();
    if (id !== null) return;
    if (!on) begin();
    el.value = e.shiftKey ? Math.sign(d) : d / 2;
    onMove(tell());
  });
  el.addEventListener('keyup', (e) => { if (DIR[e.key] && id === null) { e.stopPropagation(); end(); } });
  tell();
  return { box, el, stop: end };
}

// ---------------------------------------------------------------- налаштування блока
const V0 = 100, V1 = 1500;      // повзунок швидкості — за відчуттям: кожен крок множить, а не додає
const toBar = (v) => Math.log(clamp(v, V0, V1) / V0) / Math.log(V1 / V0);
const fromBar = (x) => Math.round((V0 * (V1 / V0) ** x) / 10) * 10;
const dec = (x, n = 1) => x.toFixed(n).replace(/\.?0+$/, '');
let ids = 0;

/** Режим, швидкість, плавність — усе, чим блок керується. [ups] — список, що викликається з кожним новим станом. */
export function unitSettings(unit, ups) {
  const old = h('div', { class: 'note' }, t('fz_old_h'));
  const seg = h('div', { class: 'seg', role: 'group', 'aria-label': t('fz_title') }, [0, 1, 2].map((m) => h('button', { onclick: () => unit.set('mode', m) }, t('fz_mode_' + m))));
  const rows = [];
  const slider = (title, hint, min, max, step, get, set, text) => {
    const id = 'fz' + ++ids, el = h('input', { type: 'range', id, min, max, step, title: hint }), out = h('output', { class: 'fzval', for: id });
    let held = false;
    el.addEventListener('input', () => { held = true; set(Number(el.value)); });
    el.addEventListener('change', () => { held = false; });
    const row = h('div', { class: 'f' }, h('label', { class: 'lab', for: id, title: hint }, title), h('div', { class: 'ctl' }, el, out));
    rows.push(() => {
      const v = get(), s = v == null ? '—' : text(v);
      if (!held && v != null) el.value = v;                                   // поки тягнуть — повзунок не перебиваємо
      el.disabled = !unit.canSet || v == null;
      out.textContent = s; el.setAttribute('aria-valuetext', s);
    });
    return row;
  };
  const axes = [['Zoom', 'zoom', 0], ['Focus', 'focus', 1]].map(([k, name, ax]) => {
    const sp = 'speed' + k, sm = 'smooth' + k;
    // реверс — у рядку назви: мотор, що стоїть розвернутим, крутить навпаки; блок цього не вміє — перемикача немає
    const rv = 'reverse' + k, inp = h('input', { type: 'checkbox', role: 'switch', 'aria-describedby': 'fzrev' + ++ids });
    const turn = h('label', { class: 'fzrev', title: t('fz_rev_h') }, h('span', {}, t('fz_rev')), h('span', { hidden: true, id: 'fzrev' + ids }, t('fz_rev_h')), h('span', { class: 'switch' }, inp, h('span')));
    inp.setAttribute('aria-label', `${t('fz_rev')} · ${t(name)}`);
    inp.addEventListener('change', () => unit.set(rv, inp.checked ? 1 : 0));
    rows.push(() => { turn.hidden = !unit.canTurn; inp.checked = unit.value(rv) === 1; inp.disabled = !unit.canSet; });
    const el = h('div', { class: 'fzax' }, h('div', { class: 'fzhead' }, h('h3', {}, t(name)), turn),
      slider(t('fz_speed'), t('fz_speed_h'), 0, 1, 0.01, () => { const v = unit.value(sp); return v == null ? null : toBar(v); }, (x) => unit.set(sp, fromBar(x)),
        () => { const v = unit.value(sp), way = unit.span(ax); return way ? t('fz_travel', dec(way / v)) : t('fz_steps', v); }),
      slider(t('fz_smooth'), t('fz_smooth_h'), 0, 10, 1, () => unit.value(sm), (x) => unit.set(sm, x), (v) => (v ? t('fz_ramp', dec(SMOOTH[v] ?? 0, 2)) : t('fz_smooth_off'))));
    rows.push(() => { const m = unit.value('mode') ?? unit.mode; el.hidden = m === 1 + ax; });       // вісь, якої немає в режимі, — не показуємо
    return el;
  });
  const body = h('div', { class: 'fzset' }, h('div', { class: 'sub' }, t('fz_mode_h')), seg, ...axes,
    slider(t('fz_accel'), t('fz_accel_h'), 200, 5000, 100, () => unit.value('accel'), (x) => unit.set('accel', x), (v) => t('fz_steps2', v)), h('div', { class: 'sub' }, t('fz_saved')));
  const el = h('div', {}, old, body);
  const paint = () => {
    const usb = unit.on && !unit.loader && unit.fw > 0 && unit.fw < 3;       // прошивка 1–2 цього не вміє — повзунків і не показуємо
    old.hidden = !usb; body.hidden = usb || unit.loader;
    const m = unit.value('mode') ?? unit.mode;
    [...seg.children].forEach((b, i) => { b.classList.toggle('on', i === m); b.setAttribute('aria-pressed', i === m); b.disabled = !unit.canSet; });
    rows.forEach((f) => f());
  };
  ups.push(paint); paint();
  return el;
}

/** Картка «Блок FZ-1» — лише коли блок на зв’язку. */
export function unitCard(unit, ups) {
  const side = h('span', { class: 'sub' }), line = h('div', { class: 'sub', style: 'margin:-4px 0 10px' });
  const el = h('section', { class: 'card' }, h('div', { class: 'card-h' }, h('h2', {}, t('fz_title')), h('span', { class: 'sp' }), side), line, unitSettings(unit, ups));
  ups.push(() => {
    el.hidden = !unit.on;
    if (!unit.on) return;
    side.textContent = [unit.version || (unit.fw ? 'fw' + unit.fw : ''), unit.d.vinOk && unit.d.vin ? dec(unit.d.vin) + ' ' + t('volt') : ''].filter(Boolean).join(' · ');
    line.textContent = unit.loader ? t('fz_loader_h') : unit.trouble || unit.line;
    line.classList.toggle('warn', !!unit.trouble);
  });
  return el;
}
export function unitDialog(unit, ups) {
  const own = [], m = modal(t('fz_title'), unitSettings(unit, own), (close) => [h('button', { onclick: close }, t('close'))]);
  const old = ups.findIndex((f) => f.dialog); if (old >= 0) ups.splice(old, 1);        // закрите раніше вікно більше не малюємо
  const paint = () => { if (m.isConnected) own.forEach((f) => f()); };
  paint.dialog = true; ups.push(paint);
  return m;
}

// ---------------------------------------------------------------- файли прошивок
const APP_SLOT = 0x1E0000;               // розділ програми моста
const MARK = '@BMPCC-BRIDGE:';           // мітка у прошивці моста: @BMPCC-BRIDGE:2.2.13:esp32-32e@ (src/version.h)
const ascii = (b, from, n) => { let s = ''; for (let i = from; i < Math.min(from + n, b.length) && b[i]; i++) s += String.fromCharCode(b[i]); return s; };
const find = (b, what) => { const w = [...what].map((c) => c.charCodeAt(0)); outer: for (let i = 0; i <= b.length - w.length; i++) { for (let k = 0; k < w.length; k++) if (b[i + k] !== w[k]) continue outer; return i; } return -1; };
export function crc16(b, from, to) {
  let c = 0xFFFF;
  for (let i = from; i < to; i++) { c ^= b[i]; for (let k = 0; k < 8; k++) c = c & 1 ? (c >>> 1) ^ 0x8408 : c >>> 1; }
  return c;
}
/** Файл прошивки: чий він і якої версії; чужий, обрізаний чи пошкоджений — помилка img_*. Цілість образу моста перевіряє ще й сам міст. */
export function readImage(name, b) {
  if (b.length > 32 && ascii(b, 0, 4) === 'FZ1A') {                                 // заголовок .fz1 — firmware/…/common/fz1.h
    const size = b[6] | (b[7] << 8);
    if (size !== b.length) throw new Error('img_cut');
    if (crc16(b, 6, size) !== (b[4] | (b[5] << 8))) throw new Error('img_broken');
    if (b[9] !== 1) throw new Error('img_board');
    return { target: 'fz1', version: ascii(b, 12, 12), name, data: b };
  }
  if (b.length > 0x10000 && b[0] === 0xE9) {                                       // образ ESP32: кількість сегментів, …; у кінці — SHA-256
    if (b.length > APP_SLOT) throw new Error('img_big');
    if (b[12] | (b[13] << 8)) throw new Error('img_board');
    const le = (o) => (b[o] | (b[o + 1] << 8) | (b[o + 2] << 16)) + b[o + 3] * 0x1000000;
    let at = 24;
    for (let i = 0; i < b[1]; i++) { if (at + 8 > b.length) throw new Error('img_cut'); at += 8 + le(at + 4); if (at > b.length) throw new Error('img_cut'); }
    if ((Math.floor(at / 16) + 1) * 16 + (b[23] === 1 ? 32 : 0) > b.length) throw new Error('img_cut');
    const i = find(b, MARK);
    if (i < 0) { if (find(b, 'BMPCC Link on UDP') < 0) throw new Error('img_alien'); return { target: 'bridge', version: '', name, data: b }; }   // до 2.2.13 мітки не було
    const [version, board] = ascii(b, i + MARK.length, 40).split('@')[0].split(':');
    if (board !== 'esp32-32e') throw new Error('img_board');
    return { target: 'bridge', version, name, data: b };
  }
  throw new Error('img_alien');
}
export function compareVersions(a, b) {
  const x = String(a).split('.').map((n) => parseInt(n, 10) || 0), y = String(b).split('.').map((n) => parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(x.length, y.length); i++) if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) - (y[i] || 0);
  return 0;
}

// ---------------------------------------------------------------- оновлення
const DEFAULT_KEY = 'bmpcc-bridge';      // у загальній прошивці; свій ключ міст пам’ятає сам
const FILES = 'https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases';
/** Хід оновлення живе довше за картку: розділ можна змінити, передавання триває. */
export class Updater {
  constructor(bridge, unit, changed) { this.b = bridge; this.unit = unit; this.changed = changed; this.ver = null; this.askKey = false; this.key = ''; try { this.key = sessionStorage.getItem('bmpcc.key') || ''; } catch { /* приватний режим */ } this.stage = null; this.result = null; }
  async refresh() { if (this.stage || !this.b.online) return; try { this.ver = await this.b.version(); } catch (e) { if (e.message === 'old_bridge') this.ver = {}; } this.changed(); }
  /** Ключ підійшов — пам’ятаємо, доки вкладка відкрита (після оновлення моста сторінка перезавантажується сама). */
  keyFits() { this.askKey = false; try { sessionStorage.setItem('bmpcc.key', this.key); } catch { /* приватний режим */ } }
  put(target, text, pct = null) { this.stage = { target, text, pct }; this.changed(); }
  /** Новіша прошивка блока вже лежить у мості (її надсилали раніше). */
  get stored() {
    const v = this.ver && this.ver.fzImage, u = this.unit;
    return v && u.on && (u.loader || (u.fw >= 3 && u.version && compareVersions(u.version, v) < 0)) ? v : '';
  }
  async run(target, work) {
    if (this.stage) return;
    this.result = null; this.put(target, t('upd_prepare'));
    try { this.result = { text: await work(), bad: false }; } catch (e) {
      if (e.message === 'key' || e.message === 'nokey') this.askKey = true;
      this.result = { text: S['upd_e_' + e.message] ? t('upd_e_' + e.message) : S['fze_' + e.message] ? t('fze_' + e.message) : S[e.message] ? t(e.message) : e.message === 'net' ? t('upd_net') : t('upd_failed', e.message), bad: true };
    }
    this.stage = null; this.b.start(); this.unit.at = 0; this.changed();
    await this.refresh();
  }
  check() { if (!this.key) throw new Error('nokey'); if ((this.b.info || {}).rec) throw new Error('recording'); }
  file(fw) {
    return this.run(fw.target, async () => {
      this.check();
      this.put(fw.target, t('upd_send'), 0);
      this.b.stop();                                         // поки йде файл, міст іншими запитами не займаємо
      const sentAt = Date.now();
      await this.b.upload(fw.target === 'bridge' ? '/update' : '/api/fz/update', this.key, fw.data, (p) => this.put(fw.target, t(p < 1 ? 'upd_send' : 'upd_write'), p));
      this.keyFits();
      if (fw.target === 'bridge') await this.bridge(fw, Date.now()); else await this.radio(sentAt);
      return t('upd_done', fw.target === 'bridge' ? t('upd_bridge') : 'FZ-1', fw.version || fw.name);
    });
  }
  /** Передати блоку прошивку, що вже лежить у мості. */
  fromStore(v) { return this.run('fz1', async () => { this.check(); await this.b.fz({ update: 'start', key: this.key }); this.keyFits(); await this.radio(Date.now()); return t('upd_done', 'FZ-1', v); }); }
  async bridge(fw, sentAt) {
    this.put('bridge', t('upd_restart'));
    let v = null;
    await pause(2500);
    for (;;) {                                               // відповів, а працює менше, ніж минуло від надсилання, — уже новий
      try { v = await this.b.version(); if (v.uptime * 1000 < Date.now() - sentAt + 1500) break; } catch (e) { if (e.message === 'old_bridge') return; }
      if (Date.now() - sentAt > 90000) throw new Error('upd_silent');
      await pause(1000);
    }
    if (v.defaultKey && this.key !== DEFAULT_KEY) for (let i = 0; i < 4; i++) { try { await this.b.setKey(DEFAULT_KEY, this.key); break; } catch { await pause(1500); } }
    const same = () => { if (fw.version && compareVersions(v.version, fw.version)) throw new Error('rolled_back'); };
    same();
    this.put('bridge', t('upd_check'));                      // перші 20 с нова прошивка «на пробі»: впала б — міст повернув би попередню
    for (const end = Date.now() + 60000; v.trial && Date.now() < end;) { await pause(2000); try { v = await this.b.version(); } catch { continue; } same(); }
    this.ver = v; this.fresh = true;                         // сторінку теж віддає міст — вона вже нова
  }
  async radio(from) {
    for (let bad = 0; Date.now() - from < 240000;) {
      await pause(400);
      let d; try { d = await this.b.fz(); bad = 0; } catch (e) { if (++bad > 25) throw e; continue; }
      this.unit.note(d);
      const u = d.upd || {};
      if (u.phase === 'done') return;
      if (u.phase === 'fail') throw new Error('fz_' + (u.err || 'fail'));
      this.put('fz1', t(u.phase === 'send' ? 'upd_radio' : u.phase === 'start' ? 'upd_start' : 'upd_find'), u.phase === 'send' ? (u.pct || 0) / 100 : null);
    }
    throw new Error('fz_no_answer');
  }
}

/** Картка «Оновлення»: що стоїть, вибрати файл, ключ, хід. */
export function updateCard(up, ups, onLeave) {
  const { unit, b } = up;
  const row = (name) => { const dot = h('span', { class: 'dot' }), v = h('span', { class: 'sub' }), go = h('button', { class: 'primary' }, t('upd_go')); return { el: h('div', { class: 'updrow' }, dot, h('div', { class: 'grow' }, h('div', {}, name), v), go), dot, v, go }; };
  const br = row(t('upd_bridge')), fz = row('FZ-1');
  br.go.remove(); fz.go.addEventListener('click', () => up.fromStore(up.stored));
  const pick = h('input', { type: 'file', accept: '.bin,.fz1', hidden: true });
  const file = h('button', { title: t('upd_file_h'), onclick: () => { pick.value = ''; pick.click(); } }, t('upd_file'));
  pick.addEventListener('change', async () => {
    const f = pick.files[0];
    if (!f) return;
    let fw; try { fw = readImage(f.name, new Uint8Array(await f.arrayBuffer())); } catch (e) { up.result = { text: say('', e), bad: true }; up.changed(); return; }
    const what = `${fw.target === 'bridge' ? t('upd_bridge') : 'FZ-1'} ${fw.version || t('upd_nover')}`;
    modal(t('upd_title'), h('p', {}, t('upd_ask', what, f.name)), (close) => [h('button', { onclick: close }, t('cancel')), h('button', { class: 'primary', onclick: () => { close(); up.file(fw); } }, t('upd_go'))]);
  });
  const kid = 'fz' + ++ids, key = h('input', { type: 'password', id: kid, autocomplete: 'off', style: 'flex:1;min-width:0', 'aria-describedby': kid + 'h' });
  key.value = up.key; key.addEventListener('input', () => { up.key = key.value.trim(); });
  const keyBox = h('div', {}, h('div', { class: 'f' }, h('label', { class: 'lab', for: kid }, t('upd_key')), h('div', { class: 'ctl' }, key)), h('div', { class: 'sub', id: kid + 'h' }, t('upd_key_h')));
  const bar = h('progress', { max: 1 }), stage = h('div'), busy = h('div', { class: 'updbusy' }, stage, bar, h('div', { class: 'sub warn' }, t('upd_power')));
  const said = h('div', { class: 'updsaid', role: 'status' });      // читач екрана скаже підсумок сам, фокус не зсуваємо
  const el = h('section', { class: 'card' }, h('h2', {}, t('upd_title')), br.el, fz.el, keyBox, busy, said, h('div', { class: 'actions' }, file, pick, h('a', { class: 'sub', href: FILES, target: '_blank', rel: 'noopener' }, t('upd_where'))));
  ups.push(() => {
    const v = up.ver, s = up.stage, on = b.online, usb = unit.on && !unit.loader && unit.fw > 0 && unit.fw < 3;
    br.dot.className = 'dot ' + (on ? 'ok' : 'off'); br.v.textContent = !on ? t('no_bridge') : v ? v.version || t('upd_before') : '…';
    fz.dot.className = 'dot ' + (!unit.on ? 'off' : up.stored || usb ? 'warn' : 'ok');
    fz.v.textContent = (!unit.on ? t('upd_nofz') : unit.loader ? t('fz_loader') : unit.version || (unit.fw ? `fw${unit.fw} · ${t('upd_usb')}` : '…')) + (up.stored ? ' → ' + up.stored : '');
    fz.go.hidden = !up.stored || !!s;
    keyBox.hidden = !!s || !(up.askKey || !up.key); if (document.activeElement !== key && key.value !== up.key) key.value = up.key;
    busy.hidden = !s; file.disabled = !!s || !on;
    if (s) {
      const name = (s.target === 'bridge' ? t('upd_bridge') : 'FZ-1') + ' · ' + s.text;
      stage.textContent = name + (s.pct == null ? '' : ` · ${Math.floor(s.pct * 100)} %`);
      bar.setAttribute('aria-label', name);
      if (s.pct == null) bar.removeAttribute('value'); else bar.value = s.pct;      // частка невідома — смужка просто бігає
    }
    const r = up.result, tx = r ? r.text : ''; if (said.textContent !== tx) said.textContent = tx; said.classList.toggle('bad', !!r && r.bad);   // сам блок лишається на сторінці
    if (up.fresh && !s) { up.fresh = false; const mine = location.host && b.base.replace(/^https?:\/\//, '') === location.host; if (mine) setTimeout(() => location.reload(), 2500); }
  });
  up.refresh(); const tm = setInterval(() => { if (!document.hidden) up.refresh(); }, 5000); onLeave(() => clearInterval(tm));
  return el;
}
