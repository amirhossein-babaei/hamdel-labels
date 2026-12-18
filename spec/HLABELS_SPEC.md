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

## Export

Full export (all targets) or per-app export (one target).

## Validation

Files are validated before import; errors are reported in plain Persian (and English). An invalid file never changes existing labels.
