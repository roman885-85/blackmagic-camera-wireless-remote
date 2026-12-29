// Связь с мостом (ESP32) по HTTP и модель камеры.
//   Bridge  — опрос /api/state, отправка пакетов /api/raw, питание, поиск моста в сети.
//   Camera  — значения параметров (с «оптимистичным» показом сразу после нажатия) и команды.
import { T, OP, encodePacket, encodeValues, decodeValues, fromHex, toHex, PARAM_BY_KEY, paramKey } from './protocol.js';

export class Emitter {
  constructor() { this.h = {}; }
  on(ev, fn) { (this.h[ev] ||= new Set()).add(fn); return () => this.h[ev].delete(fn); }
  emit(ev, data) { (this.h[ev] || []).forEach((fn) => { try { fn(data); } catch (e) { console.error(e); } }); }
}

export function normalizeBase(input) {
  let s = String(input || '').trim();
  if (!s) return '';
  if (!/^https?:\/\//i.test(s)) s = 'http://' + s;
  try { const u = new URL(s); return `${u.protocol}//${u.host}`; } catch { return ''; }
}

const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms));
const SEND_LANES = 3, SEND_GAP = 250;      // запросов со значениями одновременно; через сколько мс не ждать ответа на предыдущий
const SEND_LATE = 700;                     // все места заняты: через сколько мс бросить самый старый запрос
const POLL_LATE = 700;                     // через сколько мс спросить состояние ещё раз
// Диафрагма: наименьший шаг, на который объектив отвечает (доли шкалы 0.3); «уже на месте» (стопы); сколько ждать нового f; сколько
// показывать заданное вместо старого, мс
const IRIS_LEAST = 0.062, IRIS_NEAR = 0.15, IRIS_REPLY = 3600, IRIS_LAG = 7000;
const unit = (x) => Math.min(1, Math.max(0, x));
// Сколько ждать ответа. На плохой связи дорога туда и обратно — 1–3 с (замер 25.12.2026), и короткое ожидание лишь обрывало бы запросы,
// которые вот-вот дошли бы. Когда опаздывают лишь отдельные ответы, а остальные быстры, ждём как прежде: быстрее спросить ещё раз.
const took = new Array(6).fill(100); let tookN = 0;
const patience = (least, again = 0) => Math.min(6000, Math.max(least, [...took].sort((a, b) => a - b)[2] * 2 + 500) * 1.6 ** again);

// «Offset» 8.3: четвёртое число (общая яркость) Pocket 4K по Bluetooth пропускает, R, G и B — выполняет (живая камера, 25.12.2026).
// Поэтому общую яркость складываем с каждым каналом; обратно показываем так же — цвет отдельно, общее отдельно.
const toCam = (k, v) => (k !== '8.3' || !Array.isArray(v) || v.length < 4 || !v[3] ? v : [v[0] + v[3], v[1] + v[3], v[2] + v[3], 0]);
const fromCam = (k, v) => { if (k !== '8.3' || !Array.isArray(v) || v.length < 4 || v[3]) return v; const m = (v[0] + v[1] + v[2]) / 3; return [v[0] - m, v[1] - m, v[2] - m, m]; };

// hook — чтобы бросить запрос раньше времени: hook.abort(); после этого hook.cut === true
async function getJson(url, init = {}, timeoutMs = 3000, hook = null) {
  const ctl = new AbortController();
  if (hook) hook.abort = () => { hook.cut = true; ctl.abort(); };
  const t = setTimeout(() => ctl.abort(), timeoutMs), t0 = Date.now();
  try {
    const r = await fetch(url, { ...init, signal: ctl.signal, cache: 'no-store' });
    let body = null;
    try { body = await r.json(); } catch { /* не JSON */ }
    took[tookN++ % took.length] = Math.min(Date.now() - t0, 5000);
    return { status: r.status, body };
  } finally {
    clearTimeout(t);
  }
}

/** Чтение: нет ответа [gap] мс — спрашиваем ещё раз, не бросая прежнего; годится тот ответ, что придёт раньше (см. POLL_LATE). */
function hedged(ask, gap = POLL_LATE, most = 3) {
  return new Promise((ok, no) => {
    const hooks = []; let left = 0, timer = 0, done = false;
    const end = (f, x) => { if (done) return; done = true; clearTimeout(timer); hooks.forEach((h) => h.abort && h.abort()); f(x); };
    const go = () => {
      if (done) return;
      const me = {}; hooks.push(me); left++;
      ask(me).then((r) => end(ok, r), (e) => { left--; if (left) return; if (hooks.length >= most) end(no, e); else { clearTimeout(timer); timer = setTimeout(go, 150); } });
      if (hooks.length < most) { clearTimeout(timer); timer = setTimeout(go, gap); }
    };
    go();
  });
}

// ---------------------------------------------------------------------------------------------
export class Bridge extends Emitter {
  constructor() {
    super();
    this.base = '';
    this.epoch = 0;            // сессия камеры и счётчик изменений, как их называет мост
    this.seq = 0;
    this.life = 0;             // растёт, когда всё прежнее забыто: ответ на вопрос из прошлой жизни уже ничего не значит
    this.online = false;
    this.info = {};            // последний ответ /api/state без items
    this.items = new Map();    // 'cat.param' -> {cat,param,type,hex}
    this.running = false;
    this.outbox = new Map();   // 'cat.param' -> Uint8Array (последний пакет по параметру — промежуточные отбрасываем)
    this.inFlight = new Map(); // 'cat.param' -> сколько запросов с ним сейчас в пути
    this.newest = new Map();   // 'cat.param' -> {ver, bytes}: последнее заданное
    this.headAir = [];         // «движения» головы, ответа на которые ещё нет
    this.mixed = new Set();    // параметры, чьи запросы шли одновременно: кто дошёл последним — неизвестно
    this.ver = 0;
    this.flushTimer = null;
    this.sending = 0;          // сколько запросов со значениями в пути
    this.sentAt = 0;
    this.flights = [];         // они же по порядку: {at, abort, cut}
    this.polls = [];           // опросы, что ждут ответа, по порядку
    this.failures = 0;
    this.lastOk = 0;           // время последнего удачного ответа моста
    this.activeAt = 0;         // последнее действие пользователя или изменение от камеры — тогда опрос чаще
  }
  touch() { this.activeAt = Date.now(); }

