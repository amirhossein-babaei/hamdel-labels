#!/usr/bin/env python3
"""Generate the static Hamdel Labels website (site/) from releases.json and packs/.

Every text appears twice, once in Persian and once in English; site.js shows one
of them. Pages work without JavaScript (Persian is shown by default).
Team Hamdel, MIT License.
"""
import html
import re
import json
import os
import shutil

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SITE = os.path.join(ROOT, "site")
CHANNEL_WEB = "https://t.me/Akademi_hamdel"
CHANNEL_TG = "tg://resolve?domain=Akademi_hamdel"
# The GitHub repository comes from the single project config file.
PROJECT_REPO = json.load(open(os.path.join(ROOT, "project.json"), encoding="utf-8"))["repo"]
PROJECT_URL = "https://github.com/" + PROJECT_REPO
# Permanent "latest version" links: every release (0.1.2 on) also carries these fixed asset names.
LATEST_BASE = PROJECT_URL + "/releases/latest/download/"
FIXED_NAMES = {
    "android": "HamdelLabels.apk",
    "windows": "hamdelLabels.nvda-addon",
    "chrome": "hamdel-labels-web-chrome.zip",
    "firefox": "hamdel-labels-web-firefox.zip",
}
FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"


def fa_num(s):
    return "".join(FA_DIGITS[int(c)] if c.isdigit() else c for c in str(s))


def esc(s):
    return html.escape(str(s), quote=True)


def T(fa, en, tag="span"):
    return f'<{tag} class="t" lang="fa">{fa}</{tag}><{tag} class="t" lang="en">{en}</{tag}>'


LOGO = ('<svg aria-hidden="true" focusable="false" viewBox="0 0 128 128"><rect width="128" height="128" rx="28" fill="#0B6E4F"/>'
        '<rect x="14" y="44" width="70" height="52" rx="12" fill="#fff" opacity=".27"/><path d="M40 56l22 14-22 14z" fill="#fff"/>'
        '<path d="M74 14h36l8 8v22l-8 8H74l-14-19z" fill="#F4A259"/><circle cx="76" cy="33" r="5" fill="#fff"/></svg>')

ICON = {
    "android": '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M17.6 9.48l1.84-3.18a.4.4 0 0 0-.7-.4l-1.86 3.22a11.4 11.4 0 0 0-9.76 0L5.26 5.9a.4.4 0 0 0-.7.4L6.4 9.48A10.8 10.8 0 0 0 1 18h22a10.8 10.8 0 0 0-5.4-8.52zM7 15.25a1.25 1.25 0 1 1 0-2.5 1.25 1.25 0 0 1 0 2.5zm10 0a1.25 1.25 0 1 1 0-2.5 1.25 1.25 0 0 1 0 2.5z"/></svg>',
    "windows": '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M3 5.5l7.5-1v7H3zM11.5 4.3L21 3v8.5h-9.5zM3 12.5h7.5v7L3 18.5zM11.5 12.5H21V21l-9.5-1.3z"/></svg>',
    "web": '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm6.9 6h-2.9a15.7 15.7 0 0 0-1.4-3.6A8 8 0 0 1 18.9 8zM12 4a14 14 0 0 1 1.9 4h-3.8A14 14 0 0 1 12 4zM4.3 14a8.2 8.2 0 0 1 0-4h3.4a16.5 16.5 0 0 0 0 4zm.8 2h2.9a15.7 15.7 0 0 0 1.4 3.6A8 8 0 0 1 5.1 16zM8 8H5.1a8 8 0 0 1 4.3-3.6A15.7 15.7 0 0 0 8 8zm4 12a14 14 0 0 1-1.9-4h3.8A14 14 0 0 1 12 20zm2.3-6H9.7a14.7 14.7 0 0 1 0-4h4.6a14.7 14.7 0 0 1 0 4zm.3 5.6a15.7 15.7 0 0 0 1.4-3.6h2.9a8 8 0 0 1-4.3 3.6zm1.7-5.6a16.5 16.5 0 0 0 0-4h3.4a8.2 8.2 0 0 1 0 4z"/></svg>',
    "file": '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zm-1 7V3.5L18.5 9z"/></svg>',
    "share": '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M2 21l21-9L2 3v7l15 2-15 2z"/></svg>',
    "eye": '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M12 4.5C7 4.5 2.7 7.6 1 12c1.7 4.4 6 7.5 11 7.5s9.3-3.1 11-7.5c-1.7-4.4-6-7.5-11-7.5zM12 17a5 5 0 1 1 0-10 5 5 0 0 1 0 10zm0-8a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"/></svg>',
    "copy": '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M16 1H4a2 2 0 0 0-2 2v14h2V3h12zm3 4H8a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2zm0 16H8V7h11z"/></svg>',
}

