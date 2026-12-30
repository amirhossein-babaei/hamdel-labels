// Unit tests for the shared JS core (node --test).
const test = require("node:test"), assert = require("node:assert");
const fs = require("fs"), path = require("path");
const C = require("../shared/js/hlabels-core.js");
const base = () => ({ format: "hamdel-labels", version: 1, pack: { name: "t" }, targets: [
  { platform: "web", app: "example.com", labels: [{ match: { selector: "#a" }, label: "A" }] }] });

test("sample packs are valid", () => {
  for (const f of fs.readdirSync(path.join(__dirname, "../packs")).filter(f => f.endsWith(".hlabels"))) {
    const r = C.parse(fs.readFileSync(path.join(__dirname, "../packs", f), "utf8"));
    assert.ok(r.ok, f + JSON.stringify(r.errors));
  }
});
test("schema file is valid JSON", () => { JSON.parse(fs.readFileSync(path.join(__dirname, "../spec/hlabels.schema.json"), "utf8")); });
test("bad json gives Persian error", () => { const r = C.parse("{x"); assert.ok(!r.ok); assert.match(r.errors[0].fa, /JSON/); });
test("empty label reported with Persian number", () => {
  const d = base(); d.targets[0].labels.push({ match: { selector: "#b" }, label: "" });
  const e = C.validate(d); assert.equal(e.length, 1); assert.match(e[0].fa, /۲/);
});
test("unknown fields and bad platform", () => {
  const d = base(); d.extra = 1; d.targets[0].platform = "ios"; d.targets[0].labels[0].match.foo = "x";
  assert.deepEqual(C.validate(d).map(e => e.path).sort(), ["extra", "targets[0].labels[0].match.foo", "targets[0].platform"]);
});
test("merge mine/theirs/both", () => {
  const theirs = base(); theirs.targets[0].labels[0].label = "B"; theirs.targets[0].labels.push({ match: { selector: "#c" }, label: "C" });
  let r = C.merge(base(), theirs, "mine"); assert.equal(r.pack.targets[0].labels[0].label, "A"); assert.equal(r.added, 1); assert.equal(r.kept, 1);
  r = C.merge(base(), theirs, "theirs"); assert.equal(r.pack.targets[0].labels[0].label, "B"); assert.equal(r.replaced, 1);
  r = C.merge(base(), theirs, "both"); assert.equal(r.pack.targets[0].labels.length, 3); assert.equal(r.both, 1);
  r = C.merge(base(), base(), "theirs"); assert.equal(r.duplicates, 1);
});
test("merge matches www. and case", () => {
  const t = base(); t.targets[0].app = "WWW.Example.com"; t.targets[0].labels[0].label = "Z";
  const r = C.merge(base(), t, "theirs"); assert.equal(r.pack.targets.length, 1); assert.equal(r.pack.targets[0].labels[0].label, "Z");
});
test("export per app", () => {
  const p = base(); p.targets.push({ platform: "android", app: "com.x", labels: [{ match: { resourceId: "r" }, label: "R" }] });
  const one = JSON.parse(C.exportPack(p, "android", "com.x")); assert.equal(one.targets.length, 1); assert.equal(one.targets[0].app, "com.x");
  assert.ok(C.parse(C.exportPack(p)).ok);
});
test("matching: all fields, most specific wins", () => {
  const labels = [{ match: { className: "Button" }, label: "generic" }, { match: { className: "Button", automationId: "ok" }, label: "OK" }];
  assert.equal(C.bestLabel(labels, { className: "Button", automationId: "ok" }).label, "OK");
  assert.equal(C.bestLabel(labels, { className: "Button", automationId: "no" }).label, "generic");
  assert.equal(C.bestLabel(labels, { className: "Edit" }), null);
});
test("domain applies to subdomains only", () => {
  assert.ok(C.domainApplies("example.com", "www.example.com"));
  assert.ok(C.domainApplies("example.com", "a.b.example.com"));
  assert.ok(!C.domainApplies("example.com", "badexample.com"));
});
const gamePack = () => { const d = base(); d.targets.push({ platform: "android", app: "com.game", labels: [], game: {
  version: 1, screens: [{ id: "s1", hash: "0123456789abcdef", name: "Menu", orientation: "landscape" }],
  regions: [{ id: "r1", screen: "s1", x: 0.1, y: 0.2, w: 0.3, h: 0.1, label: "Play", drag: { directions: ["up"], durationMs: 800 }, futureField: 1 }] } }); return d; };
test("game section is accepted and kept", () => {
  const r = C.parse(JSON.stringify(gamePack())); assert.ok(r.ok, JSON.stringify(r.errors));
  assert.equal(C.countRegions(r.data), 1);
  const again = C.parse(C.exportPack(r.data)); assert.ok(again.ok); assert.equal(again.data.targets[1].game.regions[0].label, "Play");
});
test("newer game section version is kept unchecked", () => {
  const d = gamePack(); d.targets[1].game = { version: 9, other: true }; assert.ok(C.parse(JSON.stringify(d)).ok);
});
test("game section problems", () => {
  const d = gamePack(), g = d.targets[1].game;
  g.regions.push(Object.assign({}, g.regions[0]));
  g.regions.push({ id: "r3", x: 0.9, y: 0, w: 0.5, h: 0.1, label: "x".repeat(501), screen: "nope" });
  g.screens[0].hash = "XYZ";
  assert.deepEqual(C.validate(d).map(e => e.path).sort(), ["targets[1].game.regions[1].id", "targets[1].game.regions[2].label",
    "targets[1].game.regions[2].screen", "targets[1].game.regions[2].x", "targets[1].game.screens[0].hash"]);
  const bad = base(); bad.targets[0].game = []; assert.deepEqual(C.validate(bad).map(e => e.path), ["targets[0].game"]);
});
test("merge keeps game sections (yours first)", () => {
  let r = C.merge(base(), gamePack(), "theirs");
  assert.equal(C.findTarget(r.pack, "android", "com.game").game.regions[0].label, "Play");
  const other = gamePack(); other.targets[1].game.regions[0].label = "Other";
  r = C.merge(r.pack, other, "theirs");
  assert.equal(C.findTarget(r.pack, "android", "com.game").game.regions[0].label, "Play");
});
