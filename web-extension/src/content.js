/*
 * Hamdel Labels — content script.
 * Applies the user's labels (aria-label) to matching elements and lets the user
 * name the focused element. Team Hamdel, MIT License.
 */
(function () {
  "use strict";
  if (window.__hamdelLabels) return;
  window.__hamdelLabels = true;

  var api = typeof browser !== "undefined" ? browser : chrome;
  var Core = self.HamdelLabelsCore, I18n = self.HamdelI18n;
  var ORIG = "data-hamdel-orig-label", MARK = "data-hamdel-label";
  var state = { pack: null, enabled: true, lang: "fa", rules: [] };
  var applied = new Set();
  var timer = null;

  function host() { return location.hostname || ""; }

  function rulesFor(pack) {
    var out = [];
    if (!pack || !pack.targets) return out;
    pack.targets.forEach(function (t) {
      if (t.platform === "web" && Core.domainApplies(t.app, host())) t.labels.forEach(function (l) { out.push(l); });
    });
    return out;
  }

  function findAll(match) {
    var bySel = null, byX = null;
    try { if (match.selector) bySel = Array.prototype.slice.call(document.querySelectorAll(match.selector)); }
    catch (e) { return []; }
    if (match.xpath) {
      byX = [];
      try {
        var r = document.evaluate(match.xpath, document, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
        for (var i = 0; i < r.snapshotLength; i++) if (r.snapshotItem(i).nodeType === 1) byX.push(r.snapshotItem(i));
      } catch (e) { return []; }
    }
    if (bySel && byX) return bySel.filter(function (el) { return byX.indexOf(el) >= 0; });
    return bySel || byX || [];
  }

  function setLabel(el, l) {
    if (!el.hasAttribute(MARK)) {
      el.setAttribute(ORIG, JSON.stringify({
        label: el.getAttribute("aria-label"), role: el.getAttribute("role"), desc: el.getAttribute("aria-description")
      }));
    }
    if (el.getAttribute("aria-label") !== l.label) el.setAttribute("aria-label", l.label);
    if (l.role && !JSON.parse(el.getAttribute(ORIG) || "{}").role && el.getAttribute("role") !== l.role && !isNativeControl(el)) el.setAttribute("role", l.role);
    if (l.hint && el.getAttribute("aria-description") !== l.hint) el.setAttribute("aria-description", l.hint);
    el.setAttribute(MARK, "1");
    applied.add(el);
  }

  function isNativeControl(el) { return /^(BUTTON|A|INPUT|SELECT|TEXTAREA)$/.test(el.tagName); }

  function restore(el) {
    var o = {};
    try { o = JSON.parse(el.getAttribute(ORIG) || "{}"); } catch (e) { }
    [["aria-label", o.label], ["role", o.role], ["aria-description", o.desc]].forEach(function (p) {
      if (p[1] === null || p[1] === undefined) el.removeAttribute(p[0]); else el.setAttribute(p[0], p[1]);
    });
    el.removeAttribute(ORIG); el.removeAttribute(MARK);
  }

  function applyAll() {
    timer = null;
    var keep = new Set();
    if (state.enabled) {
      // Most specific (most match fields) first; earlier labels win ties.
      var rules = state.rules.map(function (l, i) { return { l: l, i: i, n: Object.keys(l.match).length }; })
        .sort(function (a, b) { return b.n - a.n || a.i - b.i; });
      rules.forEach(function (r) {
        findAll(r.l.match).forEach(function (el) {
          if (keep.has(el)) return;
          keep.add(el);
          setLabel(el, r.l);
        });
      });
    }
    applied.forEach(function (el) { if (!keep.has(el)) { restore(el); applied.delete(el); } });
  }

  function schedule() { if (!timer) timer = setTimeout(applyAll, 150); }

  var observer = new MutationObserver(function (muts) {
    for (var i = 0; i < muts.length; i++) {
      var m = muts[i];
      if (m.type === "childList" && (m.addedNodes.length || m.removedNodes.length)) { schedule(); return; }
      if (m.type === "attributes" && m.attributeName !== "aria-label" && m.attributeName !== "role" &&
          m.attributeName !== "aria-description" && m.attributeName !== MARK && m.attributeName !== ORIG) { schedule(); return; }
    }
  });

  function load(cb) {
    api.storage.local.get(["pack", "enabled", "lang"], function (r) {
      state.pack = r.pack || null;
      state.enabled = r.enabled !== false;
      state.lang = r.lang || "fa";
      state.rules = rulesFor(state.pack);
      if (cb) cb();
    });
  }

  /* ---------- Building a selector for the focused element ---------- */
  function cssEscape(s) { return (window.CSS && CSS.escape) ? CSS.escape(s) : String(s).replace(/[^a-zA-Z0-9_-]/g, "\\$&"); }

  function unique(sel, el) {
    try { var n = document.querySelectorAll(sel); return n.length === 1 && n[0] === el; } catch (e) { return false; }
  }

  function looksGenerated(id) { return /\d{4,}|^[a-f0-9-]{16,}$|^(ember|react|ng-|:r)/i.test(id); }

  function selectorFor(el) {
    if (el.id && !looksGenerated(el.id) && unique("#" + cssEscape(el.id), el)) return "#" + cssEscape(el.id);
    var attrs = ["data-testid", "data-test", "data-qa", "name", "aria-controls", "title", "href"];
    for (var i = 0; i < attrs.length; i++) {
      var v = el.getAttribute(attrs[i]);
      if (v && v.length < 120) {
        var s = el.tagName.toLowerCase() + "[" + attrs[i] + "=\"" + v.replace(/"/g, "\\\"") + "\"]";
        if (unique(s, el)) return s;
      }
    }
    var cls = Array.prototype.filter.call(el.classList, function (c) { return !looksGenerated(c); }).map(cssEscape);
    if (cls.length) {
      var s2 = el.tagName.toLowerCase() + "." + cls.join(".");
      if (unique(s2, el)) return s2;
    }
    // Path of :nth-of-type steps up to the nearest ancestor with a usable id.
    var parts = [], cur = el;
    while (cur && cur.nodeType === 1 && cur !== document.documentElement) {
      if (cur !== el && cur.id && !looksGenerated(cur.id) && unique("#" + cssEscape(cur.id), cur)) { parts.unshift("#" + cssEscape(cur.id)); break; }
      var idx = 1, sib = cur;
      while ((sib = sib.previousElementSibling)) if (sib.tagName === cur.tagName) idx++;
      parts.unshift(cur.tagName.toLowerCase() + ":nth-of-type(" + idx + ")");
      cur = cur.parentElement;
    }
    return parts.join(" > ");
  }

  function deepActive() {
    var a = document.activeElement;
    while (a && a.shadowRoot && a.shadowRoot.activeElement) a = a.shadowRoot.activeElement;
    return a && a !== document.body && a !== document.documentElement ? a : null;
  }

  /* ---------- Accessible naming dialog (in a shadow root, so page styles cannot break it) ---------- */
  function T(k, v) { return I18n.t(state.lang, k, v); }

  function toast(msg) {
    var live = document.getElementById("hamdel-labels-live");
    if (!live) {
      live = document.createElement("div");
      live.id = "hamdel-labels-live";
      live.setAttribute("role", "status");
      live.setAttribute("aria-live", "polite");
      live.style.cssText = "position:fixed;z-index:2147483647;bottom:16px;inset-inline-start:16px;max-width:90vw;" +
        "background:#111;color:#fff;font:16px/1.5 system-ui,Tahoma,sans-serif;padding:10px 16px;border-radius:10px;" +
        "box-shadow:0 4px 16px rgba(0,0,0,.3)";
      document.documentElement.appendChild(live);
    }
    live.textContent = "";
    live.hidden = false;
    setTimeout(function () { live.textContent = msg; }, 50);
    clearTimeout(toast.t);
    toast.t = setTimeout(function () { live.hidden = true; }, 5000);
  }

  function openDialog(target) {
    if (!target) { toast(T("noFocus")); return; }
    var selector = selectorFor(target);
    var existing = null;
    state.rules.forEach(function (l) { if (!existing && l.match.selector === selector) existing = l; });
    var hostEl = document.createElement("div");
    hostEl.setAttribute("data-hamdel-dialog", "1");
    var root = hostEl.attachShadow({ mode: "open" });
    var dir = I18n.strings[state.lang].dir;
    root.innerHTML =
      '<style>' +
      'dialog{font:18px/1.5 system-ui,Vazirmatn,Tahoma,sans-serif;border:0;border-radius:16px;padding:24px;max-width:min(32rem,92vw);' +
      'background:#fff;color:#111;box-shadow:0 12px 40px rgba(0,0,0,.35)}' +
      'dialog::backdrop{background:rgba(0,0,0,.45)}' +
      'h2{margin:0 0 8px;font-size:1.3em}label{display:block;margin-top:12px;font-weight:600}' +
      'input{box-sizing:border-box;width:100%;font:inherit;padding:10px 12px;min-height:48px;border:2px solid #555;border-radius:10px;background:#fff;color:#111}' +
      'input:focus-visible,button:focus-visible{outline:3px solid #0B6E4F;outline-offset:2px}' +
      '.row{display:flex;gap:8px;margin-top:20px}button{font:inherit;min-height:48px;min-width:48px;padding:8px 20px;border-radius:10px;border:2px solid #0B6E4F;cursor:pointer}' +
      '.primary{background:#0B6E4F;color:#fff}.secondary{background:#fff;color:#0B6E4F}' +
      '.err{color:#B00020;min-height:1.5em;margin:6px 0 0}.small{color:#444;font-size:.9em;word-break:break-all}' +
      '@media (prefers-color-scheme: dark){dialog{background:#1c1c1c;color:#f2f2f2}input{background:#111;color:#f2f2f2;border-color:#aaa}.secondary{background:#1c1c1c;color:#6FD3A8;border-color:#6FD3A8}.small{color:#ccc}.err{color:#ff8a80}}' +
      '@media (prefers-reduced-motion: no-preference){dialog[open]{animation:pop .15s ease-out}@keyframes pop{from{transform:scale(.96);opacity:0}}}' +
      '</style>' +
      '<dialog dir="' + dir + '" lang="' + state.lang + '" aria-labelledby="t" aria-describedby="d">' +
      '<form method="dialog"><h2 id="t"></h2><p id="d" class="small"></p>' +
      '<label for="l"></label><input id="l" maxlength="500" autocomplete="off" aria-describedby="e">' +
      '<p id="e" class="err" role="alert"></p>' +
      '<label for="h"></label><input id="h" maxlength="1000" autocomplete="off">' +
      '<div class="row"><button type="submit" class="primary" id="s"></button><button type="button" class="secondary" id="c"></button></div>' +
      '</form></dialog>';
    var q = function (s) { return root.querySelector(s); };
    q("#t").textContent = T("dialogTitle");
    q("#d").textContent = host() + " — " + selector;
    q('label[for="l"]').textContent = T("labelField");
    q('label[for="h"]').textContent = T("hintField");
    q("#s").textContent = T("save");
    q("#c").textContent = T("cancel");
    if (existing) { q("#l").value = existing.label; q("#h").value = existing.hint || ""; }
    document.documentElement.appendChild(hostEl);
    var dlg = q("dialog");
    function close() { try { dlg.close(); } catch (e) { } hostEl.remove(); try { target.focus(); } catch (e) { } }
    q("#c").addEventListener("click", close);
    dlg.addEventListener("cancel", function (e) { e.preventDefault(); close(); });
    q("form").addEventListener("submit", function (e) {
      e.preventDefault();
      var text = q("#l").value.trim();
      if (!text) { q("#e").textContent = T("emptyLabel"); q("#l").setAttribute("aria-invalid", "true"); q("#l").focus(); return; }
      var label = { match: { selector: selector }, label: text };
      var hint = q("#h").value.trim();
      if (hint) label.hint = hint;
      if (!/^(BUTTON|A|INPUT|SELECT|TEXTAREA)$/.test(target.tagName) && !target.getAttribute("role")) label.role = "button";
      api.runtime.sendMessage({ type: "upsert", app: host(), label: label }, function () {
        close();
        toast(T("saved", { x: text }));
      });
    });
    dlg.showModal();
    q("#l").focus();
  }

  api.runtime.onMessage.addListener(function (msg, sender, reply) {
    if (msg && msg.type === "label-focused") {
      if (window.top !== window && !document.hasFocus()) return;
      openDialog(deepActive());
      reply && reply({ ok: true });
    }
  });

  api.storage.onChanged.addListener(function (ch, area) {
    if (area !== "local") return;
    if (ch.pack || ch.enabled || ch.lang) load(applyAll);
  });

  load(function () {
    applyAll();
    observer.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ["id", "class"] });
  });

  // For tests and the popup: expose a tiny read-only status.
  document.documentElement.setAttribute("data-hamdel-labels-ready", "1");
})();
