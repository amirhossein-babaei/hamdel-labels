/* Hamdel Labels online pack editor (client-side only). Team Hamdel, MIT License. */
(function () {
  "use strict";
  var Core = window.HamdelLabelsCore, Site = window.HamdelSite;
  var pack = null;
  var FIELDS = Core.MATCH_FIELDS;
  var uid = 0;

  function fa() { return Site.lang() === "fa"; }
  function tr(f, e) { return fa() ? f : e; }
  function $(s) { return document.querySelector(s); }
  function el(tag, attrs, text) {
    var n = document.createElement(tag);
    if (attrs) Object.keys(attrs).forEach(function (k) { if (k === "class") n.className = attrs[k]; else n.setAttribute(k, attrs[k]); });
    if (text !== undefined) n.textContent = text;
    return n;
  }
  function field(labelText, value, onInput, opts) {
    var id = "f" + (++uid), wrap = el("div");
    wrap.appendChild(el("label", { for: id }, labelText));
    var input = opts && opts.select ? el("select", { id: id }) : el("input", { id: id });
    if (opts && opts.select) opts.select.forEach(function (o) { var op = el("option", { value: o }, o); input.appendChild(op); });
    if (opts && opts.ltr) input.setAttribute("dir", "ltr");
    input.value = value || "";
    input.addEventListener(opts && opts.select ? "change" : "input", function () { onInput(input.value); });
    wrap.appendChild(input);
    return wrap;
  }

  function messages(title, lines, ok) {
    var m = $("#messages");
    m.textContent = "";
    var p = el("p", { class: ok ? "ok" : "errors" }, title);
    m.appendChild(p);
    if (lines && lines.length) {
      var ul = el("ul", { class: "errors" });
      lines.slice(0, 50).forEach(function (l) { ul.appendChild(el("li", null, l)); });
      m.appendChild(ul);
    }
    Site.say(title);
    m.focus();
  }

  function load(p) {
    pack = p;
    $("#editor-area").hidden = false;
    $("#p-name").value = p.pack.name || "";
    $("#p-author").value = p.pack.author || "";
    $("#p-lang").value = p.pack.language || "";
    $("#p-desc").value = p.pack.description || "";
    render();
  }

  function render() {
    var box = $("#targets");
    box.textContent = "";
    pack.targets.forEach(function (t, ti) {
      var fs = el("fieldset");
      fs.appendChild(el("legend", null, tr("برنامه‌ی ", "App ") + (fa() ? Core.faNum(ti + 1) : ti + 1) + ": " + (t.app || "…")));
      var cols = el("div", { class: "cols" });
      cols.appendChild(field(tr("سکو", "Platform"), t.platform, function (v) { t.platform = v; }, { select: Core.PLATFORMS }));
      cols.appendChild(field(tr("برنامه یا دامنه", "App or domain"), t.app, function (v) { t.app = v; }, { ltr: true }));
      cols.appendChild(field(tr("نسخه‌ی برنامه (اختیاری)", "App version (optional)"), t.appVersion, function (v) { if (v) t.appVersion = v; else delete t.appVersion; }, { ltr: true }));
      fs.appendChild(cols);
      // Game labels (labels on screen places, made by the Android app): not edited here, but always kept in the file.
      if (t.game !== undefined) {
        var gn = t.game && Array.isArray(t.game.regions) ? t.game.regions.length : 0;
        fs.appendChild(el("p", { class: "note" }, tr(
          "این برنامه " + Core.faNum(gn) + " برچسب بازی هم داره (برچسب روی یه جای صفحه، از حالت بازی اندروید). اینجا ویرایش نمی‌شن ولی دست‌نخورده توی فایل می‌مونن.",
          "This app also has " + gn + " game labels (labels on a place of the screen, from Android game mode). They are not edited here, but they stay in the file as they are.")));
      }
      t.labels.forEach(function (l, li) { fs.appendChild(renderLabel(t, l, li)); });
      var add = el("button", { type: "button", class: "btn" }, tr("افزودن برچسب به این برنامه", "Add a label to this app"));
      add.addEventListener("click", function () { t.labels.push({ match: { selector: "" }, label: "" }); render(); focusLast(fs); });
      var del = el("button", { type: "button", class: "btn" }, tr("پاک کردن این برنامه", "Remove this app"));
      del.addEventListener("click", function () {
        if (!confirm(tr("این برنامه و همه‌ی برچسب‌هایش پاک شود؟", "Remove this app and all its labels?"))) return;
        pack.targets.splice(ti, 1); render(); Site.say(tr("برنامه پاک شد.", "App removed.")); $("#btn-add-target").focus();
      });
      var bar = el("div", { class: "toolbar" }); bar.appendChild(add); bar.appendChild(del); fs.appendChild(bar);
      box.appendChild(fs);
    });
  }

  function focusLast(fs) {
    var all = document.querySelectorAll("#targets fieldset");
    var f = all[Array.prototype.indexOf.call(all, fs)] || all[all.length - 1];
    var items = f ? f.querySelectorAll(".label-item") : [];
    var last = items[items.length - 1];
    if (last) last.querySelector("input").focus();
  }

  function renderLabel(t, l, li) {
    var box = el("div", { class: "label-item", role: "group", "aria-label": tr("برچسب ", "Label ") + (fa() ? Core.faNum(li + 1) : li + 1) });
    var cols = el("div", { class: "cols" });
    cols.appendChild(field(tr("نام (برچسب)", "Name (label)"), l.label, function (v) { l.label = v; }));
    cols.appendChild(field(tr("توضیح", "Hint"), l.hint, function (v) { if (v) l.hint = v; else delete l.hint; }));
    cols.appendChild(field(tr("نقش", "Role"), l.role, function (v) { if (v) l.role = v; else delete l.role; }, { ltr: true }));
    box.appendChild(cols);
    Object.keys(l.match).forEach(function (k) {
      var row = el("div", { class: "match-row" });
      var cur = k;
      row.appendChild(field(tr("مشخصه", "Property"), k, function (v) {
        var val = l.match[cur]; delete l.match[cur]; l.match[v] = val; cur = v;
      }, { select: FIELDS }));
      row.appendChild(field(tr("مقدار ", "Value of ") + k, l.match[k], function (v) { l.match[cur] = v; }, { ltr: true }));
      var rm = el("button", { type: "button", class: "icon-btn danger", "aria-label": tr("حذف مشخصه‌ی ", "Remove property ") + k }, "×");
      rm.addEventListener("click", function () { delete l.match[cur]; render(); });
      row.appendChild(rm);
      box.appendChild(row);
    });
    var bar = el("div", { class: "toolbar" });
    var addM = el("button", { type: "button", class: "btn" }, tr("افزودن مشخصه", "Add property"));
    addM.addEventListener("click", function () {
      var free = FIELDS.filter(function (f) { return !(f in l.match); })[0];
      if (free) { l.match[free] = ""; render(); }
    });
    var del = el("button", { type: "button", class: "btn" }, tr("پاک کردن برچسب «", "Delete label \u201c") + (l.label || "…") + tr("»", "\u201d"));
    del.addEventListener("click", function () { t.labels.splice(li, 1); render(); Site.say(tr("برچسب پاک شد.", "Label deleted.")); });
    bar.appendChild(addM); bar.appendChild(del);
    box.appendChild(bar);
    return box;
  }

  function syncInfo() {
    pack.pack.name = $("#p-name").value;
    ["author", "language", "description"].forEach(function (k) {
      var v = $("#p-" + (k === "language" ? "lang" : k === "description" ? "desc" : k)).value.trim();
      if (v) pack.pack[k] = v; else delete pack.pack[k];
    });
  }

  function validateNow() {
    if (!pack) { messages(tr("اول یک فایل باز کنید یا بسته‌ی تازه بسازید.", "Open a file or create a new pack first."), [], false); return false; }
    syncInfo();
    var errs = Core.validate(pack);
    if (errs.length) {
      messages(tr("این بسته " + Core.faNum(errs.length) + " مشکل دارد:", "This pack has " + errs.length + " problems:"),
        errs.map(function (e) { return fa() ? e.fa : e.en; }), false);
      return false;
    }
    messages(tr("بسته درست است. " + Core.faNum(Core.countLabels(pack)) + " برچسب.", "The pack is valid. " + Core.countLabels(pack) + " labels."), [], true);
    return true;
  }

  function download(name, text, type) {
    var a = el("a", { href: URL.createObjectURL(new Blob([text], { type: type })), download: name });
    document.body.appendChild(a); a.click();
    setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
  }

  function readFile(input, cb) {
    var f = input.files[0];
    if (!f) return;
    var r = new FileReader();
    r.onload = function () { cb(String(r.result), f.name); input.value = ""; };
    r.readAsText(f, "utf-8");
  }

  function openText(text) {
    var r = Core.parse(text);
    if (!r.ok) {
      messages(tr("این فایل باز نشد:", "This file could not be opened:"), r.errors.map(function (e) { return fa() ? e.fa : e.en; }), false);
      return;
    }
    load(r.data);
    messages(tr("فایل باز شد: " + r.data.pack.name, "Opened: " + r.data.pack.name), [], true);
  }

  /* CSV */
  function csvCell(s) { s = String(s == null ? "" : s); return /[",\n\r]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s; }
  function toCsv(p) {
    var rows = [["platform", "app", "label", "hint", "role", "match"]];
    p.targets.forEach(function (t) { t.labels.forEach(function (l) { rows.push([t.platform, t.app, l.label, l.hint || "", l.role || "", JSON.stringify(l.match)]); }); });
    return "\ufeff" + rows.map(function (r) { return r.map(csvCell).join(","); }).join("\r\n") + "\r\n";
  }
  function parseCsv(text) {
    text = text.replace(/^\ufeff/, "");
    var rows = [], row = [], cell = "", q = false;
    for (var i = 0; i < text.length; i++) {
      var c = text[i];
      if (q) { if (c === '"') { if (text[i + 1] === '"') { cell += '"'; i++; } else q = false; } else cell += c; }
      else if (c === '"') q = true;
      else if (c === ",") { row.push(cell); cell = ""; }
      else if (c === "\n" || c === "\r") { if (c === "\r" && text[i + 1] === "\n") i++; row.push(cell); rows.push(row); row = []; cell = ""; }
      else cell += c;
    }
    if (cell || row.length) { row.push(cell); rows.push(row); }
    return rows.filter(function (r) { return r.some(function (x) { return x.trim(); }); });
  }
  function fromCsv(text) {
    var rows = parseCsv(text), head = rows.shift() || [], p = Core.emptyPack(tr("بسته از CSV", "Pack from CSV"), fa() ? "fa" : "en"), bad = [];
    var idx = {}; head.forEach(function (h, i) { idx[h.trim()] = i; });
    rows.forEach(function (r, n) {
      var m;
      try { m = JSON.parse(r[idx.match]); } catch (e) { bad.push(tr("ردیف " + Core.faNum(n + 2) + ": ستون match باید JSON باشد.", "Row " + (n + 2) + ": the match column must be JSON.")); return; }
      var t = Core.findTarget(p, r[idx.platform], r[idx.app]);
      if (!t) { t = { platform: r[idx.platform], app: r[idx.app], labels: [] }; p.targets.push(t); }
      var l = { match: m, label: r[idx.label] };
      if (r[idx.hint]) l.hint = r[idx.hint];
      if (r[idx.role]) l.role = r[idx.role];
      t.labels.push(l);
    });
    return { pack: p, bad: bad };
  }

  $("#file-in").addEventListener("change", function () { readFile(this, openText); });
  $("#btn-new").addEventListener("click", function () {
    load(Core.emptyPack(tr("برچسب‌های من", "My labels"), fa() ? "fa" : "en"));
    pack.targets.push({ platform: "web", app: "", labels: [{ match: { selector: "" }, label: "" }] });
    render();
    $("#p-name").focus();
    Site.say(tr("بسته‌ی تازه ساخته شد.", "New pack created."));
  });
  $("#btn-validate").addEventListener("click", validateNow);
  $("#btn-export").addEventListener("click", function () {
    if (!validateNow()) return;
    download((pack.pack.name || "labels").replace(/[\\/:*?"<>|]+/g, "_") + ".hlabels", Core.exportPack(pack), "application/json");
  });
  $("#btn-add-target").addEventListener("click", function () {
    pack.targets.push({ platform: "web", app: "", labels: [] }); render();
    var fs = document.querySelectorAll("#targets fieldset"); fs[fs.length - 1].querySelector("select").focus();
  });
  $("#merge-in").addEventListener("change", function () {
    if (!pack) { messages(tr("اول یک فایل باز کنید یا بسته‌ی تازه بسازید.", "Open a file or create a new pack first."), [], false); this.value = ""; return; }
    readFile(this, function (text) {
      var r = Core.parse(text);
      if (!r.ok) { messages(tr("فایل ادغام درست نیست:", "The file to merge is not valid:"), r.errors.map(function (e) { return fa() ? e.fa : e.en; }), false); return; }
      syncInfo();
      var res = Core.merge(pack, r.data, $("#merge-choice").value);
      load(res.pack);
      messages(tr("ادغام شد: " + Core.faNum(res.added) + " تازه، " + Core.faNum(res.replaced) + " جایگزین، " + Core.faNum(res.kept) + " نگه داشته، " + Core.faNum(res.both) + " هر دو.",
        "Merged: " + res.added + " new, " + res.replaced + " replaced, " + res.kept + " kept, " + res.both + " both."), [], true);
    });
  });
  $("#btn-to-csv").addEventListener("click", function () {
    if (!pack) { messages(tr("اول یک فایل باز کنید یا بسته‌ی تازه بسازید.", "Open a file or create a new pack first."), [], false); return; }
    syncInfo();
    download((pack.pack.name || "labels") + ".csv", toCsv(pack), "text/csv");
  });
  $("#csv-in").addEventListener("change", function () {
    readFile(this, function (text) {
      var r = fromCsv(text);
      load(r.pack);
      if (r.bad.length) messages(tr("CSV با چند مشکل وارد شد:", "CSV imported with some problems:"), r.bad, false);
      else validateNow();
    });
  });
  document.addEventListener("hamdel-lang", function () { if (pack) { syncInfo(); render(); } });

  var q = new URLSearchParams(location.search).get("pack");
  if (q && /^packs\/[A-Za-z0-9._-]+\.hlabels$/.test(q)) {
    fetch(q).then(function (r) { return r.text(); }).then(openText).catch(function () {
      messages(tr("بسته‌ی نمونه بار نشد.", "The sample pack could not be loaded."), [], false);
    });
  }
  window.__hamdelEditor = { toCsv: toCsv, fromCsv: fromCsv, get pack() { return pack; } };
})();
