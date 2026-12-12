import { defineConfig } from "@playwright/test";

// Runs against a running instance: BELEGWERK_URL (default http://localhost) with an account from setup.
export default defineConfig({
  testDir: "e2e",
  use: { baseURL: process.env.BELEGWERK_URL ?? "http://localhost", locale: "de-DE" },
  projects: [{ name: "chromium", use: { browserName: "chromium" } }],
});
