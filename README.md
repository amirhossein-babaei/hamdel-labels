# Hamdel Labels

[English below](#english)

## فارسی

Hamdel Labels به کاربران نابینا و کم‌بینا، و هر کسی که از صفحه‌خوان استفاده می‌کند، کمک می‌کند به دکمه‌ها و کنترل‌های بی‌نام در برنامه‌ها و وب‌سایت‌ها نام بدهد و این نام‌ها را به صورت فایل با دیگران هم‌رسانی کند.

### بخش‌ها

- **اندروید** (پوشه‌ی `android`): برنامه با یک سرویس دسترس‌پذیری. روی دکمه‌ی بی‌نام بروید و با دکمه‌ی دسترس‌پذیری، کاشی «نام‌گذاری این» در تنظیمات سریع یا اعلان، برایش نام بگذارید.
- **ویندوز** (پوشه‌ی `nvda-addon`): افزونه‌ی NVDA با کلید NVDA+Shift+L.
- **وب** (پوشه‌ی `web-extension`): افزونه‌ی Chrome، Edge و Firefox با کلید Alt+Shift+L.
- **وب‌سایت** (پوشه‌ی `site`): معرفی، دانلود، تغییرات نسخه‌ها، ویرایشگر آنلاین بسته و کتابخانه‌ی نمونه‌ها.
- **قالب فایل** (پوشه‌ی `spec`): توضیح قالب ‎.hlabels‎ و طرح‌واره‌ی JSON.
- **بسته‌های نمونه** (پوشه‌ی `packs`): فقط برای یادگیری؛ برنامه‌های اندروید و ویندوز در آن‌ها خیالی‌اند.

### حریم خصوصی

هیچ‌کدام از بخش‌ها برچسب یا اطلاعات شما را به اینترنت نمی‌فرستند. برنامه‌ی اندروید فقط برای بررسی و دانلود نسخه‌ی تازه‌ی خودش از GitHub به اینترنت وصل می‌شود.

صفحه‌ی پروژه: https://github.com/amirhossein-babaei/hamdel-labels (نام مخزن فقط در `project.json` تعیین می‌شود).

### ساختن

    HAMDEL_KEY_PROPS=/مسیر/بیرون/از/مخزن/keystore.properties ./build_all.sh

بسته‌ها در `dist` و `site/downloads` قرار می‌گیرند و `site/releases.json` با اندازه و SHA-256 به‌روز می‌شود. کلید امضا هرگز داخل مخزن نیست. قواعد ارتقا در `docs/RELEASING.md` آمده است.

### آزمون‌ها

- اندروید: `cd android && ./gradlew testDebugUnitTest` (آزمون‌های واحد و Robolectric با Accessibility Test Framework)
- NVDA: `cd nvda-addon && python3 -m pytest tests`
- هسته‌ی مشترک: `node --test tests/core.test.js`
- افزونه‌ی مرورگر و وب‌سایت: `npm ci && npx playwright install chromium && npx playwright test` (شامل بررسی axe-core)

### مجوز

همه‌ی پروژه با مجوز MIT است، به جز پوشه‌ی `nvda-addon` که با GPL نسخه‌ی ۲ یا بالاتر منتشر می‌شود؛ چون افزونه‌های NVDA داخل خود NVDA اجرا می‌شوند و NVDA با GPL-2.0 منتشر شده است، این انتخاب برای سازگاری و پذیرفته شدن در فروشگاه افزونه‌های NVDA لازم است.

ساخته‌شده توسط تیم همدل · کانال تلگرام: https://t.me/Akademi_hamdel

---

## English

Hamdel Labels helps blind and low-vision people, and anyone who uses a screen reader, give names to unlabeled buttons and controls in apps and websites, and share those names as files.

### Parts

- **Android** (`android`): app with an accessibility service. Move to an unlabeled button and name it with the accessibility button, the "Label this" quick settings tile, or the notification.
- **Windows** (`nvda-addon`): NVDA add-on, NVDA+Shift+L.
- **Web** (`web-extension`): extension for Chrome, Edge and Firefox, Alt+Shift+L.
- **Website** (`site`): landing page, downloads, changelog, online pack editor and sample library (static, GitHub Pages ready).
- **File format** (`spec`): the `.hlabels` spec and JSON Schema.
- **Sample packs** (`packs`): for learning only; the Android and Windows apps in them are fictional.

### Privacy

Nothing about your labels is sent to the internet. The Android app connects only to check for and download its own updates from GitHub Releases (APK + .sha256; package name, signing certificate and version are verified before installing).

Project page: https://github.com/amirhossein-babaei/hamdel-labels (the repository is set only in `project.json`).

### Build

    HAMDEL_KEY_PROPS=/path/outside/the/repo/keystore.properties ./build_all.sh

Packages go to `dist/` and `site/downloads/`, and `site/releases.json` gets sizes and SHA-256 sums. Signing keys are never stored in the repository. Upgrade rules are in `docs/RELEASING.md`. A GitHub Actions workflow (`.github/workflows/release.yml`) does the same on version tags.

### Tests

See the Persian section above for the commands.

### License

MIT for the project, except `nvda-addon/`, which is GPL-2.0-or-later: NVDA add-ons run inside NVDA, which is GPL-2.0, so the add-on uses a compatible license (also required by the NVDA add-on store).

Made by Team Hamdel · Telegram: https://t.me/Akademi_hamdel