HERO_SVG = (
    '<svg class="float" role="img" viewBox="0 0 460 340" data-fa-label="تصویر: یک گوشی با دکمه‌ای که برچسب «پخش» گرفته و یک حباب گفتار که همان نام را می‌خواند" '
    'data-en-label="Illustration: a phone with a button that got the label Play, and a speech bubble saying that name" '
    'aria-label="تصویر: یک گوشی با دکمه‌ای که برچسب «پخش» گرفته و یک حباب گفتار که همان نام را می‌خواند">'
    '<circle cx="230" cy="170" r="160" fill="#0B6E4F" opacity=".10"/>'
    '<rect x="150" y="30" width="160" height="290" rx="26" fill="#15211C"/><rect x="160" y="52" width="140" height="246" rx="14" fill="#F3F7F5"/>'
    '<rect x="176" y="72" width="108" height="16" rx="8" fill="#C9D3CE"/><rect x="176" y="98" width="80" height="12" rx="6" fill="#C9D3CE"/>'
    '<rect x="186" y="150" width="88" height="88" rx="22" fill="#0B6E4F"/><path d="M216 172l34 22-34 22z" fill="#fff"/>'
    '<path d="M290 120h110a12 12 0 0 1 12 12v40a12 12 0 0 1-12 12H290l-26-32z" fill="#F4A259"/><circle cx="292" cy="152" r="7" fill="#fff"/>'
    '<text x="350" y="160" text-anchor="middle" font-size="26" font-weight="700" fill="#3A2200" font-family="Tahoma,sans-serif">پخش</text>'
    '<path d="M40 210h96a12 12 0 0 1 12 12v42a12 12 0 0 1-12 12H82l-22 20v-20H40a12 12 0 0 1-12-12v-42a12 12 0 0 1 12-12z" fill="#fff" stroke="#0B6E4F" stroke-width="3"/>'
    '<path d="M62 236c8 6 8 18 0 24M74 230c14 10 14 30 0 40" stroke="#0B6E4F" stroke-width="4" fill="none" stroke-linecap="round"/>'
    '<path d="M100 243h28" stroke="#0B6E4F" stroke-width="4" stroke-linecap="round"/></svg>')

PAGES = [
    ("index.html", "خانه", "Home"),
    ("editor.html", "ویرایشگر بسته", "Pack editor"),
    ("packs.html", "کتابخانه‌ی بسته‌ها", "Pack library"),
    ("changelog.html", "تغییرات نسخه‌ها", "Changelog"),
    ("about.html", "درباره", "About"),
]


def page(fname, title_fa, title_en, body, scripts=""):
    nav = "".join(
        f'<li><a href="{f}"{" aria-current=\"page\"" if f == fname else ""}>{T(fa, en)}</a></li>' for f, fa, en in PAGES)
    return f"""<!doctype html>
<html lang="fa" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{esc(title_fa)} — Hamdel Labels</title>
<meta name="title-fa" content="{esc(title_fa)} — Hamdel Labels">
<meta name="title-en" content="{esc(title_en)} — Hamdel Labels">
<meta name="description" content="Hamdel Labels: نام دادن به دکمه‌های بی‌نام در اندروید، ویندوز و وب. Name unlabeled buttons on Android, Windows and the web.">
<meta name="color-scheme" content="light dark">
<link rel="icon" href="assets/icon.svg" type="image/svg+xml">
<link rel="stylesheet" href="assets/site.css">
</head>
<body>
<a class="skip" href="#main">{T("رفتن به محتوای اصلی", "Skip to main content")}</a>
<header class="site">
  <div class="wrap">
    <a class="brand" href="index.html">{LOGO}<span>Hamdel Labels</span></a>
    <nav class="main" data-fa-label="منوی اصلی" data-en-label="Main menu" aria-label="منوی اصلی"><ul>{nav}</ul></nav>
    <button type="button" class="lang-btn" data-action="lang" lang="en"><span class="t" lang="fa">English</span><span class="t" lang="en">فارسی</span></button>
  </div>
</header>
<main id="main" tabindex="-1">
<div class="wrap">
<div id="status" class="status" role="status" aria-live="polite"></div>
{body}
</div>
</main>
<footer class="site">
  <div class="wrap">
    <p>{T("ساخته‌شده توسط تیم همدل", "Made by Team Hamdel")} · <a href="about.html">{T("درباره", "About")}</a></p>
    <p>{T("نرم‌افزار آزاد (MIT و GPL برای افزونه‌ی NVDA)", "Free software (MIT, GPL for the NVDA add-on)")}</p>
  </div>
</footer>
<script src="assets/site.js"></script>
{scripts}
</body>
</html>
"""