  setBase(host) {
    const b = normalizeBase(host);
    if (b === this.base) return;
    this.base = b;
    this.epoch = 0;
    this.seq = 0;
    this.life++;
    this.items.clear();
    this.setOnline(false);
    this.emit('reset');
    if (this.running) this.pollSoon(0);
  }

  setOnline(v) {
    if (v !== this.online) { this.online = v; this.emit('online', v); }
  }

  start() {
    if (this.running) return;
    this.running = true;
    this.pollSoon(0);
  }

  stop() { this.running = false; clearTimeout(this.pollTimer); }

  pollSoon(ms) {
    clearTimeout(this.pollTimer);
    if (!this.running) return;
    this.pollTimer = setTimeout(() => this.poll(), ms);
  }

  async poll() {
    if (!this.base) { this.pollSoon(1000); return; }
    // Опрос: 4 раза в секунду, только пока что-то меняется или с пультом работают (3 с после действия или изменения);
    // в покое — раз в 0,8 с, во фоне — раз в 2 с. Мост на медленном Wi-Fi отвечает ~5–10 запросов в секунду на всех
    // клиентов, и постоянные 4/с от каждого перегружали его (ответы по 1–4 с, «нет связи»).
    const hidden = typeof document !== 'undefined' && document.hidden;
    const busy = Date.now() - this.activeAt < 3000;
    let next = hidden ? 2000 : busy ? 250 : 800;
    // Потерялся один пакет ответа — мост повторит его лишь через 1,5–3 с (так устроен его TCP), и всё это время на экране
    // стояли бы старые значения. Нет ответа 0,7 с — спрашиваем ещё раз, не дожидаясь; пришедшее позже и устаревшее пропускаем.
    // Ждут ответа не больше двух: место третьему освобождает самый старый.
    const base = this.base, me = { cut: false };
    // Мост молчал — спрашиваем всё сразу: он мог перезапуститься, и «изменения после N» по новому счёту были бы не те.
    const life = this.life, knew = this.seq, since = this.failures ? 0 : knew;
    let late = false;
    if (this.polls.length > 1) this.polls[0].abort();
    this.polls.push(me);
    const hurry = setTimeout(() => { late = true; this.pollSoon(0); }, POLL_LATE);
    try {
      const { status, body } = await getJson(`${base}/api/state?since=${since}&epoch=${this.epoch}`, {}, 4000, me);
      if (base !== this.base) return;
      if (status !== 200 || !body || body.items === undefined) throw new Error('bad reply ' + status);
      this.failures = 0;
      this.lastOk = Date.now();
      this.setOnline(true);
      const { items, ...info } = body;
      if (life !== this.life) return;                                     // вопрос из прошлой жизни
      const same = info.epoch === this.epoch;
      // Счётчик меньше, чем мост сам называл до вопроса, — он перезапустился. До 29.12.2026 такой ответ считался запоздалым, и страница
      // показывала «камера не подключена», пока счётчик не догонял прежний, — хоть и час. (Мост 2.2.15 номеров не повторяет.)
      const again = same && info.seq < knew;
      if (same && !again && info.seq < this.seq) return;                  // более поздний ответ уже показан
      if (again || !same) { this.life++; this.items.clear(); this.emit('reset'); }
      this.epoch = info.epoch;
      this.seq = again && since ? 0 : info.seq;                           // просили лишь изменения — значений в ответе нет: спросить всё
      if (again && since) next = 0;
      this.info = info;
      const changed = [];
      for (const [cat, param, type, hex, fresh] of items) {
        const key = paramKey(cat, param);
        this.items.set(key, { cat, param, type, hex, fresh: fresh !== 0 });
        changed.push(key);
      }
      this.emit('info', info);
      if (changed.length) { this.activeAt = Date.now(); this.emit('state', changed); }
    } catch (e) {
      if (late || base !== this.base) return;                             // об этом скажет следующий опрос
      // Wi-Fi моста (с Bluetooth он «дремлет» между маяками) отвечает иногда за секунду и дольше: один-два пропуска —
      // не потеря связи. «Нет связи» — только после 3 неудач подряд и 6 с без ответа.
      this.failures++;
      if (this.failures >= 3 && Date.now() - this.lastOk > 6000) this.setOnline(false);
      this.emit('info', this.info);
      next = this.failures < 3 ? 300 : 1000;
    } finally {
      this.polls.splice(this.polls.indexOf(me), 1);
      clearTimeout(hurry);
      if (!late && base === this.base) this.pollSoon(next);
    }
  }

  // ---- отправка ----
  // Пакеты по одному параметру склеиваются: уйдёт только последний; разные параметры уходят одним запросом.
  // команда по параметру ещё не доставлена (в очереди или в пути)
  unsent(key) { return this.outbox.has(key) || this.inFlight.has(key); }

  queue(key, bytes) {
    this.outbox.set(key, bytes);
    this.newest.set(key, { ver: ++this.ver, bytes });
    this.flushSoon(40);
  }
  flushSoon(ms) { if (!this.flushTimer) this.flushTimer = setTimeout(() => { this.flushTimer = null; this.flush(); }, ms); }

