// Автоматический поиск моста. Порядок (от быстрого к медленному):
//   1. сохранённый адрес, bmpcc.local, 192.168.4.1 (своя точка моста);
//   2. DNS-SD/mDNS средствами оболочки: Electron (multicast-dns) и Android (NsdManager) ищут службу _bmpcc._tcp и имя bmpcc.local
//      напрямую, не завися от того, умеет ли система превращать *.local в адрес;
//   3. перебор адресов своей подсети /24 (по сети оболочки или по подсети сохранённого адреса).
import { probe, discover as scanSubnets } from './camera.js';

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function normalizeList(r) {
  if (typeof r === 'string') { try { r = JSON.parse(r); } catch { r = []; } }
  return (Array.isArray(r) ? r : []).map((x) => (typeof x === 'string' ? { host: x } : x)).filter((x) => x && x.host);
}

// Результаты DNS-SD от оболочки: Electron — Promise со списком, Android — startDiscover()/discoverResults()
export async function nativeDiscover(native, ms = 3000) {
  if (!native) return [];
  try {
    if (native.discover) return normalizeList(await native.discover());
    if (native.startDiscover) {
      native.startDiscover();
      const t0 = Date.now();
      let list = [];
      while (Date.now() - t0 < ms) {
        await sleep(400);
        list = normalizeList(native.discoverResults());
        if (list.length) break;
      }
      if (native.stopDiscover) native.stopDiscover();
      return list;
    }
  } catch (e) { console.warn('native discover failed', e); }
  return [];
}

async function nativeSubnets(native) {
  if (!native || !native.subnets) return [];
  let l = await native.subnets();
  if (typeof l === 'string') { try { l = JSON.parse(l); } catch { l = []; } }
  return Array.isArray(l) ? l : [];
}

// Возвращает {base, info} или null. scan=false — без перебора подсети (быстрый режим).
export async function autoFind({ hints = [], native = null, onStatus = () => {}, signal = null, scan = true } = {}) {
  const tried = new Set();
  const tryHosts = async (hosts, label) => {
    const list = hosts.filter((h) => h && !tried.has(h));
    list.forEach((h) => tried.add(h));
    if (!list.length) return null;
    onStatus(label);
    const results = await Promise.all(list.map((h) => probe(h, 1500)));
    return results.find(Boolean) || null;
  };

  let r = await tryHosts([...hints, 'bmpcc.local', '192.168.4.1'], 'f_quick');
  if (r || (signal && signal.aborted)) return r;

  onStatus('f_mdns');
  const found = await nativeDiscover(native);
  r = await tryHosts(found.map((x) => x.host), 'f_check');
  if (r || !scan || (signal && signal.aborted)) return r;

  const prefixes = new Set(await nativeSubnets(native));
  for (const h of hints) { const m = String(h || '').match(/(\d+\.\d+\.\d+)\.\d+/); if (m) prefixes.add(m[1] + '.'); }
  // Нет сведений о сети (обычный браузер, адрес не сохранён) — пробуем самые частые домашние подсети
  if (!prefixes.size) ['192.168.1.', '192.168.0.', '10.0.0.', '192.168.100.'].forEach((p) => prefixes.add(p));
  return scanSubnets({ prefixes: [...prefixes], signal, onProgress: (d, n) => onStatus('f_scan', d, n) });
}
