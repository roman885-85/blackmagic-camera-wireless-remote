// Майстер прошивки: блок FZ-1 (Nano LGT8F328P, USB) і міст BMPCC (ESP32, Wi-Fi або USB).
// Тексти обома мовами стоять поруч: L('українською', 'in English').
const DATA = JSON.parse(document.getElementById('data').textContent);
const APP_END = 0x7400;                                   // вище — завантажувач Nano, його не чіпаємо
const BOX_ID = '1e950f';                                  // підпис, яким відповідає завантажувач LGT8F328P
const USB = [{ usbVendorId: 0x1a86 }, { usbVendorId: 0x10c4 }, { usbVendorId: 0x0403 }, { usbVendorId: 0x2341 }];   // CH340, CP210x, FTDI, Arduino
const T = globalThis.WIZARD_TEST || {};                   // лише для перевірок: коротші очікування
const sleep = ms => new Promise(r => setTimeout(r, ms));
const $ = s => document.querySelector(s);
const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);

let lang = /^(uk|ru|be)/i.test(navigator.language) ? 'uk' : 'en';
if (/^#(uk|en)$/.test(location.hash)) lang = location.hash.slice(1);
const L = (uk, en) => (lang === 'uk' ? uk : en);
const OS = /Win/i.test(navigator.userAgent) ? 'win' : /Mac/i.test(navigator.userAgent) ? 'mac' : 'linux';
const S = { view: 'start', job: 'fw0', bridge: 'b0', way: 'wifi', host: DATA.bridge.host, busy: false };
class Fail extends Error { constructor(code, more) { super(code); this.code = code; this.more = more; } }

// ------------------------------------------------------------ журнал
const LOG = [];
function log(s) {
  s = String(s).trimEnd(); if (!s) return;
  LOG.push(new Date().toTimeString().slice(0, 8) + '  ' + s);
  const p = $('#log'); if (p) { p.textContent = LOG.join('\n'); p.scrollTop = p.scrollHeight; }
}

// ------------------------------------------------------------ прошивки, вкладені в сторінку
const hex2 = b => [...b].map(x => x.toString(16).padStart(2, '0')).join('');
const sha256 = async b => hex2(new Uint8Array(await crypto.subtle.digest('SHA-256', b)));
async function unpack(e) {
  const z = Uint8Array.from(atob(e.gz), c => c.charCodeAt(0));
  const b = new Uint8Array(await new Response(new Blob([z]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());
  if (await sha256(b) !== e.sha) throw new Fail('damaged');
  return b;
}
function parseHex(text) {                                  // Intel HEX → байти від адреси 0
  const out = new Uint8Array(0x8000).fill(0xff); let end = 0, over = false, closed = false;
  for (const raw of text.split(/\r?\n/)) {
    const l = raw.trim(); if (!l) continue;
    if (!/^:([0-9a-f]{2}){5,}$/i.test(l)) throw new Fail('nothex');
    const b = l.slice(1).match(/../g).map(x => parseInt(x, 16));
    if (b.length !== b[0] + 5 || b.reduce((a, x) => a + x, 0) & 255) throw new Fail('nothex');
    const at = b[1] << 8 | b[2];
    if (b[3] === 1) { closed = true; break; }
    if ((b[3] === 2 || b[3] === 4) && (b[4] || b[5])) throw new Fail('nothex');
    if (b[3] !== 0) continue;
    if (at + b[0] > out.length) throw new Fail('nothex');
    if (at + b[0] > APP_END) over = true;
    out.set(b.slice(4, 4 + b[0]), at); end = Math.max(end, at + b[0]);
  }
  if (!closed || !end) throw new Fail('nothex');
  if (over) throw new Fail('bootloader');
  return out.slice(0, end);
}

// ------------------------------------------------------------ послідовний порт
const SOFT = new Set(['BufferOverrunError', 'BreakError', 'FramingError', 'ParityError']);
class Port {
  constructor(sp) { this.sp = sp; this.q = []; }
  async open(baud) {
    try { await this.sp.open({ baudRate: baud, bufferSize: 4096 }); } catch (e) { log(`open: ${e.name}: ${e.message}`); throw new Fail('busy', e.message); }
    this.live = true; this.loop = this.read();
  }
  async read() {
    while (this.live && this.sp.readable) {
      const r = this.reader = this.sp.readable.getReader();
      try {
        for (;;) { const { value, done } = await r.read(); if (done) break; for (const b of value) this.q.push(b); this.wake?.(); }
      } catch (e) {
        if (!SOFT.has(e.name)) { this.lost = true; this.live = false; log(`read: ${e.name}: ${e.message}`); }
      } finally { r.releaseLock(); }
      await sleep(1);
    }
    this.wake?.();
  }
  async write(bytes) {
    if (!this.sp.writable) throw new Fail('lost');
    const w = this.sp.writable.getWriter();
    try { await w.write(new Uint8Array(bytes)); } catch (e) { log(`write: ${e.name}: ${e.message}`); throw new Fail('lost'); } finally { w.releaseLock(); }
  }
  async wait(ms) {                                         // дочекатися нових байтів або кінця часу
    let t; await new Promise(r => { this.wake = r; t = setTimeout(r, ms); }); clearTimeout(t); this.wake = null;
  }
  async take(n, ms) {
    const end = performance.now() + ms;
    while (this.q.length < n) {
      if (this.lost) throw new Fail('lost');
      const left = end - performance.now(); if (left <= 0) throw new Fail('silent');
      await this.wait(left);
    }
    return this.q.splice(0, n);
  }
  async lines(dtr, rts) { try { await this.sp.setSignals({ dataTerminalReady: dtr, requestToSend: rts }); } catch (e) { log(`signals: ${e.message}`); throw new Fail('lost'); } }
  async close() {
    this.live = false; try { await this.reader?.cancel(); } catch { /* уже закрито */ }
    await this.loop; try { await this.sp.close(); } catch { /* кабель від’єднано */ }
  }
}

// ------------------------------------------------------------ завантажувач Nano: ті самі команди й у тому самому порядку, що avrdude 6.3 (-c arduino)
const PAGE = 128;
const stk = {
  async restart(p) { await p.lines(false, false); await sleep(250); await p.lines(true, true); await sleep(50); p.q.length = 0; },
  async cmd(p, bytes, n = 0, ms = 2000) {
    await p.write([...bytes, 0x20]);
    const r = await p.take(n + 2, ms);
    if (r[0] !== 0x14 || r[n + 1] !== 0x10) { log('answer: ' + hex2(r)); throw new Fail('garbled'); }
    return r.slice(1, n + 1);
  },
  async sync(p) {
    await stk.restart(p);
    for (let i = 0; i < 10; i++) {
      try { await stk.cmd(p, [0x30], 0, 250); await sleep(60); p.q.length = 0; return true; } catch (e) { if (e.code === 'lost') throw e; p.q.length = 0; }
    }
    return false;
  },
  async begin(p) {
    await stk.cmd(p, [0x41, 0x81], 1); await stk.cmd(p, [0x41, 0x82], 1);
    await stk.cmd(p, [0x42, 0x86, 0, 0, 1, 1, 1, 1, 3, 0xff, 0xff, 0xff, 0xff, 0, 0x80, 4, 0, 0, 0, 0x80, 0]);
    await stk.cmd(p, [0x45, 5, 4, 0xd7, 0xc2, 0]); await stk.cmd(p, [0x50]);
    return hex2(await stk.cmd(p, [0x75], 3));
  },
  at: (p, a) => stk.cmd(p, [0x55, a >> 1 & 255, a >> 9 & 255]),
  leave: p => stk.cmd(p, [0x51]).catch(() => {}),
  async flash(p, bin, tell) {
    const n = Math.ceil(bin.length / PAGE), img = new Uint8Array(n * PAGE).fill(0xff); img.set(bin);
    for (let i = 0; i < n; i++) {
      await stk.at(p, i * PAGE); await stk.cmd(p, [0x64, 0, PAGE, 0x46, ...img.subarray(i * PAGE, (i + 1) * PAGE)], 0, 5000); tell('write', (i + 1) / n);
    }
    for (let i = 0; i < n; i++) {
      await stk.at(p, i * PAGE); const r = await stk.cmd(p, [0x74, 0, PAGE, 0x46], PAGE, 5000);
      for (let k = 0; k < PAGE; k++) if (r[k] !== img[i * PAGE + k]) { log(`verify: 0x${(i * PAGE + k).toString(16)}: ${r[k]} != ${img[i * PAGE + k]}`); throw new Fail('verify'); }
      tell('verify', (i + 1) / n);
    }
  },
};
async function listen(sp, re, ms, esp) {                   // перезапустити плату і прочитати, що вона каже на 115200
  const p = new Port(sp); let text = '', m = null; await p.open(115200);
  try {
    if (esp) { await p.lines(false, false); await p.lines(false, true); await sleep(100); await p.lines(false, false); } else await stk.restart(p);
    const end = performance.now() + ms;
    while (!m && !p.lost && performance.now() < end) {
      await p.wait(200); text += String.fromCharCode(...p.q.splice(0)); m = text.replace(/[^\n\x20-\x7e]/g, '').match(re);
    }
  } finally { await p.close(); }
  for (const l of text.replace(/[^\n\x20-\x7e]/g, '').split('\n').slice(0, 60)) log('» ' + l);
  return m;
}

// ------------------------------------------------------------ блок FZ-1
const boxFw = () => (S.job === 'file' ? S.boxFile : DATA.box.find((x, i) => 'fw' + i === S.job));
async function boxCheck() {
  go('boxCheck'); S.alien = false; S.baud = 0;
  for (const baud of [57600, 115200]) {
    const p = new Port(S.sp); await p.open(baud);
    try {
      if (!await stk.sync(p)) { log(`${baud}: —`); continue; }
      const id = await stk.begin(p); await stk.leave(p); log(`${baud}: ${id}`);
      if (id === BOX_ID) { S.baud = baud; break; }
    } catch (e) { if (e.code === 'lost') throw e; log(`${baud}: ${e.code || e.message}`); } finally { await p.close(); }
  }
  if (!S.baud) { S.alien = !!await listen(S.sp, /ets [A-Z]|rst:0x|\[(MEM|HB|MAIN|HTTP)\]/, T.alien || 3000, true).catch(() => null); return go('boxNo'); }
  if (S.job !== 'look') return go('boxConfirm');
  await boxTalk(); go('boxLook');
}
async function boxTalk() {
  S.talk = null; const m = await listen(S.sp, /FZ-1 fw(\d+) cfg (ok|defaults) nrf=(\d) oled=(\d)/, T.banner || 8000).catch(e => { log(e.code || e.message); return null; });
  if (m) S.talk = { fw: +m[1], kept: m[2] === 'ok', nrf: m[3] === '1', oled: m[4] === '1' };
}
async function boxFlash() {
  S.busy = true; S.phase = 'write'; S.part = 0; go('boxWrite'); const f = boxFw(), p = new Port(S.sp); let done = false;
  try {
    const bin = parseHex(new TextDecoder().decode(f.bytes || await unpack(f))); log(`${f.name}: ${bin.length} B, ${S.baud}`);
    await p.open(S.baud);
    if (!await stk.sync(p)) throw new Fail('silent');
    if (await stk.begin(p) !== BOX_ID) throw new Fail('garbled');
    S.touched = true; await stk.flash(p, bin, tell); await stk.leave(p); done = true; log('verified');
  } finally { await p.close(); if (!done) S.busy = false; }
  S.phase = 'start'; S.part = null; draw(true); await boxTalk(); S.busy = false; go('boxDone');
}

// ------------------------------------------------------------ міст по Wi-Fi
const brFw = () => (S.bridge === 'file' ? S.brFile : DATA.bridge.fw.find((x, i) => 'b' + i === S.bridge));
async function ask(path, opt = {}, ms = 8000) {
  const c = new AbortController(), t = setTimeout(() => c.abort(), ms);
  if (location.protocol === 'https:') opt.targetAddressSpace = 'local';
  try { return await fetch(`http://${S.host}${path}`, { cache: 'no-store', signal: c.signal, ...opt }); } finally { clearTimeout(t); }
}
async function brStatus(ms) {
  let r; try { r = await ask('/api/status', {}, ms); } catch (e) { log(`${S.host}: ${e.name}: ${e.message}`); throw new Fail('noanswer'); }
  const j = await r.json().catch(() => ({})); if (typeof j.recording !== 'boolean' || !('ble' in j)) throw new Fail('notbridge');
  return j;
}
// Мости від 2.2.13 називають свою версію й після оновлення до 20 с перевіряють нову прошивку: не запрацювала — самі повертають попередню.
const BUSY = { recording: ['Камера пише. Зупиніть запис.', 'The camera is recording. Stop it.'], moving: ['Голова рухається. Дочекайтеся, доки вона стане.', 'The head is moving. Wait until it stops.'], fz_busy: ['Міст саме оновлює блок FZ-1. Дочекайтеся кінця.', 'The bridge is updating the FZ-1 box. Wait until it finishes.'] };
const imgVersion = (b) => { const m = new TextDecoder('latin1').decode(b).match(/@BMPCC-BRIDGE:(\d[\w.-]{0,15}):/); return m ? m[1] : ''; };
async function brVersion() { try { const r = await ask('/api/version', {}, 3000); return r.ok ? await r.json() : { version: '' }; } catch { return null; } }   // null — мовчить, '' — старіша прошивка
async function wifiFind() {
  S.host = $('#host').value.trim().replace(/^https?:\/\//i, '').replace(/\/.*$/, ''); if ($('#key')) S.key = $('#key').value;
  if (!/^[a-z0-9.:-]+$/i.test(S.host)) throw new Fail('badhost');
  S.wait = true; draw(true);
  try { S.st = await brStatus(); } finally { S.wait = false; }
  S.ver = ((await brVersion()) || {}).version || ''; log(`${S.host}: ble ${S.st.ble}, recording ${S.st.recording}, version ${S.ver || '< 2.2.13'}`); go('wifiConfirm');
}
async function wifiFlash() {
  S.st = await brStatus(); if (S.st.recording) return go('wifiConfirm');                     // камера почала писати, поки читали сторінку
  S.busy = true; S.phase = 'send'; go('wifiWrite'); const f = brFw();
  try {
    const bin = f.bytes || await unpack(f), fd = new FormData(); fd.append('firmware', new Blob([bin]), f.name); let r, j;
    try { r = await ask('/update?key=' + encodeURIComponent(DATA.bridge.key ?? S.key ?? ''), { method: 'POST', body: fd }, 180000); j = await r.json().catch(() => ({})); } catch (e) { log(`update: ${e.name}: ${e.message}`); throw new Fail('sendlost'); }
    log(`update: ${r.status} ${JSON.stringify(j)}`);
    if (r.status === 403) throw new Fail('key');
    if (BUSY[j.error]) throw new Fail('brbusy', L(...BUSY[j.error]));
    if (!j.ok) throw new Fail('refused', j.error);
    S.phase = 'restart'; draw(true); await sleep(T.restart || 8000);
    let up = false; for (let i = 0; i < 20 && !up; i++) { up = await brStatus(3000).then(() => true, () => false); if (!up) await sleep(T.poll || 2000); }
    if (!up) throw new Fail('noreturn');
    const want = imgVersion(bin); let v = null; S.phase = 'trial'; draw(true);
    for (let i = 0; i < 25; i++) { v = await brVersion(); if (v && !(v.version === want && v.trial)) break; await sleep(T.poll || 2000); }
    log(`version: ${v ? v.version || '< 2.2.13' : '?'}${want ? `, file: ${want}` : ''}`); S.ver = (v && v.version) || '';
    if (!v) throw new Fail('noreturn');
    if (want && v.version !== want) throw new Fail('rolledback');
  } finally { S.busy = false; }
  go('wifiDone');
}

// ------------------------------------------------------------ міст по USB: esptool-js
let esp = null;
async function espOff() { if (esp) { try { await esp.transport.disconnect(); } catch { /* порт уже закрито */ } esp = null; } }
async function espCheck() {
  go('espCheck'); await espOff(); S.mac = S.chip = null; S.alien = false; const { ESPLoader, Transport } = globalThis.ESPTOOL;
  esp = new ESPLoader({ transport: new Transport(S.sp, false), baudrate: 115200, romBaudrate: 115200, terminal: { clean() {}, writeLine: log, write: log } });
  try { S.chip = await esp.main(); S.mac = (await esp.chip.readMac(esp)).toLowerCase(); } catch (e) {
    log(e.message); const other = esp.chip && esp.chip.CHIP_NAME !== 'ESP32'; S.chip = other ? esp.chip.CHIP_NAME : null;
    await espOff(); if (/open/i.test(e.message) && /port/i.test(e.message)) throw new Fail('busy');
    if (!S.chip) S.alien = !!await listen(S.sp, /FZ-1 fw\d+/, T.alien || 4000).catch(() => null);
    return go('espNo');
  }
  if (esp.chip.CHIP_NAME !== 'ESP32') { S.chip = esp.chip.CHIP_NAME; await espOff(); return go('espNo'); }
  go('espConfirm');
}
async function espFlash() {
  S.busy = true; S.phase = 'write'; S.part = 0; go('espWrite'); let done = false;
  try {
    const f = brFw(), files = []; for (const x of DATA.bridge.usb) files.push({ address: x.at, data: await unpack(x) });
    files.push({ address: 0x10000, data: f.bytes || await unpack(f) }); const all = files.reduce((a, x) => a + x.data.length, 0), before = files.map((x, i) => files.slice(0, i).reduce((a, y) => a + y.data.length, 0));
    S.touched = true;
    await esp.writeFlash({ fileArray: files, flashMode: 'keep', flashFreq: 'keep', flashSize: 'keep', eraseAll: false, compress: true, reportProgress: (i, w, n) => tell('write', (before[i] + files[i].data.length * (n ? w / n : 1)) / all) });
    await esp.after('hard_reset'); done = true;
  } catch (e) { throw e instanceof Fail ? e : new Fail(/MD5/.test(e.message) ? 'verify' : !S.sp.readable || e.name === 'NetworkError' ? 'lost' : 'silent', e.message); } finally { await espOff(); if (!done) S.busy = false; }
  S.phase = 'start'; S.part = null; draw(true); S.up = !!await listen(S.sp, /\[MAIN\] ready/, T.ready || 20000, true).catch(() => null); S.busy = false; go('espDone');
}

// ------------------------------------------------------------ порт
async function pick(all) {
  try { S.sp = await navigator.serial.requestPort(all ? {} : { filters: USB }); } catch (e) {
    log(`port: ${e.name}`); if (e.name === 'NotFoundError') { S.none = true; return draw(); } throw new Fail('usb', e.message);
  }
  S.none = false; const i = S.sp.getInfo(); log(`port: ${(i.usbVendorId || 0).toString(16)}:${(i.usbProductId || 0).toString(16)}`);
  await (S.dev === 'box' ? boxCheck() : espCheck());
}
function tell(phase, part) {                              // поступ запису — без перемальовування сторінки
  const now = performance.now(); if (phase === S.phase && part < 1 && now - (S.told || 0) < 90) { S.part = part; return; }
  S.told = now; const other = phase !== S.phase; S.phase = phase; S.part = part;
  if (other) return draw(true);
  const b = $('#bar'); if (b) { b.value = part; $('#pct').textContent = Math.floor(part * 100) + ' %'; }
}

// ------------------------------------------------------------ сторінки
const btn = (act, text, go = false, more = '') => `<button type="button" data-do="${act}"${go ? ' class="go"' : ''}${more}>${text}</button>`;
const row = (...b) => `<div class="row">${b.join('')}</div>`;
const opt = (group, val, title, sub) => `<label class="opt"><input type="radio" name="${group}" value="${val}"${S[group] === val ? ' checked' : ''}><b>${title}</b>${sub ? `<small>${sub}</small>` : ''}</label>`;
const bar = title => `<h1 tabindex="-1">${title}</h1><progress id="bar" aria-label="${title}" ${S.part == null ? '' : `value="${S.part}"`}></progress><p class="pct"><span>${L('Кабель не від’єднуйте, сторінку не закривайте.', 'Do not unplug the cable or close this page.')}</span><span id="pct">${S.part == null ? '' : Math.floor(S.part * 100) + ' %'}</span></p>`;
const size = f => (f.size || f.bytes.length).toLocaleString(lang === 'uk' ? 'uk-UA' : 'en-GB');
const portRow = () => ({ win: 'USB-SERIAL CH340 (COM5)', mac: 'USB Serial (cu.usbserial-1420)', linux: 'USB Serial (ttyUSB0)' })[OS];
const dialog = () => `<div class="dlg" aria-hidden="true"><i>${L('Вікно браузера, приклад', 'The browser window, an example')}</i><b>${portRow()}</b><u><span>${L('Під’єднатися', 'Connect')}</span><span>${L('Скасувати', 'Cancel')}</span></u></div>`;
const noPort = () => `<details${S.none ? ' open' : ''}><summary>${L('Порту немає в списку', 'The port is not in the list')}</summary><div><ul class="do">
  <li>${L('Візьміть інший кабель USB: багато кабелів лише заряджають і даних не передають. Спробуйте й інше гніздо комп’ютера.', 'Try another USB cable: many cables only charge and carry no data. Try another socket of the computer too.')}</li>
  ${{ win: `<li>${L('Зачекайте хвилину: Windows сама встановлює драйвер CH340. Якщо не встановила, візьміть його в', 'Wait a minute: Windows installs the CH340 driver by itself. If it does not, get it from')} <a href="https://www.wch-ic.com/downloads/CH341SER_EXE.html" target="_blank" rel="noreferrer">wch-ic.com</a>${L(' (файл CH341SER) і під’єднайте плату ще раз.', ' (file CH341SER) and connect the board again.')}</li>`,
    mac: `<li>${L('Драйвер на Mac не потрібен.', 'The Mac needs no driver.')}</li>`,
    linux: `<li>${L('Дайте собі доступ до порту, потім вийдіть із системи й увійдіть знову:', 'Give yourself access to the port, then log out and in again:')} <code>sudo usermod -aG dialout $USER</code></li><li>${L('В Ubuntu порт може забирати програма brltty:', 'On Ubuntu the brltty program may take the port:')} <code>sudo apt remove brltty</code></li>` }[OS]}
  </ul>${btn('pickAll', L('Показати всі порти', 'Show all ports'))}</div></details>`;
const fileBox = (group, ext, f) => `<div class="field file" id="file-${group}"${S[group] === 'file' ? '' : ' hidden'}><label for="f-${group}">${L('Файл', 'File')} ${ext}</label><input type="file" id="f-${group}" accept="${ext}" data-file="${group}">${f ? `<small>${L('Вибрано', 'Chosen')}: ${esc(f.name)}</small>` : ''}</div>`;
const lead = s => `<p class="lead">${s}</p>`;
const again = () => row(btn('start', L('На початок', 'Back to the start'), true));
const talkRows = () => { const t = S.talk; return `<dl><dt>${L('Прошивка в блоці', 'Firmware in the box')}</dt><dd>${t.fw}</dd>
  <dt>${L('Налаштування', 'Settings')}</dt><dd>${t.kept ? L('збереглися', 'kept') : L('заводські: збережених не було', 'factory defaults: none were saved')}</dd>
  <dt>${L('Радіомодуль', 'Radio module')}</dt><dd>${t.nrf ? L('відповідає', 'answers') : L('не знайдено. Якщо його ще не припаяно, так і має бути', 'not found. If it is not soldered yet, that is expected')}</dd>
  <dt>${L('Екран', 'Screen')}</dt><dd>${t.oled ? L('відповідає', 'answers') : L('не знайдено. Якщо його ще не під’єднано, так і має бути', 'not found. If it is not connected yet, that is expected')}</dd></dl>`; };

const V = {
  start: () => `<h1 tabindex="-1">${L('Що прошити?', 'What do you want to flash?')}</h1>
    ${'serial' in navigator ? '' : `<div class="err"><p><b>${L('Цей браузер не працює з USB.', 'This browser cannot use USB.')}</b> ${L('Відкрийте цей самий файл у Google Chrome або Microsoft Edge. Міст по Wi-Fi можна прошити й тут.', 'Open this same file in Google Chrome or Microsoft Edge. The bridge can still be flashed over Wi-Fi here.')}</p></div>`}
    ${lead(L('Майстер веде по кроках. Нічого не записується, доки ви не натиснете «Записати».', 'The wizard goes step by step. Nothing is written until you press “Write”.'))}
    <div class="big">
      <button type="button" data-do="box"${'serial' in navigator ? '' : ' disabled'}><svg viewBox="0 0 64 64" fill="none" stroke="currentColor" stroke-width="3.2" stroke-linejoin="round" aria-hidden="true"><rect x="5" y="12" width="54" height="40" rx="5"/><rect x="13" y="20" width="22" height="14" rx="1.5"/><circle cx="47" cy="27" r="6.5"/><path d="M14 43h6M27 43h6M44 43h6" stroke-linecap="round"/></svg><b>${L('Блок FZ-1', 'FZ-1 box')}</b><span>${L('Привід фокуса й зуму. Плата Nano, кабель USB-C.', 'Focus and zoom drive. Nano board, USB-C cable.')}</span></button>
      <button type="button" data-do="bridge"><svg viewBox="0 0 64 64" fill="none" stroke="currentColor" stroke-width="3.2" stroke-linejoin="round" stroke-linecap="round" aria-hidden="true"><rect x="5" y="26" width="54" height="30" rx="4"/><rect x="13" y="33" width="28" height="16" rx="1.5"/><path d="M50 34v0M50 41v0M50 48v0M20 17a17 17 0 0 1 24 0M26 9.5a26 26 0 0 1 12 0"/></svg><b>${L('Міст BMPCC', 'BMPCC bridge')}</b><span>${L('Зв’язує камеру з Wi-Fi. Плата ESP32 з екраном, по Wi-Fi або кабелем.', 'Links the camera to Wi-Fi. ESP32 board with a screen, over Wi-Fi or by cable.')}</span></button>
    </div>`,

  box: () => `<h1 tabindex="-1">${L('Блок FZ-1: що зробити?', 'FZ-1 box: what to do?')}</h1>
    <fieldset><legend class="sr">${L('Дія', 'Action')}</legend>
    ${DATA.box.map((f, i) => opt('job', 'fw' + i, L(...f.title), L(...f.about))).join('')}
    ${opt('job', 'look', L('Лише подивитися, що в блоці', 'Only see what the box holds'), L('Нічого не записується.', 'Nothing is written.'))}
    ${opt('job', 'file', L('Записати прошивку з файлу .hex', 'Write firmware from a .hex file'), L('Наприклад, нову, яку зібрали самі.', 'For example, a new one you have built yourself.'))}${fileBox('job', '.hex', S.boxFile)}</fieldset>
    ${row(btn('boxNext', L('Далі', 'Next'), true), btn('start', L('Назад', 'Back')))}`,

  boxPort: () => `<h1 tabindex="-1">${L('Під’єднайте блок', 'Connect the box')}</h1><div class="two"><div><ol class="do">
    <li>${L('Міст BMPCC від’єднайте від цього комп’ютера: у нього така сама мікросхема USB, порти легко переплутати.', 'Unplug the BMPCC bridge from this computer: it has the same USB chip and the ports are easy to mix up.')}</li>
    <li>${L('Закрийте Arduino IDE та інші програми, які працюють із платою.', 'Close the Arduino IDE and other programs that use the board.')}</li>
    <li>${L('Під’єднайте блок кабелем USB-C, який передає дані. Живлення <span class="nb">9–12 В</span> і мотори не потрібні.', 'Connect the box with a USB-C cable that carries data. The <span class="nb">9–12 V</span> supply and the motors are not needed.')}</li>
    <li>${L(`Натисніть «Вибрати порт». У вікні браузера виберіть рядок на зразок <code>${portRow()}</code> і натисніть «Під’єднатися».`, `Press “Choose the port”. In the browser window pick a line like <code>${portRow()}</code> and press “Connect”.`)}</li></ol>
    ${S.none ? `<div class="warn"><p>${L('Порт не вибрано.', 'No port was chosen.')}</p></div>` : ''}
    ${row(btn('pick', L('Вибрати порт', 'Choose the port'), true), btn('box', L('Назад', 'Back')))}<br>${noPort()}</div>
    <div>${DATA.pic ? `<figure><img src="${DATA.pic}" width="480" height="${DATA.picH}" alt="${L('Лівий торець блока, на ньому гніздо USB-C', 'The left end of the box with the USB-C socket')}"><figcaption>${L('Гніздо USB-C — на лівому торці блока', 'The USB-C socket is on the left end of the box')}</figcaption></figure>` : ''}${dialog()}</div></div>`,

  boxCheck: () => `<h1 tabindex="-1">${L('Перевіряю плату', 'Checking the board')}</h1><progress aria-label="${L('Перевірка плати', 'Checking the board')}"></progress>${lead(L('Питаю в плати, хто вона. Нічого не записується, до 10 секунд.', 'Asking the board what it is. Nothing is written, up to 10 seconds.'))}`,

  boxNo: () => `<h1 class="bad" tabindex="-1">${S.alien ? L('Це міст BMPCC, а не блок FZ-1', 'This is the BMPCC bridge, not the FZ-1 box') : L('Плата не відповідає', 'The board does not answer')}</h1>
    <p><b>${L('Нічого не записано.', 'Nothing was written.')}</b></p>
    ${S.alien ? `<p>${L('Від’єднайте міст, під’єднайте блок і виберіть порт знову.', 'Unplug the bridge, connect the box and choose the port again.')}</p>` : `<ul class="do">
    <li>${L('Закрийте Arduino IDE: порт може тримати вона.', 'Close the Arduino IDE: it may be holding the port.')}</li>
    <li>${L('Натисніть кнопку RESET на Nano й одразу — «Спробувати ще раз».', 'Press the RESET button on the Nano and then at once “Try again”.')}</li>
    <li>${L('Перевірте, чи вибрано порт саме блока, а не іншого пристрою.', 'Check that the chosen port belongs to the box and not to another device.')}</li></ul>`}
    ${row(btn('boxCheck', L('Спробувати ще раз', 'Try again'), true), btn('pick', L('Вибрати інший порт', 'Choose another port')), btn('start', L('На початок', 'Back to the start')))}`,

  boxConfirm: () => { const f = boxFw(); return `<h1 tabindex="-1">${L('Плата відповідає. Записати прошивку?', 'The board answers. Write the firmware?')}</h1>
    <dl><dt>${L('Плата', 'Board')}</dt><dd>Nano (LGT8F328P), ${S.baud} ${L('бод', 'baud')}</dd><dt>${L('Прошивка', 'Firmware')}</dt><dd>${esc(f.name)}</dd><dt>${L('Час', 'Time')}</dt><dd>${L('близько пів хвилини', 'about half a minute')}</dd></dl>
    ${f.note ? `<div class="warn"><p>${L(...f.note)}</p></div>` : ''}<p>${L('Налаштування блока лишаться.', 'The settings of the box are kept.')}</p>
    ${row(btn('boxFlash', L('Записати', 'Write'), true), btn('start', L('Скасувати', 'Cancel')))}`; },

  boxWrite: () => bar(S.phase === 'write' ? L('Записую прошивку', 'Writing the firmware') : S.phase === 'verify' ? L('Звіряю записане', 'Verifying') : L('Записано і звірено. Чекаю, чи запуститься', 'Written and verified. Waiting for it to start')),

  boxDone: () => { const f = boxFw(), t = S.talk;
    if (!t) return `<h1 class="bad" tabindex="-1">${L('Записано, але блок не відгукнувся', 'Written, but the box did not answer')}</h1><p>${L('Запис звірено: у блоці саме цей файл. Подивіться на екран блока. Якщо він не працює, поверніть прошивку 1.', 'The write was verified: the box holds exactly this file. Look at the screen of the box. If it does not work, go back to firmware 1.')}</p>${row(btn('boxTalk', L('Запитати ще раз', 'Ask again'), true), btn('box', L('Вибрати іншу прошивку', 'Choose another firmware')), btn('start', L('На початок', 'Back to the start')))}`;
    if (f.fw && t.fw !== f.fw) return `<h1 class="bad" tabindex="-1">${L(`Чекали прошивку ${f.fw}, а блок назвав ${t.fw}`, `Firmware ${f.fw} was expected, but the box reports ${t.fw}`)}</h1>${talkRows()}${row(btn('boxFlash', L('Записати ще раз', 'Write again'), true), btn('start', L('На початок', 'Back to the start')))}`;
    return `<h1 class="ok" tabindex="-1">${L(`Готово: блок працює з прошивкою ${t.fw}`, `Done: the box runs firmware ${t.fw}`)}</h1>${talkRows()}
    <h2>${L('Що далі', 'What next')}</h2><ul class="do">${t.fw >= 3 ? `<li>${L('Міст має бути з прошивкою 2.2.13 або новішою: старіша такого блока не бачить.', 'The bridge needs firmware 2.2.13 or newer: an older one does not see this box.')}</li><li>${L('Наступні оновлення — без кабелю, з програми BMPCC Control: «Пристрій» → «Оновлення».', 'Next updates need no cable: BMPCC Control, “Device” → “Updates”.')}</li>` : ''}${t.fw >= 2 ? `<li>${L('Мова екрана: меню → МОВА / LANGUAGE.', 'Screen language: menu → МОВА / LANGUAGE.')}</li>` : ''}<li>${L(`Блок ще не вмикали? Перше вмикання — інструкція 1, аркуш ${DATA.sheet}.`, `Not switched on yet? The first switch-on is in instruction 1, sheet ${DATA.sheet}.`)}</li></ul>${again()}`; },

  boxLook: () => S.talk ? `<h1 class="ok" tabindex="-1">${L(`У блоці прошивка ${S.talk.fw}`, `The box holds firmware ${S.talk.fw}`)}</h1>${talkRows()}<p>${L('Нічого не записано.', 'Nothing was written.')}</p>${again()}`
    : `<h1 class="bad" tabindex="-1">${L('У Nano немає прошивки FZ-1', 'The Nano holds no FZ-1 firmware')}</h1><p>${L('Плата відповідає, але прошивки FZ-1 у ній немає або вона не запускається. Нічого не записано.', 'The board answers, but it holds no FZ-1 firmware or the firmware does not start. Nothing was written.')}</p>${row(btn('box', L('Записати прошивку', 'Write the firmware'), true), btn('start', L('На початок', 'Back to the start')))}`,

  bridge: () => `<h1 tabindex="-1">${L('Міст BMPCC: як прошити?', 'BMPCC bridge: how to flash?')}</h1>
    <fieldset><legend>${L('Спосіб', 'Way')}</legend>
    ${opt('way', 'wifi', L('По Wi-Fi', 'Over Wi-Fi'), L('Звичайний спосіб: міст увімкнено й він працює.', 'The usual way: the bridge is on and working.'))}
    ${opt('way', 'usb', L('Кабелем USB', 'By USB cable'), 'serial' in navigator ? L('Якщо плата нова або міст не вмикається.', 'For a new board, or when the bridge does not start.') : L('Лише у Chrome або Edge.', 'Only in Chrome or Edge.'))}</fieldset>
    <fieldset><legend>${L('Прошивка', 'Firmware')}</legend>
    ${DATA.bridge.fw.map((f, i) => opt('bridge', 'b' + i, L(...f.title), L(...f.about))).join('')}
    ${opt('bridge', 'file', L('З файлу .bin', 'From a .bin file'), '')}${fileBox('bridge', '.bin', S.brFile)}</fieldset>
    ${row(btn('brNext', L('Далі', 'Next'), true), btn('start', L('Назад', 'Back')))}`,

  wifi: () => `<h1 tabindex="-1">${L('Знайдіть міст у мережі', 'Find the bridge in the network')}</h1>
    <p>${L('Комп’ютер має бути в тій самій мережі, що й міст.', 'The computer must be in the same network as the bridge.')}</p>
    <div class="field"><label for="host">${L('Адреса моста', 'Address of the bridge')}</label><input type="text" id="host" value="${esc(S.host)}" autocomplete="off" autocapitalize="off" spellcheck="false" inputmode="url"${S.wait ? ' disabled' : ''}><small>${L('Вона є на екрані моста, угорі праворуч.', 'It is on the screen of the bridge, at the top right.')}</small></div>
    ${DATA.bridge.key ? '' : `<div class="field"><label for="key">${L('Пароль точки Wi-Fi моста', 'Password of the bridge’s own Wi-Fi')}</label><input type="text" id="key" value="${esc(S.key ?? DATA.bridge.defaultKey ?? '')}" autocomplete="off" autocapitalize="off" spellcheck="false"${S.wait ? ' disabled' : ''}><small>${L('Цим паролем міст дозволяє оновлення. Його задано в прошивці, у файлі config.h.', 'The bridge accepts updates with this password. It is set in the firmware, in the file config.h.')}</small></div>`}
    ${S.wait ? `<progress aria-label="${L('Зв’язок із мостом', 'Contacting the bridge')}"></progress>` : ''}
    ${row(btn('wifiFind', L('Перевірити зв’язок', 'Check the link'), true, S.wait ? ' disabled' : ''), btn('bridge', L('Назад', 'Back'), false, S.wait ? ' disabled' : ''))}`,

  wifiConfirm: () => S.st.recording ? `<h1 class="bad" tabindex="-1">${L('Камера пише. Прошивати не можна', 'The camera is recording. Do not flash')}</h1><p>${L('Зупиніть запис і перевірте зв’язок ще раз. Нічого не надіслано.', 'Stop recording and check the link again. Nothing was sent.')}</p>${row(btn('wifi', L('Назад', 'Back'), true))}`
    : `<h1 tabindex="-1">${L('Міст на зв’язку. Прошити?', 'The bridge answers. Flash it?')}</h1>
    <dl><dt>${L('Міст', 'Bridge')}</dt><dd>${esc(S.host)}</dd><dt>${L('Камера', 'Camera')}</dt><dd>${S.st.ble === 'connected' ? L('під’єднана, запис не йде', 'connected, not recording') : L('не під’єднана', 'not connected')}</dd><dt>${L('Прошивка', 'Firmware')}</dt><dd>${esc(brFw().name)}, ${size(brFw())} ${L('Б', 'bytes')}</dd></dl>
    <div class="warn"><p>${L('Не під час ефіру: близько хвилини не буде керування камерою і головою.', 'Not while on air: for about a minute there is no control of the camera and the head.')}</p></div>
    <p>${L('Сполучення з камерою, мережі Wi-Fi та калібрування лишаться.', 'Camera pairing, Wi-Fi networks and calibration are kept.')}</p>
    ${row(btn('wifiFlash', L('Записати', 'Write'), true), btn('start', L('Скасувати', 'Cancel')))}`,

  wifiWrite: () => `<h1 tabindex="-1">${S.phase === 'send' ? L('Надсилаю прошивку', 'Sending the firmware') : S.phase === 'trial' ? L('Міст перевіряє нову прошивку', 'The bridge is checking the new firmware') : L('Прийнято. Міст перезапускається', 'Accepted. The bridge is restarting')}</h1><progress aria-label="${L('Прошивання моста', 'Flashing the bridge')}"></progress>${lead(S.phase === 'send' ? L('До двох хвилин. На екрані моста йде смужка. Не вимикайте міст і не закривайте сторінку.', 'Up to two minutes. The screen of the bridge shows a bar. Do not switch the bridge off or close this page.') : S.phase === 'trial' ? L('До 20 секунд. Не вимикайте міст.', 'Up to 20 seconds. Do not switch the bridge off.') : L('Чекаю, доки він повернеться в мережу.', 'Waiting for it to come back to the network.'))}`,

  wifiDone: () => `<h1 class="ok" tabindex="-1">${L('Готово: міст знову на зв’язку', 'Done: the bridge is back')}</h1><p>${L('Прошивку прийнято, міст перезапустився і відповідає за адресою', 'The firmware was accepted; the bridge has restarted and answers at')} <a href="http://${esc(S.host)}/" target="_blank" rel="noreferrer">${esc(S.host)}</a>.</p>${S.ver ? `<p>${L('Прошивка моста', 'Bridge firmware')}: <b>${esc(S.ver)}</b>. ${L('Наступні оновлення моста й блока FZ-1 — з програми BMPCC Control: «Пристрій» → «Оновлення».', 'Next updates of the bridge and the FZ-1 box come from the BMPCC Control app: “Device” → “Updates”.')}</p>` : ''}${again()}`,

  espPort: () => `<h1 tabindex="-1">${L('Під’єднайте міст кабелем', 'Connect the bridge by cable')}</h1><div class="two"><div><ol class="do">
    <li>${L('Блок FZ-1 від’єднайте від цього комп’ютера: у нього така сама мікросхема USB.', 'Unplug the FZ-1 box from this computer: it has the same USB chip.')}</li>
    <li>${L('Під’єднайте міст кабелем USB, який передає дані.', 'Connect the bridge with a USB cable that carries data.')}</li>
    <li>${L(`Натисніть «Вибрати порт». У вікні браузера виберіть рядок на зразок <code>${portRow()}</code> і натисніть «Під’єднатися». Міст одразу перезапуститься.`, `Press “Choose the port”. In the browser window pick a line like <code>${portRow()}</code> and press “Connect”. The bridge restarts at once.`)}</li></ol>
    ${S.none ? `<div class="warn"><p>${L('Порт не вибрано.', 'No port was chosen.')}</p></div>` : ''}
    <div class="warn"><p>${L('Не під час ефіру: на кілька хвилин не буде керування камерою і головою.', 'Not while on air: for a few minutes there is no control of the camera and the head.')}</p></div>
    ${row(btn('pick', L('Вибрати порт', 'Choose the port'), true), btn('bridge', L('Назад', 'Back')))}<br>${noPort()}</div><div>${dialog()}</div></div>`,

  espCheck: () => `<h1 tabindex="-1">${L('Перевіряю плату', 'Checking the board')}</h1><progress aria-label="${L('Перевірка плати', 'Checking the board')}"></progress>${lead(L('Перезапускаю плату в режим запису й питаю, хто вона. Нічого не записується.', 'Restarting the board in download mode and asking what it is. Nothing is written.'))}`,

  espNo: () => S.alien || S.chip ? `<h1 class="bad" tabindex="-1">${S.alien ? L('Це блок FZ-1, а не міст', 'This is the FZ-1 box, not the bridge') : L('Це інша плата', 'This is another board')}</h1><p><b>${L('Нічого не записано.', 'Nothing was written.')}</b> ${S.alien ? L('Від’єднайте блок, під’єднайте міст і виберіть порт знову.', 'Unplug the box, connect the bridge and choose the port again.') : `${L('Відповіла', 'The answer came from')} ${esc(S.chip)}${L(', а потрібна звичайна ESP32.', ', but a plain ESP32 is needed.')}`}</p>${row(btn('pick', L('Вибрати інший порт', 'Choose another port'), true), btn('start', L('На початок', 'Back to the start')))}`
    : `<h1 class="bad" tabindex="-1">${L('Плата ESP32 не відповідає', 'No ESP32 board answers')}</h1><p><b>${L('Нічого не записано.', 'Nothing was written.')}</b></p><ul class="do">
    <li>${L('Затисніть на платі кнопку BOOT, натисніть «Спробувати ще раз» і тримайте, доки не з’явиться відповідь.', 'Hold the BOOT button on the board, press “Try again” and keep holding until the answer appears.')}</li>
    <li>${L('Перевірте кабель і чи вибрано порт саме моста.', 'Check the cable and that the chosen port belongs to the bridge.')}</li>
    <li>${L('Закрийте інші програми, які працюють із платою.', 'Close other programs that use the board.')}</li></ul>
    ${row(btn('espCheck', L('Спробувати ще раз', 'Try again'), true), btn('pick', L('Вибрати інший порт', 'Choose another port')), btn('start', L('На початок', 'Back to the start')))}`,

  espConfirm: () => { const mine = DATA.bridge.mac, other = mine && mine !== S.mac; return `<h1 tabindex="-1">${other ? L('Це не ваш міст. Усе одно записати?', 'This is not your bridge. Write anyway?') : L('Плата відповідає. Записати прошивку?', 'The board answers. Write the firmware?')}</h1>
    <dl><dt>${L('Плата', 'Board')}</dt><dd>${esc(S.chip)}</dd><dt>MAC</dt><dd>${esc(S.mac)}${other ? `; ${L('у вашого моста', 'your bridge has')} ${mine}` : mine ? ` — ${L('це ваш міст', 'this is your bridge')}` : ''}</dd><dt>${L('Прошивка', 'Firmware')}</dt><dd>${esc(brFw().name)}</dd><dt>${L('Час', 'Time')}</dt><dd>${L('2–3 хвилини', '2–3 minutes')}</dd></dl>
    ${other ? `<div class="err"><label class="check"><input type="checkbox" id="sure"><span>${L('Так, це плата для моста. Те, що в ній зараз, буде стерто.', 'Yes, this board is for the bridge. What it holds now will be erased.')}</span></label></div>` : `<p>${L('Сполучення з камерою, мережі Wi-Fi та калібрування лишаться.', 'Camera pairing, Wi-Fi networks and calibration are kept.')}</p>`}
    ${row(btn('espFlash', L('Записати', 'Write'), true, other ? ' disabled' : ''), btn('espCancel', L('Скасувати', 'Cancel')))}`; },

  espWrite: () => bar(S.phase === 'write' ? L('Записую прошивку', 'Writing the firmware') : L('Записано і звірено. Чекаю, чи запуститься', 'Written and verified. Waiting for it to start')),

  espDone: () => S.up ? `<h1 class="ok" tabindex="-1">${L('Готово: міст запустився', 'Done: the bridge has started')}</h1><p>${L('Записане звірено. Адреса моста — на його екрані, угорі праворуч.', 'The write was verified. The address of the bridge is on its screen, at the top right.')}</p><p>${L('Плата нова? Далі — перше налаштування: сполучення з камерою і мережа Wi-Fi, інструкція до моста.', 'A new board? Next is the first setup: camera pairing and the Wi-Fi network, see the bridge manual.')}</p>${again()}`
    : `<h1 class="bad" tabindex="-1">${L('Записано, але міст не відгукнувся', 'Written, but the bridge did not answer')}</h1><p>${L('Записане звірено. Від’єднайте кабель, під’єднайте знову й подивіться на екран моста. Якщо він порожній, запишіть ще раз.', 'The write was verified. Unplug the cable, plug it in again and look at the screen of the bridge. If it stays blank, write again.')}</p>${row(btn('pick', L('Спробувати ще раз', 'Try again'), true), btn('start', L('На початок', 'Back to the start')))}`,

  error: () => { const e = S.err, usb = S.dev === 'box' || S.way === 'usb', M = {
    busy: [L('Порт зайнятий', 'The port is busy'), L('Його тримає інша програма. Закрийте Arduino IDE та інші вкладки з цим майстром.', 'Another program is holding it. Close the Arduino IDE and other tabs with this wizard.') + (OS === 'linux' ? ' ' + L('Або немає доступу до порту:', 'Or you have no access to the port:') + ' <code>sudo usermod -aG dialout $USER</code>' : '')],
    lost: [L('Зв’язок із платою обірвався', 'The link to the board was lost'), L('Перевірте кабель USB і під’єднайте плату знову.', 'Check the USB cable and connect the board again.')],
    silent: [L('Плата перестала відповідати', 'The board stopped answering'), L('Спробуйте ще раз. Не допомогло — інший кабель USB або гніздо комп’ютера.', 'Try again. If it does not help, use another USB cable or socket.')],
    garbled: [L('Плата відповіла незрозуміло', 'The board gave a garbled answer'), L('Спробуйте ще раз. Не допомогло — інший кабель USB.', 'Try again. If it does not help, use another USB cable.')],
    verify: [L('Звірка не збіглася', 'The verification failed'), L('У пам’яті плати не те, що у файлі. Запишіть ще раз.', 'The memory of the board differs from the file. Write again.')],
    damaged: [L('Файл майстра пошкоджено', 'The wizard file is damaged'), L('Контрольна сума прошивки не збігається. Завантажте або розпакуйте майстер заново.', 'The checksum of the firmware does not match. Download or unpack the wizard again.')],
    nothex: [L('Це не файл прошивки .hex', 'This is not a .hex firmware file'), L('Виберіть файл, який створює Arduino IDE або build.sh.', 'Choose a file made by the Arduino IDE or build.sh.')],
    bootloader: [L('Цей файл пише поверх завантажувача', 'This file writes over the bootloader'), L('По USB такий файл записувати не можна: Nano перестане прошиватися.', 'Such a file must not be written over USB: the Nano could no longer be flashed.')],
    notbin: [L('Це не прошивка моста', 'This is not a bridge firmware'), L('Потрібен файл .bin для ESP32, до 1,9 МБ.', 'A .bin file for the ESP32 is needed, up to 1.9 MB.')],
    noanswer: [L('Міст не відповідає', 'The bridge does not answer'), L(`За адресою ${esc(S.host)} ніхто не відповів. Перевірте адресу на екрані моста і чи комп’ютер у тій самій мережі.`, `Nobody answered at ${esc(S.host)}. Check the address on the screen of the bridge and that the computer is in the same network.`) + (OS === 'mac' ? ' ' + L('Якщо Mac питає, чи дозволити браузеру шукати пристрої в мережі, дозвольте.', 'If the Mac asks whether the browser may find devices on the network, allow it.') : '')],
    notbridge: [L('Це не міст BMPCC', 'This is not the BMPCC bridge'), L(`За адресою ${esc(S.host)} відповідає інший пристрій.`, `Another device answers at ${esc(S.host)}.`)],
    badhost: [L('Перевірте адресу', 'Check the address'), L('Має бути на зразок 192.168.1.50 або bmpcc.local.', 'It should look like 192.168.1.50 or bmpcc.local.')],
    key: [L('Міст не прийняв пароль', 'The bridge did not accept the password'), L('Потрібен пароль його власної точки Wi-Fi. У мосту лишилася попередня прошивка.', 'It needs the password of its own Wi-Fi access point. The bridge keeps its previous firmware.')],
    brbusy: [L('Зараз міст не прийме прошивку', 'The bridge cannot take firmware now'), (e.more ? esc(e.more) + ' ' : '') + L('Нічого не записано.', 'Nothing was written.')],
    rolledback: [L('Міст повернув попередню прошивку', 'The bridge went back to its previous firmware'), L('Нова не запрацювала, тож він сам повернув попередню. Міст працює.', 'The new one did not start properly, so the bridge restored the previous one. The bridge works.')],
    refused: [L('Міст відмовив', 'The bridge refused'), L('У ньому лишилася попередня прошивка.', 'It keeps its previous firmware.') + (e.more ? ` <code>${esc(e.more)}</code>` : '')],
    sendlost: [L('Передача обірвалася', 'The transfer broke off'), L('Міст, найімовірніше, лишився з попередньою прошивкою. Перевірте зв’язок і спробуйте ще раз.', 'The bridge most likely keeps its previous firmware. Check the link and try again.')],
    noreturn: [L('Міст ще не повернувся', 'The bridge has not come back yet'), L('Прошивку він прийняв. Подивіться на його екран. Якщо він не вмикається, прошийте кабелем USB.', 'It accepted the firmware. Look at its screen. If it does not start, flash it by USB cable.')],
    usb: [L('Браузер не дав порт', 'The browser gave no port'), esc(e.more || '')],
    }, m = M[e.code] || [L('Щось пішло не так', 'Something went wrong'), esc(e.message)];
    return `<h1 class="bad" tabindex="-1">${m[0]}</h1><p>${m[1]}</p>
    <p><b>${S.touched && usb ? L('Запис могло бути розпочато: у платі може лишитися половина прошивки. Запишіть ще раз, це безпечно.', 'Writing may have started: the board may hold half of the firmware. Write again, it is safe.') : usb ? L('Нічого не записано.', 'Nothing was written.') : ''}</b></p>
    ${row(btn('retry', L('Спробувати ще раз', 'Try again'), true), btn('start', L('На початок', 'Back to the start')))}`; },
};
const STEPS = {
  box: () => [L('Дія', 'Action'), L('Під’єднання', 'Connect'), L('Перевірка', 'Check'), L('Запис', 'Writing'), L('Результат', 'Result')],
  wifi: () => [L('Спосіб', 'Way'), L('Зв’язок', 'Link'), L('Запис', 'Writing'), L('Результат', 'Result')],
  usb: () => [L('Спосіб', 'Way'), L('Під’єднання', 'Connect'), L('Перевірка', 'Check'), L('Запис', 'Writing'), L('Результат', 'Result')],
};
const AT = { box: 0, boxPort: 1, boxCheck: 2, boxNo: 2, boxConfirm: 2, boxWrite: 3, boxDone: 4, boxLook: 4, bridge: 0, wifi: 1, wifiConfirm: 1, wifiWrite: 2, wifiDone: 3, espPort: 1, espCheck: 2, espNo: 2, espConfirm: 2, espWrite: 3, espDone: 4 };

function draw(quiet) {                                    // quiet — та сама сторінка, фокус не переносити
  document.documentElement.lang = lang; document.title = L('Майстер прошивки — FZ-1 і міст BMPCC', 'Flashing wizard — FZ-1 and BMPCC bridge');
  $('#brand').innerHTML = `${L('Майстер прошивки', 'Flashing wizard')}<small>${L('FZ-1 і міст BMPCC', 'FZ-1 and BMPCC bridge')}</small>`; $('.skip').textContent = L('До змісту', 'Skip to content');
  for (const b of document.querySelectorAll('[data-lang]')) b.setAttribute('aria-pressed', b.dataset.lang === lang);
  const at = AT[S.view], st = $('#steps'), names = at === undefined ? null : STEPS[S.dev === 'box' ? 'box' : S.way](); st.hidden = !names;
  if (names) st.innerHTML = names.map((n, i) => `<li${i < at ? ' class="done"' : ''}${i === at ? ' aria-current="step"' : ''}>${n}</li>`).join('');
  $('#view').innerHTML = V[S.view]();
  const open = $('#foot details')?.open;
  $('#foot').innerHTML = `${DATA.private ? `<p>${L('У цьому файлі є пароль вашого моста: не викладайте його у відкритий доступ.', 'This file contains the password of your bridge: do not publish it.')}</p>` : ''}<details${open ? ' open' : ''}><summary>${L('Журнал', 'Log')}</summary><div><pre id="log"></pre>${btn('copyLog', L('Скопіювати журнал', 'Copy the log'))}</div></details>`; $('#log').textContent = LOG.join('\n');
  const h = $('#view h1'); if (h) { $('#say').textContent = h.textContent; if (!quiet) { h.focus(); scrollTo(0, 0); } }
}
function go(view) { S.view = view; draw(); }

// ------------------------------------------------------------ дії
async function takeFile(group, f) {                       // файл із диска: прочитати й одразу перевірити, чи це прошивка
  const x = { name: f.name, bytes: new Uint8Array(await f.arrayBuffer()) };
  if (group === 'job') { S.boxFile = null; parseHex(new TextDecoder().decode(x.bytes)); S.boxFile = x; } else {
    S.brFile = null; if (x.bytes[0] !== 0xe9 || x.bytes.length < 100000 || x.bytes.length > 1966080) throw new Fail('notbin'); S.brFile = x;
  }
  log(`${x.name}: sha256 ${await sha256(x.bytes)}`); draw(true);
}
const DO = {
  start: async () => { await espOff(); S.touched = false; S.none = false; go('start'); },
  box: () => { S.dev = 'box'; S.none = S.touched = false; go('box'); },
  bridge: () => { S.dev = 'bridge'; S.none = S.touched = false; go('bridge'); },
  boxNext: () => { if (S.job === 'file' && !S.boxFile) return $('#f-job').focus(); go('boxPort'); },
  brNext: () => { if (S.bridge === 'file' && !S.brFile) return $('#f-bridge').focus(); go(S.way === 'usb' ? 'espPort' : 'wifi'); },
  pick: () => pick(false), pickAll: () => pick(true), boxCheck, boxFlash, boxTalk: async () => { go('boxCheck'); await boxTalk(); go('boxDone'); },
  file: takeFile, wifi: () => go('wifi'), wifiFind, wifiFlash, espCheck, espFlash, espCancel: async () => { try { await esp?.after('hard_reset'); } catch { /* плата від’єднана */ } await DO.start(); },
  retry: () => (S.err.code === 'nothex' || S.err.code === 'bootloader' ? go('box') : S.err.code === 'notbin' ? go('bridge') : go(S.dev === 'box' ? 'boxPort' : S.way === 'usb' ? 'espPort' : 'wifi')),
  copyLog: async () => { await navigator.clipboard.writeText(LOG.join('\n')); $('#say').textContent = L('Журнал скопійовано', 'The log is copied'); },
};
let running = false;
async function run(name, ...a) {
  if (running && name !== 'copyLog') return; running = true;
  try { await DO[name](...a); } catch (e) { log(`${e.code || e.name}: ${e.message}${e.more ? ' — ' + e.more : ''}`); S.busy = S.wait = false; await espOff(); S.err = e; go('error'); } finally { running = false; }
}
document.addEventListener('click', e => {
  const l = e.target.closest('[data-lang]'), b = e.target.closest('[data-do]');
  if (l) { lang = l.dataset.lang; const h = $('#host')?.value, k = $('#key')?.value; if (h !== undefined) S.host = h; if (k !== undefined) S.key = k; draw(true); } else if (b) run(b.dataset.do);
});
document.addEventListener('change', e => {
  const f = e.target.dataset?.file;
  if (e.target.type === 'radio') { S[e.target.name] = e.target.value; const b = $('#file-' + e.target.name); if (b) b.hidden = e.target.value !== 'file'; }
  if (f && e.target.files[0]) run('file', f, e.target.files[0]);
  if (e.target.id === 'sure') $('[data-do=espFlash]').disabled = !e.target.checked;
});
document.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.matches('#host,#key')) run('wifiFind'); });
addEventListener('beforeunload', e => { if (S.busy) { e.preventDefault(); e.returnValue = ''; } });
draw(true);