  // Новое значение не ждёт ответа на предыдущее (25.12.2026): мост команду уже выполнил, а его ответ — 5–7 мелких пакетов, и
  // потеря любого задерживает ответ на 1,5–9 с. Раньше всё это время ползунок «не действовал». Теперь через SEND_GAP уходит
  // следующий запрос, их одновременно не больше SEND_LANES. Запросы идут разными соединениями и могут обогнать друг друга,
  // поэтому, когда такие «одновременные» закончились, последнее заданное отправляем ещё раз — в камере останется именно оно.
  // Все места заняты дольше SEND_LATE — самый старый запрос бросаем: сама команда уже у моста, потерялся лишь ответ.
  flush() {
    if (!this.outbox.size) return;
    if (this.sending >= SEND_LANES) {                                    // место освободится — deliver() отправит сразу
      const old = this.flights.find((f) => !f.cut), age = old ? Date.now() - old.at : 0;
      if (old && age >= SEND_LATE) old.abort(); else if (old) this.flushSoon(SEND_LATE - age);
      return;
    }
    const wait = this.sending ? SEND_GAP - (Date.now() - this.sentAt) : 0;
    if (wait > 0) { this.flushSoon(wait); return; }
    const batch = [...this.outbox.keys()].slice(0, 6).map((k) => ({ k, ...this.newest.get(k) }));
    for (const { k } of batch) {
      this.outbox.delete(k);
      if (this.inFlight.has(k)) this.mixed.add(k);
      this.inFlight.set(k, (this.inFlight.get(k) || 0) + 1);
    }
    this.sending++;
    this.sentAt = Date.now();
    this.deliver(batch);
    if (this.outbox.size) this.flushSoon(SEND_GAP);
  }
  async deliver(batch) {
    // повторяем только то, вместо чего ещё не задали новое
    const wanted = () => batch.filter(({ k, ver }) => this.newest.get(k).ver === ver).map(({ bytes }) => bytes);
    const me = { at: Date.now(), cut: false };
    this.flights.push(me);
    let ok = false;
    try {
      await this.sendRaw(concat(batch.map(({ bytes }) => bytes)), () => { const l = wanted(); return l.length ? concat(l) : null; }, me);
      ok = true;
    } catch (e) {
      if (!me.cut && wanted().length) this.emit('error', e.message);
    }
    this.sending--;
    this.flights.splice(this.flights.indexOf(me), 1);
    const keys = [];
    for (const { k, ver } of batch) {
      if (me.cut) this.mixed.add(k);                                     // дошло ли — неизвестно: последнее отправим ещё раз
      const n = this.inFlight.get(k) - 1;
      if (n > 0) { this.inFlight.set(k, n); continue; }
      this.inFlight.delete(k);
      const last = this.newest.get(k);
      if (this.mixed.delete(k) && !this.outbox.has(k)) this.outbox.set(k, last.bytes);
      else if (last.ver === ver) keys.push(k);
    }
    if (keys.length) this.emit('flushed', { keys, ok });
    if (this.outbox.size) { clearTimeout(this.flushTimer); this.flushTimer = null; this.flushSoon(this.sending ? 0 : 30); }
  }

  // Немедленная отправка одного или нескольких пакетов. Сетевой сбой — один повтор через 0,3 с (ответ «камера не
  // подключена» не повторяем: это не сеть). «Мост занят» (503: очередь на камеру полна или мало памяти) — не обрыв:
  // ждём и повторяем до ~1,5 с. Старая прошивка на полную очередь отвечает 409, как и «камера не подключена», —
  // тогда решает состояние Bluetooth. [fresh] — что из этого ещё нужно к моменту повтора (null — уже ничего). [me] — чтобы бросить: см. flush().
  async sendRaw(bytes, fresh = () => bytes, me = { cut: false }) {
    if (!this.base) throw new Error('e_nobase');
    const req = () => getJson(`${this.base}/api/raw`, { method: 'POST', headers: { 'Content-Type': 'text/plain' }, body: toHex(bytes) }, 4000, me);
    let r, busy;
    for (let i = 0; ; i++) {
      if (i && !(bytes = fresh())) return null;
      try { r = await req(); } catch (e) { if (me.cut) throw e; await sleep(300); if (!(bytes = fresh())) return null; me.at = Date.now(); r = await req(); }
      busy = r.status === 503 || (r.status === 409 && this.info.ble === 'connected');
      if (!busy || i >= 7) break;
      await sleep(150);
    }
    const { status, body } = r;
    if (status !== 200 || !body || !body.ok) {
      const why = body && body.error ? body.error : 'HTTP ' + status;
      throw new Error(status === 423 || why === 'locked' ? 'e_locked' : busy ? 'e_busy' : status === 409 ? 'e_cam' : 'e_rej:' + why);   // коды — текст в i18n.js
    }
    this.emit('sent', bytes);
    this.activeAt = Date.now();
    this.pollSoon(120);
    return body;
  }

  // Попросить камеру прислать все значения заново (мост делает это сам после подключения; кнопка — на случай, когда что-то устарело)
  async resync() {
    const { status, body } = await getJson(`${this.base}/api/resync`, {}, 4000);
    if (status !== 200 || !body || !body.ok) throw new Error('e_cam');
    this.pollSoon(1500);
  }

