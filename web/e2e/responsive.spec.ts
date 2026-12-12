import { expect, test, type Page } from "@playwright/test";

const widths = [320, 360, 390, 768, 1024, 1440];

/** Elements that poke out of the viewport and are not inside a clipping or scrolling container. */
async function overflow(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const vw = document.documentElement.clientWidth;
    const out: string[] = [];
    if (document.documentElement.scrollWidth > vw) out.push(`page scrolls horizontally (${document.documentElement.scrollWidth} > ${vw})`);
    const clipped = (el: Element) => {
      for (let p = el.parentElement; p; p = p.parentElement) {
        const o = getComputedStyle(p).overflowX;
        if (o === "auto" || o === "scroll" || o === "hidden" || o === "clip") return true;
      }
      return false;
    };
    for (const el of document.querySelectorAll("body *")) {
      const r = el.getBoundingClientRect();
      const s = getComputedStyle(el);
      if (r.width === 0 || r.height === 0 || s.position === "fixed" || el.closest(".sr-only") || s.visibility === "hidden") continue;
      if ((r.right > vw + 1 || r.left < -1) && !clipped(el)) {
        out.push(`${el.tagName.toLowerCase()}.${String(el.getAttribute("class") ?? "").split(" ").slice(0, 3).join(".")} "${(el.textContent ?? "").trim().slice(0, 30)}" right=${Math.round(r.right)}`);
        if (out.length > 6) break;
      }
    }
    return out;
  });
}

test("no page overflows the viewport at any common width", async ({ page }) => {
  const H = { "X-Belegwerk-Request": "1" };
  const me = await (await page.request.get("/api/v1/me")).json();
  const base = `/api/v1/orgs/${me.orgs[0].id}`;
  const inv = (await (await page.request.get(`${base}/invoices?status=finalised`)).json())[0];
  const draft = await (await page.request.post(`${base}/invoices`, { headers: H, data: { typeCode: "380", issueDate: "2026-12-01", buyer: { name: "Responsiv GmbH" }, lines: [{ name: "x", quantity: "1", unit: "C62", unitPrice: "1", vatCategory: "S", vatRate: "19" }] } })).json();
  const inbox = (await (await page.request.get(`${base}/inbox`)).json())[0];
  const routes = ["/", "/ausgang", "/ausgang/neu", `/ausgang/${inv?.id}`, `/ausgang/${draft.id}`, `/ausgang/${draft.id}/bearbeiten`, "/eingang", inbox ? `/eingang/${inbox.id}` : "/eingang",
    "/pruefen", "/archiv", "/auditlog", "/admin", ...["profil", "unternehmen", "rechnungen", "mitglieder", "postfaecher", "archiv", "plan"].map((t) => `/einstellungen/${t}`)];
  const problems: string[] = [];
  for (const width of widths) {
    await page.setViewportSize({ width, height: 800 });
    for (const path of routes) {
      await page.goto(path);
      await expect(page.locator("main h1, main h2").first()).toBeVisible();
      await page.waitForLoadState("networkidle");
      for (const p of await overflow(page)) problems.push(`${width}px ${path}: ${p}`);
    }
  }
  await page.request.delete(`${base}/invoices/${draft.id}`, { headers: H });
  expect(problems).toEqual([]);
});

test("public pages do not overflow", async ({ browser }) => {
  const ctx = await browser.newContext({ storageState: { cookies: [], origins: [] }, baseURL: process.env.BELEGWERK_URL ?? "http://localhost" });
  const page = await ctx.newPage();
  const problems: string[] = [];
  for (const width of widths) {
    await page.setViewportSize({ width, height: 800 });
    for (const path of ["/login", "/pruefen"]) {
      await page.goto(path);
      await expect(page.locator("h1")).toBeVisible();
      for (const p of await overflow(page)) problems.push(`${width}px ${path}: ${p}`);
    }
  }
  expect(problems).toEqual([]);
  await ctx.close();
});
