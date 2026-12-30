/*
 * Hamdel Labels — shared core for the .hlabels format (version 1, with the optional "game" section kept as it is).
 * Used by the browser extension and the website editor.
 * Copyright (c) Team Hamdel. MIT License.
 */
(function (root, factory) {
  if (typeof module === "object" && module.exports) module.exports = factory();
  else root.HamdelLabelsCore = factory();
})(typeof self !== "undefined" ? self : this, function () {
  "use strict";

  var FORMAT = "hamdel-labels";
  var VERSION = 1;
  var PLATFORMS = ["android", "windows", "web"];
  var MATCH_FIELDS = ["resourceId", "className", "text", "contentDescription", "indexPath",
    "automationId", "windowClass", "controlType", "selector", "xpath", "nearText"];
  var PACK_FIELDS = ["name", "description", "author", "language", "created", "updated"];
  var TARGET_FIELDS = ["platform", "app", "appVersion", "labels", "game"];
  // Optional "game" section of a target (game mode: labels on screen places, made by the Android app).
  // The extension and the website do not use it, but keep it exactly as it is.
  var GAME_VERSION = 1;
  var ORIENTATIONS = ["portrait", "landscape"];
  var DIRECTIONS = ["up", "down", "left", "right"];
  var LABEL_FIELDS = ["match", "label", "hint", "role"];

  var FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹";
  function faNum(n) { return String(n).replace(/[0-9]/g, function (d) { return FA_DIGITS[+d]; }); }

  function isObj(v) { return v !== null && typeof v === "object" && !Array.isArray(v); }
  function isStr(v) { return typeof v === "string"; }

  function err(list, path, fa, en) { list.push({ path: path, fa: fa, en: en }); }

  /** Parse text into an object. Returns {ok, data, errors}. */
  function parse(text) {
    var errors = [];
    if (typeof text !== "string" || !text.trim()) {
      err(errors, "", "فایل خالی است.", "The file is empty.");
      return { ok: false, data: null, errors: errors };
    }
    if (text.charCodeAt(0) === 0xfeff) text = text.slice(1);
    var data;
    try { data = JSON.parse(text); }
    catch (e) {
      err(errors, "", "این فایل JSON درستی نیست و خوانده نشد. شاید ناقص دانلود شده یا فایل برچسب همدل نیست.",
        "This file is not valid JSON. It may be incomplete or not a Hamdel Labels file.");
      return { ok: false, data: null, errors: errors };
    }
    var v = validate(data);
    return { ok: v.length === 0, data: v.length === 0 ? data : null, errors: v };
  }

  /** Validate a parsed object. Returns a list of {path, fa, en} errors (empty = valid). */
  function validate(d) {
    var e = [];
    if (!isObj(d)) { err(e, "", "محتوای فایل باید یک شیء JSON باشد.", "The file must contain a JSON object."); return e; }
    if (d.format !== FORMAT) err(e, "format", "این فایل برچسب همدل نیست (فیلد format باید «hamdel-labels» باشد).",
      "Not a Hamdel Labels file (format must be \"hamdel-labels\").");
    if (d.version !== VERSION) err(e, "version", "نسخه‌ی فایل پشتیبانی نمی‌شود. فقط نسخه‌ی ۱ خوانده می‌شود.",
      "Unsupported file version. Only version 1 is supported.");
    Object.keys(d).forEach(function (k) {
      if (["format", "version", "pack", "targets"].indexOf(k) < 0)
        err(e, k, "فیلد ناشناخته «" + k + "» در فایل هست.", "Unknown field \"" + k + "\".");
    });
    if (!isObj(d.pack)) err(e, "pack", "بخش اطلاعات بسته (pack) نیست.", "The pack section is missing.");
    else {
      if (!isStr(d.pack.name) || !d.pack.name.trim()) err(e, "pack.name", "بسته نام ندارد.", "The pack has no name.");
      Object.keys(d.pack).forEach(function (k) {
        if (PACK_FIELDS.indexOf(k) < 0) err(e, "pack." + k, "فیلد ناشناخته «" + k + "» در اطلاعات بسته.", "Unknown pack field \"" + k + "\".");
        else if (!isStr(d.pack[k])) err(e, "pack." + k, "فیلد «" + k + "» در اطلاعات بسته باید متن باشد.", "Pack field \"" + k + "\" must be text.");
      });
      ["created", "updated"].forEach(function (k) {
        if (isStr(d.pack[k]) && isNaN(Date.parse(d.pack[k])))
          err(e, "pack." + k, "تاریخ «" + k + "» درست نیست.", "Date \"" + k + "\" is not valid.");
      });
    }
    if (!Array.isArray(d.targets)) { err(e, "targets", "فهرست برنامه‌ها (targets) نیست.", "The targets list is missing."); return e; }
    d.targets.forEach(function (t, ti) {
      var tn = faNum(ti + 1), tp = "targets[" + ti + "]";
      if (!isObj(t)) { err(e, tp, "برنامه‌ی شماره‌ی " + tn + " درست نیست.", "Target " + (ti + 1) + " is not an object."); return; }
      var appName = isStr(t.app) ? t.app : "";
      Object.keys(t).forEach(function (k) {
        if (TARGET_FIELDS.indexOf(k) < 0) err(e, tp + "." + k, "فیلد ناشناخته «" + k + "» در برنامه‌ی شماره‌ی " + tn + ".", "Unknown field \"" + k + "\" in target " + (ti + 1) + ".");
      });
      if (PLATFORMS.indexOf(t.platform) < 0)
        err(e, tp + ".platform", "سکوی برنامه‌ی شماره‌ی " + tn + " باید android یا windows یا web باشد.",
          "Target " + (ti + 1) + " platform must be android, windows or web.");
      if (!isStr(t.app) || !t.app.trim())
        err(e, tp + ".app", "برنامه‌ی شماره‌ی " + tn + " نام برنامه یا دامنه ندارد.", "Target " + (ti + 1) + " has no app name or domain.");
      if (t.appVersion !== undefined && !isStr(t.appVersion))
        err(e, tp + ".appVersion", "نسخه‌ی برنامه‌ی شماره‌ی " + tn + " باید متن باشد.", "Target " + (ti + 1) + " appVersion must be text.");
      if (t.game !== undefined) validateGame(e, t.game, tp + ".game", " در برنامه‌ی " + (appName || tn), " in " + (appName || "target " + (ti + 1)));
      if (!Array.isArray(t.labels)) { err(e, tp + ".labels", "برنامه‌ی " + (appName || tn) + " فهرست برچسب ندارد.", "Target " + (appName || ti + 1) + " has no labels list."); return; }
      t.labels.forEach(function (l, li) {
        var ln = faNum(li + 1), lp = tp + ".labels[" + li + "]", where = " در برنامه‌ی " + (appName || tn), whereEn = " in " + (appName || "target " + (ti + 1));
        if (!isObj(l)) { err(e, lp, "برچسب شماره‌ی " + ln + where + " درست نیست.", "Label " + (li + 1) + whereEn + " is not an object."); return; }
        Object.keys(l).forEach(function (k) {
          if (LABEL_FIELDS.indexOf(k) < 0) err(e, lp + "." + k, "فیلد ناشناخته «" + k + "» در برچسب شماره‌ی " + ln + where + ".", "Unknown field \"" + k + "\" in label " + (li + 1) + whereEn + ".");
        });
        if (!isStr(l.label) || !l.label.trim()) err(e, lp + ".label", "برچسب شماره‌ی " + ln + where + " متن ندارد.", "Label " + (li + 1) + whereEn + " has no text.");
        ["hint", "role"].forEach(function (k) {
          if (l[k] !== undefined && !isStr(l[k])) err(e, lp + "." + k, "فیلد «" + k + "» در برچسب شماره‌ی " + ln + where + " باید متن باشد.", "Field \"" + k + "\" in label " + (li + 1) + whereEn + " must be text.");
        });
        if (!isObj(l.match) || Object.keys(l.match).length === 0) {
          err(e, lp + ".match", "برچسب شماره‌ی " + ln + where + " مشخص نمی‌کند روی کدام کنترل است (match خالی است).",
            "Label " + (li + 1) + whereEn + " does not say which control it is for (empty match).");
          return;
        }
        Object.keys(l.match).forEach(function (k) {
          if (MATCH_FIELDS.indexOf(k) < 0) err(e, lp + ".match." + k, "فیلد ناشناخته «" + k + "» در مشخصات برچسب شماره‌ی " + ln + where + ".", "Unknown match field \"" + k + "\" in label " + (li + 1) + whereEn + ".");
          else if (!isStr(l.match[k])) err(e, lp + ".match." + k, "مقدار «" + k + "» در برچسب شماره‌ی " + ln + where + " باید متن باشد.", "Match field \"" + k + "\" in label " + (li + 1) + whereEn + " must be text.");
        });
        if (isStr(l.match.indexPath) && !/^[0-9]+(\/[0-9]+)*$/.test(l.match.indexPath))
          err(e, lp + ".match.indexPath", "مسیر indexPath در برچسب شماره‌ی " + ln + where + " باید مثل 0/2/1 باشد.", "indexPath in label " + (li + 1) + whereEn + " must look like 0/2/1.");
      });
    });
    return e;
  }

  function isNum(v) { return typeof v === "number" && isFinite(v); }

  /** Check a target's "game" section (same rules as the Android app). A newer version is kept but not checked. */
  function validateGame(e, g, path, where, whereEn) {
    if (!isObj(g)) { err(e, path, "بخش بازی (game)" + where + " درست نیست.", "The game section" + whereEn + " is not an object."); return; }
    if (!isNum(g.version) || g.version < 1 || g.version !== Math.floor(g.version)) {
      err(e, path + ".version", "نسخه‌ی بخش بازی" + where + " باید عدد صحیح باشد.", "The game section" + whereEn + " needs a whole version number."); return;
    }
    if (g.version > GAME_VERSION) return;
    var ids = {}, rids = {};
    if (g.screens !== undefined && !Array.isArray(g.screens)) err(e, path + ".screens", "فهرست صفحه‌های بازی" + where + " درست نیست.", "The game screens list" + whereEn + " is not a list.");
    (Array.isArray(g.screens) ? g.screens : []).forEach(function (s, i) {
      var n = faNum(i + 1), p = path + ".screens[" + i + "]";
      if (!isObj(s)) { err(e, p, "صفحه‌ی بازی شماره‌ی " + n + where + " درست نیست.", "Game screen " + (i + 1) + whereEn + " is not an object."); return; }
      if (!isStr(s.id) || !s.id.trim()) err(e, p + ".id", "صفحه‌ی بازی شماره‌ی " + n + where + " شناسه ندارد.", "Game screen " + (i + 1) + whereEn + " has no id.");
      else if (ids[s.id]) err(e, p + ".id", "شناسه‌ی صفحه‌ی بازی «" + s.id + "»" + where + " تکراری است.", "Game screen id \"" + s.id + "\"" + whereEn + " is used twice.");
      else ids[s.id] = true;
      if (!isStr(s.hash) || !/^[0-9a-f]{16}$/.test(s.hash)) err(e, p + ".hash", "اثر صفحه‌ی بازی شماره‌ی " + n + where + " باید ۱۶ رقم هگز باشد.", "Game screen " + (i + 1) + whereEn + " hash must be 16 hex digits.");
      if (s.name !== undefined && !isStr(s.name)) err(e, p + ".name", "نام صفحه‌ی بازی شماره‌ی " + n + where + " باید متن باشد.", "Game screen " + (i + 1) + whereEn + " name must be text.");
      if (s.orientation !== undefined && ORIENTATIONS.indexOf(s.orientation) < 0) err(e, p + ".orientation", "جهت صفحه‌ی بازی شماره‌ی " + n + where + " باید portrait یا landscape باشد.", "Game screen " + (i + 1) + whereEn + " orientation must be portrait or landscape.");
    });
    if (g.regions !== undefined && !Array.isArray(g.regions)) err(e, path + ".regions", "فهرست برچسب‌های مکانی" + where + " درست نیست.", "The region labels list" + whereEn + " is not a list.");
    (Array.isArray(g.regions) ? g.regions : []).forEach(function (r, i) {
      var n = faNum(i + 1), p = path + ".regions[" + i + "]";
      if (!isObj(r)) { err(e, p, "برچسب مکانی شماره‌ی " + n + where + " درست نیست.", "Region label " + (i + 1) + whereEn + " is not an object."); return; }
      if (!isStr(r.id) || !r.id.trim()) err(e, p + ".id", "برچسب مکانی شماره‌ی " + n + where + " شناسه ندارد.", "Region label " + (i + 1) + whereEn + " has no id.");
      else if (rids[r.id]) err(e, p + ".id", "شناسه‌ی برچسب مکانی «" + r.id + "»" + where + " تکراری است.", "Region label id \"" + r.id + "\"" + whereEn + " is used twice.");
      else rids[r.id] = true;
      if (!isStr(r.label) || !r.label.trim()) err(e, p + ".label", "برچسب مکانی شماره‌ی " + n + where + " متن ندارد.", "Region label " + (i + 1) + whereEn + " has no text.");
      else if (r.label.length > 500) err(e, p + ".label", "متن برچسب مکانی شماره‌ی " + n + where + " بیشتر از ۵۰۰ حرفه.", "Region label " + (i + 1) + whereEn + " is longer than 500 characters.");
      [["hint", 1000], ["role", 100]].forEach(function (km) {
        var k = km[0];
        if (r[k] !== undefined && !isStr(r[k])) err(e, p + "." + k, "فیلد «" + k + "» در برچسب مکانی شماره‌ی " + n + where + " باید متن باشد.", "Field \"" + k + "\" in region label " + (i + 1) + whereEn + " must be text.");
        else if (isStr(r[k]) && r[k].length > km[1]) err(e, p + "." + k, "فیلد «" + k + "» در برچسب مکانی شماره‌ی " + n + where + " خیلی بلنده.", "Field \"" + k + "\" in region label " + (i + 1) + whereEn + " is too long.");
      });
      var okNums = isNum(r.x) && isNum(r.y) && isNum(r.w) && isNum(r.h) && r.x >= 0 && r.y >= 0 && r.w > 0 && r.h > 0 && r.x + r.w <= 1.0001 && r.y + r.h <= 1.0001;
      if (!okNums) err(e, p + ".x", "جای برچسب مکانی شماره‌ی " + n + where + " باید x، y، w و h بین ۰ و ۱ داشته باشه و از صفحه بیرون نزنه.", "Region label " + (i + 1) + whereEn + " needs x, y, w and h between 0 and 1, inside the screen.");
      if (r.orientation !== undefined && ORIENTATIONS.indexOf(r.orientation) < 0) err(e, p + ".orientation", "جهت برچسب مکانی شماره‌ی " + n + where + " باید portrait یا landscape باشد.", "Region label " + (i + 1) + whereEn + " orientation must be portrait or landscape.");
      if (r.screen !== undefined && (!isStr(r.screen) || !ids[r.screen])) err(e, p + ".screen", "برچسب مکانی شماره‌ی " + n + where + " به صفحه‌ای اشاره می‌کنه که توی فایل نیست.", "Region label " + (i + 1) + whereEn + " refers to a screen that is not in the file.");
      if (r.drag !== undefined) {
        var d = r.drag;
        var ok = isObj(d) && Array.isArray(d.directions) && d.directions.length >= 1 && d.directions.length <= 4 &&
          d.directions.every(function (x) { return DIRECTIONS.indexOf(x) >= 0; }) && isNum(d.durationMs) && d.durationMs >= 50 && d.durationMs <= 10000 &&
          (d.distance === undefined || (isNum(d.distance) && d.distance > 0 && d.distance <= 1));
        if (!ok) err(e, p + ".drag", "کشیدنِ برچسب مکانی شماره‌ی " + n + where + " باید جهت (up/down/left/right) و زمان ۵۰ تا ۱۰۰۰۰ میلی‌ثانیه داشته باشه.", "The drag of region label " + (i + 1) + whereEn + " needs directions (up/down/left/right) and 50 to 10000 ms.");
      }
    });
  }

  /** How many game labels (labels on screen places) a pack has. Kept, not used, by the extension and the website. */
  function countRegions(pack) {
    return pack.targets.reduce(function (s, t) { return s + (isObj(t.game) && Array.isArray(t.game.regions) ? t.game.regions.length : 0); }, 0);
  }

  function nowIso() { return new Date().toISOString().replace(/\.\d{3}Z$/, "Z"); }

  function emptyPack(name, language) {
    var t = nowIso();
    return { format: FORMAT, version: VERSION, pack: { name: name || "My labels", language: language || "fa", created: t, updated: t }, targets: [] };
  }

  function normApp(platform, app) {
    var a = String(app || "").trim().toLowerCase();
    if (platform === "web") a = a.replace(/^https?:\/\//, "").replace(/\/.*$/, "").replace(/^www\./, "");
    if (platform === "windows") a = a.replace(/\.exe$/, "");
    return a;
  }

  function matchKey(m) {
    var keys = Object.keys(m || {}).filter(function (k) { return m[k] !== undefined && m[k] !== ""; }).sort();
    return JSON.stringify(keys.map(function (k) { return [k, m[k]]; }));
  }

  function findTarget(pack, platform, app) {
    var n = normApp(platform, app);
    for (var i = 0; i < pack.targets.length; i++)
      if (pack.targets[i].platform === platform && normApp(platform, pack.targets[i].app) === n) return pack.targets[i];
    return null;
  }

  function clone(o) { return JSON.parse(JSON.stringify(o)); }

  /**
   * Merge `theirs` into a copy of `mine`.
   * resolve(conflict) -> "mine" | "theirs" | "both"; conflict = {platform, app, match, mine, theirs}.
   * resolve may also be a fixed string. Returns {pack, added, replaced, kept, both, conflicts}.
   */
  function merge(mine, theirs, resolve) {
    var out = clone(mine), stats = { added: 0, replaced: 0, kept: 0, both: 0, duplicates: 0, conflicts: 0 };
    var choose = typeof resolve === "function" ? resolve : function () { return resolve || "mine"; };
    theirs.targets.forEach(function (tt) {
      var t = findTarget(out, tt.platform, tt.app);
      if (!t) {
        t = { platform: tt.platform, app: tt.app, labels: [] };
        if (tt.appVersion) t.appVersion = tt.appVersion;
        out.targets.push(t);
      }
      // Game labels (Android): kept as they are. Yours stay if you already have them for this app.
      if (tt.game !== undefined && t.game === undefined) t.game = clone(tt.game);
      tt.labels.forEach(function (tl) {
        var key = matchKey(tl.match), existing = null;
        for (var i = 0; i < t.labels.length; i++) if (matchKey(t.labels[i].match) === key) { existing = t.labels[i]; break; }
        if (!existing) { t.labels.push(clone(tl)); stats.added++; return; }
        if (existing.label === tl.label && (existing.hint || "") === (tl.hint || "") && (existing.role || "") === (tl.role || "")) { stats.duplicates++; return; }
        stats.conflicts++;
        var c = choose({ platform: tt.platform, app: tt.app, match: tl.match, mine: existing, theirs: tl });
        if (c === "theirs") { t.labels[t.labels.indexOf(existing)] = clone(tl); stats.replaced++; }
        else if (c === "both") { t.labels.push(clone(tl)); stats.both++; }
        else stats.kept++;
      });
    });
    out.pack.updated = nowIso();
    stats.pack = out;
    return stats;
  }

  /** Export the whole pack, or one app only when platform+app are given. */
  function exportPack(pack, platform, app) {
    var out = clone(pack);
    if (platform && app) {
      var t = findTarget(pack, platform, app);
      out.targets = t ? [clone(t)] : [];
    }
    out.pack.updated = nowIso();
    return JSON.stringify(out, null, 2) + "\n";
  }

  /** Does `rule` (a match object) match `node` (a plain object of properties)? Selector/xpath are skipped here. */
  function matchesNode(rule, node) {
    var n = 0;
    for (var k in rule) {
      if (!Object.prototype.hasOwnProperty.call(rule, k)) continue;
      if (k === "selector" || k === "xpath") continue;
      if (node[k] === undefined || String(node[k]) !== String(rule[k])) return -1;
      n++;
    }
    return n;
  }

  /** Best label for a node among labels; returns label object or null. */
  function bestLabel(labels, node) {
    var best = null, bestScore = 0;
    labels.forEach(function (l) {
      var s = matchesNode(l.match, node);
      if (s > bestScore) { best = l; bestScore = s; }
    });
    return best;
  }

  /** Does a web target app (domain) apply to a hostname? */
  function domainApplies(app, hostname) {
    var a = normApp("web", app), h = normApp("web", hostname);
    return !!a && (h === a || h.slice(-(a.length + 1)) === "." + a);
  }

  function countLabels(pack) { return pack.targets.reduce(function (s, t) { return s + t.labels.length; }, 0); }

  return {
    FORMAT: FORMAT, VERSION: VERSION, PLATFORMS: PLATFORMS, MATCH_FIELDS: MATCH_FIELDS,
    parse: parse, validate: validate, emptyPack: emptyPack, merge: merge, exportPack: exportPack,
    findTarget: findTarget, matchKey: matchKey, normApp: normApp, matchesNode: matchesNode,
    bestLabel: bestLabel, domainApplies: domainApplies, countLabels: countLabels, countRegions: countRegions, faNum: faNum, nowIso: nowIso
  };
});
