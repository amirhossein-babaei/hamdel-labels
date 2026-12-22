# Hamdel Labels

[English below](#english)

## فارسی

وب‌سایت پروژه: https://hamdel-labels.cc.cd

Hamdel Labels به کاربران نابینا و کم‌بینا، و هر کسی که از صفحه‌خوان استفاده می‌کند، کمک می‌کند به دکمه‌ها و کنترل‌های بی‌نام در برنامه‌ها و وب‌سایت‌ها نام بدهد و این نام‌ها را به صورت فایل با دیگران هم‌رسانی کند.

### بخش‌ها

- **اندروید** (پوشه‌ی `android`): برنامه با یک سرویس دسترس‌پذیری. روی دکمه‌ی بی‌نام بروید و با دکمه‌ی دسترس‌پذیری، کاشی «نام‌گذاری این» در تنظیمات سریع یا اعلان، برایش نام بگذارید. از نسخه‌ی ۰.۱.۲ نام را خود TalkBack می‌خواند (یک لایه‌ی نامرئی با همان نام روی دکمه قرار می‌گیرد).
- **حالت بازی در اندروید** (تازه، هنوز منتشر نشده): برای بازی‌ها و برنامه‌هایی که چیزی به TalkBack نشان نمی‌دهند (Unity قدیم و جدید، بازی‌های سه‌بعدی مثل Call of Duty Mobile). روی «جای صفحه» برچسب می‌گذارید (با یک جدول ۵ در ۵ که با کشیدن انگشت یا حرکت به چپ و راست پیمایش می‌شود)؛ TalkBack برچسب را همان جا می‌خواند و دو بار ضربه، همان نقطه‌ی بازی را لمس می‌کند (نگه داشتن: فشار طولانی؛ کشیدن برای دسته‌ها در منوی کنش‌ها). صفحه‌های بازی در اندروید ۱۱ و بالاتر از روی یک اثر ۶۴ بیتی (dHash) از یک تصویر کوچک صفحه شناخته می‌شوند؛ تصویر ذخیره یا فرستاده نمی‌شود. در بازی‌هایی که TalkBack فقط «Game view» می‌گوید (مثل آمیرزا)، صفحه خودکار با Tesseract (نرم‌افزار آزاد، مدل‌های سریع فارسی و انگلیسی همراه برنامه، روی گوشی و بدون اینترنت) خوانده می‌شود و هر کلمه یا حرف یک جای قابل لمس می‌شود؛ «شبکه‌ی صفحه» همیشه هست و برای بازی‌های چرخه‌ی حروف «ساختن کلمه» با یک کشیدن پیوسته. `-PhamdelOcr=mlkit` (ML Kit گوگل، فقط لاتین، آزاد نیست) و `-PhamdelOcr=none` (بدون متن‌خوان) هم هست. بازی‌های سریع مثل نشانه‌گیری در Call of Duty با برچسب کامل قابل بازی نمی‌شوند؛ منوها، دکمه‌ها و خواندن متن کمک می‌کنند. راهنمای کامل در `HamdelLabels_GUIDE_FA.md`.
- **ویندوز** (پوشه‌ی `nvda-addon`): افزونه‌ی NVDA با کلید NVDA+Shift+L.
- **وب** (پوشه‌ی `web-extension`): افزونه‌ی Chrome، Edge و Firefox با کلید Alt+Shift+L.
- **وب‌سایت** (پوشه‌ی `site`): معرفی، دانلود، تغییرات نسخه‌ها، ویرایشگر آنلاین بسته و کتابخانه‌ی نمونه‌ها.
- **قالب فایل** (پوشه‌ی `spec`): توضیح قالب ‎.hlabels‎ و طرح‌واره‌ی JSON.
- **بسته‌های نمونه** (پوشه‌ی `packs`): فقط برای یادگیری؛ برنامه‌های اندروید و ویندوز در آن‌ها خیالی‌اند.

### حریم خصوصی

هیچ‌کدام از بخش‌ها برچسب یا اطلاعات شما را به اینترنت نمی‌فرستند. برنامه‌ی اندروید فقط برای بررسی و دانلود نسخه‌ی تازه‌ی خودش از GitHub به اینترنت وصل می‌شود.

صفحه‌ی پروژه: https://github.com/amirhossein-babaei/hamdel-labels (نام مخزن فقط در `project.json` تعیین می‌شود).

### دانلود آخرین نسخه (پیوندهای همیشگی)

- اندروید: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/HamdelLabels.apk (کد بررسی: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/HamdelLabels.apk.sha256)
- افزونه‌ی NVDA: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/hamdelLabels.nvda-addon
- Chrome و Edge: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/hamdel-labels-web-chrome.zip
- Firefox: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/hamdel-labels-web-firefox.zip

### راهنمای کوتاه نصب

- **اندروید ۱۳ و بالاتر، خطای «تنظیم محدودشده»** هنگام روشن کردن سرویس: پیام را ببندید، به **اطلاعات برنامه**ی Hamdel Labels بروید (تنظیمات ← برنامه‌ها، یا لمس و نگه داشتن نماد برنامه)، منوی **گزینه‌های بیشتر** (سه نقطه) را باز کنید، **مجاز کردن تنظیمات محدودشده** را بزنید و تأیید کنید؛ بعد سرویس را در تنظیمات دسترس‌پذیری روشن کنید.
- **نصب برنامه‌های ناشناس**: اگر اندروید نصب APK را اجازه نداد، «تنظیمات» را بزنید، «اجازه از این منبع» را برای برنامه‌ای که فایل را با آن باز کرده‌اید روشن کنید و برگردید. برای به‌روزرسانی از داخل برنامه هم یک بار همین اجازه برای Hamdel Labels خواسته می‌شود.
- **افزونه‌ی NVDA**: روی فایل ‎.nvda-addon‎ در ویندوز Enter بزنید (یا NVDA ← ابزارها ← فروشگاه افزونه‌ها ← نصب از منبع خارجی)، تأیید کنید و NVDA را دوباره راه‌اندازی کنید.
- **Chrome و Edge**: فایل zip را در یک پوشه‌ی ثابت باز کنید، chrome://extensions (یا edge://extensions) را باز کنید، «حالت توسعه‌دهنده» را روشن کنید، «Load unpacked» را بزنید و پوشه را انتخاب کنید.
- **Firefox**: about:debugging ← This Firefox ← Load Temporary Add-on و فایل zip را انتخاب کنید (تا بستن Firefox فعال می‌ماند).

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

Project website: https://hamdel-labels.cc.cd

Hamdel Labels helps blind and low-vision people, and anyone who uses a screen reader, give names to unlabeled buttons and controls in apps and websites, and share those names as files.

### Parts

- **Android** (`android`): app with an accessibility service. Move to an unlabeled button and name it with the accessibility button, the "Label this" quick settings tile, or the notification. Since 0.1.2 TalkBack itself reads the name (an invisible layer with that name is placed over the button).
- **Game mode on Android** (new, not released yet): for games and apps that show TalkBack nothing (old and new Unity, 3D games such as Call of Duty Mobile). Label *places on the screen* (with a 5 x 5 grid you explore by touch or swipe through; double tap and hold splits a cell into 9); TalkBack reads the label right there, a double tap taps that point of the game, double tap and hold long-presses it, and swipes/hold for joysticks are in the actions menu. On Android 11+ game screens are recognised from a 64-bit dHash of a tiny screenshot, so each screen shows its own labels; the image is never stored or sent. In Unity games where TalkBack only says "Game view" (e.g. Amirza), the screen is read automatically with Tesseract (Tesseract4Android, Apache-2.0; fast Persian + English models from tessdata_fast bundled in the APK; on the phone, offline) and every word, line or letter becomes a touchable item; a "Screen grid" item is always there, and letter-wheel games get "build a word" (one continuous swipe through the picked letters). `-PhamdelOcr=mlkit` builds with Google ML Kit instead (Latin only, not free software), `-PhamdelOcr=none` without OCR. Fast real-time games (e.g. aiming in Call of Duty Mobile) do not become fully playable with labels; menus, buttons and reading text do help. Region labels live in the optional `game` section of a target in `.hlabels` (see `spec/`).
- **Windows** (`nvda-addon`): NVDA add-on, NVDA+Shift+L.
- **Web** (`web-extension`): extension for Chrome, Edge and Firefox, Alt+Shift+L.
- **Website** (`site`): landing page, downloads, changelog, online pack editor and sample library (static, GitHub Pages ready).
- **File format** (`spec`): the `.hlabels` spec and JSON Schema.
- **Sample packs** (`packs`): for learning only; the Android and Windows apps in them are fictional.

### Privacy

Nothing about your labels is sent to the internet. The Android app connects only to check for and download its own updates from GitHub Releases (APK + .sha256; package name, signing certificate and version are verified before installing).

Project page: https://github.com/amirhossein-babaei/hamdel-labels (the repository is set only in `project.json`).

### Download the latest version (permanent links)

- Android: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/HamdelLabels.apk (checksum: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/HamdelLabels.apk.sha256)
- NVDA add-on: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/hamdelLabels.nvda-addon
- Chrome and Edge: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/hamdel-labels-web-chrome.zip
- Firefox: https://github.com/amirhossein-babaei/hamdel-labels/releases/latest/download/hamdel-labels-web-firefox.zip

### Short install help

- **Android 13+, "Restricted setting" when turning on the service**: close the message, open **App info** for Hamdel Labels (Settings → Apps, or touch and hold the app icon), open **More options** (three dots), choose **Allow restricted settings** and confirm; then turn the service on in Accessibility settings.
- **Install unknown apps**: if Android blocks the APK, tap Settings, turn on "Allow from this source" for the app you opened the file with, and go back. In-app updates ask for the same permission once for Hamdel Labels.
- **NVDA add-on**: press Enter on the .nvda-addon file in Windows (or NVDA → Tools → Add-on store → Install from external source), confirm and restart NVDA.
- **Chrome and Edge**: extract the zip into a folder you keep, open chrome://extensions (or edge://extensions), turn on Developer mode, choose Load unpacked and pick the folder.
- **Firefox**: about:debugging → This Firefox → Load Temporary Add-on and pick the zip (active until Firefox closes).

### Build

    HAMDEL_KEY_PROPS=/path/outside/the/repo/keystore.properties ./build_all.sh

Packages go to `dist/` and `site/downloads/`, and `site/releases.json` gets sizes and SHA-256 sums. Signing keys are never stored in the repository. Upgrade rules are in `docs/RELEASING.md`. A GitHub Actions workflow (`.github/workflows/release.yml`) does the same on version tags.

### Tests

See the Persian section above for the commands.

### License

MIT for the project, except `nvda-addon/`, which is GPL-2.0-or-later: NVDA add-ons run inside NVDA, which is GPL-2.0, so the add-on uses a compatible license (also required by the NVDA add-on store).

Made by Team Hamdel · Telegram: https://t.me/Akademi_hamdel
