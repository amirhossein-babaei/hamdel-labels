// Playwright tests for the browser extension and the website.
const { defineConfig } = require("@playwright/test");
module.exports = defineConfig({
  testDir: "tests",
  testMatch: "**/*.spec.js",
  timeout: 90000,
  workers: 1,
  reporter: [["list"]],
  use: { baseURL: "http://localhost:8765" },
  webServer: { command: "node tests/serve.js", url: "http://127.0.0.1:8765/index.html", reuseExistingServer: true },
});
