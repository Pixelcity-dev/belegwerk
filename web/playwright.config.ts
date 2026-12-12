import { defineConfig } from "@playwright/test";

// Runs against a running instance: BELEGWERK_URL (default http://localhost) with an account from setup.
export default defineConfig({
  testDir: "e2e",
  timeout: 120_000,
  globalSetup: "./e2e/global-setup.ts",
  use: { baseURL: process.env.BELEGWERK_URL ?? "http://localhost", locale: "de-DE", storageState: "e2e/.auth.json" },
  projects: [{ name: "chromium", use: { browserName: "chromium" } }],
});