  // ---- поворотная голова (радиомодуль nRF24 на мосту): /api/ptz*
  async ptz(path = '', params = null, init = {}, timeoutMs = 3000, hook = null) {
    if (!this.base) throw new Error('e_nobase');
    const q = params ? '?' + new URLSearchParams(params).toString() : '', url = `${this.base}/api/ptz${path}${q}`;
    const ask = path === '' || path === '/bank' ? () => hedged((h) => getJson(url, init, timeoutMs, h)) : () => getJson(url, init, timeoutMs, hook);
    let r = await ask();
    for (let i = 0; i < 2 && r.status === 503; i++) { await sleep(200); r = await ask(); }
    const { status, body } = r;
    if (status === 404 && !body) throw new Error('e_ptz_fw');          // прошивка моста без поддержки головы
    if (!body) throw new Error('e_net');
    return { status, body };
  }
  ptzState() { return this.ptz(); }
  // Действие, которое должно случиться ровно один раз: записать точку, пустить программу (то же — Bridge.ptzDo в программах). Пропасть
  // или опоздать может и запрос, и ответ на него — тогда действие уже случилось. Поэтому без ответа спрашиваем мост, сделано ли
  // ([done] возвращает его ответ или null), и повторяем, только если нет. Без [done] — действие, которое можно выполнить и дважды.
  // [wanted] — нужно ли оно ещё: человек мог передумать — тогда не повторяем (пустой ответ).
  async ptzDo(path, params, done = null, wanted = () => true) {
    const end = Date.now() + 15000;
    for (let n = 0; ; n++) {
      try { return await this.ptz(path, params, {}, patience(n ? 2500 : 1300)); } catch (e) {
        if (e.message === 'e_nobase' || e.message === 'e_ptz_fw') throw e;
        for (;;) {
          if (!wanted()) return { status: 200, body: {} };
          if (Date.now() > end) throw e;
          if (!done) { await sleep(150); break; }
          try { const r = await done(); if (r) return r; break; } catch { await sleep(300); }
        }
      }
    }
  }
  /** Действие с точками банка; [was] — точки, какими они были до него. */
  ptzPoint(params, was) {
    if (params.op === 'add') params = { ...params, id: 1 + Math.floor(Math.random() * 2e9) };      // повторений запит міст удруге не виконає
    const same = (a, b) => a.length === b.length && a.every((p, k) => p[0] === b[k][0] && p[1] === b[k][1]);
    const made = { add: (now) => now.length === was.length + 1, del: (now) => now.length === was.length - 1, up: (now) => !same(now, was), down: (now) => !same(now, was), here: (now) => !same(now, was) }[params.op];
    return this.ptzDo('/point', params, made && (async () => { const r = await this.ptz('/bank', { bank: params.bank }); return r.body.points && made(r.body.points) ? r : null; }));
  }
  // [one] — мост принимает номер вместе с пуском: всё, что слали голове раньше, больше не действует, и отдельный «стоп» перед пуском не
  // нужен; а если «Стоп» нажали, пока пуск был в дороге, мост такой пуск и сам не выполнит
  ptzRun(params, wanted, one = false) {
    if (one) params = { ...params, seq: this.ptzSeq() };
    return this.ptzDo('/run', params, async () => { const r = await this.ptz(); return r.body.prog && r.body.prog.bank === Number(params.bank) ? r : null; }, wanted);
  }
  // фокус A/B/C, сцени, блокування під час запису (у мості; params — дія, без — лише стан)
  async camx(params = null) {
    if (!this.base) throw new Error('e_nobase');
    const q = params ? '?' + new URLSearchParams(params).toString() : '';
    const url = `${this.base}/api/camx${q}`;
    // положение фокуса ползунком — без повтора: следом идёт более новое
    const { status, body } = !params ? await hedged((h) => getJson(url, {}, 4000, h)) : params.focus === 'set' ? await getJson(url, {}, 700)
      : await getJson(url, {}, patience(1500)).catch(() => getJson(url, {}, patience(4000)));
    if (!body) throw new Error('e_net');
    if (status !== 200) { const e = body.error || ''; throw new Error(e === 'locked' ? 'e_locked' : e === 'no camera' ? 'e_cam' : e === 'focus unknown' ? 'e_focus_unknown' : 'e_rej:' + e); }
    return body;
  }
  // межі підключеної камери (база моделей у мосту + об’єктив; probe — визначити межі діафрагми заново)
  async limits(probe = false) {
    if (!this.base) throw new Error('e_nobase');
    const { status, body } = probe ? await getJson(`${this.base}/api/limits?probe=1`, {}, 3000) : await hedged((h) => getJson(`${this.base}/api/limits`, {}, 4000, h));
    if (status !== 200 || !body) throw new Error('e_net');
    return body;
  }
  // seq — номер команди (мс по модулю 10^9): міст відкидає ті, що спізнилися (інакше затриманий «рух» приходив після «стоп»)
  // focus — фокус блока FZ-1 (−1..1); без блока міст його не чіпає
  // номер завжди більший за попередній: «стоп» тієї ж мілісекунди, що й «рух», не можна переплутати
  ptzSeq() { const n = Date.now() % 1e9, last = this.seqLast || 0; this.seqLast = n > last || last - n > 600000 ? n : last + 1; return this.seqLast; }
  // «Движение» потоком: следующее ждёт ответа на прежнее не дольше 0,35 с, а ответа ждут не больше двух — место третьему освобождает самое
  // старое (мост его уже выполнил или отбросит по номеру). Иначе два опоздавших ответа останавливали голову посреди движения.
  // [who] — кому команда: 'head' — лише голові, 'lens' — лише кільцям, '' — усім (мосту до 2.2.13 — завжди так)
  ptzDrive(pan, tilt, zoom = 0, focus = 0, who = '') {
    const now = Date.now(), air = this.headAir;
    if (air.length && now - air[air.length - 1].at < 350) return null;
    if (air.length > 1) air[0].abort();
    const me = { at: now };
    air.push(me);
    return this.ptzMove(pan, tilt, zoom, focus, me, who).finally(() => { air.splice(air.indexOf(me), 1); });
  }
  ptzMove(pan, tilt, zoom = 0, focus = 0, hook = null, who = '') {
    const q = who === 'lens' ? {} : { pan: pan.toFixed(3), tilt: tilt.toFixed(3) };
    if (who !== 'head') { q.zoom = zoom.toFixed(4); if (focus) q.focus = focus.toFixed(4); }       // кільця блока їдуть і на 1/1000 швидкості
    if (who) q.who = who;
    return this.ptz('/move', { ...q, seq: this.ptzSeq() }, {}, 1500, hook);
  }
  // блок FZ-1: { axis: 'zoom'|'focus', pos: 0..1, speed } — у положення між межами; { stop: 1 } — стоп кілець
  ptzLens(params) { return this.ptz('/lens', params, {}, 1500); }
  /** «Стоп», который должен дойти: ответа нет 0,85 с — шлём ещё один, но и прежний не бросаем: на длинной дороге раньше дойдёт именно
   *  он. [still] — нужен ли ещё (начали новое движение — старый «стоп» уже ни к чему). */
  async ptzHalt(still = () => true, who = '') {
    let heard = false, out = 0;
    for (let i = 0; i < 4 && !heard && (!i || still()); i++) {
      out++; this.ptzStop(patience(1500), who).then(() => { heard = true; }, () => {}).finally(() => { out--; });
      for (const t = Date.now(); !heard && out && Date.now() - t < 850;) await sleep(20);
      if (!heard && !out) await sleep(150);
    }
    return heard;
  }
  ptzStop(timeoutMs = 700, who = '') { return this.ptz('/stop', { ...(who ? { who } : {}), seq: this.ptzSeq() }, {}, timeoutMs); }
  ptzRaw(hex) { return this.ptz('/raw', null, { method: 'POST', headers: { 'Content-Type': 'text/plain' }, body: hex }); }
  ptzConfig(params) { return this.ptz('/config', params); }
  ptzListen(on) { return this.ptz('/listen', { on: on ? 1 : 0 }); }
  ptzRx(since) { return this.ptz('/rx', { since }); }
  ptzScan(sweeps = 3) { return this.ptz('/scan', { sweeps }, {}, 15000); }

