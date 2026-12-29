// fw-pack.mjs міст.bin блок.fz1 тека config.h — перевірити образи й покласти в програму (викликає fw-pack.sh)
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
const [bridge, unit, out, config] = process.argv.slice(2);
const sha = (b) => crypto.createHash('sha256').update(b).digest('hex');
const crc16 = (b) => { let c = 0xFFFF; for (const x of b) { c ^= x; for (let i = 0; i < 8; i++) c = c & 1 ? c >> 1 ^ 0x8408 : c >> 1; } return c; };
const stop = (t) => { console.error('fw-pack: ' + t); process.exit(1); };
const b = fs.readFileSync(bridge), u = fs.readFileSync(unit);
const m = /@BMPCC-BRIDGE:([\d.]+):esp32-32e@/.exec(b.toString('latin1'));
if (b[0] !== 0xE9 || !m) stop('це не образ моста');
// у загальному образі — стандартний ключ, пароля з src/config.h у ньому бути не може
const KEY = 'bmpcc-bridge';
const own = /AP_PASSWORD\s+"([^"]+)"/.exec(fs.readFileSync(config, 'utf8'))?.[1];
if (own && own !== KEY && b.includes(Buffer.from(own))) stop('в образі лишився власний пароль точки моста');
if (!b.includes(Buffer.from(KEY))) stop('в образі немає стандартного ключа');
if (u.subarray(0, 4).toString('latin1') !== 'FZ1A' || u.readUInt16LE(6) !== u.length || crc16(u.subarray(6)) !== u.readUInt16LE(4)) stop('образ FZ-1 пошкоджений');
const fv = u.subarray(12, 24).toString('latin1').replace(/\0.*/s, '');
fs.mkdirSync(out, { recursive: true });
for (const f of fs.readdirSync(out)) if (/\.(bin|fz1|json)$/.test(f)) fs.unlinkSync(path.join(out, f));
const list = { bridge: { version: m[1], file: `bmpcc-bridge-${m[1]}.bin`, size: b.length, sha256: sha(b) }, fz1: { version: fv, file: `FZ1-${fv}.fz1`, size: u.length, sha256: sha(u) } };
fs.writeFileSync(path.join(out, list.bridge.file), b); fs.writeFileSync(path.join(out, list.fz1.file), u);
fs.writeFileSync(path.join(out, 'manifest.json'), JSON.stringify(list, null, 1) + '\n');
console.log(`міст ${m[1]} · ${b.length} Б · FZ-1 ${fv} · ${u.length} Б → ${path.relative(process.cwd(), out)}`);
