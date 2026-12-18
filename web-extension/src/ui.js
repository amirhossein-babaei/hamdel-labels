/* Hamdel Labels — popup and options page. Team Hamdel, MIT License. */
(function () {
  "use strict";
  var api = typeof browser !== "undefined" ? browser : chrome;
  var Core = self.HamdelLabelsCore, I18n = self.HamdelI18n;
  var MODE = document.body.getAttribute("data-mode"); // "popup" | "options"
  var CHANNEL_WEB = "https://t.me/Akademi_hamdel", CHANNEL_TG = "tg://resolve?domain=Akademi_hamdel";
  // GitHub repository (owner/name), set from project.json by tools/sync_project_config.py.
  var PROJECT_REPO = "amirhossein-babaei/hamdel-labels", PROJECT_URL = "https://github.com/" + PROJECT_REPO;
  var st = { pack: null, enabled: true, lang: "fa", host: "", query: "", pending: null };

  function $(s) { return document.querySelector(s); }
  function T(k, v) { return I18n.t(st.lang, k, v); }
  function num(n) { return st.lang === "fa" ? Core.faNum(n) : String(n); }
  function el(tag, attrs, text) {
    var e = document.createElement(tag);
    if (attrs) Object.keys(attrs).forEach(function (k) { if (k === "class") e.className = attrs[k]; else e.setAttribute(k, attrs[k]); });
    if (text !== undefined) e.textContent = text;
    return e;
  }

  function status(msg) {
    var s = $("#status");
    s.textContent = "";
    setTimeout(function () { s.textContent = msg; }, 30);
  }

  function save(cb) { api.storage.local.set({ pack: st.pack }, cb); }

  function applyTexts() {
    document.documentElement.lang = st.lang;
    document.documentElement.dir = I18n.strings[st.lang].dir;
    document.querySelectorAll("[data-t]").forEach(function (n) { n.textContent = T(n.getAttribute("data-t"), { key: "Alt+Shift+L" }); });
    document.querySelectorAll("[data-t-label]").forEach(function (n) { n.setAttribute("aria-label", T(n.getAttribute("data-t-label"))); });
    document.querySelectorAll("[data-t-ph]").forEach(function (n) { n.setAttribute("placeholder", T(n.getAttribute("data-t-ph"))); });
    $("#lang").value = st.lang;
    document.title = MODE === "popup" ? "Hamdel Labels" : "Hamdel Labels — " + T("allLabels");
  }

  function download(name, text) {
    var a = el("a", { href: URL.createObjectURL(new Blob([text], { type: "application/json" })), download: name });
    document.body.appendChild(a); a.click();
    setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
  }

  /* ---------- Label list ---------- */
  function renderList() {
    var box = $("#list");
    box.textContent = "";
    var targets = st.pack.targets.filter(function (t) {
      return t.platform === "web" && (MODE === "options" || Core.domainApplies(t.app, st.host));
    });
    if (MODE === "options") targets = st.pack.targets.slice();
    var q = st.query.toLowerCase(), shown = 0;
    targets.forEach(function (t) {
      var items = t.labels.filter(function (l) {
        return !q || l.label.toLowerCase().indexOf(q) >= 0 || t.app.toLowerCase().indexOf(q) >= 0 || (l.hint || "").toLowerCase().indexOf(q) >= 0;
      });
      if (!items.length) return;
      var sec = el("section", { class: "app", "aria-labelledby": "h-" + shown });
      var h = el(MODE === "popup" ? "h3" : "h3", { id: "h-" + shown, class: "app-title" },
        T("labelsOf", { app: t.app }) + " (" + T("count", { n: num(items.length) }) + ")");
      if (t.platform !== "web") h.textContent += " — " + t.platform;
      sec.appendChild(h);
      var ul = el("ul", { class: "labels" });
      items.forEach(function (l) { ul.appendChild(row(t, l)); shown++; });
      sec.appendChild(ul);
      box.appendChild(sec);
    });
    if (!shown) box.appendChild(el("p", { class: "empty" }, MODE === "popup" ? T("noLabels") : T("nothing")));
  }

  function row(t, l) {
    var li = el("li", { class: "label-row" });
    var main = el("div", { class: "label-main" });
    main.appendChild(el("span", { class: "label-text" }, l.label));
    var sub = [l.hint, l.match.selector || l.match.xpath || l.match.resourceId || l.match.automationId].filter(Boolean).join(" · ");
    if (sub) main.appendChild(el("span", { class: "label-sub", dir: "auto" }, sub));
    li.appendChild(main);
    var edit = el("button", { type: "button", class: "icon-btn", "aria-label": T("editNamed", { x: l.label }), title: T("edit") });
    edit.innerHTML = '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"/></svg>';
    var del = el("button", { type: "button", class: "icon-btn danger", "aria-label": T("delNamed", { x: l.label }), title: T("del") });
    del.innerHTML = '<svg aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path d="M6 19a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z"/></svg>';
    edit.addEventListener("click", function () { editRow(li, t, l); });
    del.addEventListener("click", function () {
      if (!confirm(T("confirmDelete", { x: l.label }))) return;
      t.labels.splice(t.labels.indexOf(l), 1);
      if (!t.labels.length) st.pack.targets.splice(st.pack.targets.indexOf(t), 1);
      save(function () { renderList(); status(T("deleted", { x: l.label })); var f = $("#list button") || $("#search") || $("#enabled"); if (f) f.focus(); });
    });
    li.appendChild(edit); li.appendChild(del);
    return li;
  }

  function editRow(li, t, l) {
    li.textContent = "";
    var f = el("form", { class: "edit-form" });
    var id = "e" + Math.random().toString(36).slice(2);
    f.appendChild(el("label", { for: id + "l" }, T("labelField")));
    var inL = el("input", { id: id + "l", maxlength: "500", required: "" }); inL.value = l.label; f.appendChild(inL);
    f.appendChild(el("label", { for: id + "h" }, T("hintField")));
    var inH = el("input", { id: id + "h", maxlength: "1000" }); inH.value = l.hint || ""; f.appendChild(inH);
    var bar = el("div", { class: "row" });
    bar.appendChild(el("button", { type: "submit", class: "btn primary" }, T("save")));
    var c = el("button", { type: "button", class: "btn" }, T("cancel"));
    bar.appendChild(c); f.appendChild(bar);
    c.addEventListener("click", renderList);
    f.addEventListener("submit", function (e) {
      e.preventDefault();
      var v = inL.value.trim();
      if (!v) { status(T("emptyLabel")); inL.focus(); return; }
      l.label = v;
      if (inH.value.trim()) l.hint = inH.value.trim(); else delete l.hint;
      st.pack.pack.updated = Core.nowIso();
      save(function () { renderList(); status(T("saved", { x: v })); });
    });
    li.appendChild(f);
    inL.focus();
  }

  /* ---------- Import ---------- */
  function onFile(file) {
    var out = $("#import-result");
    out.textContent = "";
    $("#conflicts").textContent = "";
    $("#conflict-box").hidden = true;
    var reader = new FileReader();
    reader.onload = function () {
      var r = Core.parse(String(reader.result));
      if (!r.ok) {
        out.appendChild(el("p", { class: "error-title" }, T("importInvalid")));
        var ul = el("ul", { class: "errors" });
        r.errors.slice(0, 30).forEach(function (e) { ul.appendChild(el("li", null, st.lang === "fa" ? e.fa : e.en)); });
        out.appendChild(ul);
        out.focus();
        return;
      }
      st.pending = r.data;
      var conflicts = [];
      Core.merge(st.pack, r.data, function (c) { conflicts.push(c); return "mine"; });
      out.appendChild(el("p", null, T("packInfo", { name: r.data.pack.name, n: num(Core.countLabels(r.data)) })));
      if (conflicts.length) {
        $("#conflict-box").hidden = false;
        $("#conflict-title").textContent = T("conflicts", { n: num(conflicts.length) });
        conflicts.forEach(function (c, i) {
          var fs = el("fieldset", { class: "conflict" });
          fs.appendChild(el("legend", null, T("conflictDesc", { app: c.app, mine: c.mine.label, theirs: c.theirs.label })));
          [["mine", "keepMine"], ["theirs", "takeTheirs"], ["both", "keepBoth"]].forEach(function (o, j) {
            var id = "c" + i + o[0];
            var lab = el("label", { for: id, class: "radio" });
            var input = el("input", { type: "radio", name: "c" + i, id: id, value: o[0] });
            if (j === 0) input.checked = true;
            lab.appendChild(input);
            lab.appendChild(document.createTextNode(" " + T(o[1])));
            fs.appendChild(lab);
          });
          $("#conflicts").appendChild(fs);
        });
      }
      $("#do-import").hidden = false;
      $("#do-import").focus();
    };
    reader.readAsText(file, "utf-8");
  }

  function doImport() {
    if (!st.pending) return;
    var i = 0;
    var res = Core.merge(st.pack, st.pending, function () {
      var c = document.querySelector('input[name="c' + (i++) + '"]:checked');
      return c ? c.value : "mine";
    });
    st.pack = res.pack; st.pending = null;
    save(function () {
      $("#do-import").hidden = true;
      $("#conflict-box").hidden = true;
      var msg = T("importDone", { a: num(res.added), r: num(res.replaced), k: num(res.kept), b: num(res.both) });
      $("#import-result").textContent = msg;
      status(msg);
      renderList();
    });
  }

  function setAll(v) { document.querySelectorAll('#conflicts input[value="' + v + '"]').forEach(function (r) { r.checked = true; }); }

  /* ---------- About ---------- */
  function copyLink() { copyText(CHANNEL_WEB, "linkCopied"); }
  function copyProject() { copyText(PROJECT_URL, "projectCopied"); }
  function copyText(text, msg) {
    function done() { status(T(msg)); }
    if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(text).then(done, fallback);
    else fallback();
    function fallback() {
      var ta = el("textarea"); ta.value = text; ta.setAttribute("readonly", ""); ta.style.position = "fixed"; ta.style.opacity = "0";
      document.body.appendChild(ta); ta.select(); try { document.execCommand("copy"); } catch (e) { } ta.remove(); done();
    }
  }

  function openTelegram(e) {
    e.preventDefault();
    var left = false;
    window.addEventListener("blur", function () { left = true; }, { once: true });
    var a = el("a", { href: CHANNEL_TG }); document.body.appendChild(a); a.click(); a.remove();
    setTimeout(function () { if (!left && !document.hidden) window.open(CHANNEL_WEB, "_blank", "noopener"); }, 1500);
  }

  /* ---------- Start ---------- */
  function init() {
    api.storage.local.get(["pack", "enabled", "lang"], function (r) {
      st.pack = r.pack || Core.emptyPack("My web labels", "fa");
      st.enabled = r.enabled !== false;
      st.lang = r.lang || "fa";
      $("#enabled").checked = st.enabled;
      applyTexts();
      renderList();
    });
    $("#enabled").addEventListener("change", function () { st.enabled = this.checked; api.storage.local.set({ enabled: st.enabled }); });
    $("#lang").addEventListener("change", function () { st.lang = this.value; api.storage.local.set({ lang: st.lang }); applyTexts(); renderList(); });
    var s = $("#search");
    if (s) s.addEventListener("input", function () { st.query = this.value.trim(); renderList(); });
    $("#export-all").addEventListener("click", function () { download("my-web-labels.hlabels", Core.exportPack(st.pack)); });
    var es = $("#export-site");
    if (es) es.addEventListener("click", function () {
      download(Core.normApp("web", st.host).replace(/[^a-z0-9.-]/g, "_") + ".hlabels", Core.exportPack(st.pack, "web", st.host));
    });
    var fi = $("#file");
    if (fi) fi.addEventListener("change", function () { if (this.files[0]) onFile(this.files[0]); });
    var di = $("#do-import"); if (di) di.addEventListener("click", doImport);
    ["mine", "theirs", "both"].forEach(function (v) { var b = $("#all-" + v); if (b) b.addEventListener("click", function () { setAll(v); }); });
    $("#copy-link").addEventListener("click", copyLink);
    $("#open-tg").addEventListener("click", openTelegram);
    $("#open-project").setAttribute("href", PROJECT_URL);
    $("#copy-project").addEventListener("click", copyProject);
    var mg = $("#manage");
    if (mg) mg.addEventListener("click", function () { api.runtime.openOptionsPage(); window.close(); });
    var im = $("#import-link");
    if (im) im.addEventListener("click", function () { api.tabs.create({ url: api.runtime.getURL("options.html#import") }); window.close(); });
    api.storage.onChanged.addListener(function (ch) { if (ch.pack) { st.pack = ch.pack.newValue || st.pack; renderList(); } });
    if (MODE === "popup" && api.tabs) {
      api.tabs.query({ active: true, currentWindow: true }, function (tabs) {
        if (new URLSearchParams(location.search).get("host")) { $("#site-name").removeAttribute("data-t"); $("#site-name").textContent = st.host; applyTexts(); renderList(); return; }
        try { var u = new URL(tabs[0].url); st.host = /^https?:$/.test(u.protocol) ? u.hostname : ""; } catch (e) { st.host = ""; }
        if (!st.host) { $("#site-name").setAttribute("data-t", "noSite"); $("#export-site").hidden = true; }
        else { $("#site-name").removeAttribute("data-t"); $("#site-name").textContent = st.host; }
        applyTexts(); renderList();
      });
    }
  }

  // Test hook: allow pages under test to set the host without tabs permission.
  var qs = new URLSearchParams(location.search);
  if (qs.get("host")) st.host = qs.get("host");
  init();
})();
