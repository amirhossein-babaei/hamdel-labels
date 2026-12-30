// Browser extension tests (Chromium, MV3) with axe-core checks on popup and options.
const { test, expect, chromium } = require("@playwright/test");
const AxeBuilder = require("@axe-core/playwright").default;
const path = require("path"), fs = require("fs"), os = require("os");

const EXT = path.join(__dirname, "..", "web-extension", "build", "chrome");
const PACK = path.join(__dirname, "..", "packs", "sample-web-demo.hlabels");
const A11Y_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];
let ctx, extId, sw;

test.beforeAll(async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "hl-"));
  ctx = await chromium.launchPersistentContext(dir, {
    channel: "chromium", headless: true,
    args: [`--disable-extensions-except=${EXT}`, `--load-extension=${EXT}`],
  });
  sw = ctx.serviceWorkers()[0] || await ctx.waitForEvent("serviceworker");
  extId = sw.url().split("/")[2];
});
test.afterAll(async () => { await ctx.close(); });

async function importFile(file, choice) {
  const page = await ctx.newPage();
  await page.goto(`chrome-extension://${extId}/options.html#import`);
  await page.setInputFiles("#file", file);
  await expect(page.locator("#do-import")).toBeVisible();
  if (choice) await page.locator(`#conflicts input[value="${choice}"]`).first().check();
  await page.click("#do-import");
  await expect(page.locator("#import-result")).toContainText("وارد شد");
  return page;
}

test("import sample pack and apply aria-labels on the demo page", async () => {
  (await importFile(PACK)).close();
  const page = await ctx.newPage();
  await page.goto("http://localhost:8765/demo.html");
  await expect(page.locator("#play")).toHaveAttribute("aria-label", "پخش");
  await expect(page.locator("#next")).toHaveAttribute("aria-label", "آهنگ بعدی");
  await expect(page.locator("button.icon-search")).toHaveAttribute("aria-label", "جست‌وجو");
  // xpath rule with hint
  const span = page.locator("div.toolbar > span").first();
  await expect(span).toHaveAttribute("aria-label", "تنظیمات");
  await expect(span).toHaveAttribute("aria-description", "تنظیمات پخش‌کننده را باز می‌کند");
  await expect(page.locator("a.share")).toHaveAttribute("aria-label", "هم‌رسانی در تلگرام");
  // Accessible name as computed by the browser
  await expect(page.getByRole("button", { name: "پخش" })).toBeVisible();

  // MutationObserver: re-created element gets its label again
  await page.evaluate(() => {
    const old = document.getElementById("play"); const b = document.createElement("button");
    b.id = "play"; b.textContent = ""; old.replaceWith(b);
  });
  await expect(page.locator("#play")).toHaveAttribute("aria-label", "پخش");
  await page.close();
});

test("label this: name the focused element through the dialog", async () => {
  const page = await ctx.newPage();
  await page.goto("http://localhost:8765/demo.html");
  await page.evaluate(() => { const b = document.createElement("button"); b.id = "fresh"; b.innerHTML = "<svg width=10 height=10></svg>"; document.querySelector("#demo-player").appendChild(b); b.focus(); });
  await page.bringToFront();
  await sw.evaluate(async () => {
    const [tab] = await chrome.tabs.query({ url: "http://localhost:8765/demo.html" });
    await chrome.tabs.sendMessage(tab.id, { type: "label-focused" });
  });
  const input = page.locator("[data-hamdel-dialog] #l");
  await expect(input).toBeFocused();
  // empty name is refused with a message
  await page.keyboard.press("Enter");
  await expect(page.locator("[data-hamdel-dialog] #e")).toContainText("خالی");
  await input.fill("دکمه‌ی تازه");
  await page.keyboard.press("Enter");
  await expect(page.locator("#fresh")).toHaveAttribute("aria-label", "دکمه‌ی تازه");
  await expect(page.locator("#fresh")).toBeFocused();
  await expect(page.locator("#hamdel-labels-live")).toContainText("ذخیره شد");
  const stored = await sw.evaluate(() => chrome.storage.local.get("pack"));
  const t = stored.pack.targets.find(t => t.app === "localhost");
  expect(t.labels.some(l => l.match.selector === "#fresh" && l.label === "دکمه‌ی تازه")).toBeTruthy();
  await page.close();
});

test("import with a conflict: take theirs", async () => {
  const other = JSON.parse(fs.readFileSync(PACK, "utf8"));
  other.targets = [{ platform: "web", app: "localhost", labels: [{ match: { selector: "#play" }, label: "شروع" }] }];
  const f = path.join(os.tmpdir(), "conflict.hlabels");
  fs.writeFileSync(f, JSON.stringify(other));
  const opt = await ctx.newPage();
  await opt.goto(`chrome-extension://${extId}/options.html#import`);
  await opt.setInputFiles("#file", f);
  await expect(opt.locator("#conflict-box")).toBeVisible();
  await expect(opt.locator("#conflicts fieldset")).toHaveCount(1);
  const res = await new AxeBuilder({ page: opt }).withTags(A11Y_TAGS).analyze();
  expect(res.violations.map(v => v.id + ": " + v.nodes.map(n => n.target).join(" | "))).toEqual([]);
  await opt.locator('#conflicts input[value="theirs"]').check();
  await opt.click("#do-import");
  await expect(opt.locator("#import-result")).toContainText("۱ جایگزین");
  const page = await ctx.newPage();
  await page.goto("http://localhost:8765/demo.html");
  await expect(page.locator("#play")).toHaveAttribute("aria-label", "شروع");
  await page.close(); await opt.close();
});