  // ---- блок FZ-1, версії й оновлення (прошивка моста від 2.2.13; старіша — помилка 'old_bridge')
  async ask(path, params = null, timeoutMs = 3000, init = {}) {
    if (!this.base) throw new Error('e_nobase');
    const { status, body } = await getJson(`${this.base}${path}${params ? '?' + new URLSearchParams(params).toString() : ''}`, init, timeoutMs);
    if (status === 404) throw new Error('old_bridge');
    if (!body) throw new Error('e_net');
    if (body.ok === false) throw new Error(body.error || 'e_net');
    return body;
  }
  /** Стан блока; з [params] — нові налаштування: mode, speedZoom, speedFocus, smoothZoom, smoothFocus, accel (зберігає сам блок). */
  fz(params = null) { return this.ask('/api/fz', params); }
  version() { return this.ask('/api/version'); }
  setKey(was, now) { return this.ask('/api/key', null, 4000, { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ old: was, new: now }).toString() }); }
  /** Файл прошивки цілим тілом; [step] — частка 0…1 (fetch ходу передавання не каже, тому XMLHttpRequest). */
  upload(path, key, data, step) {
    return new Promise((ok, no) => {
      const x = new XMLHttpRequest();
      x.open('POST', `${this.base}${path}?key=${encodeURIComponent(key)}`);
      x.setRequestHeader('Content-Type', 'application/octet-stream');
      let moved = Date.now();
      const guard = setInterval(() => { if (Date.now() - moved > 25000) x.abort(); }, 500);       // Wi-Fi «завмер» на кілька секунд — не обрив, 25 с тиші — обрив
      const end = (f, v) => { clearInterval(guard); f(v); };
      x.upload.onprogress = (e) => { moved = Date.now(); if (e.lengthComputable) step(e.loaded / e.total); };
      x.onload = () => {
        let body = null; try { body = JSON.parse(x.responseText); } catch { /* не JSON */ }
        if (x.status === 200 && body && body.ok) end(ok, body);
        else end(no, new Error(x.status === 403 ? 'key' : x.status === 404 ? 'old_bridge' : (body && body.error) || 'net'));
      };
      x.onerror = x.onabort = () => end(no, new Error('net'));
      x.send(data);
    });
  }

  // PIN-код с экрана камеры: то же, что ввести его на экране моста
  async submitPin(pin) {
    const { status, body } = await getJson(`${this.base}/api/cmd?a=pin&v=${encodeURIComponent(pin)}`, {}, 4000);
    if (status !== 200 || !body || !body.ok) throw new Error('e_pin');
    this.pollSoon(300);
  }
  async power(on) {
    const { status, body } = await getJson(`${this.base}/api/power?on=${on ? 1 : 0}`, {}, 4000);
    if (status !== 200 || !body || !body.ok) throw new Error('e_cam');
    this.pollSoon(300);
  }
}

function concat(arrs) {
  const out = new Uint8Array(arrs.reduce((n, a) => n + a.length, 0));
  let o = 0;
  for (const a of arrs) { out.set(a, o); o += a.length; }
  return out;
}

// ---------------------------------------------------------------------------------------------
// Поиск моста: известные адреса, bmpcc.local и перебор подсети /24 (порт 80)
export async function probe(host, timeoutMs = 900) {
  const base = normalizeBase(host);
  if (!base) return null;
  try {
    const { status, body } = await getJson(`${base}/api/state?since=4294967295&epoch=0`, {}, timeoutMs);
    if (status === 200 && body && 'ble' in body && 'epoch' in body) return { base, info: body };
  } catch { /* нет ответа */ }
  return null;
}

export async function discover({ hints = [], prefixes = [], onProgress, signal } = {}) {
  const tried = new Set();
  const list = [];
  const add = (h) => { if (h && !tried.has(h)) { tried.add(h); list.push(h); } };
  hints.forEach(add);
  add('bmpcc.local');
  for (const p of prefixes) for (let i = 1; i < 255; i++) add(p + i);
  let found = null, done = 0, idx = 0;
  const worker = async () => {
    while (!found && idx < list.length && !(signal && signal.aborted)) {
      const h = list[idx++];
      const r = await probe(h, 900);
      done++;
      if (onProgress) onProgress(done, list.length);
      if (r && !found) found = r;
    }
  };
  await Promise.all(Array.from({ length: 40 }, worker));
  return found;
}

const sameNums = (a, b) => a === b || (Array.isArray(a) && Array.isArray(b) && a.length === b.length && a.every((x, i) => x === b[i]));

// ---------------------------------------------------------------------------------------------
export class Camera extends Emitter {
  constructor(bridge) {
    super();
    this.bridge = bridge;
    this.decoded = new Map();   // 'cat.param' -> {type, values, hex}
    this.pending = new Map();   // 'cat.param' -> {values, until}
    this.offNext = new Map();   // 'cat.param' -> относительная порция, ждущая своей очереди
    this.offLast = new Map();   // 'cat.param' -> promise последней отправки
    // Pocket 4K по Bluetooth сообщает о старте записи не всегда и об остановке — никогда, поэтому «пишет / не пишет»
    // показываем по последней отправленной команде; сообщение камеры о старте/стопе (10.1) тоже учитываем.
    this.recAssumed = false;
    this.recStartedAt = 0;
    this.shutterKind = null;    // 'angle' | 'speed' — в каком виде камера последний раз сообщала затвор
    this.recHoldUntil = 0;      // после своей команды REC/STOP — недолго не верим ответам, отправленным до неё
    this.memo = new Map();      // 'cat.param' -> {v: заданное, b: что камера сообщала при задании, e: эпоха моста} (см. remembered)
    this.memoFor = null;
    this.memoTimer = 0;
    this.undo = new Map();      // 'cat.param' -> что помнили до команды, которая ещё не доставлена
    this.irisWant = null;       // f (в стопах, AV), которого просят: его и показываем, пока объектив едет
    this.irisSentAt = 0; this.irisAvAt = 0; this.irisAvWas = null; this.irisJob = 0; this.irisOwn = false;
    bridge.on('state', (keys) => this.onState(keys));
    bridge.on('flushed', (e) => this.onFlushed(e));
    bridge.on('info', (info) => this.onInfo(info));
    bridge.on('reset', () => { this.decoded.clear(); this.pending.clear(); this.recAssumed = false; this.emit('change', null); });
  }