def about_block(heading_level=2):
    return f"""<section class="card about-box" aria-labelledby="about-h">
  <h{heading_level} id="about-h">{T("درباره‌ی ما", "About us")}</h{heading_level}>
  <p class="made">{T("ساخته‌شده توسط تیم همدل", "Made by Team Hamdel")}</p>
  <p>{T("برای خبرها، پرسش‌ها و پیشنهادها به کانال تلگرام ما بیایید.", "Join our Telegram channel for news, questions and suggestions.")}</p>
  <div class="btns">
    <button type="button" class="btn" data-action="copy-link">{ICON["copy"]}{T("کپی پیوند کانال", "Copy channel link")}</button>
    <a class="btn primary" data-action="open-tg" href="{CHANNEL_TG}">{ICON["share"]}{T("باز کردن در تلگرام", "Open in Telegram")}</a>
  </div>
  <p class="note">{T("اگر تلگرام نصب نیست، همین دکمه نسخه‌ی وب کانال را باز می‌کند:", "If Telegram is not installed, the same button opens the web version:")} <a href="{CHANNEL_WEB}" dir="ltr">t.me/Akademi_hamdel</a></p>
  <h{heading_level + 1} id="project-h">{T("کد آزاد پروژه", "Open source code")}</h{heading_level + 1}>
  <p dir="ltr" class="note">{esc(PROJECT_URL)}</p>
  <div class="btns">
    <a class="btn primary" data-action="open-project" href="{esc(PROJECT_URL)}">{ICON["share"]}{T("باز کردن صفحه‌ی پروژه", "Open the project page")}</a>
    <button type="button" class="btn" data-action="copy-project">{ICON["copy"]}{T("کپی پیوند پروژه", "Copy project link")}</button>
  </div>
</section>"""


def human_size(n):
    return f"{n / 1024 / 1024:.1f} MB" if n > 1024 * 1024 else f"{max(1, round(n / 1024))} KB"


PLATFORM_NAMES = {
    "android": ("اندروید", "Android"),
    "windows": ("ویندوز (NVDA)", "Windows (NVDA)"),
    "chrome": ("Chrome و Edge", "Chrome and Edge"),
    "firefox": ("Firefox", "Firefox"),
}
INSTALL = {
    "android": ("فایل APK را باز کنید و نصب کنید. بعد در تنظیمات دسترس‌پذیری، Hamdel Labels را روشن کنید.",
                "Open the APK and install it. Then turn on Hamdel Labels in Accessibility settings."),
    "windows": ("فایل ‎.nvda-addon‎ را در ویندوز باز کنید تا NVDA آن را نصب کند. بعد NVDA را دوباره راه‌اندازی کنید.",
                "Open the .nvda-addon file on Windows and NVDA installs it. Then restart NVDA."),
    "chrome": ("فایل zip را در یک پوشه باز کنید (Extract)، در صفحه‌ی chrome://extensions «حالت توسعه‌دهنده» را روشن و آن پوشه را با «Load unpacked» بار کنید.",
               "Extract the zip into a folder, turn on Developer mode at chrome://extensions and load that folder with Load unpacked."),
    "firefox": ("در صفحه‌ی about:debugging گزینه‌ی «This Firefox» و بعد «Load Temporary Add-on» را بزنید و فایل zip را انتخاب کنید.",
                "In about:debugging choose This Firefox, then Load Temporary Add-on, and pick the zip."),
}


def downloads_html(rel):
    if not rel["files"]:
        return f'<p class="note">{T("فایل‌ها پس از ساخت نسخه اینجا قرار می‌گیرند.", "Files appear here after a release build.")}</p>'
    cards = []
    for f in rel["files"]:
        fa, en = PLATFORM_NAMES.get(f["platform"], (f["platform"], f["platform"]))
        ifa, ien = INSTALL.get(f["platform"], ("", ""))
        icon = ICON["android" if f["platform"] == "android" else "windows" if f["platform"] == "windows" else "web"]
        cards.append(f"""<div class="card download">
  <div class="icon">{icon}</div>
  <h3>{T(fa, en)}</h3>
  <p class="ver">{T("نسخه‌ی " + fa_num(rel["version"]) + "، " + fa_num(rel["date"]), "Version " + rel["version"] + ", " + rel["date"])} · {human_size(f["size"])}</p>
  <p>{T(ifa, ien)}</p>
  <p><a class="btn primary" href="{esc(LATEST_BASE + FIXED_NAMES[f["platform"]])}">{T("دانلود " + fa, "Download for " + en)}</a></p>
  <p class="note">{T("پیوند همیشگی آخرین نسخه:", "Permanent link to the latest version:")} <code dir="ltr">{esc(LATEST_BASE + FIXED_NAMES[f["platform"]])}</code></p>
  <p class="note"><a href="downloads/{esc(f["name"])}" download>{T("نسخه‌ی " + fa_num(rel["version"]) + " از همین سایت", "Version " + rel["version"] + " from this site")}</a> · SHA-256: <code>{f["sha256"]}</code></p>
</div>""")
    return '<div class="grid">' + "".join(cards) + "</div>"


