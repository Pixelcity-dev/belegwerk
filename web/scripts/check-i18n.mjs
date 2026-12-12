// Fails on: keys used in code but missing in a catalogue, keys present in only one catalogue, and
// hard-coded visible text in JSX. Run with --missing to print the missing keys only.
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join } from "node:path";

const root = new URL("../src/", import.meta.url).pathname;
const flat = (o, p = "") => Object.entries(o).flatMap(([k, v]) => (v && typeof v === "object" ? flat(v, `${p}${k}.`) : [`${p}${k}`]));
const de = new Set(flat(JSON.parse(readFileSync(join(root, "i18n/de.json"), "utf8"))));
const en = new Set(flat(JSON.parse(readFileSync(join(root, "i18n/en.json"), "utf8"))));
const files = (d) => readdirSync(d).flatMap((f) => (statSync(join(d, f)).isDirectory() ? files(join(d, f)) : [join(d, f)])).filter((f) => /\.tsx?$/.test(f) && !f.includes(".test."));

// plural keys: i18next resolves key -> key_one / key_other
const has = (set, k) => set.has(k) || (set.has(`${k}_one`) && set.has(`${k}_other`));
const used = new Set(), prefixes = new Set(), hardcoded = [];
const ALLOWED_TEXT = new Set(["Belegwerk", "Belegwerk by Pixelcity", "Belegwerk by Pixelcity · 0.1.0", "Deutsch", "English", "SHA-256", "PDF/A", "EN", "DE"]);

for (const f of files(root)) {
  const src = readFileSync(f, "utf8");
  for (const m of src.matchAll(/\bt\(\s*"([\w.\-[\]]+)"/g)) used.add(m[1]);
  for (const m of src.matchAll(/\bt\(\s*`([\w.]+)\.\$\{/g)) prefixes.add(m[1]);
  if (f.endsWith(".tsx")) {
    for (const m of src.matchAll(/>\s*([^<>{}\n]*[A-Za-zÄÖÜäöüß]{3,}[^<>{}\n]*?)\s*</g)) {
      const text = m[1].trim();
      const looksLikeCode = /[?=()[\]"`;]|&&|\bapi\.|^[:)]/.test(text);
      if (text && !ALLOWED_TEXT.has(text) && !looksLikeCode) hardcoded.push(`${f.replace(root, "")}: "${text}"`);
    }
  }
}

const problems = [];
for (const k of used) {
  if (!has(de, k)) problems.push(`missing in de: ${k}`);
  if (!has(en, k)) problems.push(`missing in en: ${k}`);
}
for (const p of prefixes) {
  if (![...de].some((k) => k.startsWith(p + "."))) problems.push(`missing family in de: ${p}.*`);
  if (![...en].some((k) => k.startsWith(p + "."))) problems.push(`missing family in en: ${p}.*`);
}
for (const k of de) if (!en.has(k)) problems.push(`only in de: ${k}`);
for (const k of en) if (!de.has(k)) problems.push(`only in en: ${k}`);
for (const h of hardcoded) problems.push(`hard-coded text: ${h}`);

if (process.argv.includes("--missing")) {
  console.log([...used].filter((k) => !has(de, k)).sort().join("\n"));
  process.exit(0);
}
if (problems.length) {
  console.error(problems.join("\n"));
  console.error(`${problems.length} i18n problem(s)`);
  process.exit(1);
}
console.log(`i18n ok: ${used.size} keys, ${prefixes.size} key families, de and en in sync`);
