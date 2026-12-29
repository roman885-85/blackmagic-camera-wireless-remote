// Имена, которых нет: функция обращается к переменной, не объявленной ни в ней, ни вокруг. Сборка такое пропускает, а в браузере действие
// молча не выполняется (25.12.2026: «−» и «+» диафрагмы не работали — `cam` вне функции страницы). Разбор — acorn из самой Node.
//   node --expose-internals web/test/names.test.mjs [папка с .js]
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const req = createRequire(import.meta.url);
let parse;
try { ({ parse } = req('internal/deps/acorn/acorn/dist/acorn')); } catch { console.log('пропущено: нужен node --expose-internals'); process.exit(0); }

const KNOWN = new Set(`undefined NaN Infinity globalThis window document location history navigator screen localStorage sessionStorage console performance crypto
  Object Array String Number Boolean Symbol BigInt Math Date JSON RegExp Map Set WeakMap WeakSet Promise Proxy Reflect Error TypeError RangeError Intl
  ArrayBuffer DataView Uint8Array Int8Array Uint16Array Int16Array Uint32Array Int32Array Float32Array Float64Array BigInt64Array BigUint64Array TextEncoder TextDecoder
  parseInt parseFloat isNaN isFinite encodeURIComponent decodeURIComponent atob btoa structuredClone queueMicrotask
  setTimeout clearTimeout setInterval clearInterval requestAnimationFrame cancelAnimationFrame matchMedia getComputedStyle
  fetch XMLHttpRequest Request Response Headers AbortController AbortSignal URL URLSearchParams Blob File FileReader FormData Image Audio Event CustomEvent EventTarget
  Element HTMLElement Node DOMParser MutationObserver ResizeObserver IntersectionObserver WebSocket Worker CSS alert confirm prompt arguments innerWidth innerHeight
  devicePixelRatio open close scrollTo addEventListener removeEventListener dispatchEvent PointerEvent KeyboardEvent MouseEvent`.split(/\s+/));

