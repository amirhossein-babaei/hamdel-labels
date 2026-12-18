/* Hamdel Labels website: language toggle and About buttons. Team Hamdel, MIT License. */
(function () {
  "use strict";
  var CHANNEL_WEB = "https://t.me/Akademi_hamdel", CHANNEL_TG = "tg://resolve?domain=Akademi_hamdel";
  // GitHub repository (owner/name), set from project.json by tools/sync_project_config.py.
  var PROJECT_REPO = "amirhossein-babaei/hamdel-labels", PROJECT_URL = "https://github.com/" + PROJECT_REPO;
  var root = document.documentElement;

  function lang() { return root.classList.contains("en") ? "en" : "fa"; }

  function applyLang(l) {
    root.classList.toggle("en", l === "en");
    root.lang = l;
    root.dir = l === "en" ? "ltr" : "rtl";
    document.querySelectorAll("[data-fa-label]").forEach(function (n) {
      n.setAttribute("aria-label", n.getAttribute(l === "en" ? "data-en-label" : "data-fa-label"));
    });
    document.querySelectorAll("[data-fa-title]").forEach(function (n) {
      n.textContent = n.getAttribute(l === "en" ? "data-en-title" : "data-fa-title");
    });
    var t = document.querySelector("meta[name=title-" + l + "]");
    if (t) document.title = t.content;
    document.dispatchEvent(new CustomEvent("hamdel-lang", { detail: l }));
  }

  function say(msg) {
    var s = document.getElementById("status");
    if (!s) return;
    s.textContent = "";
    setTimeout(function () { s.textContent = msg; }, 40);
  }

  window.HamdelSite = { lang: lang, say: say };

  var saved = null;
  try { saved = localStorage.getItem("hamdel-lang"); } catch (e) { }
  if (saved === "en" || saved === "fa") applyLang(saved); else applyLang("fa");

  document.addEventListener("click", function (e) {
    var b = e.target.closest("[data-action]");
    if (!b) return;
    var a = b.getAttribute("data-action");
    if (a === "lang") {
      var n = lang() === "fa" ? "en" : "fa";
      try { localStorage.setItem("hamdel-lang", n); } catch (err) { }
      applyLang(n);
      say(n === "en" ? "Language: English" : "زبان: فارسی");
    } else if (a === "copy-link") {
      var done = function () { say(lang() === "en" ? "Channel link copied." : "پیوند کانال کپی شد."); };
      if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(CHANNEL_WEB).then(done, fallback);
      else fallback();
      function fallback() {
        var ta = document.createElement("textarea");
        ta.value = CHANNEL_WEB; ta.setAttribute("readonly", ""); ta.style.position = "fixed"; ta.style.opacity = "0";
        document.body.appendChild(ta); ta.select();
        try { document.execCommand("copy"); } catch (err) { }
        ta.remove(); done();
      }
    } else if (a === "copy-project") {
      var ok = function () { say(lang() === "en" ? "Project page link copied." : "پیوند صفحه‌ی پروژه کپی شد."); };
      var fb = function () {
        var t = document.createElement("textarea");
        t.value = PROJECT_URL; t.setAttribute("readonly", ""); t.style.position = "fixed"; t.style.opacity = "0";
        document.body.appendChild(t); t.select();
        try { document.execCommand("copy"); } catch (err) { }
        t.remove(); ok();
      };
      if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(PROJECT_URL).then(ok, fb);
      else fb();
    } else if (a === "open-tg") {
      e.preventDefault();
      var left = false;
      var onBlur = function () { left = true; };
      window.addEventListener("blur", onBlur, { once: true });
      window.location.href = CHANNEL_TG;
      setTimeout(function () {
        window.removeEventListener("blur", onBlur);
        if (!left && !document.hidden) window.location.href = CHANNEL_WEB;
      }, 1600);
    }
  });
})();
