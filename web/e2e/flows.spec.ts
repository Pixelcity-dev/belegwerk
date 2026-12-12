import { expect, test, type Page } from "@playwright/test";
import { createHmac } from "node:crypto";
import { readFileSync, writeFileSync, mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const email = process.env.BELEGWERK_EMAIL ?? "erika@beispiel.invalid";
const password = process.env.BELEGWERK_PASSWORD ?? "korrekt-pferd-batterie";
const suite = process.env.KOSIT_SUITE ?? "../.cache/kosit/suite";
const H = { "X-Belegwerk-Request": "1" };

test.describe.configure({ mode: "serial" });

async function login(page: Page, code?: string) {
  if (!code && !process.env.FRESH_LOGIN) { await page.goto("/"); await expect(page.getByRole("heading", { name: "Übersicht" })).toBeVisible(); return; }
  await page.goto("/login");
  await page.getByLabel("E-Mail-Adresse").fill(email);
  await page.getByLabel("Passwort").fill(password);
  await page.getByRole("button", { name: "Anmelden" }).click();
  if (code) {
    await page.getByLabel("Bestätigungscode").fill(code);
    await page.getByRole("button", { name: "Anmelden" }).click();
  }
  await expect(page.getByRole("heading", { name: "Übersicht" })).toBeVisible();
}

async function orgBase(page: Page) {
  const me = await (await page.request.get("/api/v1/me")).json();
  return `/api/v1/orgs/${me.orgs[0].id}`;
}

const base32 = (s: string) => {
  const A = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  let bits = 0, v = 0; const out: number[] = [];
  for (const c of s) { v = (v << 5) | A.indexOf(c); bits += 5; if (bits >= 8) { out.push((v >> (bits - 8)) & 255); bits -= 8; } }
  return Buffer.from(out);
};
const totp = (secret: string, step: number) => {
  const buf = Buffer.alloc(8); buf.writeBigUInt64BE(BigInt(step));
  const h = createHmac("sha1", base32(secret)).update(buf).digest();
  const o = h[h.length - 1]! & 15;
  return String((((h[o]! & 127) << 24) | (h[o + 1]! << 16) | (h[o + 2]! << 8) | h[o + 3]!) % 1_000_000).padStart(6, "0");
};

test("create, finalise, credit note", async ({ page }) => {
  await login(page);
  const base = await orgBase(page);
  const sample = JSON.parse(readFileSync("../server/src/main/resources/sample-invoice.json", "utf8"));
  const { seller: _s, payment: _p, number: _n, ...draft } = sample;
  const created = await (await page.request.post(`${base}/invoices`, { data: draft, headers: H })).json();

  await page.goto(`/ausgang/${created.id}`);
  await page.getByRole("button", { name: "Abschließen" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Abschließen" }).click();
  await expect(page.getByRole("heading", { name: /Rechnung RE-\d{4}-\d{4}/ })).toBeVisible();
  await expect(page.getByText("1.817,48 €").first()).toBeVisible();
  await expect(page.getByRole("link", { name: /XRechnung \(XML\)/ })).toBeVisible();
  await expect(page.getByText("Geprüft mit KoSIT")).toBeVisible();

  await page.getByRole("button", { name: "Gutschrift erstellen" }).click();
  await expect(page.getByRole("heading", { name: /Gutschrift bearbeiten/ })).toBeVisible();
  await page.getByRole("button", { name: "Entwurf speichern" }).click();
  await expect(page.getByRole("heading", { name: /Gutschrift: Entwurf/ })).toBeVisible();
  await page.getByRole("button", { name: "Abschließen" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Abschließen" }).click();
  await expect(page.getByRole("heading", { name: /Gutschrift RE-/ })).toBeVisible();
  await page.getByRole("link", { name: /^RE-\d{4}-\d{4}$/ }).click();
  await expect(page.getByText("Storniert").first()).toBeVisible();
});

test("inbox: upload, duplicate, approve, reject", async ({ page }) => {
  await login(page);
  const dir = mkdtempSync(join(tmpdir(), "bw-"));
  const src = readFileSync(`${suite}/instances/standard/01.01a-INVOICE_ubl.xml`, "utf8");
  const make = (name: string) => {
    const f = join(dir, name);
    writeFileSync(f, src.replace(/<cbc:ID>[^<]*<\/cbc:ID>/, `<cbc:ID>E2E-${name}-${Date.now()}</cbc:ID>`));
    return f;
  };
  await page.goto("/eingang");
  await page.locator('input[type=file]').setInputFiles(make("a"));
  await expect(page.getByText("1 neu, 0 doppelt")).toBeVisible();
  await page.locator('input[type=file]').setInputFiles(make("b"));
  await expect(page.getByText("1 neu")).toBeVisible();

  await page.getByRole("tab", { name: "Gültig", exact: true }).click();
  await page.getByRole("link", { name: /Seller|Lieferant|\[/ }).first().click();
  await page.getByRole("button", { name: "Freigeben" }).click();
  await expect(page.getByText("Freigegeben von")).toBeVisible();

  await page.goto("/eingang");
  await page.getByRole("tab", { name: "Gültig", exact: true }).click();
  await page.getByRole("link", { name: /Seller|Lieferant|\[/ }).first().click();
  await page.getByRole("button", { name: "Ablehnen" }).click();
  await page.getByRole("dialog").getByLabel("Grund").fill("Leistung nicht erbracht");
  await page.getByRole("dialog").getByRole("button", { name: "Ablehnen" }).click();
  await expect(page.getByText("Leistung nicht erbracht")).toBeVisible();

  await page.goto("/archiv");
  await page.getByRole("button", { name: "Integrität prüfen" }).click();
  await expect(page.getByText("Unverändert").first()).toBeVisible();
});

test("validator page and settings", async ({ page }) => {
  await login(page);
  await page.goto("/pruefen");
  await page.locator('input[type=file]').setInputFiles(`${suite}/instances/standard/01.02a-INVOICE_uncefact.xml`);
  await expect(page.getByText("Keine Beanstandungen.")).toBeVisible();
  await expect(page.getByText("0 Fehler, 0 Warnungen").first()).toBeVisible();

  await page.goto("/einstellungen/rechnungen");
  const terms = page.getByLabel("Standard-Zahlungsbedingungen");
  await terms.fill(`Zahlbar in 14 Tagen ${Date.now() % 1000}`);
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByText("Gespeichert").first()).toBeVisible();
  await page.goto("/einstellungen/unternehmen");
  await page.getByLabel("IBAN").fill("DE00120300000000202051");
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByText("Die Prüfziffer der IBAN stimmt nicht.")).toBeVisible();
  await page.reload();

  await page.goto("/auditlog");
  await expect(page.getByText("Einstellungen geändert").first()).toBeVisible();
});

test.describe("two-factor", () => {
test.use({ storageState: { cookies: [], origins: [] } }); // its own session: it logs out
test("enable, log in with code, disable", async ({ page }) => {
  process.env.FRESH_LOGIN = "1";
  await login(page);
  delete process.env.FRESH_LOGIN;
  await page.goto("/einstellungen/profil");
  await page.getByRole("button", { name: "Einrichten" }).click();
  const secret = (await page.locator("form .font-mono").first().innerText()).trim();
  const step = Math.floor(Date.now() / 30000);
  await page.getByLabel("6-stelliger Code").fill(totp(secret, step));
  await page.getByRole("button", { name: "Bestätigen und aktivieren" }).click();
  await expect(page.getByText("Wiederherstellungscodes sichern")).toBeVisible();
  const recovery = await page.locator("ul li .font-mono").allInnerTexts();
  expect(recovery).toHaveLength(8);
  await page.getByRole("button", { name: "Ich habe die Codes gesichert" }).click();
  try {
    await page.locator("header").getByRole("button", { name: "Abmelden" }).click();
    // password alone is no longer enough
    await page.goto("/login");
    await page.getByLabel("E-Mail-Adresse").fill(email);
    await page.getByLabel("Passwort").fill(password);
    await page.getByRole("button", { name: "Anmelden" }).click();
    await expect(page.getByLabel("Bestätigungscode")).toBeVisible();
    await page.getByLabel("Bestätigungscode").fill("000000");
    await page.getByRole("button", { name: "Anmelden" }).click();
    await expect(page.getByText("Der Code ist falsch oder wurde bereits verwendet.")).toBeVisible();
    await page.getByLabel("Bestätigungscode").fill(totp(secret, step + 1)); // next step: newer than the one used to enable
    await page.getByRole("button", { name: "Anmelden" }).click();
    await expect(page.getByRole("heading", { name: "Übersicht" })).toBeVisible();
  } finally {
    // always leave the shared test account without 2FA: a recovery code authorises turning it off
    const res = await page.request.post("/api/v1/me/2fa/disable", { data: { password, code: recovery[0] }, headers: H });
    expect(res.status()).toBe(204);
  }
});
});
