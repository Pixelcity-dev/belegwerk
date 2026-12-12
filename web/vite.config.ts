import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { proxy: { "/api": "http://localhost:8080" } },
  build: { sourcemap: false, chunkSizeWarningLimit: 1200, assetsInlineLimit: 0 }, // no data: URIs, the CSP blocks them
  test: { environment: "jsdom", include: ["src/**/*.test.{ts,tsx}"] },
});
