import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

async function axe(page: Page) {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21aa", "wcag22aa"])
    .exclude("iframe") // the readable invoice view is the official KoSIT stylesheet's markup
    .analyze();
  expect(r.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`)).toEqual([]);
}

test.describe("signed out", () => {
test.use({ storageState: { cookies: [], origins: [] } });
test("public pages are accessible", async ({ page }) => {
  for (const path of ["/login", "/pruefen"]) {
    await page.goto(path);
    await expect(page.locator("h1")).toBeVisible();
    await axe(page);
  }
});

});

test("signed-in pages are accessible at three widths", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "Übersicht" })).toBeVisible();
  for (const width of [1440, 1024, 390]) {
    await page.setViewportSize({ width, height: 900 });
    for (const path of ["/", "/ausgang", "/ausgang/neu", "/eingang", "/pruefen", "/archiv", "/auditlog", "/einstellungen", "/einstellungen/unternehmen", "/einstellungen/mitglieder", "/einstellungen/plan", "/admin"]) {
      await page.goto(path);
      await expect(page.locator("main h1")).toBeVisible();
      await page.waitForLoadState("networkidle");
      await axe(page);
    }
  }
});