  onState(keys) {
    for (const k of keys) {
      const it = this.bridge.items.get(k);
      if (!it) continue;
      this.decoded.set(k, { type: it.type, hex: it.hex, fresh: it.fresh, values: decodeValues(it.type, fromHex(it.hex)) });
      this.memoReport(k, this.decoded.get(k).values, it.fresh);
      if (!this.bridge.unsent(k)) this.pending.delete(k);    // истина — то, что сообщила камера (если новее не ждёт отправки)
      if (k === '1.11') this.shutterKind = 'angle';
      if (k === '1.12') this.shutterKind = 'speed';
      if (k === '0.2') { const av = this.irisAv(); if (av !== null && (this.irisAvWas === null || Math.abs(av - this.irisAvWas) > 0.01)) { this.irisAvWas = av; this.irisAvAt = Date.now(); } }
      if (k === '10.1' && it.fresh) this.setRecAssumed(this.decoded.get(k).values[0] === 2);
    }
    this.emit('change', keys);
  }

  // Заданное значение держим, пока команда не доставлена: на плохой связи оно возвращалось к старому через 2 с и
  // «прыгало» обратно, когда команда доходила (05.12.2026). Доставлена — ещё 2 с ждём ответа камеры; не дошла — сразу
  // показываем то, что в камере.
  onFlushed({ keys, ok }) {
    const back = [];
    for (const k of keys) {
      const p = this.pending.get(k);
      if (!p || this.bridge.unsent(k)) continue;
      if (ok) { p.until = Date.now() + 2000; this.undo.delete(k); }
      else {
        this.pending.delete(k); back.push(k);
        if (k === '0.3') this.irisForget();
        if (this.undo.has(k)) { const was = this.undo.get(k); this.undo.delete(k); if (was) this.memo.set(k, was); else this.memo.delete(k); this.saveMemoSoon(); }
      }
    }
    if (back.length) this.emit('change', back);
  }

  // Мост (прошивка с полем rec) ведёт общее «пишет / не пишет» и таймер: команды REC/STOP с экрана, веба и программ
  // доходят до него, поэтому все клиенты и экран показывают одно и то же.
  onInfo(info) {
    if (!info || typeof info.rec !== 'boolean' || Date.now() < this.recHoldUntil) return;
    const since = Date.now() - (info.recMs || 0);
    if (info.rec !== this.recAssumed) {
      this.recAssumed = info.rec;
      this.recStartedAt = since;
      this.emit('change', ['10.1']);
    } else if (info.rec && Math.abs(since - this.recStartedAt) > 1500) this.recStartedAt = since;
  }

  // ---- Память заданных значений (06.12.2026; то же, что Bridge.memo* в программах). Камера не сообщает часть параметров
  // (коррекция цвета 8.x, звук 2.x, экран 4.x…): заданное держали 2 с, потом ползунок падал к типовому, хотя в камере
  // оставалось заданное. Теперь последнее ЗАДАННОЕ помним (localStorage, отдельно для модели камеры) и показываем, пока
  // камера не сообщит иное. Только для параметров, которых камера в этом подключении не сообщает (нет записи или она
  // «с прошлого подключения»), категории 1–8. База b — что камера сообщала в миг задания: сообщила потом другое или
  // подключение новое — верим камере, память забываем.
  memoId() {
    const m = (this.bridge.info && this.bridge.info.model) || '-';
    let h = 0;
    for (const c of m) h = (h * 31 + c.charCodeAt(0)) | 0;
    return 'bmpcc.memo.' + (h >>> 0).toString(16);
  }
  ensureMemo() {
    const id = this.memoId();
    if (this.memoFor === id) return;
    this.memoFor = id;
    this.memo = new Map();
    try { if (typeof localStorage !== 'undefined') { const o = JSON.parse(localStorage.getItem(id) || '{}'); for (const k of Object.keys(o)) this.memo.set(k, o[k]); } } catch (e) { /* нет хранилища — живём без памяти */ }
    // До 25.12.2026 общая яркость «Offset» до камеры не доходила (toCam), хотя и запоминалась, — такую забываем
    const m = this.memo.get('8.3');
    if (m && !m.y && m.v[3]) { m.v = [m.v[0], m.v[1], m.v[2], 0]; m.y = 1; this.saveMemoSoon(); }
  }
  saveMemoSoon() {
    if (this.memoTimer) return;
    this.memoTimer = setTimeout(() => {
      this.memoTimer = 0;
      try { if (typeof localStorage !== 'undefined') { const o = {}; for (const [k, m] of this.memo) o[k] = m; localStorage.setItem(this.memoFor, JSON.stringify(o)); } } catch (e) { /* ignore */ }
    }, 700);
  }
  remembered(k, d) {
    this.ensureMemo();
    const m = this.memo.get(k);
    return m && sameNums(m.b, d ? d.values : null) ? m.v : null;
  }
  memoRemember(cat, k, vals) {
    if (cat < 1 || cat > 8 || !Array.isArray(vals) || !vals.length || typeof vals[0] !== 'number') return;
    this.ensureMemo();
    const d = this.decoded.get(k), old = this.memo.get(k);
    if (!old && d && d.fresh) return;                            // камера сама сообщает этот параметр — подтвердит сама
    if (!this.undo.has(k)) this.undo.set(k, old);
    this.memo.set(k, { v: vals.slice(), b: old ? old.b : (d && Array.isArray(d.values) ? d.values : null), e: this.bridge.epoch, y: 1 });
    this.saveMemoSoon();
  }
  memoReport(k, values, fresh) {
    this.ensureMemo();
    const m = this.memo.get(k);
    if (!m || (sameNums(m.b, values) && !(fresh && this.bridge.epoch !== m.e))) return;
    this.memo.delete(k);
    this.saveMemoSoon();
  }
  memoForget(prefix) {
    this.ensureMemo();
    for (const k of [...this.memo.keys()]) if (k.startsWith(prefix)) this.memo.delete(k);
    this.saveMemoSoon();
    this.emit('change', null);
  }
  // Значение показывается не от камеры, а заданное из программы (камера его не сообщает)
  assumed(cat, param) { const k = paramKey(cat, param); return this.remembered(k, this.decoded.get(k)) !== null; }

