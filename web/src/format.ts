import i18n from "./i18n";

const locale = () => (i18n.language === "en" ? "en-GB" : "de-DE");

/** Money from a decimal string or number; never parsed into arithmetic, only displayed. */
export function money(v: string | number | null | undefined, currency = "EUR"): string {
  if (v === null || v === undefined || v === "") return "–";
  return new Intl.NumberFormat(locale(), { style: "currency", currency }).format(Number(v));
}

export function num(v: number | string | null | undefined, digits = 0): string {
  if (v === null || v === undefined) return "–";
  return new Intl.NumberFormat(locale(), { maximumFractionDigits: digits, minimumFractionDigits: digits }).format(Number(v));
}

export function date(v: string | null | undefined): string {
  if (!v) return "–";
  const d = v.length === 10 ? new Date(v + "T00:00:00") : new Date(v);
  return new Intl.DateTimeFormat(locale(), { day: "2-digit", month: "2-digit", year: "numeric" }).format(d);
}

export function dateTime(v: string | null | undefined): string {
  if (!v) return "–";
  return new Intl.DateTimeFormat(locale(), { day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit" }).format(new Date(v));
}

export function bytes(n: number): string {
  if (n < 1024) return `${num(n)} B`;
  if (n < 1024 * 1024) return `${num(n / 1024, 1)} KB`;
  if (n < 1024 ** 3) return `${num(n / 1024 / 1024, 1)} MB`;
  return `${num(n / 1024 ** 3, 2)} GB`;
}

export function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}
