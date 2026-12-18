/* Hamdel Labels — background (service worker on Chrome/Edge, event page on Firefox). Team Hamdel, MIT License. */
"use strict";
if (typeof importScripts === "function") { try { importScripts("lib/hlabels-core.js"); } catch (e) { } }
var api = typeof browser !== "undefined" ? browser : chrome;
var Core = self.HamdelLabelsCore;

function getPack(cb) {
  api.storage.local.get(["pack"], function (r) { cb(r.pack || Core.emptyPack("My web labels", "fa")); });
}

api.runtime.onInstalled.addListener(function () {
  api.storage.local.get(["pack", "lang"], function (r) {
    var set = {};
    if (!r.pack) set.pack = Core.emptyPack("My web labels", "fa");
    if (!r.lang) set.lang = "fa";
    if (Object.keys(set).length) api.storage.local.set(set);
  });
});

api.commands.onCommand.addListener(function (command) {
  if (command !== "label-focused") return;
  api.tabs.query({ active: true, currentWindow: true }, function (tabs) {
    if (tabs && tabs[0]) api.tabs.sendMessage(tabs[0].id, { type: "label-focused" }, function () { void api.runtime.lastError; });
  });
});

api.runtime.onMessage.addListener(function (msg, sender, reply) {
  if (!msg || msg.type !== "upsert") return;
  getPack(function (pack) {
    var t = Core.findTarget(pack, "web", msg.app);
    if (!t) { t = { platform: "web", app: Core.normApp("web", msg.app), labels: [] }; pack.targets.push(t); }
    var key = Core.matchKey(msg.label.match), i;
    for (i = 0; i < t.labels.length; i++) if (Core.matchKey(t.labels[i].match) === key) break;
    t.labels[i] = msg.label;
    pack.pack.updated = Core.nowIso();
    api.storage.local.set({ pack: pack }, function () { reply({ ok: true }); });
  });
  return true;
});
