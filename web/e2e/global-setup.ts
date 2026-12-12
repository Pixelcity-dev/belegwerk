import { request } from "@playwright/test";

// One sign-in per run (the login endpoint is rate-limited); tests share the session via storageState.
export default async function setup() {
  const base = process.env.BELEGWERK_URL ?? "http://localhost";
  const ctx = await request.newContext({ baseURL: base });
  const res = await ctx.post("/api/v1/auth/login", {
    headers: { "X-Belegwerk-Request": "1" },
    data: { email: process.env.BELEGWERK_EMAIL ?? "erika@beispiel.invalid", password: process.env.BELEGWERK_PASSWORD ?? "korrekt-pferd-batterie" },
  });
  if (!res.ok()) throw new Error(`login failed: ${res.status()} ${await res.text()}`);
  await ctx.storageState({ path: "e2e/.auth.json" });
}