  // Текущие значения параметра (в «сырых» единицах протокола) или null, если камера их не сообщала
  val(cat, param) {
    const k = paramKey(cat, param);
    const p = this.pending.get(k);
    if (p && (p.until > Date.now() || this.bridge.unsent(k))) return p.values;
    const d = this.decoded.get(k);
    return this.remembered(k, d) || (d ? d.values : null);
  }
  known(cat, param) { const k = paramKey(cat, param); return this.decoded.has(k) || this.remembered(k, null) !== null; }
  // Значение известно, но получено в прошлом подключении и ещё не подтверждено камерой
  stale(cat, param) { const d = this.decoded.get(paramKey(cat, param)); return !!d && d.fresh === false; }
  raw(cat, param) { return this.decoded.get(paramKey(cat, param)) || null; }

  def(cat, param) {
    const p = PARAM_BY_KEY.get(paramKey(cat, param));
    return (p.fields || []).map((f) => (f.def !== undefined ? f.def : f.min !== undefined ? f.min : f.options ? f.options[0][0] : 0));
  }

  // Записать весь параметр (значения в единицах протокола)
  set(cat, param, values) {
    const p = PARAM_BY_KEY.get(paramKey(cat, param));
    const k = paramKey(cat, param);
    const type = p ? p.type : T.I8;
    let vals = Array.isArray(values) ? values.slice() : values;
    if (p && p.fields && Array.isArray(vals)) vals = vals.slice(0, p.fields.length);
    const data = encodeValues(type, toCam(k, vals));
    if (k === '1.11') this.shutterKind = 'angle';
    if (k === '1.12') this.shutterKind = 'speed';
    if ((k === '0.2' || k === '0.3') && !this.irisOwn) this.irisForget();
    this.pending.set(k, { values: type === T.STR ? vals : (Array.isArray(vals) ? vals : [vals]), until: Date.now() + 2000 });
    this.memoRemember(cat, k, Array.isArray(vals) ? vals : [vals]);
    const d0 = this.decoded.get(k); if (d0) d0.fresh = true;   // пользователь задал значение — оно актуально
    this.emit('change', [k]);
    this.bridge.queue(k, encodePacket({ cat, param, type, op: OP.ASSIGN, data }));
  }

  // Изменить одно поле многоэлементного параметра, остальные поля берём из текущих значений
  setField(cat, param, idx, value) {
    const base = (this.val(cat, param) || this.def(cat, param)).slice();
    const n = this.def(cat, param).length;
    while (base.length < n) base.push(this.def(cat, param)[base.length]);
    base[idx] = value;
    this.set(cat, param, base);
  }

  // ---- Диафрагма (то же — Bridge.irisTo в программах). Объектив ходит ступенями ~0,051 шкалы 0.3 — четверть стопа: цель ближе ступени
  // камера молча пропускает, дальнюю округляет до целых ступеней (LUMIX 35-100, живая камера, 25.12.2026). Раньше малое изменение
  // поэтому не действовало вовсе, а f/5.2 становилось f/4.8. Заданное доводим: камера сообщила новое f (через 1–2,5 с) или
  // промолчала — сверяем и, если есть ступень ближе, досылаем. [lens] — пределы объектива в стопах {lo, hi}.
  irisAv() { const d = this.decoded.get('0.2'); return d && typeof d.values[0] === 'number' ? d.values[0] : null; }
  irisPos() { const d = this.decoded.get('0.3'); return d && typeof d.values[0] === 'number' ? unit(d.values[0]) : null; }
  /** f для показа, в стопах: заданное, пока объектив едет, или от камеры; null — неизвестно. */
  irisShown() { return this.irisWant !== null && this.irisSentAt >= this.irisAvAt && Date.now() - this.irisSentAt < IRIS_LAG ? this.irisWant : this.irisAv(); }
  // стопов на всю шкалу — от нынешнего положения до закрытой: у открытой объектив сообщает одно и то же f на разных ступенях
  irisSpan(x, av, lens) { return x < 0.8 ? Math.min(9, Math.max(2, (lens.hi - av) / (1 - x))) : lens.hi - lens.lo; }
  irisTo(av, lens) {
    const job = ++this.irisJob, x0 = this.irisPos(), a0 = this.irisAv();
    av = Math.min(lens.hi, Math.max(lens.lo, av));
    let to = av <= lens.lo + 0.02 ? 0 : av >= lens.hi - 0.02 ? 1 : x0 === null || a0 === null ? unit((av - lens.lo) / (lens.hi - lens.lo)) : unit(x0 + (av - a0) / this.irisSpan(x0, a0, lens));
    // меньше ступени — сразу просим столько, чтобы объектив тронулся
    if (x0 !== null && a0 !== null && Math.abs(av - a0) > IRIS_NEAR && Math.abs(to - x0) < IRIS_LEAST) to = unit(x0 + (av < a0 ? -IRIS_LEAST : IRIS_LEAST));
    this.irisPut(av, to);
    let still = 0, from = x0;                               // сколько команд подряд положение не изменили — тогда просим чуть дальше
    const check = async (n) => {
      const sent = this.irisSentAt;
      while (this.irisAvAt < sent && Date.now() - sent < IRIS_REPLY) { await sleep(50); if (job !== this.irisJob) return; }
      await sleep(150);                                     // f и положение камера сообщает отдельно
      if (job !== this.irisJob) return;
      const a = this.irisAv(), x = this.irisPos();
      if (a === null || x === null || Math.abs(av - a) < IRIS_NEAR) { this.irisForget(); return; }
      still = from !== null && Math.abs(x - from) < 0.01 ? still + 1 : 0; from = x;
      const d = (av - a) / this.irisSpan(x, a, lens), next = unit(x + (d < 0 ? -1 : 1) * Math.max(Math.abs(d), IRIS_LEAST + 0.02 * still));
      if (n === 2 || Math.abs(next - x) < 0.01) { this.irisForget(); return; }     // дальше некуда — показываем то, что есть
      this.irisPut(av, next);
      check(n + 1);
    };
    check(0);
  }
  irisPut(av, x) {
    this.irisWant = av; this.irisSentAt = Date.now(); this.irisOwn = true;
    try { this.set(0, 3, [x]); } finally { this.irisOwn = false; }
  }
  // диафрагму ведёт уже что-то другое (авто, пресет, «Эксперт») или всё сделано: показываем то, что сообщает камера
  irisForget() { this.irisJob++; if (this.irisWant === null) return; this.irisWant = null; this.emit('change', ['0.2']); }

