import { defineConfig } from "@playwright/test";

// Accessibility check (axe) of every page on the built app. Uses the system Chrome (channel "chrome"), so no
// browser download is needed; GitHub's ubuntu runners have Chrome installed.
export default defineConfig({
  testDir: "tests",
  timeout: 30_000,
  reporter: [["list"]],
  use: { baseURL: "http://127.0.0.1:4173", channel: "chrome", viewport: { width: 1440, height: 900 } },
  webServer: {
    command: "npx vite preview --port 4173 --strictPort",
    url: "http://127.0.0.1:4173",
    reuseExistingServer: !process.env.CI,
    timeout: 60_000,
  },
});
