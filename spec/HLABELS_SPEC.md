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

## بخش بازی (game) — برچسب روی جای صفحه (اختیاری، اندروید)

هر هدف می‌تواند یک بخش اختیاری `game` داشته باشد (حالت بازی، اولین بار بعد از نسخه‌ی 0.1.2). این بخش برای بازی‌ها و صفحه‌هایی است که هیچ کنترلی به صفحه‌خوان نشان نمی‌دهند: برچسب به جای یک کنترل، روی یک «جای صفحه» است.

- `version` (الزامی): نسخه‌ی این بخش؛ اکنون `1`. خواننده‌ای که نسخه‌ی بزرگ‌تری ببیند، کل بخش را نادیده می‌گیرد (خطا نمی‌دهد).
- `screens`: فهرست صفحه‌های بازی. هر صفحه: `id` (الزامی، یکتا در همین بخش)، `hash` (الزامی، ۱۶ رقم هگز کوچک: dHash ۶۴ بیتی یک تصویر خاکستری ۹ در ۸ از صفحه)، `name` (اختیاری)، `orientation` (اختیاری: `portrait` یا `landscape`).
- `regions`: فهرست برچسب‌های مکانی. هر برچسب: `id` (الزامی)، `x`، `y`، `w`، `h` (الزامی؛ کسری از عرض و ارتفاع کل صفحه در همان جهت، بین ۰ و ۱، گوشه‌ی بالا چپ و اندازه، بیرون نزند)، `label` (الزامی)، `hint`، `role`، `screen` (اختیاری: `id` یکی از `screens`؛ نبودنش یعنی روی همه‌ی صفحه‌های بازی)، `orientation` (اختیاری؛ اگر باشد فقط در همان جهت اعمال می‌شود)، `drag` (اختیاری، برای دسته و لغزنده: `directions` فهرستی از `up`، `down`، `left`، `right`؛ `durationMs` از ۵۰ تا ۱۰۰۰۰؛ `distance` اختیاری، کسری از ضلع کوچک‌تر صفحه، پیش‌فرض ۰٫۱۵).
- فیلدهای ناشناخته داخل بخش `game` نادیده گرفته می‌شوند تا نسخه‌های بعدی بتوانند چیزی اضافه کنند. بیرون از این بخش، قواعد نسخه‌ی ۱ تغییری نکرده است.
- تطبیق صفحه: dHash صفحه‌ی فعلی با `hash` صفحه‌های همان جهت مقایسه می‌شود؛ نزدیک‌ترین صفحه با فاصله‌ی همینگ حداکثر ۱۰ بیت برنده است.
- ادغام: صفحه‌هایی که `hash` و `orientation` برابر دارند یکی‌اند؛ اگر `id` صفحه‌ی وارداتی تکراری باشد، شناسه‌ی تازه می‌گیرد. برچسب مکانی با همان جا (تفاوت هر عدد حداکثر ۰٫۰۱) روی همان صفحه، اگر متنش یکی باشد تکراری است و اگر فرق کند، مال شما می‌ماند.
- سازگاری: فایلی که بخش `game` ندارد دقیقاً مثل قبل است. برنامه‌های 0.1.2 و قبل‌تر، افزونه‌ی NVDA و افزونه‌ی مرورگر فعلی فیلد ناشناخته را نمی‌پذیرند، پس فایلی را که بخش `game` دارد وارد نمی‌کنند (بدون هیچ تغییری در برچسب‌ها، با پیام «فیلد ناشناخته game»). برای هم‌رسانی با آن‌ها، از خروجیِ برنامه‌ای بدون برچسب بازی استفاده کنید.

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

## Game section (labels on screen places; optional, Android)

A target may carry an optional `game` object (Game mode, first released after 0.1.2). It is for games and screens that show the screen reader no controls: a label is tied to a *place on the screen* instead of a control.

- `version` (required): version of this section, now `1`. A reader that sees a higher version ignores the whole section (no error).
- `screens`: game screens. Each has `id` (required, unique in this section), `hash` (required, 16 lowercase hex digits: the 64-bit dHash of a 9 x 8 grey thumbnail of the screen), `name` (optional), `orientation` (optional, `portrait` or `landscape`).
- `regions`: region labels. Each has `id` (required), `x`, `y`, `w`, `h` (required; fractions 0..1 of the whole screen's width/height in that orientation: top-left corner and size, inside the screen), `label` (required), `hint`, `role`, `screen` (optional `id` from `screens`; absent = every screen of the game), `orientation` (optional; applies only in that orientation), `drag` (optional, for joysticks and sliders: `directions` a list of `up`, `down`, `left`, `right`; `durationMs` 50..10000; optional `distance` as a fraction of the shorter screen side, default 0.15).
- Unknown fields inside `game` are ignored, so later versions can add things. Outside it, the version 1 rules are unchanged.
- Screen matching: the dHash of the current screen is compared with the `hash` of the screens of the same orientation; the closest one within a Hamming distance of 10 bits wins.
- Merging: screens with equal `hash` and `orientation` are the same screen; an imported screen whose `id` is taken gets a new one. A region at the same place (each number within 0.01) on the same screen is a duplicate when its text is equal; when it differs, yours is kept.
- Compatibility: a file without `game` is exactly as before. Apps 0.1.2 and earlier, and the current NVDA add-on and browser extension, reject unknown fields, so they do not import a file that has a `game` section (they change nothing and report the unknown field). To share with them, export an app that has no game labels.

## Export

Full export (all targets) or per-app export (one target).

## Validation

Files are validated before import; errors are reported in plain Persian (and English). An invalid file never changes existing labels.