  // Инструменты на экране камеры (4.1): зебра, фокус-ассист, псевдоцвет. Второе число — не «где показывать», а «на каких выходах
  // изменить» (живая камера, 23.12.2026): с 31 они шли и в HDMI, то есть в эфир. Теперь сначала гасим их на остальных выходах,
  // потом включаем только на экране камеры; пауза — чтобы очередь не склеила два пакета одного параметра.
  lcdTools() { const v = this.val(4, 1); return v && (v[1] & 1) ? v[0] : 0; }
  async setLcdTools(mask) {
    if (mask) {
      await this.bridge.sendRaw(encodePacket({ cat: 4, param: 1, type: T.I16, op: OP.ASSIGN, data: encodeValues(T.I16, [0, 30]) }));
      await new Promise((r) => setTimeout(r, 350));
    }
    this.set(4, 1, mask ? [mask, 1] : [0, 31]);
  }

  // Пресет камеры: цвет, звук и свой экран Pocket 4K не сообщает — мост о них не знает и раньше молча пропускал. Клиент добавляет их из
  // памяти заданных значений (extra: hex [кат, парам, тип, длина, данные…]), а после возврата пресета показывает возвращённое.
  presetExtra(groups) {
    let out = '';
    for (const [g, keys] of [[16, ['8.0', '8.1', '8.2', '8.3', '8.4', '8.5', '8.6']], [32, ['2.0', '2.1', '2.2', '2.3', '2.4', '2.5', '2.6']], [64, ['4.0', '4.1', '4.2', '4.3', '4.5']]]) {
      if (!(groups & g)) continue;
      for (const k of keys) {
        const p = PARAM_BY_KEY.get(k);
        if (!p || !this.assumed(p.cat, p.param)) continue;
        const d = encodeValues(p.type, toCam(k, this.val(p.cat, p.param)));
        out += toHex(Uint8Array.from([p.cat, p.param, p.type, d.length, ...d]));
      }
    }
    return out;
  }
  presetApply(hex) {
    const b = fromHex(hex || '');
    this.ensureMemo();
    for (let o = 0; o + 4 <= b.length && o + 4 + b[o + 3] <= b.length; o += 4 + b[o + 3]) {
      const k = paramKey(b[o], b[o + 1]), d = this.decoded.get(k);
      const v = decodeValues(b[o + 2], b.slice(o + 4, o + 4 + b[o + 3]));
      // в старом пресете общая яркость ещё лежит отдельным числом, которого камера не послушала, — досылаем её как надо
      if (k === '8.3' && v[3]) { this.set(8, 3, v); continue; }
      this.memo.set(k, { v: fromCam(k, v), b: d && Array.isArray(d.values) ? d.values : null, e: this.bridge.epoch, y: 1 });
    }
    this.saveMemoSoon();
    this.emit('change', null);
  }

  // Параметр-кнопка (void) — немедленно
  async trigger(cat, param) {
    if (cat === 8 && param === 7) this.memoForget('8.');          // «скинуть коррекцию» — память коррекции очищаем
    if (cat === 0 && param === 5) this.irisForget();              // автодиафрагма
    await this.bridge.sendRaw(encodePacket({ cat, param, type: T.VOID, op: OP.ASSIGN }));
  }

  // Относительное изменение (операция offset). Пока предыдущее ещё в пути, следующие складываются в одно: иначе при
  // задержках Wi-Fi их копились десятки — фокус «ехал» ещё долго после отпускания и переполнялась очередь моста.
  offset(cat, param, values) {
    const k = paramKey(cat, param);
    let w = this.offNext.get(k);
    if (!w) {
      w = { values: values.map(() => 0) };
      const send = () => {
        this.offNext.delete(k);
        const p = PARAM_BY_KEY.get(k);
        return this.bridge.sendRaw(encodePacket({ cat, param, type: p.type, op: OP.OFFSET, data: encodeValues(p.type, w.values) }));
      };
      const drop = () => { this.offNext.delete(k); };          // предыдущая не дошла — не догоняем скачком
      const done = (this.offLast.get(k) || Promise.resolve()).then(send, drop);
      const settled = () => { if (this.offLast.get(k) === done) this.offLast.delete(k); };
      done.then(settled, settled);
      w.done = done;
      this.offNext.set(k, w);
      this.offLast.set(k, done);
    }
    values.forEach((v, i) => { w.values[i] = Math.max(-0.15, Math.min(0.15, (w.values[i] || 0) + v)); });
    return w.done;
  }

  // Любой пакет «как есть» (консоль)
  async sendHex(hex) { return this.bridge.sendRaw(fromHex(hex)); }

  // ---- запись ----
  setRecAssumed(on) {
    if (on && !this.recAssumed) this.recStartedAt = Date.now();
    this.recAssumed = on;
  }
  get recording() { return this.recAssumed; }
  get recordingSeconds() { return this.recAssumed ? Math.max(0, Math.floor((Date.now() - this.recStartedAt) / 1000)) : 0; }

  async record(on) {
    const cur = this.decoded.get('10.1');
    const flags = cur && cur.values[2] !== undefined ? cur.values[2] : 0;
    const s1 = cur && cur.values[3] !== undefined ? cur.values[3] : 0;
    const s2 = cur && cur.values[4] !== undefined ? cur.values[4] : 0;
    const vals = [on ? 2 : 0, 0, on ? flags : 0, s1, s2];
    await this.bridge.sendRaw(encodePacket({ cat: 10, param: 1, type: T.I8, data: encodeValues(T.I8, vals) }));
    this.setRecAssumed(on);          // только после того, как мост принял команду
    this.recHoldUntil = Date.now() + 1500;
    this.emit('change', ['10.1']);
  }
}