test("invalid file shows Persian errors", async () => {
  const f = path.join(os.tmpdir(), "bad.hlabels");
  fs.writeFileSync(f, '{"format":"hamdel-labels","version":1,"pack":{"name":"x"},"targets":[{"platform":"web","app":"a","labels":[{"match":{},"label":""}]}]}');
  const opt = await ctx.newPage();
  await opt.goto(`chrome-extension://${extId}/options.html`);
  await opt.setInputFiles("#file", f);
  await expect(opt.locator("#import-result .errors li")).toHaveCount(2);
  await expect(opt.locator("#import-result")).toContainText("برچسب شماره‌ی ۱");
  await opt.close();
});

test("turning labels off restores the page", async () => {
  const page = await ctx.newPage();
  await page.goto("http://localhost:8765/demo.html");
  await expect(page.locator("#next")).toHaveAttribute("aria-label", "آهنگ بعدی");
  await sw.evaluate(() => chrome.storage.local.set({ enabled: false }));
  await expect(page.locator("#next")).not.toHaveAttribute("aria-label", /.+/);
  await sw.evaluate(() => chrome.storage.local.set({ enabled: true }));
  await expect(page.locator("#next")).toHaveAttribute("aria-label", "آهنگ بعدی");
  await page.close();
});

for (const lang of ["fa", "en"]) {
  test(`popup and options pass axe (${lang})`, async () => {
    const pack = JSON.parse(fs.readFileSync(PACK, "utf8"));
    await sw.evaluate(async ([l, pk]) => {
      const cur = await chrome.storage.local.get("pack");
      const set = { lang: l };
      if (!cur.pack || !cur.pack.targets.length) set.pack = pk;
      await chrome.storage.local.set(set);
    }, [lang, pack]);
    for (const p of ["popup.html?host=localhost", "options.html"]) {
      const page = await ctx.newPage();
      await page.setViewportSize({ width: p.startsWith("popup") ? 400 : 1000, height: 900 });
      await page.goto(`chrome-extension://${extId}/${p}`);
      await expect(page.locator(".label-row").first(), p).toBeVisible();
      expect(await page.getAttribute("html", "dir")).toBe(lang === "fa" ? "rtl" : "ltr");
      const res = await new AxeBuilder({ page }).withTags(A11Y_TAGS).analyze();
      expect(res.violations.map(v => v.id + ": " + v.nodes.map(n => n.target).join(" | "))).toEqual([]);
      if (lang === "fa") await page.screenshot({ path: path.join(__dirname, "..", "dist", "screenshots", `extension-${p.split(".")[0]}.png`), fullPage: true });
      await page.close();
    }
  });
}

test("about: copy channel link", async () => {
  const page = await ctx.newPage();
  await page.addInitScript(() => {
    window.__copied = null;
    Object.defineProperty(navigator, "clipboard", { value: { writeText: (t) => { window.__copied = t; return Promise.resolve(); } } });
  });
  await page.goto(`chrome-extension://${extId}/options.html`);
  await page.click("#copy-link");
  await expect(page.locator("#status")).not.toBeEmpty();
  expect(await page.evaluate(() => window.__copied)).toBe("https://t.me/Akademi_hamdel");
  expect(await page.getAttribute("#open-tg", "href")).toBe("tg://resolve?domain=Akademi_hamdel");
  await page.close();
});

test("about: project page link and copy", async () => {
  const repo = require("../project.json").repo;
  const page = await ctx.newPage();
  await page.addInitScript(() => {
    window.__copied = null;
    Object.defineProperty(navigator, "clipboard", { value: { writeText: (t) => { window.__copied = t; return Promise.resolve(); } } });
  });
  for (const f of ["options.html", "popup.html"]) {
    await page.goto(`chrome-extension://${extId}/${f}`);
    expect(await page.getAttribute("#open-project", "href")).toBe("https://github.com/" + repo);
    await expect(page.locator("#open-project")).toHaveText(/باز کردن صفحه‌ی پروژه|Open the project page/);
    await page.click("#copy-project");
    expect(await page.evaluate(() => window.__copied)).toBe("https://github.com/" + repo);
  }
  await page.close();
});

test("a file with game labels (from Android) imports, and the game part is kept", async () => {
  // Earlier tests may have switched the extension to English, so accept both languages here.
  const page = await ctx.newPage();
  await page.goto(`chrome-extension://${extId}/options.html#import`);
  await page.setInputFiles("#file", path.join(__dirname, "fixtures", "game-sample.hlabels"));
  await expect(page.locator("#do-import")).toBeVisible();
  await page.click("#do-import");
  await expect(page.locator("#import-result")).toContainText(/وارد شد|Imported/);
  const pack = await sw.evaluate(async () => (await chrome.storage.local.get(null)));
  const json = JSON.stringify(pack);
  expect(json).toContain("com.example.game");
  expect(json).toContain("\"regions\"");
  await page.close();
});
