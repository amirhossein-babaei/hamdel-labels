# قالب فایل برچسب همدل (.hlabels) — نسخه ۱

[English version below](#hlabels-file-format--version-1)

## خلاصه

فایل ‎.hlabels‎ یک فایل متنی JSON با رمزگذاری UTF-8 است. هر فایل یک «بسته‌ی برچسب» است: مجموعه‌ای از نام‌هایی که کاربران روی دکمه‌ها و کنترل‌های بی‌نام گذاشته‌اند. یک بسته می‌تواند برای چند برنامه و چند سکو (اندروید، ویندوز، وب) برچسب داشته باشد.

طرح‌واره‌ی رسمی (JSON Schema) در فایل `spec/hlabels.schema.json` است.

## ساختار کلی

- `format`: همیشه رشته‌ی `"hamdel-labels"`.
- `version`: همیشه عدد `1`.
- `pack`: اطلاعات بسته.
  - `name` (الزامی): نام بسته.
  - `description`: توضیح.
  - `author`: نام سازنده، متن آزاد (می‌تواند نام مستعار باشد).
  - `language`: زبان برچسب‌ها، مثل `fa` یا `en`.
  - `created` و `updated`: تاریخ و ساعت به قالب ISO 8601، مثل `2026-12-18T10:00:00Z`.
- `targets`: فهرست هدف‌ها. هر هدف یعنی یک برنامه روی یک سکو.
  - `platform` (الزامی): یکی از `android`، `windows`، `web`.
  - `app` (الزامی): برای اندروید نام بسته (مثل `com.example.app`)، برای ویندوز نام فایل اجرایی (مثل `notepad.exe`)، برای وب نام دامنه (مثل `example.com`).
  - `appVersion`: نسخه‌ی برنامه که برچسب‌ها با آن ساخته شده‌اند (اختیاری، فقط برای اطلاع).
  - `labels`: فهرست برچسب‌ها.

## هر برچسب

- `match` (الزامی): مشخصات کنترل. دست‌کم یک فیلد لازم است.
- `label` (الزامی): نامی که صفحه‌خوان باید بخواند.
- `hint`: توضیح بیشتر (مثلاً «دوبار ضربه بزنید تا پیام ارسال شود»).
- `role`: نقش کنترل، مثل `button`، `link`، `checkbox`.

## فیلدهای match

- اندروید: `resourceId`، `className`، `text`، `contentDescription`، `indexPath`، `nearText` (از نسخه‌ی 0.1.1).
- `nearText`: متن نزدیک‌ترین کنترل همسایه (یا والد) که متن دارد. فیلد «نرم» است: اگر برابر باشد امتیاز می‌دهد، ولی اگر فرق کند برچسب را رد نمی‌کند. برنامه‌های 0.1.0 این فیلد را نمی‌شناسند و فایل دارای آن را نمی‌پذیرند.
- ویندوز: `automationId`، `windowClass`، `controlType`، `className`، `indexPath`.
- وب: `selector` (انتخابگر CSS) و `xpath`.
- `indexPath`: مسیر عددی از ریشه‌ی پنجره تا کنترل، مثل `0/2/1`. این ضعیف‌ترین راه شناسایی است چون با تغییر صفحه جابه‌جا می‌شود.

## قاعده‌ی تطبیق

0. برچسبی که `match` آن خالی است، یا فقط `className` (و/یا `nearText`) دارد، هرگز اعمال نمی‌شود. در اندروید، برچسب‌های برنامه‌ی سیستم (`com.android.systemui`، `android`) و صفحه‌خوان‌ها هم اعمال نمی‌شوند و در برنامه «نیاز به بررسی» نشان داده می‌شوند.
1. برچسب فقط وقتی روی یک کنترل اعمال می‌شود که **همه‌ی** فیلدهای موجود در `match` (به‌جز `nearText`) با کنترل برابر باشند (برابری دقیق رشته‌ها). در وب، `selector` و `xpath` اجرا می‌شوند و باید کنترل را دربر بگیرند.
2. اگر چند برچسب جور شوند، برچسبی که فیلدهای بیشتری دارد برنده است. اگر باز هم برابر بودند، برچسبی که زودتر در فایل آمده برنده است.
3. نام برنامه بدون حساسیت به حروف بزرگ و کوچک مقایسه می‌شود و در ویندوز پسوند `.exe` نادیده گرفته می‌شود. در وب، زیردامنه‌ی `www.` نادیده گرفته می‌شود و هدف `example.com` روی `sub.example.com` هم اعمال می‌شود.

## ادغام هنگام وارد کردن

دو برچسب «یک کنترل» حساب می‌شوند اگر سکو، برنامه و همه‌ی فیلدهای `match`شان یکی باشد. اگر متن برچسبشان فرق کند، تعارض پیش می‌آید و کاربر یکی از این سه را انتخاب می‌کند:

- **نگه داشتن مال من**: برچسب فعلی می‌ماند.
- **گرفتن مال آن‌ها**: برچسب وارداتی جایگزین می‌شود.
- **نگه داشتن هر دو**: هر دو در فهرست می‌مانند؛ برچسب فعلی جلوتر است و برای خواندن به کار می‌رود، و برچسب دوم در ویرایشگر دیده می‌شود تا کاربر بعداً یکی را پاک کند.

برچسب‌های تکراری کاملاً یکسان بی‌صدا یکی می‌شوند.

## بخش بازی (game): برچسب روی یه جای صفحه (اختیاری، از نسخه‌ی 0.1.3)

هر برنامه (target) می‌تونه یه بخش اختیاری `game` هم داشته باشه. این مال حالت بازی اندرویده: برای بازی‌ها و صفحه‌هایی که هیچ دکمه‌ای به صفحه‌خوان نشون نمی‌دن. اینجا برچسب به جای اینکه روی یه کنترل باشه، روی «یه جای صفحه»ست.

- `version` (لازمه): نسخه‌ی همین بخش؛ الان `1`. اگه برنامه‌ای نسخه‌ی بزرگ‌تری دید، کل بخش رو بدون بررسی نگه می‌داره و ازش استفاده نمی‌کنه (خطا نمی‌ده).
- `screens`: صفحه‌های بازی. هر کدوم: `id` (لازمه، توی همین بخش تکراری نباشه)، `hash` (لازمه، ۱۶ رقم هگز با حروف کوچیک: dHash شصت‌وچهار بیتی از یه تصویر خاکستری ۹ در ۸ از صفحه)، `name` (اختیاری)، `orientation` (اختیاری: `portrait` یا `landscape`).
- `regions`: برچسب‌های مکانی. هر کدوم: `id` (لازمه، تکراری نباشه)، `x`، `y`، `w`، `h` (لازمه؛ کسری از عرض و ارتفاع کل صفحه توی همون جهت، بین ۰ و ۱، یعنی گوشه‌ی بالا چپ و اندازه، و از صفحه بیرون نزنه)، `label` (لازمه، حداکثر ۵۰۰ حرف)، `hint` (حداکثر ۱۰۰۰ حرف)، `role` (حداکثر ۱۰۰ حرف)، `screen` (اختیاری: `id` یکی از `screens`؛ اگه نباشه یعنی روی همه‌ی صفحه‌های بازی)، `orientation` (اختیاری؛ اگه باشه فقط توی همون جهت کار می‌کنه)، `drag` (اختیاری، برای دسته و لغزنده: `directions` یه فهرست از `up`، `down`، `left`، `right`؛ `durationMs` از ۵۰ تا ۱۰۰۰۰؛ `distance` اختیاری، کسری از ضلع کوچیک‌تر صفحه، پیش‌فرض ۰٫۱۵).
- فیلدهای ناشناخته‌ی داخل `game` نادیده گرفته می‌شن، که نسخه‌های بعدی بتونن چیزی اضافه کنن. بیرون از این بخش، قواعد نسخه‌ی ۱ هیچ فرقی نکرده.
- پیدا کردن صفحه: dHash صفحه‌ی فعلی با `hash` صفحه‌های همون جهت مقایسه می‌شه؛ نزدیک‌ترین صفحه با فاصله‌ی همینگ حداکثر ۱۰ بیت برنده‌ست.
- ادغام توی اندروید: دو صفحه با یه جهت که اثرشون حداکثر ۱۰ بیت فرق داره، یه صفحه حساب می‌شن (همون آستانه‌ای که برای شناختن صفحه هست). اگه `id` صفحه‌ی واردشده تکراری باشه، یه شناسه‌ی تازه می‌گیره. برچسب مکانی‌ای که روی همون صفحه و تقریباً همون جاست (هر عدد حداکثر ۰٫۰۱ فرق)، اگه متنش یکی باشه تکراریه و اگه فرق کنه، مال خودت می‌مونه.
- برنامه‌هایی که از این بخش استفاده نمی‌کنن (افزونه‌ی NVDA، افزونه‌ی مرورگر و ویرایشگر سایت، از 0.1.3): فایلی که `game` داره رو قبول می‌کنن، بخش `game` رو بررسی می‌کنن ولی دست بهش نمی‌زنن و موقع خروجی گرفتن همون‌طوری نگهش می‌دارن. موقع وارد کردن، اگه برای اون برنامه از قبل بخش `game` داشته باشی مال خودت می‌مونه، وگرنه مال فایل واردشده برداشته می‌شه.
- سازگاری با نسخه‌های قدیمی: فایلی که `game` نداره دقیقاً مثل قبله. ولی نسخه‌های 0.1.2 و قدیمی‌ترِ همه‌ی بخش‌ها فیلد ناشناخته رو قبول نمی‌کنن، پس فایلی رو که `game` داره وارد نمی‌کنن (هیچی هم توی برچسب‌هات عوض نمی‌شه و پیام «فیلد ناشناخته game» می‌دن). راه‌حلش آپدیت کردن به 0.1.3ـه.

## خروجی گرفتن

- خروجی کامل: همه‌ی هدف‌ها در یک فایل.
- خروجی یک برنامه: فقط هدف همان برنامه.

## اعتبارسنجی

برنامه‌ها پیش از وارد کردن، فایل را بررسی می‌کنند و خطا را به فارسی ساده می‌گویند، مثلاً «برچسب شماره‌ی ۳ در برنامه‌ی com.example متن ندارد». فایل نادرست هیچ تغییری در برچسب‌های شما ایجاد نمی‌کند.

## نمونه

```json
{
  "format": "hamdel-labels",
  "version": 1,
  "pack": { "name": "نمونه", "author": "تیم همدل", "language": "fa" },
  "targets": [
    { "platform": "android", "app": "com.example.notes",
      "labels": [ { "match": { "resourceId": "com.example.notes:id/fab" }, "label": "یادداشت تازه", "role": "button" } ] }
  ]
}
```

---

# Hamdel Labels file format (.hlabels) — version 1

## Summary

A `.hlabels` file is UTF-8 JSON. Each file is a *label pack*: names that people gave to unlabeled buttons and controls. One pack may cover several apps on several platforms (Android, Windows, web). The formal JSON Schema is `spec/hlabels.schema.json`.

## Top level

- `format`: always `"hamdel-labels"`.
- `version`: always `1`.
- `pack`: `name` (required), `description`, `author` (free text), `language` (BCP 47, e.g. `fa`), `created`, `updated` (ISO 8601).
- `targets`: list of `{platform, app, appVersion?, labels}`. `platform` is `android`, `windows` or `web`. `app` is the Android package name, the Windows exe name, or the web domain.

## Label

- `match` (required, at least one field), `label` (required), `hint`, `role`.
- Android fields: `resourceId`, `className`, `text`, `contentDescription`, `indexPath`, `nearText` (since 0.1.1).
- `nearText` is the text of the nearest neighbouring (or parent) control that has text. It is a soft field: equal adds to the score, different does not exclude. 0.1.0 apps do not know it and reject files that contain it.
- Windows fields: `automationId`, `windowClass`, `controlType`, `className`, `indexPath`.
- Web fields: `selector` (CSS) and `xpath`.
- `indexPath` is a slash-separated child-index path from the window root (e.g. `0/2/1`); it is the weakest identifier.

## Matching

0. A label whose `match` is empty, or has only `className` (and/or `nearText`), never applies. On Android, labels for the system UI (`com.android.systemui`, `android`) and screen readers never apply either; the app shows them as needing review.
1. A label applies only if **every** field in `match` except `nearText` equals the control's value (exact string comparison). On the web, `selector`/`xpath` are evaluated and must include the element.
2. If several labels match, the one with more match fields wins; ties go to the earlier one in the file.
3. App names are compared case-insensitively; on Windows a trailing `.exe` is ignored. On the web, a leading `www.` is ignored and a target `example.com` also applies to its subdomains.

## Merging on import

Two labels refer to the same control when platform, app and all `match` fields are equal. If their label text differs, the user chooses: **keep mine**, **take theirs**, or **keep both** (both entries stay; mine is first and is the one spoken; the other is visible in the editor). Exact duplicates are merged silently.

## Game section (labels on screen places; optional, since 0.1.3)

A target may carry an optional `game` object (Android game mode). It is for games and screens that show the screen reader no controls: a label is tied to a *place on the screen* instead of a control.

- `version` (required): version of this section, now `1`. A reader that sees a higher version keeps the whole section as it is, unchecked and unused (no error).
- `screens`: game screens. Each has `id` (required, unique in this section), `hash` (required, 16 lowercase hex digits: the 64-bit dHash of a 9 x 8 grey thumbnail of the screen), `name` (optional), `orientation` (optional, `portrait` or `landscape`).
- `regions`: region labels. Each has `id` (required, unique), `x`, `y`, `w`, `h` (required; fractions 0..1 of the whole screen's width/height in that orientation: top-left corner and size, inside the screen), `label` (required, at most 500 characters), `hint` (at most 1000), `role` (at most 100), `screen` (optional `id` from `screens`; absent = every screen of the game), `orientation` (optional; applies only in that orientation), `drag` (optional, for joysticks and sliders: `directions` a list of `up`, `down`, `left`, `right`; `durationMs` 50..10000; optional `distance` as a fraction of the shorter screen side, default 0.15).
- Unknown fields inside `game` are ignored, so later versions can add things. Outside it, the version 1 rules are unchanged.
- Screen matching: the dHash of the current screen is compared with the `hash` of the screens of the same orientation; the closest one within a Hamming distance of 10 bits wins.
- Merging on Android: two screens of the same orientation whose hashes differ by at most 10 bits are the same screen (the same threshold as recognition); an imported screen whose `id` is taken gets a new one. A region at the same place (each number within 0.01) on the same screen is a duplicate when its text is equal; when it differs, yours is kept.
- Readers that do not use this section (the NVDA add-on, the browser extension and the website editor, from 0.1.3): they accept a file with `game`, check the section, never change it, and keep it as it is when exporting. On import, your own `game` section for that app is kept if you have one; otherwise the imported one is taken.
- Older versions: a file without `game` is exactly as before. Versions 0.1.2 and earlier of every part reject unknown fields, so they do not import a file that has a `game` section (they change nothing and report the unknown field). Updating to 0.1.3 fixes that.

## Export

Full export (all targets) or per-app export (one target).

## Validation

Files are validated before import; errors are reported in plain Persian (and English). An invalid file never changes existing labels.
