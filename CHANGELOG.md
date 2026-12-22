# تغییرات نسخه‌ها / Changelog

## منتشرنشده / Unreleased

- حالت بازی (اندروید، به‌طور پیش‌فرض خاموش): برچسب روی «جای صفحه» برای بازی‌ها و صفحه‌هایی که چیزی به TalkBack نشان نمی‌دهند (Unity قدیم و جدید، بازی‌های سه‌بعدی مثل Call of Duty Mobile). صفحه‌ی بدون کنترل خودکار شناخته می‌شود و کلید «حالت بازی برای این برنامه» هم هست. جای برچسب با یک جدول ۵ در ۵ (و تقسیم هر خانه به ۹ بخش) انتخاب می‌شود؛ TalkBack برچسب را همان جا می‌خواند، دو بار ضربه همان نقطه را لمس می‌کند، دو بار ضربه و نگه داشتن فشار طولانی است، و کشیدن به چهار طرف و نگه داشتن برای دسته‌ها در منوی کنش‌هاست. در اندروید ۱۱ و بالاتر صفحه‌های بازی با یک اثر ۶۴ بیتی (dHash) از تصویر کوچک صفحه شناخته می‌شوند (حداکثر هر ۰٫۷ ثانیه، فقط در حالت بازی؛ تصویر ذخیره یا فرستاده نمی‌شود) و «صفحه‌ی ناشناس» اعلام می‌شود. «خواندن صفحه» (کاشی و کنش) پشت یک رابط است؛ نسخه‌ی معمولی موتور OCR ندارد. قالب ‎.hlabels‎ بخش اختیاری و نسخه‌دار `game` گرفت؛ فایل‌های بدون آن تغییری نکرده‌اند. انتقال حافظه از نسخه‌ی ۱ به ۲ بدون تغییر متن.
- Game mode (Android, off by default): labels on *places of the screen* for games and screens that show TalkBack nothing (old and new Unity, 3D games such as Call of Duty Mobile). Screens without controls are detected automatically, and there is a "Game mode for this app" switch. Places are picked on a 5 x 5 grid (each cell splits into 9); TalkBack reads the label right there, a double tap taps that point, double tap and hold long-presses, and four-way swipes and hold for joysticks are in the actions menu. On Android 11+ game screens are recognised by a 64-bit dHash of a tiny screenshot (at most every 0.7 s, only in game mode; the image is never stored or sent), and "Unknown screen" is announced. "Read the screen" (tile and action) sits behind an interface; the default build has no OCR engine. The .hlabels format gained an optional, versioned `game` section; files without it are unchanged. Storage migration 1 → 2 keeps the text as it is.
- حالت بازی، لایه‌ی خودکار (تا بازی بدون برچسب گذاشتن قبلی قابل استفاده شود): بازی‌های Unity که TalkBack در آن‌ها فقط «Game view» می‌گوید (مثل آمیرزا) حالا بازی شناخته می‌شوند (نام «Game view» یک جای‌نگهدار است نه متن؛ نام کلاس SurfaceView به TalkBack «android.view.View» می‌رسد، پس یک برگ تمام‌صفحه هم سطح بازی حساب می‌شود) و «حالت بازی فعال شد» گفته می‌شود. صفحه خودکار با Tesseract (نرم‌افزار آزاد، Apache-2.0) و مدل‌های سریع فارسی و انگلیسیِ همراه برنامه، روی خود گوشی و بدون اینترنت خوانده می‌شود: اول بار، هر وقت صفحه عوض و آرام شود (dHash)، بعد از هر ضربه، و با «خواندن دوباره‌ی صفحه». هر کلمه، خط یا حرف تنها یک جای قابل لمس با ترتیب خواندن (فارسی راست به چپ) می‌شود و دو بار ضربه همان جا را می‌زند؛ برچسب‌های خودتان جای موارد خودکار را می‌گیرند. «شبکه‌ی صفحه» (۵ در ۵، دو بار ضربه = زدن همان خانه) همیشه بالای صفحه هست. برای بازی‌های چرخه‌ی حروف: «افزودن به کلمه» روی هر حرف (یا «حالت ساختن کلمه»)، بعد «ثبت کلمه» یک کشیدن پیوسته از روی حرف‌ها انجام می‌دهد. حجم APK به خاطر موتور و مدل‌ها بیشتر شده است.
- Game mode, automatic layer (games become usable without placing labels first): Unity games where TalkBack only says "Game view" (e.g. Amirza) are now detected ("Game view" is treated as a placeholder, not text; a SurfaceView reaches TalkBack as "android.view.View", so a full-screen leaf also counts as the game's surface) and "Game mode on" is announced. The screen is read automatically on the phone with Tesseract (free software, Apache-2.0) and the bundled fast Persian and English models, offline: first when game mode starts, again when the screen changes and settles (dHash), after each tap, and on "Read the screen again". Each word, line or single letter becomes a touchable item at its place, in reading order (Persian right to left); a double tap taps there; your own labels win where they overlap. A "Screen grid" item (5 x 5, double tap = tap that cell) is always at the top. Letter-wheel games: "Add to word" on each letter (or word building mode), then "Submit word" does one continuous swipe through them. The APK is bigger because of the engine and models.

## 0.1.2 — 2026-12-19

- برچسب‌ها را حالا خود TalkBack با صدای خودش می‌خواند: یک لایه‌ی نامرئی با نام شما دقیقاً روی دکمه‌ی بی‌نام قرار می‌گیرد؛ با کشیدن انگشت یا حرکت به چپ و راست خوانده می‌شود و با دو بار ضربه، دکمه‌ی اصلی زده می‌شود (دو بار ضربه و نگه داشتن: فشار طولانی). لایه همراه صفحه جابه‌جا و با ناپدید شدن دکمه برداشته می‌شود و روی نوارهای سیستم، صفحه‌کلید و دکمه‌های کناری نمی‌افتد. هر جا لایه جا نشود، TalkBack نام را اعلام می‌کند.
- صدای خود برنامه فقط یک گزینه‌ی اختیاری در تنظیمات است و به‌طور پیش‌فرض خاموش است؛ کاربران نسخه‌ی قبل به حالت تازه منتقل می‌شوند.
- صفحه‌ی «تغییرات نسخهٔ جدید»: بعد از نصب یا به‌روزرسانی یک بار نمایش داده می‌شود (از GitHub، یا نسخه‌ی همراه برنامه بدون اینترنت)، با تیتر، فهرست و پیوند؛ دکمه‌ی «متوجه شدم» و گزینه‌ی «تغییرات برنامه» در تنظیمات.
- پنجره‌ی نسخه‌ی تازه با دو دکمه‌ی «به‌روزرسانی» و «بعداً»؛ «بعداً» همان نسخه را تا فردا دوباره پیشنهاد نمی‌کند. اعلام شروع، لغو و پیشرفت دانلود.
- پیوندهای همیشگی دانلود آخرین نسخه (releases/latest/download) برای همه‌ی بخش‌ها، و راهنمای نصب: خطای «تنظیم محدودشده» در اندروید ۱۳ و بالاتر، اجازه‌ی نصب برنامه‌های ناشناس، افزونه‌ی NVDA، Chrome و Firefox.

- TalkBack itself now reads your labels in its own voice: an invisible layer carrying your name sits exactly over the unlabeled button; it is read when you explore by touch or swipe, and a double tap presses the real button (double tap and hold: long press). The layer follows scrolling, is removed when the button disappears, and never covers system bars, the keyboard or neighbouring buttons. Where no layer fits, TalkBack announces the name.
- The app's own voice is now only an optional setting, off by default; users of the previous version are moved to the new mode.
- "What's new" screen: shown once after an install or update (from GitHub, or the copy inside the app when offline), with headings, lists and links; a "Got it" button and "App changes" in Settings.
- The new-version dialog has "Update" and "Later"; "Later" does not offer the same version again until tomorrow. Download start, cancel and progress are announced.
- Permanent download links to the latest version (releases/latest/download) for every part, and install help: the Android 13+ "restricted setting" error, the install unknown apps permission, the NVDA add-on, Chrome and Firefox.

## 0.1.1 — 2026-12-18

- رفع اشکال مهم اندروید: نام‌گذاری با دکمه‌ی دسترس‌پذیری گاهی خودِ دکمه‌ی دسترس‌پذیری (نوار سیستم) را نام‌گذاری می‌کرد، نه دکمه‌ی برنامه را. حالا همیشه آخرین کنترلی که در خود برنامه روی آن بودید نام‌گذاری می‌شود؛ نوار سیستم، دکمه‌ی دسترس‌پذیری، صفحه‌کلید، صفحه‌خوان و خود Hamdel Labels هیچ‌وقت هدف نیستند.
- برچسب‌های اشتباهِ ذخیره‌شده روی نوار سیستم و برچسب‌هایی که مشخصات کافی ندارند پاک نمی‌شوند، ولی خاموش می‌شوند و در «برچسب‌های من» با «نیاز به بررسی» نشان داده می‌شوند.
- برچسب‌ها فقط در همان برنامه و فقط با مشخصات کافی پیدا می‌شوند؛ هرگز فقط با نوع کنترل یا با مشخصات خالی. متن کنارِ کنترل هم برای جدا کردن دکمه‌های شبیه به هم ذخیره می‌شود.
- پنجره‌ی نام‌گذاری پیش از ذخیره، با صدا و روی صفحه می‌گوید کدام برنامه و کدام کنترل را دارید نام می‌دهید.
- خواندن برچسب هنگام رفتن روی کنترل درست شد: به‌طور پیش‌فرض با صدای خود برنامه، کمی بعد از صفحه‌خوان، روی صدای دسترس‌پذیری؛ با زبان فارسی اگر صدای فارسی نصب باشد. مکث قابل تنظیم، لرزش دوتایی متمایز و زیرنویس روی صفحه؛ تکرار نشدن یک برچسب در کمتر از یک ثانیه.
- به‌روزرسانی درون برنامه از صفحه‌ی پروژه در GitHub: بررسی خودکار (قابل خاموش کردن) و دکمه‌ی «بررسی به‌روزرسانی»، دانلود درون برنامه با درصد، مگابایت، زمان باقی‌مانده و اعلام صوتی هر ده درصد، لغو و ادامه پس از قطع اینترنت. پیش از نصب، کد SHA-256، نام بسته، امضای برنامه و شماره‌ی نسخه بررسی می‌شود.
- پیوند صفحه‌ی پروژه (کد آزاد) با دکمه‌های «باز کردن صفحه‌ی پروژه» و «کپی پیوند پروژه» در بخش درباره‌ی اندروید، NVDA، افزونه‌ی مرورگر و وب‌سایت.

- Important Android fix: labeling with the accessibility button could name the accessibility button itself (system bar) instead of the app's button. Now the last control you were on inside the app is always the one named; the system bar, the accessibility button, the keyboard, screen readers and Hamdel Labels itself are never targets.
- Wrong labels saved on the system bar, and labels with too little to identify a control, are not deleted but switched off and shown in My labels as needing review.
- Labels only match in the same app and only with enough identifiers; never by control type alone or with an empty match. Nearby text is stored too, to tell look-alike buttons apart.
- Before saving, the naming dialog says and shows which app and which control you are naming.
- Labels are now spoken when you move to the control: by default with the app's own voice just after the screen reader, on the accessibility audio stream, in Persian when a Persian voice is installed. Adjustable pause, a distinct double vibration and on-screen captions; the same label is not repeated within one second.
- In-app updates from the project's GitHub page: automatic check (can be turned off) and a Check for updates button, in-app download with percent, megabytes, time left and a spoken update every 10%, cancel, and resume after a network drop. Before installing, the SHA-256, package name, signing certificate and version number are checked.
- Project page link (open source) with Open the project page and Copy project link buttons in the About section of Android, NVDA, the browser extension and the website.

## 0.1.0 — 2026-12-18

- نخستین نسخه.
- اندروید: سرویس دسترس‌پذیری برای نام دادن به دکمه‌های بی‌نام، با دکمه‌ی دسترس‌پذیری، کاشی تنظیمات سریع و اعلان.
- ویندوز: افزونه‌ی NVDA با کلید NVDA+Shift+L.
- وب: افزونه‌ی Chrome، Edge و Firefox با کلید Alt+Shift+L.
- قالب مشترک فایل ‎.hlabels‎ با وارد کردن، ادغام و خروجی.
- وب‌سایت با ویرایشگر آنلاین بسته‌ها و کتابخانه‌ی نمونه.

- First release.
- Android: accessibility service to name unlabeled buttons, with the accessibility button, a quick settings tile and a notification.
- Windows: NVDA add-on with NVDA+Shift+L.
- Web: extension for Chrome, Edge and Firefox with Alt+Shift+L.
- Shared .hlabels file format with import, merge and export.
- Website with an online pack editor and a sample library.
