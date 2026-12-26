// Генерує shared/src/ua/bmpcc/control/core/ParamTable.kt з таблиці протоколу (clients/web/protocol.js, layout.js, ru.js).
// Таблиця протоколу — одна на всі клієнти (це дані протоколу Blackmagic, не інтерфейс); програма тримає її як власний
// скомпільований ресурс. Запуск: node tools/gen-params.mjs
import { writeFileSync } from 'node:fs';
import { PARAMS, CODEC_VARIANTS, COMPAT, COMPAT_NONE, tx } from '../../web/protocol.js';
import { ALT_FORMS, SECTIONS } from '../../web/layout.js';

const q = (s) => JSON.stringify(String(s ?? ''));
const L = (v) => (v && typeof v === 'object' && 'uk' in v)
  ? `T(${q(tx(v, 'uk'))}, ${q(tx(v, 'en'))}, ${q(tx(v, 'ru'))})`
  : `T(${q(v)})`;
const num = (v) => (v === undefined || v === null ? 'null' : Number.isInteger(v) ? `${v}.0` : `${v}`);
const opts = (a) => (a ? `listOf(${a.map(([v, l]) => `${v} to ${L(l)}`).join(', ')})` : 'emptyList()');

function field(f) {
  return `F(K.${f.k.toUpperCase()}, ${L(f.name)}, min = ${num(f.min)}, max = ${num(f.max)}, step = ${num(f.step)}, ` +
    `unit = ${f.unit ? q(f.unit) : 'null'}, dec = ${f.dec ?? 'null'}, def = ${num(f.def)}, scale = ${num(f.scale)}, ` +
    `fnumber = ${f.conv === 'fnumber'}, spring = ${!!f.spring}, hidden = ${!!f.hidden}, ` +
    `options = ${opts(f.options)}, bits = ${opts(f.bits)})`;
}
const params = PARAMS.map((p) => `    P(${p.cat}, ${p.param}, ${L(p.name)}, ${p.type}, ${p.d ? L(p.d) : 'T("")'}, ` +
  `action = ${!!p.action}, danger = ${!!p.danger}, readonly = ${!!p.readonly}, inferred = ${!!p.inferred}, ` +
  `boolVoid = ${!!p.boolVoid}, special = ${p.special ? q(p.special) : 'null'},\n      fields = listOf(${(p.fields || []).map(field).join(',\n        ')})),`);
const codec = Object.entries(CODEC_VARIANTS).map(([k, v]) => `    ${k} to ${opts(v)},`);
const compat = COMPAT.map((c) => `    Compat(${q(c.name)}, Regex(${q(c.re.source)}, RegexOption.IGNORE_CASE), ${q(c.status)}, ${L(c.note)}),`);
const alt = ALT_FORMS.map((g) => `    listOf(${g.map(q).join(', ')}),`);
const secs = SECTIONS.filter((x) => x.cards).map((x) => `    Section(${q(x.id)}, ${L(x.name)}, listOf(${x.cards.map((c) => `Group(${L(c.name)}, listOf(${[...(c.keys || []), ...(c.grid || [])].map(q).join(', ')}), grid = ${!!c.grid})`).join(',\n      ')})),`);

const out = `// Згенеровано tools/gen-params.mjs з clients/web/protocol.js — не править руками.
package ua.bmpcc.control.core

val PARAMS: List<P> = listOf(
${params.join('\n')}
)

val CODEC_VARIANTS: Map<Int, List<Pair<Int, T>>> = mapOf(
${codec.join('\n')}
)

val COMPAT: List<Compat> = listOf(
${compat.join('\n')}
)
val COMPAT_NONE = ${L(COMPAT_NONE)}

val ALT_FORMS: List<List<String>> = listOf(
${alt.join('\n')}
)

// Розділи параметрів (групи карток) — з clients/web/layout.js
val SECTIONS: List<Section> = listOf(
${secs.join('\n')}
)
`;
writeFileSync(new URL('../shared/src/ua/bmpcc/control/core/ParamTable.kt', import.meta.url), out);
console.log(`ParamTable.kt: ${PARAMS.length} параметрів`);
