import json, os
import core_loader  # noqa: F401  (adds path)
from hamdelLabels import core

PACKS = os.path.join(os.path.dirname(__file__), "..", "..", "packs")


def base():
    return {"format": "hamdel-labels", "version": 1, "pack": {"name": "t"},
            "targets": [{"platform": "windows", "app": "player.exe",
                         "labels": [{"match": {"automationId": "btnPlay"}, "label": "Play"}]}]}


def test_sample_packs_valid():
    for f in os.listdir(PACKS):
        if f.endswith(".hlabels"):
            pack, problems = core.parse(open(os.path.join(PACKS, f), encoding="utf-8").read())
            assert pack is not None, (f, problems)


def test_bad_json_persian():
    pack, p = core.parse("{x")
    assert pack is None and "JSON" in p[0].fa


def test_bom_and_bytes():
    assert core.parse(("\ufeff" + json.dumps(base())).encode("utf-8"))[0] is not None


def test_validation_messages():
    d = base()
    d["targets"][0]["labels"].append({"match": {}, "label": ""})
    d["targets"][0]["labels"].append({"match": {"indexPath": "a/b"}, "label": "x", "extra": 1})
    _, p = core.parse(json.dumps(d))
    paths = [x.path for x in p]
    assert "targets[0].labels[1].label" in paths
    assert "targets[0].labels[1].match" in paths
    assert "targets[0].labels[2].match.indexPath" in paths
    assert "targets[0].labels[2].extra" in paths
    assert any("۲" in x.fa and "player.exe" in x.fa for x in p)


def test_version_bool_rejected():
    d = base(); d["version"] = True
    assert core.validate(d)


def test_merge_choices():
    theirs = base(); theirs["targets"][0]["labels"][0]["label"] = "Start"
    theirs["targets"][0]["labels"].append({"match": {"automationId": "btnStop"}, "label": "Stop"})
    out, s = core.merge(base(), theirs, "mine")
    assert out["targets"][0]["labels"][0]["label"] == "Play" and s["added"] == 1 and s["kept"] == 1
    out, s = core.merge(base(), theirs, "theirs")
    assert out["targets"][0]["labels"][0]["label"] == "Start" and s["replaced"] == 1
    out, s = core.merge(base(), theirs, "both")
    assert len(out["targets"][0]["labels"]) == 3 and s["both"] == 1
    out, s = core.merge(base(), base())
    assert s["duplicates"] == 1
    assert len(core.conflicts(base(), theirs)) == 1


def test_merge_exe_case_insensitive():
    theirs = base(); theirs["targets"][0]["app"] = "PLAYER"
    out, s = core.merge(base(), theirs)
    assert len(out["targets"]) == 1 and s["duplicates"] == 1


def test_export_per_app():
    p = base(); p["targets"].append({"platform": "web", "app": "example.com", "labels": [{"match": {"selector": "#a"}, "label": "A"}]})
    one = json.loads(core.export_pack(p, "windows", "player.exe"))
    assert [t["app"] for t in one["targets"]] == ["player.exe"]
    assert core.parse(core.export_pack(p))[0] is not None


def test_matching_specificity_and_web_fields():
    labels = [{"match": {"windowClass": "Button"}, "label": "generic"},
              {"match": {"windowClass": "Button", "indexPath": "0/2"}, "label": "second"},
              {"match": {"selector": "#x"}, "label": "web"}]
    assert core.best_label(labels, {"windowClass": "Button", "indexPath": "0/2"})["label"] == "second"
    assert core.best_label(labels, {"windowClass": "Button", "indexPath": "0/3"})["label"] == "generic"
    assert core.best_label(labels, {"windowClass": "Edit"}) is None
    assert core.needs_index_path(labels)


def test_descriptor_to_match():
    assert core.descriptor_to_match({"automationId": "a", "controlType": "button", "indexPath": "0"}) == {"automationId": "a", "controlType": "button"}
    assert core.descriptor_to_match({"windowClass": "W", "controlType": "button", "indexPath": "0/1"}) == {"windowClass": "W", "controlType": "button", "indexPath": "0/1"}


def test_store_roundtrip_and_broken_file(tmp_path):
    path = str(tmp_path / "x.hlabels")
    s = core.LabelStore(path)
    s.upsert("app.exe", {"match": {"automationId": "a"}, "label": "A"})
    s.upsert("APP.exe", {"match": {"automationId": "a"}, "label": "A2"})
    s2 = core.LabelStore(path)
    assert [l["label"] for l in s2.labels_for_app("app")] == ["A2"]
    t = core.find_target(s2.pack, "windows", "app.exe")
    s2.remove(t, t["labels"][0])
    assert s2.pack["targets"] == []
    open(path, "w").write("{broken")
    s3 = core.LabelStore(path)
    assert s3.pack["targets"] == [] and os.path.exists(path + ".broken")


def game_pack():
    d = base()
    d["targets"].append({"platform": "android", "app": "com.game", "labels": [], "game": {
        "version": 1,
        "screens": [{"id": "s1", "hash": "0123456789abcdef", "name": "Menu", "orientation": "landscape"}],
        "regions": [{"id": "r1", "screen": "s1", "x": 0.1, "y": 0.2, "w": 0.3, "h": 0.1, "label": "Play",
                     "drag": {"directions": ["up", "down"], "durationMs": 800}, "futureField": 1}]}})
    return d


def test_game_section_accepted():
    pack, problems = core.parse(json.dumps(game_pack()))
    assert pack is not None, problems


def test_game_section_newer_version_ignored():
    d = game_pack(); d["targets"][1]["game"] = {"version": 7, "anything": [1, 2]}
    assert core.parse(json.dumps(d))[0] is not None


def test_game_section_problems():
    d = game_pack()
    g = d["targets"][1]["game"]
    g["regions"].append(dict(g["regions"][0]))          # duplicate id
    g["regions"].append({"id": "r3", "x": 0.9, "y": 0, "w": 0.5, "h": 0.1, "label": "x" * 501, "screen": "nope"})
    g["screens"][0]["hash"] = "XYZ"
    paths = sorted(p.path for p in core.validate(d))
    assert paths == ["targets[1].game.regions[1].id", "targets[1].game.regions[2].label", "targets[1].game.regions[2].screen",
                     "targets[1].game.regions[2].x", "targets[1].game.screens[0].hash"], paths
    assert core.validate({**d, "targets": [{**d["targets"][1], "game": []}]})[0].path == "targets[0].game"


def test_merge_keeps_game_section():
    mine = base()
    out, stats = core.merge(mine, game_pack())
    t = core.find_target(out, "android", "com.game")
    assert t["game"]["regions"][0]["label"] == "Play"
    # yours stays when you already have one
    other = game_pack(); other["targets"][1]["game"]["regions"][0]["label"] = "Other"
    out2, _ = core.merge(out, other)
    assert core.find_target(out2, "android", "com.game")["game"]["regions"][0]["label"] == "Play"
    assert core.parse(core.export_pack(out2))[0] is not None
