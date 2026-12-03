import { fileURLToPath, URL } from "node:url";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// D13: the build goes to dist/. `npm run dev:api` proxies /api to enrollcheck-web on :8080. The proxy keeps the
// browser's Host header (changeOrigin: false), so the web app's origin check (UI-13) sees a same-origin request.
export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) } },
  server: { host: "127.0.0.1", port: 5173, proxy: { "/api": { target: "http://127.0.0.1:8080", changeOrigin: false } } },
  preview: { host: "127.0.0.1", port: 4173 },
});