def install_help_html():
    """Short install help: Android 13+ restricted setting, unknown apps, NVDA add-on, Chrome and Firefox."""
    def sec(hid, h_fa, h_en, steps_fa, steps_en, note_fa="", note_en=""):
        lis = "".join(f"<li>{T(a, b)}</li>" for a, b in zip(steps_fa, steps_en))
        note = f'<p class="note">{T(note_fa, note_en)}</p>' if note_fa else ""
        return f"""<section class="card" aria-labelledby="{hid}">
  <h3 id="{hid}">{T(h_fa, h_en)}</h3>
  <ol class="steps">{lis}</ol>{note}
</section>"""
    return f"""<section aria-labelledby="install-help" id="install-help-section">
  <h2 id="install-help" tabindex="-1">{T("راهنمای نصب", "Install help")}</h2>
  {sec("help-restricted", "اندروید ۱۳ و بالاتر: خطای «تنظیم محدودشده»", "Android 13 and later: the \"Restricted setting\" error",
       ["اگر هنگام روشن کردن سرویس Hamdel Labels در تنظیمات دسترس‌پذیری پیام «تنظیم محدودشده» آمد، آن را ببندید.",
        "به تنظیمات گوشی، بخش برنامه‌ها بروید و Hamdel Labels را باز کنید تا صفحه‌ی «اطلاعات برنامه» بیاید. (راه کوتاه: نماد برنامه را لمس کنید و نگه دارید و «اطلاعات برنامه» را بزنید.)",
        "منوی «گزینه‌های بیشتر» (دکمه‌ی سه نقطه در بالای صفحه) را باز کنید.",
        "«مجاز کردن تنظیمات محدودشده» را بزنید و با اثر انگشت یا رمز گوشی تأیید کنید.",
        "به تنظیمات دسترس‌پذیری برگردید و سرویس Hamdel Labels را روشن کنید."],
       ["If \"Restricted setting\" appears when you turn on the Hamdel Labels service in Accessibility settings, close it.",
        "Open the phone's Settings, Apps, and open Hamdel Labels to reach its \"App info\" page. (Shortcut: touch and hold the app icon and choose App info.)",
        "Open the \"More options\" menu (the three-dots button at the top).",
        "Choose \"Allow restricted settings\" and confirm with your fingerprint or screen lock.",
        "Go back to Accessibility settings and turn on the Hamdel Labels service."],
       "این پیام فقط برای برنامه‌هایی می‌آید که بیرون از فروشگاه نصب شده‌اند. نام گزینه‌ها در گوشی‌های مختلف کمی فرق دارد.",
       "Android shows this only for apps installed outside an app store. Option names differ a little between phones.")}
  {sec("help-unknown", "اندروید: اجازه‌ی «نصب برنامه‌های ناشناس»", "Android: the \"Install unknown apps\" permission",
       ["فایل HamdelLabels.apk را دانلود کنید و از اعلان دانلود یا برنامه‌ی فایل‌ها بازش کنید.",
        "اگر اندروید گفت نصب از این منبع مجاز نیست، «تنظیمات» را بزنید و کلید «اجازه از این منبع» را برای همان برنامه (مثلاً مرورگر یا تلگرام) روشن کنید.",
        "با دکمه‌ی برگشت به نصب برگردید و «نصب» را بزنید.",
        "برای به‌روزرسانی از داخل خود برنامه هم یک بار همین اجازه برای Hamdel Labels خواسته می‌شود؛ برنامه خودش صفحه‌ی آن را باز می‌کند."],
       ["Download HamdelLabels.apk and open it from the download notification or your files app.",
        "If Android says installing from this source is not allowed, tap Settings and turn on \"Allow from this source\" for that app (for example your browser or Telegram).",
        "Go back and tap Install.",
        "For updates from inside the app, Android asks for the same permission once for Hamdel Labels; the app opens that page for you."])}
  {sec("help-nvda", "ویندوز: نصب افزونه‌ی NVDA", "Windows: installing the NVDA add-on",
       ["فایل hamdelLabels.nvda-addon را دانلود کنید.",
        "در ویندوز روی فایل Enter بزنید (یا در NVDA از منوی ابزارها، «فروشگاه افزونه‌ها» و بعد «نصب از منبع خارجی» را بزنید و فایل را انتخاب کنید).",
        "نصب را تأیید کنید و بگذارید NVDA دوباره راه‌اندازی شود.",
        "روی کنترل بی‌نام بروید و NVDA+Shift+L را بزنید. (NVDA از ۲۰۲۶٫۲ یه فرمان ذره‌بین هم روی همین کلید داره؛ وقتی افزونه نصبه، کلید مال افزونه‌ست و از Input gestures می‌شه عوضش کرد.)"],
       ["Download hamdelLabels.nvda-addon.",
        "Press Enter on the file in Windows (or in NVDA open Tools, Add-on store, then Install from external source, and pick the file).",
        "Confirm the install and let NVDA restart.",
        "Move to an unlabeled control and press NVDA+Shift+L. (Since 2026.2 NVDA also has a Magnifier command on this key; while the add-on is installed the key is the add-on's, and you can change it in Input gestures.)"])}
  {sec("help-chrome", "Chrome و Edge: نصب افزونه", "Chrome and Edge: installing the extension",
       ["فایل hamdel-labels-web-chrome.zip را دانلود و در یک پوشه‌ی ثابت باز (Extract) کنید. آن پوشه را پاک نکنید.",
        "در نوار آدرس chrome://extensions (در Edge: edge://extensions) را باز کنید.",
        "کلید «حالت توسعه‌دهنده» (Developer mode) را روشن کنید.",
        "«Load unpacked» را بزنید و همان پوشه را انتخاب کنید.",
        "در هر صفحه، روی کنترل بی‌نام Alt+Shift+L را بزنید."],
       ["Download hamdel-labels-web-chrome.zip and extract it into a folder you keep. Do not delete that folder.",
        "Open chrome://extensions in the address bar (in Edge: edge://extensions).",
        "Turn on Developer mode.",
        "Choose Load unpacked and pick that folder.",
        "On any page, press Alt+Shift+L on an unlabeled control."])}
  {sec("help-firefox", "Firefox: نصب افزونه", "Firefox: installing the extension",
       ["فایل hamdel-labels-web-firefox.zip را دانلود کنید.",
        "در نوار آدرس about:debugging را باز کنید و «This Firefox» را بزنید.",
        "«Load Temporary Add-on» را بزنید و فایل zip را انتخاب کنید.",
        "در هر صفحه، روی کنترل بی‌نام Alt+Shift+L را بزنید."],
       ["Download hamdel-labels-web-firefox.zip.",
        "Open about:debugging in the address bar and choose This Firefox.",
        "Choose Load Temporary Add-on and pick the zip file.",
        "On any page, press Alt+Shift+L on an unlabeled control."],
       "در Firefox معمولی، افزونه‌ی موقت با بستن Firefox برداشته می‌شود و باید دوباره بار شود. برای اطمینان، از برچسب‌هایتان فایل خروجی ‎.hlabels‎ نگه دارید.",
       "In regular Firefox a temporary add-on is removed when Firefox closes and has to be loaded again. To be safe, keep an exported .hlabels file of your labels.")}
</section>"""


