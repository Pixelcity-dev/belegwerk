// Fails when a token pair is below WCAG 2.2 AA: 4.5:1 for text, 3:1 for control boundaries and chart marks.
import { readFileSync } from "node:fs";

const css = readFileSync(new URL("../src/styles/tokens.css", import.meta.url), "utf8");
const root = css.slice(css.indexOf(":root {"), css.indexOf("}", css.indexOf(":root {")));
const t = Object.fromEntries([...root.matchAll(/--([\w-]+):\s*(#[0-9A-Fa-f]{6})/g)].map((m) => [m[1], m[2]]));
t.white = "#FFFFFF";

const lum = (hex) => {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
    .map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};
export const ratio = (a, b) => {
  const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p);
  return (x + 0.05) / (y + 0.05);
};

const text = [
  ["text", "bg-surface"], ["text", "bg-canvas"], ["text", "bg-subtle"],
  ["text-secondary", "bg-surface"], ["text-secondary", "bg-canvas"], ["text-secondary", "bg-subtle"],
  ["text-tertiary", "bg-surface"], ["text-tertiary", "bg-canvas"],
  ["accent", "bg-surface"], ["accent", "bg-canvas"], ["accent", "accent-subtle"],
  ["white", "accent"], ["white", "accent-hover"], ["white", "danger"],
  ["success", "success-bg"], ["warning", "warning-bg"], ["danger", "danger-bg"],
  ["success", "bg-surface"], ["warning", "bg-surface"], ["danger", "bg-surface"],
];
const nonText = [
  ["border-input", "bg-surface"], ["border-input", "bg-canvas"], ["accent", "bg-surface"],
  ...[1, 2, 3, 4, 5, 6].map((i) => [`chart-${i}`, "bg-surface"]),
];

let failed = 0;
const check = (pairs, min) => {
  for (const [fg, bg] of pairs) {
    if (!t[fg] || !t[bg]) { console.error(`missing token ${fg} or ${bg}`); failed++; continue; }
    const r = ratio(t[fg], t[bg]);
    const ok = r >= min;
    if (!ok) failed++;
    console.log(`${ok ? "ok  " : "FAIL"} ${r.toFixed(2).padStart(5)}:1 >= ${min}  ${fg} on ${bg}`);
  }
};
check(text, 4.5);
check(nonText, 3);
if (failed) { console.error(`${failed} contrast check(s) failed`); process.exit(1); }
