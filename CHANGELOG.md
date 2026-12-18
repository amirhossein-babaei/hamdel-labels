# تغییرات نسخه‌ها / Changelog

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
