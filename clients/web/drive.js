// Потік команд пульта: голова (панорама, нахил) і кільця об’єктива (зум, фокус) — одним запитом кожні 120 мс, поки щось
// тримають. Новий міст (fz.apart у /api/ptz) веде їх окремо: who=head чи who=lens не чіпає другого — кільця не зупиняють
// програми голови, а відпущена ручка голови не спиняє зуму. Старому мосту — спільний рух: нулі стоять на місці тих, кого не тримають.
// Без сторінки (DOM) — тому перевіряється окремо: web/test/drive.test.mjs.
const now = () => performance.now();

export class Drive {
  /** [apart] — чи веде міст голову й об’єктив окремо; [onError] — код відмови моста. */
  constructor(bridge, { apart = () => false, onError = () => {}, every = 120 } = {}) {
    this.b = bridge; this.apart = apart; this.onError = onError; this.every = every;
    this.step = null;            // швидкість голови цієї миті: () → {x, y}; null — доїхала (відпустили й згасла)
    this.zoom = 0; this.focus = 0;
    this.timer = 0;
    this.headGen = 0; this.lensGen = 0;     // нові рухи: повтори старого «стоп» тоді вже не потрібні
    this.headTold = -1e9;
    this.epoch = 0;              // людина взялася за голову («Стоп», ручка): «Пуск», що ще в дорозі до моста, від цієї миті недійсний
  }
  get lensOn() { return this.zoom !== 0 || this.focus !== 0; }
  get busy() { return !!this.step || this.lensOn; }

  run() { if (!this.timer) this.timer = setInterval(() => this.tick(), this.every); }
  rest() { clearInterval(this.timer); this.timer = 0; }

  tick() {
    const p = this.step ? this.step() : null;
    if (this.step && !p) { this.headOff(); return; }
    const lens = this.lensOn;
    if (!p && !lens) { this.rest(); return; }
    const two = this.apart(), who = !two || (p && lens) ? '' : p ? 'head' : 'lens';
    // поки попередній рух у дорозі, нові не шикуються в чергу браузера; завислий запит потоку не спиняє — Bridge.ptzDrive
    const go = this.b.ptzDrive(p ? p.x : 0, p ? p.y : 0, this.zoom, this.focus, who);
    if (!go) return;
    if (p || !two) { this.headGen++; this.headTold = now(); this.epoch++; }
    if (lens || !two) this.lensGen++;
    go.then(({ body }) => { if (body && body.ok === false) this.onError(body.error); }).catch(() => {});
  }

  /** Голову ведуть: [step] дає швидкість щоразу, коли час слати. */
  headOn(step) { const was = this.step; this.step = step; this.run(); if (!was) this.tick(); }
  headOff() {
    this.step = null;
    if (!this.lensOn) this.rest();
    else if (!this.apart()) { this.tick(); return; }          // старий міст: зупинить нуль у наступному русі, «стоп» спинив би й кільця
    this.halt(this.apart() ? 'head' : '');
  }
  /** Кільце об’єктива: [axis] — 'zoom' чи 'focus', [v] — −1…1, 0 — відпустили. */
  lens(axis, v) {
    const was = this.lensOn, had = this[axis];
    this[axis] = v;
    if (this.lensOn) { this.run(); if (!was || (had !== 0) !== (v !== 0)) this.tick(); return; }     // почали чи відпустили одне з двох — одразу
    if (was) this.lensDone();
  }
  lensOff() { if (!this.lensOn) return; this.zoom = this.focus = 0; this.lensDone(); }
  lensDone() {
    if (this.step && !this.apart()) { this.tick(); return; }       // старий міст: «стоп» спинив би й голову — кільця зупинить нуль
    if (!this.step) this.rest();
    this.halt(this.apart() ? 'lens' : '');
  }

  /** «Стоп», який мусить дійти: до 4 спроб (Bridge.ptzHalt). [who] — 'head', 'lens' чи '' — усе. */
  halt(who = '') {
    const a = who !== 'lens', b = who !== 'head';
    if (a) { this.epoch++; this.headTold = now(); }
    const hg = this.headGen, lg = this.lensGen;
    return this.b.ptzHalt(() => (!a || hg === this.headGen) && (!b || lg === this.lensGen), who);
  }
  stopAll() { this.step = null; this.zoom = this.focus = 0; this.rest(); return this.halt(''); }

  /** Перед пуском програми: усе, що ми слали голові досі й що ще в дорозі, більше не діє (міст відкидає менші номери) — інакше
   *  запізнілий «рух» чи «стоп» він узяв би вже під час програми за ручне керування й мовчки її кинув.
   *  [one] — міст бере номер разом із пуском, окремий «стоп» не потрібен. */
  async hush(one) {
    this.step = null; if (!this.lensOn) this.rest();
    this.headGen++;
    if (one || now() - this.headTold >= 3000) return;
    for (const ms of [500, 900, 1500]) { try { await this.b.ptzStop(ms, this.apart() ? 'head' : ''); return; } catch { /* ще раз: відповісти має саме останній */ } }
  }
  /** Сторінку закрили чи розділ змінили, а щось тримали. */
  leave() { if (this.step) this.headOff(); this.lensOff(); }
}