def build():
    rel_data = json.load(open(os.path.join(SITE, "releases.json"), encoding="utf-8"))
    latest = rel_data["releases"][0]

    # ---------- Home ----------
    features = [
        ("eye", "برای صفحه‌خوان‌ها", "For screen reader users",
         "وقتی روی دکمه‌ای می‌روید که فقط «دکمه» یا «بدون برچسب» خوانده می‌شود، یک بار نامش را بنویسید. از آن به بعد همان نام خوانده می‌شود.",
         "When a button is read only as \"button\" or \"unlabeled\", type its name once. From then on that name is spoken."),
        ("file", "یک قالب برای همه", "One format for all",
         "برچسب‌ها در فایل ‎.hlabels‎ ذخیره می‌شوند؛ یک فایل JSON ساده که در اندروید، ویندوز و وب یکسان است.",
         "Labels are stored in .hlabels files: plain JSON that is the same on Android, Windows and the web."),
        ("share", "هم‌رسانی آسان", "Easy sharing",
         "بسته‌ی برچسب یک برنامه را در تلگرام برای دوستانتان بفرستید تا آن‌ها هم از کار شما استفاده کنند.",
         "Send a label pack for an app on Telegram so your friends can use your work too."),
        ("eye", "حالت بازی", "Game mode",
         "توی بازی‌هایی که TalkBack چیزی نمی‌خونه، مثل بازی‌های Unity، صفحه همین‌جا روی گوشیت خونده می‌شه و هر کلمه و دکمه سر جای خودش لمس‌کردنی می‌شه. اندروید ۱۱ یا بالاتر.",
         "In games where TalkBack reads nothing, such as Unity games, the screen is read right on your phone and every word and button becomes touchable where it is. Android 11 or later."),
    ]
    feat = "".join(f"""<div class="card"><div class="icon">{ICON[i]}</div><h3>{T(a, b)}</h3><p>{T(c, d)}</p></div>""" for i, a, b, c, d in features)
    body = f"""
<section class="hero" aria-labelledby="hero-h">
  <div>
    <h1 id="hero-h">{T("به دکمه‌های بی‌نام، نام بدهید", "Give names to unlabeled buttons")}</h1>
    <p class="lead">{T("Hamdel Labels به کاربران نابینا و کم‌بینا، و هر کسی که از صفحه‌خوان استفاده می‌کند، کمک می‌کند دکمه‌ها و کنترل‌های بی‌نام را در برنامه‌های اندروید، ویندوز و وب‌سایت‌ها نام‌گذاری کند و این نام‌ها را با دیگران هم‌رسانی کند.",
       "Hamdel Labels helps blind and low-vision people, and anyone who uses a screen reader, name unlabeled buttons and controls in Android apps, Windows programs and websites, and share those names with others.")}</p>
    <div class="cta">
      <a class="btn primary" href="#downloads">{T("دانلود نسخه‌ی " + fa_num(latest["version"]), "Download version " + latest["version"])}</a>
      <a class="btn" href="editor.html">{T("ویرایشگر آنلاین بسته", "Online pack editor")}</a>
    </div>
  </div>
  {HERO_SVG}
</section>
<section aria-labelledby="why-h">
  <h2 id="why-h">{T("چرا Hamdel Labels؟", "Why Hamdel Labels?")}</h2>
  <div class="grid">{feat}</div>
</section>
<section aria-labelledby="how-h">
  <h2 id="how-h">{T("چطور کار می‌کند", "How it works")}</h2>
  <ol class="steps">
    <li>{T("برنامه‌ی مناسب سکوی خودتان را نصب کنید.", "Install the app for your platform.")}</li>
    <li>{T("روی کنترل بی‌نام بروید و کلید نام‌گذاری را بزنید: در اندروید دکمه‌ی دسترس‌پذیری یا کاشی «نام‌گذاری این»، در NVDA کلید NVDA+Shift+L، در مرورگر Alt+Shift+L.",
           "Move to the unlabeled control and use the label command: the accessibility button or the Label this tile on Android, NVDA+Shift+L in NVDA, Alt+Shift+L in the browser.")}</li>
    <li>{T("نامی بنویسید و ذخیره کنید. از این به بعد صفحه‌خوان همان نام را می‌خواند.", "Type a name and save. From now on your screen reader says that name.")}</li>
    <li>{T("اگر خواستید، برچسب‌ها را به صورت فایل ‎.hlabels‎ خروجی بگیرید و هم‌رسانی کنید.", "If you like, export your labels as a .hlabels file and share it.")}</li>
  </ol>
</section>
<section aria-labelledby="downloads" id="downloads-section">
  <h2 id="downloads" tabindex="-1">{T("دانلود", "Downloads")}</h2>
  <!-- RELEASES:START -->
  {downloads_html(latest)}
  <!-- RELEASES:END -->
  <p class="note">{T("حریم خصوصی: هیچ‌کدام از این برنامه‌ها برچسب یا اطلاعات شما را به اینترنت نمی‌فرستند. برچسب‌ها فقط روی دستگاه خودتان می‌مانند. برنامه‌ی اندروید فقط برای بررسی و دانلود نسخه‌ی تازه‌ی خودش از GitHub به اینترنت وصل می‌شود.",
     "Privacy: none of these apps send your labels or data to the internet. Labels stay on your own device. The Android app connects only to check for and download its own new versions from GitHub.")}</p>
  {install_help_html()}
  <p><a href="changelog.html">{T("همه‌ی تغییرات نسخه‌ها", "Full changelog")}</a> · <a href="demo.html">{T("صفحه‌ی آزمایشی برای امتحان افزونه‌ی مرورگر", "Test page to try the browser extension")}</a></p>
</section>
{about_block()}
"""
    write("index.html", page("index.html", "خانه", "Home", body))

    # ---------- Changelog ----------
    items = []
    for r in rel_data["releases"]:
        fa_notes = "".join(f"<li>{esc(n)}</li>" for n in r["notes"]["fa"])
        en_notes = "".join(f"<li>{esc(n)}</li>" for n in r["notes"]["en"])
        items.append(f"""<article class="release" aria-labelledby="v{esc(r["version"])}">
  <h2 id="v{esc(r["version"])}">{T("نسخه‌ی " + fa_num(r["version"]), "Version " + r["version"])}</h2>
  <p class="note">{T("تاریخ انتشار: " + fa_num(r["date"]), "Released: " + r["date"])}</p>
  <ul class="t" lang="fa">{fa_notes}</ul><ul class="t" lang="en">{en_notes}</ul>
</article>""")
    body = f"""<h1>{T("تغییرات نسخه‌ها", "Changelog")}</h1>
<p>{T("این صفحه از فایل releases.json ساخته می‌شود.", "This page is generated from releases.json.")}</p>
{"".join(items)}"""
    write("changelog.html", page("changelog.html", "تغییرات نسخه‌ها", "Changelog", body))

    # CHANGELOG.md for the repository
    md = ["# تغییرات نسخه‌ها / Changelog", ""]
    for r in rel_data["releases"]:
        md += [f"## {r['version']} — {r['date']}", ""] + [f"- {n}" for n in r["notes"]["fa"]] + [""] + [f"- {n}" for n in r["notes"]["en"]] + [""]
    open(os.path.join(ROOT, "CHANGELOG.md"), "w", encoding="utf-8").write("\n".join(md))

    # ---------- Packs ----------
    os.makedirs(os.path.join(SITE, "packs"), exist_ok=True)
    cards = []
    for fn in sorted(os.listdir(os.path.join(ROOT, "packs"))):
        if not fn.endswith(".hlabels"):
            continue
        shutil.copy(os.path.join(ROOT, "packs", fn), os.path.join(SITE, "packs", fn))
        p = json.load(open(os.path.join(ROOT, "packs", fn), encoding="utf-8"))
        n = sum(len(t["labels"]) for t in p["targets"])
        apps = ", ".join(f'{t["app"]} ({t["platform"]})' for t in p["targets"])
        name, desc = esc(p["pack"]["name"]), esc(p["pack"].get("description", ""))
        lang_attr = esc(p["pack"].get("language", "fa"))
        cards.append(f"""<article class="card pack-card" aria-labelledby="p-{esc(fn)}">
  <p><span class="badge">{T("نمونه", "Sample")}</span></p>
  <h2 id="p-{esc(fn)}" lang="{lang_attr}">{name}</h2>
  <p lang="{lang_attr}">{desc}</p>
  <p class="meta">{T(fa_num(n) + " برچسب", str(n) + " labels")} · <span dir="ltr">{esc(apps)}</span></p>
  <p><a class="btn primary" href="packs/{esc(fn)}" download>{T("دانلود " + name, "Download " + name)}</a>
     <a class="btn" href="editor.html?pack=packs/{esc(fn)}">{T("باز کردن در ویرایشگر", "Open in editor")}</a></p>
</article>""")
    body = f"""<h1>{T("کتابخانه‌ی بسته‌ها", "Pack library")}</h1>
<p>{T("این‌ها بسته‌های <strong>نمونه</strong> هستند تا با قالب فایل آشنا شوید. برنامه‌های اندروید و ویندوزی که در آن‌ها آمده خیالی‌اند. بسته‌ی وب روی <a href=\"demo.html\">صفحه‌ی آزمایشی</a> کار می‌کند.",
                  "These are <strong>sample</strong> packs to help you learn the format. The Android and Windows apps in them are fictional. The web pack works on the <a href=\"demo.html\">test page</a>.")}</p>
<div class="grid">{"".join(cards)}</div>
<p class="note">{T("بسته‌ی خودتان را با ما هم‌رسانی کنید تا در نسخه‌های بعدی به این کتابخانه اضافه شود.", "Share your own pack with us so it can be added to this library in a later version.")}</p>"""
    write("packs.html", page("packs.html", "کتابخانه‌ی بسته‌ها", "Pack library", body))

    # ---------- About ----------
    body = f"""<h1>{T("درباره‌ی Hamdel Labels", "About Hamdel Labels")}</h1>
<p>{T("Hamdel Labels یک پروژه‌ی آزاد و رایگان است. هدفش این است که هیچ دکمه‌ای برای کاربر صفحه‌خوان بی‌نام نماند، و کاری که یک نفر برای نام‌گذاری یک برنامه انجام می‌دهد، به کار همه بیاید.",
      "Hamdel Labels is a free and open project. Its goal is that no button stays nameless for screen reader users, and that the work one person does to label an app helps everyone.")}</p>
<h2>{T("حریم خصوصی", "Privacy")}</h2>
<p>{T("برنامه‌ها هیچ داده‌ای را به اینترنت نمی‌فرستند. برنامه‌ی اندروید فقط برای بررسی و دانلود نسخه‌ی تازه‌ی خودش از صفحه‌ی پروژه در GitHub به اینترنت وصل می‌شود (قابل خاموش کردن). برچسب‌ها فقط روی دستگاه شما ذخیره می‌شوند.",
      "The apps send no data to the internet. The Android app connects only to check for and download its own new versions from the project's GitHub page (can be turned off). Labels are stored only on your device.")}</p>
<h2>{T("مشارکت", "Contributing")}</h2>
<p>{T("کد پروژه آزاد است. راهنمای مشارکت در فایل CONTRIBUTING.md در مخزن آمده است.", "The code is open. See CONTRIBUTING.md in the repository.")}</p>
{about_block()}"""
    write("about.html", page("about.html", "درباره", "About", body))

    # ---------- Editor ----------
    body = f"""<h1>{T("ویرایشگر، اعتبارسنج و مبدل بسته", "Pack editor, validator and converter")}</h1>
<p>{T("همه‌چیز در همین مرورگر انجام می‌شود و فایل شما به هیچ جا فرستاده نمی‌شود.", "Everything happens in your browser. Your file is not sent anywhere.")}</p>
<section class="card" aria-labelledby="open-h">
  <h2 id="open-h">{T("باز کردن یا ساختن", "Open or create")}</h2>
  <label for="file-in">{T("باز کردن فایل ‎.hlabels‎", "Open a .hlabels file")}</label>
  <input type="file" id="file-in" accept=".hlabels,.json,application/json">
  <div class="toolbar">
    <button type="button" class="btn" id="btn-new">{T("بسته‌ی تازه", "New pack")}</button>
    <button type="button" class="btn" id="btn-validate">{T("اعتبارسنجی", "Validate")}</button>
    <button type="button" class="btn primary" id="btn-export">{T("ذخیره‌ی فایل ‎.hlabels‎", "Save .hlabels file")}</button>
  </div>
  <div id="messages" tabindex="-1"></div>
</section>
<section class="card" aria-labelledby="pack-h" id="editor-area" hidden>
  <h2 id="pack-h">{T("اطلاعات بسته", "Pack details")}</h2>
  <div class="cols">
    <div><label for="p-name">{T("نام بسته", "Pack name")}</label><input id="p-name" required></div>
    <div><label for="p-author">{T("سازنده", "Author")}</label><input id="p-author"></div>
    <div><label for="p-lang">{T("زبان برچسب‌ها", "Label language")}</label><input id="p-lang" dir="ltr" placeholder="fa"></div>
  </div>
  <label for="p-desc">{T("توضیح", "Description")}</label><textarea id="p-desc"></textarea>
  <h2>{T("برنامه‌ها و برچسب‌ها", "Apps and labels")}</h2>
  <div id="targets"></div>
  <button type="button" class="btn" id="btn-add-target">{T("افزودن برنامه", "Add app")}</button>
</section>
<section class="card" aria-labelledby="merge-h">
  <h2 id="merge-h">{T("ادغام با فایل دیگر", "Merge another file")}</h2>
  <label for="merge-choice">{T("وقتی یک کنترل در هر دو فایل نام متفاوت دارد", "When a control has different names in the two files")}</label>
  <select id="merge-choice">
    <option value="mine">{T("نگه داشتن مال من", "Keep mine")}</option>
    <option value="theirs">{T("گرفتن مال آن‌ها", "Take theirs")}</option>
    <option value="both">{T("نگه داشتن هر دو", "Keep both")}</option>
  </select>
  <label for="merge-in">{T("فایل برای ادغام", "File to merge")}</label>
  <input type="file" id="merge-in" accept=".hlabels,.json,application/json">
</section>
<section class="card" aria-labelledby="conv-h">
  <h2 id="conv-h">{T("مبدل", "Converter")}</h2>
  <p>{T("بسته را به CSV تبدیل کنید تا در برنامه‌های صفحه‌گسترده ویرایش شود، یا یک CSV را به بسته برگردانید. ستون‌ها: platform، app، label، hint، role، match (به صورت JSON).",
        "Convert the pack to CSV to edit it in a spreadsheet, or turn a CSV back into a pack. Columns: platform, app, label, hint, role, match (as JSON).")}</p>
  <div class="toolbar">
    <button type="button" class="btn" id="btn-to-csv">{T("خروجی CSV", "Export CSV")}</button>
  </div>
  <label for="csv-in">{T("وارد کردن CSV", "Import CSV")}</label>
  <input type="file" id="csv-in" accept=".csv,text/csv">
</section>"""
    write("editor.html", page("editor.html", "ویرایشگر بسته", "Pack editor", body,
                              '<script src="assets/hlabels-core.js"></script><script src="assets/editor.js"></script>'))

    # ---------- Demo page (for trying the browser extension) ----------
    body = f"""<h1>{T("صفحه‌ی آزمایشی", "Test page")}</h1>
<p>{T("این صفحه عمداً چند دکمه‌ی بی‌نام دارد تا افزونه‌ی مرورگر را امتحان کنید. با Tab روی هر دکمه بروید و Alt+Shift+L را بزنید، یا بسته‌ی نمونه‌ی وب را از کتابخانه وارد کنید.",
      "This page has some unlabeled buttons on purpose, so you can try the browser extension. Tab to a button and press Alt+Shift+L, or import the sample web pack from the library.")}</p>
<p class="note">{T("نکته برای بررسی دسترس‌پذیری: نبودن نام این دکمه‌ها عمدی است.", "Accessibility review note: the missing names here are intentional.")}</p>
<div class="card" id="demo-player">
  <div class="toolbar">
    <button type="button" class="icon-btn" id="play"><svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><path d="M8 5v14l11-7z" fill="currentColor"/></svg></button>
    <button type="button" class="icon-btn" id="next"><svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 18l8.5-6L6 6zm9-12v12h2V6z" fill="currentColor"/></svg></button>
    <button type="button" class="icon-btn icon-search"><svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><path d="M15.5 14h-.8l-.3-.3A6.5 6.5 0 1 0 14 15.5l.3.3v.8l5 5 1.5-1.5zm-6 0a4.5 4.5 0 1 1 0-9 4.5 4.5 0 0 1 0 9z" fill="currentColor"/></svg></button>
  </div>
  <div class="toolbar"><span class="icon-btn" tabindex="0" role="button"><svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8z" fill="currentColor"/></svg></span></div>
  <p><a class="share btn" href="#demo-player"><svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><path d="M2 21l21-9L2 3v7l15 2-15 2z" fill="currentColor"/></svg></a></p>
</div>"""
    html_demo = page("demo.html", "صفحه‌ی آزمایشی", "Test page", body).replace(
        '<div class="toolbar"><span', '<div class="toolbar"><span')
    # The xpath in the sample pack targets //div[@class='toolbar']/span[1]
    write("demo.html", html_demo)

    # assets
    with open(os.path.join(SITE, "CNAME"), "w") as fh:
        fh.write("hamdel-labels.cc.cd\n")
    shutil.copy(os.path.join(ROOT, "shared", "js", "hlabels-core.js"), os.path.join(SITE, "assets", "hlabels-core.js"))
    shutil.copy(os.path.join(ROOT, "web-extension", "src", "icons", "icon.svg"), os.path.join(SITE, "assets", "icon.svg"))
    open(os.path.join(SITE, ".nojekyll"), "w").close()


def write(name, content):
    # Keep ".hlabels" readable inside right-to-left text.
    content = re.sub(r'(?<=[\s>(])\.hlabels(?=[\s<،.؛)])', '<bdi dir="ltr">.hlabels</bdi>', content)
    content = content.replace("\u200e", "")
    open(os.path.join(SITE, name), "w", encoding="utf-8").write(content)


if __name__ == "__main__":
    build()
    print("site generated")
