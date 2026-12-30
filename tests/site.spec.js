// Website tests: axe-core (WCAG 2.2 AA) on every page in Persian and English, plus editor behaviour.
const { test, expect } = require("@playwright/test");
const AxeBuilder = require("@axe-core/playwright").default;
const path = require("path"), fs = require("fs"), os = require("os");
const TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa", "best-practice"];
const PAGES = ["index.html", "editor.html", "packs.html", "changelog.html", "about.html", "demo.html"];

async function axe(page, exclude) {
  let b = new AxeBuilder({ page }).withTags(TAGS);
  if (exclude) b = b.exclude(exclude);
  const r = await b.analyze();
  return r.violations.map(v => `${v.id} (${v.impact}): ${v.nodes.map(n => n.target.join(" ")).join(" | ")}`);
}

for (const lang of ["fa", "en"]) {
  for (const p of PAGES) {
    test(`${p} passes axe in ${lang}`, async ({ page }) => {
      await page.emulateMedia({ reducedMotion: "reduce" });
      await page.goto("/" + p);
      if (lang === "en") await page.click("button[data-action=lang]");
      await expect(page.locator("html")).toHaveAttribute("dir", lang === "fa" ? "rtl" : "ltr");
      // landmarks, skip link, single h1
      await expect(page.locator("main#main")).toHaveCount(1);
      await expect(page.locator("header.site nav")).toHaveCount(1);
      await expect(page.locator("h1:visible")).toHaveCount(1);
      // demo.html has unlabeled buttons on purpose (it is the extension's test page)
      expect(await axe(page, p === "demo.html" ? "#demo-player" : null)).toEqual([]);
    });
  }
}

test("dark mode passes axe", async ({ page }) => {
  await page.emulateMedia({ colorScheme: "dark", reducedMotion: "reduce" });
  for (const p of PAGES) { await page.goto("/" + p); expect(await axe(page, p === "demo.html" ? "#demo-player" : null), p).toEqual([]); }
});

test("skip link moves focus to main", async ({ page }) => {
  await page.goto("/index.html");
  await page.keyboard.press("Tab");
  await expect(page.locator("a.skip")).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(page.locator("main#main")).toBeFocused();
});

test("language choice is remembered", async ({ page }) => {
  await page.goto("/index.html");
  await page.click("button[data-action=lang]");
  await page.goto("/about.html");
  await expect(page.locator("html")).toHaveAttribute("lang", "en");
  await expect(page).toHaveTitle(/About/);
});

test("about buttons: copy link and Telegram deep link", async ({ page }) => {
  await page.addInitScript(() => { Object.defineProperty(navigator, "clipboard", { value: { writeText: (t) => { window.__copied = t; return Promise.resolve(); } } }); });
  await page.goto("/about.html");
  await page.click("[data-action=copy-link]");
  expect(await page.evaluate(() => window.__copied)).toBe("https://t.me/Akademi_hamdel");
  await expect(page.locator("#status")).toContainText("کپی");
  await expect(page.locator("[data-action=open-tg]")).toHaveAttribute("href", "tg://resolve?domain=Akademi_hamdel");
});

test("about: project page button and copy link", async ({ page }) => {
  const repo = require("../project.json").repo;
  await page.addInitScript(() => { Object.defineProperty(navigator, "clipboard", { value: { writeText: (t) => { window.__copied = t; return Promise.resolve(); } } }); });
  await page.goto("/about.html");
  await expect(page.locator("[data-action=open-project]").first()).toHaveAttribute("href", "https://github.com/" + repo);
  await expect(page.locator("[data-action=open-project]").first()).toContainText("باز کردن صفحه‌ی پروژه");
  await page.locator("[data-action=copy-project]").first().click();
  expect(await page.evaluate(() => window.__copied)).toBe("https://github.com/" + repo);
  await expect(page.locator("#status")).toContainText("پروژه");
});

test("editor: open sample, validate, find errors, export, CSV round trip", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/editor.html?pack=packs/sample-web-demo.hlabels");
  await expect(page.locator("#messages")).toContainText("فایل باز شد");
  await expect(page.locator("#editor-area")).toBeVisible();
  expect(await axe(page)).toEqual([]);
  await page.click("#btn-validate");
  await expect(page.locator("#messages")).toContainText("بسته درست است");
  // Break a label and validate again
  const first = page.locator(".label-item input").first();
  await first.fill("");
  await page.click("#btn-validate");
  await expect(page.locator("#messages .errors li").first()).toContainText("متن ندارد");
  await first.fill("پخش");
  const [dl] = await Promise.all([page.waitForEvent("download"), page.click("#btn-export")]);
  const saved = JSON.parse(fs.readFileSync(await dl.path(), "utf8"));
  expect(saved.format).toBe("hamdel-labels");
  expect(saved.targets[0].labels[0].label).toBe("پخش");
  const csv = await page.evaluate(() => window.__hamdelEditor.toCsv(window.__hamdelEditor.pack));
  const back = await page.evaluate((c) => window.__hamdelEditor.fromCsv(c), csv);
  expect(back.bad).toEqual([]);
  expect(back.pack.targets[0].labels.length).toBe(saved.targets[0].labels.length);
});

test("editor: invalid file shows clear Persian errors", async ({ page }) => {
  const f = path.join(os.tmpdir(), "bad-site.hlabels");
  fs.writeFileSync(f, "{broken");
  await page.goto("/editor.html");
  await page.setInputFiles("#file-in", f);
  await expect(page.locator("#messages")).toContainText("JSON");
  expect(await axe(page)).toEqual([]);
});

test("home page screenshots", async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/index.html");
  const dir = path.join(__dirname, "..", "dist", "screenshots");
  await page.screenshot({ path: path.join(dir, "site-home-fa.png"), fullPage: true });
  await page.click("button[data-action=lang]");
  await page.screenshot({ path: path.join(dir, "site-home-en.png"), fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.click("button[data-action=lang]");
  await page.screenshot({ path: path.join(dir, "site-home-fa-mobile.png") });
});

test("download buttons use the permanent latest links and install help is there", async ({ page }) => {
  await page.goto("/index.html");
  const base = "https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/";
  for (const name of ["HamdelLabels.apk", "hamdelLabels.nvda-addon", "hamdel-labels-web-chrome.zip", "hamdel-labels-web-firefox.zip"]) {
    await expect(page.locator(`a.btn.primary[href="${base}${name}"]`)).toHaveCount(1);
  }
  await expect(page.locator("h2#install-help")).toHaveCount(1);
  for (const id of ["help-restricted", "help-unknown", "help-nvda", "help-chrome", "help-firefox"]) {
    await expect(page.locator(`h3#${id}`)).toHaveCount(1);
  }
  await expect(page.locator("#help-restricted + ol")).toContainText("مجاز کردن تنظیمات محدودشده");
  await expect(page.locator("#help-restricted + ol")).toContainText("گزینه‌های بیشتر");
});

test("editor: a file with game labels opens, says so, and keeps them on export", async ({ page }) => {
  await page.goto("/editor.html");
  await page.setInputFiles("#file-in", path.join(__dirname, "fixtures", "game-sample.hlabels"));
  await expect(page.locator("#messages")).toContainText("فایل باز شد");
  await expect(page.locator("#targets")).toContainText("برچسب بازی");
  expect(await axe(page)).toEqual([]);
  const [dl] = await Promise.all([page.waitForEvent("download"), page.click("#btn-export")]);
  const saved = JSON.parse(fs.readFileSync(await dl.path(), "utf8"));
  expect(saved.targets[1].game.regions[0].label).toBe("شروع");
});
