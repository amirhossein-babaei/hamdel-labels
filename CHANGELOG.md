# تغییرات نسخه‌ها / Changelog

## 0.1.3 — 2026-12-30

- حالت بازی برای اندروید (به‌طور پیش‌فرض خاموش): برای بازی‌هایی که TalkBack توشون چیزی نمی‌خونه، مثل بازی‌های Unity. صفحه همین‌جا روی گوشی و بدون اینترنت خونده می‌شه و هر کلمه، خط یا حرف سر جای خودش لمس‌کردنی می‌شه. «شبکه‌ی صفحه»، برچسب روی یه جای صفحه، و «ساختن کلمه» برای بازی‌های چرخه‌ی حروف هم هست. زدن دکمه‌های بازی با TalkBack اندروید ۱۱ یا بالاتر می‌خواد.
- حالت بازی فقط با نشونه‌های مطمئن بازی خودش روشن می‌شه؛ ویدیو، دوربین و نقشه دیگه بازی حساب نمی‌شن. کاشی «خواندن صفحه» توی تنظیمات سریع، حتی با حالت بازی خاموش کار می‌کنه.
- متن حریم خصوصی درست شد، مجوز کتابخونه‌ها توی «درباره ← مجوزها» اومد، و قبل از کپی گزارش عیب‌یابی گفته می‌شه توش چی هست.
- فایل‌های ‎.hlabels‎ یه بخش اختیاری برای برچسب‌های بازی گرفتن. افزونه‌ی NVDA، افزونه‌ی مرورگر و ویرایشگر سایت این فایل‌ها رو قبول می‌کنن و برچسب‌های بازی رو دست‌نخورده نگه می‌دارن.
- افزونه‌ی NVDA: مشکل NVDA+Shift+L که توی خیلی از برنامه‌ها هیچ کاری نمی‌کرد درست شد؛ آماده برای NVDA 2026.3.3؛ «تنظیمات…» توی NVDAهای تازه هم باز می‌شه.

- Game mode for Android (off by default): for games where TalkBack reads nothing, such as Unity games. The screen is read right on the phone, offline, and every word, line or letter becomes touchable at its own place. There is also a screen grid, labels on places of the screen, and "build a word" for letter-wheel games. Tapping game buttons with TalkBack needs Android 11 or later.
- Game mode switches itself on only on sure signs of a game; video, camera and maps are no longer taken for games. The "Read the screen" Quick Settings tile works even with game mode off.
- The privacy text was corrected, library licences are under About → Licences, and the diagnostic log says what is in it before it is copied.
- .hlabels files gained an optional section for game labels. The NVDA add-on, the browser extension and the website editor accept these files and keep the game labels as they are.
- NVDA add-on: fixed NVDA+Shift+L doing nothing in many programs; ready for NVDA 2026.3.3; "Settings…" opens on recent NVDA versions too.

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