const names = (p, out = []) => {                                     // имена, которые объявляет образец (в том числе разбор {a, b: [c]})
  if (!p) return out;
  if (p.type === 'Identifier') out.push(p.name);
  else if (p.type === 'ObjectPattern') p.properties.forEach((x) => names(x.type === 'RestElement' ? x.argument : x.value, out));
  else if (p.type === 'ArrayPattern') p.elements.forEach((x) => names(x, out));
  else if (p.type === 'AssignmentPattern') names(p.left, out);
  else if (p.type === 'RestElement') names(p.argument, out);
  return out;
};
const FN = new Set(['FunctionDeclaration', 'FunctionExpression', 'ArrowFunctionExpression']);
const kids = (n) => Object.entries(n).flatMap(([k, v]) => (k === 'type' || k === 'loc' ? [] : Array.isArray(v) ? v : [v])).filter((x) => x && typeof x.type === 'string');
/** Объявления этого блока; var и функции поднимаются до функции — для проверки хватает того, что они где-то в ней есть. */
function declared(body, out = new Set(), deep = true) {
  for (const n of body) {
    if (!n) continue;
    if (n.type === 'VariableDeclaration') { if (deep || n.kind === 'var') n.declarations.forEach((d) => names(d.id).forEach((x) => out.add(x))); }
    else if (n.type === 'FunctionDeclaration' || n.type === 'ClassDeclaration') { if (deep) out.add(n.id.name); }
    else if (n.type === 'ImportDeclaration') n.specifiers.forEach((s) => out.add(s.local.name));
    else if (n.type.startsWith('Export') && n.declaration && n.declaration.type) declared([n.declaration], out, deep);
    if (!FN.has(n.type) && n.type !== 'VariableDeclaration' && !n.type.startsWith('Class')) declared(kids(n).filter((x) => !FN.has(x.type)), out, false);
  }
  return out;
}
function check(file) {
  const src = fs.readFileSync(file, 'utf8'), bad = [];
  const ast = parse(src, { ecmaVersion: 'latest', sourceType: 'module', locations: true });
  const pat = (p, env) => {                                          // значения по умолчанию и вычисляемые ключи внутри образца — это уже выражения
    if (!p) return;
    if (p.type === 'AssignmentPattern') { pat(p.left, env); walk(p.right, env); }
    else if (p.type === 'ObjectPattern') p.properties.forEach((x) => { if (x.type === 'RestElement') return pat(x.argument, env); if (x.computed) walk(x.key, env); pat(x.value, env); });
    else if (p.type === 'ArrayPattern') p.elements.forEach((x) => pat(x, env));
    else if (p.type === 'RestElement') pat(p.argument, env);
    else if (p.type !== 'Identifier') walk(p, env);
  };
  const walk = (n, env) => {
    if (!n) return;
    const has = (x) => { for (let e = env; e; e = e.up) if (e.set.has(x)) return true; return KNOWN.has(x); };
    if (n.type === 'Identifier') { if (!has(n.name)) bad.push(`${path.basename(file)}:${n.loc.start.line} ${n.name}`); return; }
    if (FN.has(n.type)) {
      const set = new Set(n.params.flatMap((p) => names(p))); if (n.id) set.add(n.id.name);
      const e = { set, up: env }; n.params.forEach((p) => pat(p, e));
      if (n.body.type === 'BlockStatement') walk(n.body, e); else walk(n.body, e);
      return;
    }
    if (n.type === 'Program' || n.type === 'BlockStatement' || n.type === 'StaticBlock') { const e = { set: declared(n.body), up: env }; n.body.forEach((x) => walk(x, e)); return; }
    if (n.type === 'SwitchStatement') { walk(n.discriminant, env); const e = { set: declared(n.cases.flatMap((c) => c.consequent)), up: env }; n.cases.forEach((c) => { walk(c.test, e); c.consequent.forEach((x) => walk(x, e)); }); return; }
    if (n.type === 'ForStatement' || n.type === 'ForOfStatement' || n.type === 'ForInStatement') {
      const first = n.type === 'ForStatement' ? n.init : n.left, e = { set: declared(first ? [first] : []), up: env };
      for (const x of n.type === 'ForStatement' ? [n.init, n.test, n.update, n.body] : [n.left, n.right, n.body]) walk(x, e);
      return;
    }
    if (n.type === 'CatchClause') { const e = { set: new Set(names(n.param)), up: env }; walk(n.body, e); return; }
    if (n.type === 'VariableDeclarator') { pat(n.id, env); walk(n.init, env); return; }
    if (n.type === 'AssignmentExpression') { if (n.left.type.endsWith('Pattern')) { names(n.left).forEach((x) => { if (!has(x)) bad.push(`${path.basename(file)}:${n.loc.start.line} ${x}`); }); pat(n.left, env); } else walk(n.left, env); walk(n.right, env); return; }
    if (n.type === 'MemberExpression') { walk(n.object, env); if (n.computed) walk(n.property, env); return; }
    if (n.type === 'Property' || n.type === 'PropertyDefinition' || n.type === 'MethodDefinition') { if (n.computed) walk(n.key, env); walk(n.value, env); return; }
    if (n.type === 'ClassDeclaration' || n.type === 'ClassExpression') { walk(n.superClass, env); n.body.body.forEach((x) => walk(x, env)); return; }
    if (n.type === 'LabeledStatement') { walk(n.body, env); return; }
    if (n.type === 'BreakStatement' || n.type === 'ContinueStatement' || n.type === 'ImportDeclaration' || n.type === 'MetaProperty') return;
    if (n.type.startsWith('Export')) { if (n.declaration) walk(n.declaration, env); else if (!n.source) (n.specifiers || []).forEach((s) => walk(s.local, env)); return; }
    kids(n).forEach((x) => walk(x, env));
  };
  walk(ast, null);
  return bad;
}
const dir = process.argv[2] || path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const files = fs.readdirSync(dir).filter((f) => f.endsWith('.js') && !f.includes('bundle'));
const bad = files.flatMap((f) => check(path.join(dir, f)));
if (bad.length) { console.log(`имён, которых нет: ${bad.length}\n  ` + bad.join('\n  ')); process.exit(1); }
console.log(`ok все имена объявлены (файлов: ${files.length})`);
