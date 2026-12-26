// Точка входа: соединение с мостом (с автоматическим поиском), настройки в localStorage, запуск интерфейса.
import { Bridge, Camera } from './camera.js';
import { autoFind } from './discover.js';
import { mountApp, toast } from './ui.js';
import { t } from './i18n.js';

const prefs = {
  get(k) { try { return JSON.parse(localStorage.getItem('bmpcc.' + k)); } catch { return null; } },
  set(k, v) { try { localStorage.setItem('bmpcc.' + k, JSON.stringify(v)); } catch { /* приватный режим */ } },
};

const bridge = new Bridge();
const cam = new Camera(bridge);
const native = window.bmpccNative || null;       // мост к оболочке (Electron / Android): подсети, DNS-SD
bridge.finding = '';                              // код текущего этапа поиска (i18n.js, '' — поиск не идёт)
bridge.findingArgs = [];
window.__bmpcc = { bridge, cam, prefs };          // для отладки и автотестов

// Адрес моста: из ?host=… (удобно для ярлыков), иначе сохранённый, иначе — если страницу отдал сам мост, его адрес
const q = new URLSearchParams(location.search).get('host');
let host = q || prefs.get('host');
if (!host && /^https?:$/.test(location.protocol) && !['localhost', '127.0.0.1'].includes(location.hostname)) host = location.host;
if (host) bridge.setBase(host);

mountApp(document.getElementById('app'), { bridge, cam, prefs, native });
['pointerdown', 'keydown', 'wheel'].forEach((ev) => document.addEventListener(ev, () => bridge.touch(), { passive: true }));   // работают с пультом — опрос чаще
bridge.start();
bridge.on('online', (v) => { if (v && bridge.base) prefs.set('host', bridge.base); });   // запомнить рабочий адрес

// ---- Автоматический поиск моста ----
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let finding = false;

export async function findBridge({ scan = true } = {}) {
  if (finding) return null;
  finding = true;
  bridge.finding = 'f_start';
  bridge.findingArgs = [];
  bridge.emit('finding', bridge.finding);
  try {
    const r = await autoFind({
      hints: [prefs.get('host'), bridge.base].filter(Boolean), native, scan,
      onStatus: (s, ...a) => { bridge.finding = s; bridge.findingArgs = a; bridge.emit('finding', s); },
    });
    if (r) {
      if (r.base !== bridge.base) {
        prefs.set('host', r.base);
        bridge.setBase(r.base);
        toast(t('f_found', r.base.replace(/^https?:\/\//, '')));
      }
      return r;
    }
  } finally {
    finding = false;
    bridge.finding = '';
    bridge.emit('finding', '');
  }
  return null;
}
window.__bmpcc.findBridge = findBridge;

// Пока связи с мостом нет — ищем его сами. Быстро и тихо: сохранённый адрес, bmpcc.local, своя точка моста, mDNS.
// Перебор всех адресов сети (254 запроса) забивает Wi-Fi — только если моста нет дольше минуты, и не чаще раза в 2 мин.
(async function keepBridge() {
  let lastOnline = Date.now(), lastScan = 0;
  if (q) return;                                   // адрес задан в самой ссылке (?host=…) — другой мост вместо него не подставляем
  for (;;) {
    if (bridge.online) { lastOnline = Date.now(); await sleep(2000); continue; }
    await sleep(bridge.base ? 3000 : 300);
    if (bridge.online) continue;
    const longOff = !bridge.base || Date.now() - lastOnline > 60000;
    const scan = longOff && Date.now() - lastScan > 120000;
    if (scan) lastScan = Date.now();
    const r = await findBridge({ scan });
    if (!r) await sleep(longOff ? 8000 : 2000);
  }
})();
