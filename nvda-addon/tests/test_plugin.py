import json, sys, types
from unittest import mock
from conftest import FakeObj


def make_plugin(nvda):
    return nvda.mod.GlobalPlugin()


def test_script_gesture(nvda):
    assert nvda.mod.GlobalPlugin.script_labelThis.gestures == ["kb:NVDA+shift+l"]


def test_describe_and_index_path(nvda):
    root = FakeObj(windowClass="#32769")          # desktop
    win = FakeObj(windowClass="Window", parent=root)
    a = FakeObj(windowClass="Button", parent=win)
    b = FakeObj(windowClass="Button", parent=win, automationId="btnPlay")
    d = nvda.mod.describe(b)
    assert d == {"automationId": "btnPlay", "windowClass": "Button", "controlType": "button", "indexPath": "1"}
    assert nvda.mod.app_name(b) == "notepad.exe"


def test_label_applied_on_init(nvda):
    p = make_plugin(nvda)
    p.store.upsert("notepad.exe", {"match": {"automationId": "btnPlay"}, "label": "Play", "hint": "Starts playback"})
    obj = FakeObj(automationId="btnPlay")
    p.event_NVDAObject_init(obj)
    assert obj.name == "Play" and obj.description == "Starts playback"
    other = FakeObj(automationId="btnStop")
    p.event_NVDAObject_init(other)
    assert other.name == ""
    elsewhere = FakeObj(app="calc", automationId="btnPlay")
    p.event_NVDAObject_init(elsewhere)
    assert elsewhere.name == ""


def test_index_path_rule(nvda):
    p = make_plugin(nvda)
    root = FakeObj(windowClass="#32769")
    win = FakeObj(windowClass="Window", parent=root)
    FakeObj(parent=win)
    target = FakeObj(parent=win)
    p.store.upsert("notepad.exe", {"match": {"windowClass": "Button", "controlType": "button", "indexPath": "1"}, "label": "Second"})
    p.event_NVDAObject_init(target)
    assert target.name == "Second"


def test_disabled_and_hint_setting(nvda):
    p = make_plugin(nvda)
    p.store.upsert("notepad.exe", {"match": {"automationId": "x"}, "label": "X", "hint": "H"})
    conf = sys.modules["config"].conf["hamdelLabels"]
    conf["speakHint"] = False
    o = FakeObj(automationId="x"); p.event_NVDAObject_init(o)
    assert o.name == "X" and o.description == ""
    conf["enabled"] = False
    o = FakeObj(automationId="x"); p.event_NVDAObject_init(o)
    assert o.name == ""


def test_save_label_persists_and_applies(nvda):
    p = make_plugin(nvda)
    obj = FakeObj(automationId="btnGo")
    desc = nvda.mod.describe(obj)
    p.save_label(obj, "notepad.exe", desc, "Go", "")
    assert obj.name == "Go"
    data = json.load(open(str(nvda.path / "hamdelLabels.hlabels"), encoding="utf-8"))
    lab = data["targets"][0]["labels"][0]
    assert lab["match"] == {"automationId": "btnGo", "controlType": "button"} and lab["role"] == "button"


def test_script_without_focus_says_message(nvda):
    p = make_plugin(nvda)
    p.script_labelThis(None)
    assert nvda.messages and "کنترلی" in nvda.messages[-1]


def test_language_setting(nvda):
    sys.modules["config"].conf.spec["hamdelLabels"] = nvda.mod.CONF_SPEC
    assert nvda.mod.tr("save") == "&ذخیره"
    sys.modules["config"].conf["hamdelLabels"]["language"] = "en"
    assert nvda.mod.tr("save") == "&Save"


def test_dialog_import_flow_with_fake_gui(nvda, tmp_path):
    """Run the import flow with fake wx/gui: invalid file, then a conflict resolved as 'all:theirs'."""
    wx = mock.MagicMock(); wx.ID_OK = 5100
    gui = mock.MagicMock()
    sys.modules.update({"wx": wx, "gui": gui, "gui.guiHelper": gui.guiHelper, "gui.settingsDialogs": gui.settingsDialogs})
    from hamdelLabels import dialogs
    p = make_plugin(nvda)
    p.store.upsert("player.exe", {"match": {"automationId": "btnPlay"}, "label": "Play"})
    bad = tmp_path / "bad.hlabels"; bad.write_text("{broken", encoding="utf-8")
    good = tmp_path / "good.hlabels"
    good.write_text(json.dumps({"format": "hamdel-labels", "version": 1, "pack": {"name": "x"}, "targets": [
        {"platform": "windows", "app": "player.exe", "labels": [
            {"match": {"automationId": "btnPlay"}, "label": "Start"},
            {"match": {"automationId": "btnStop"}, "label": "Stop"}]}]}), encoding="utf-8")

    def file_dialog(path):
        fd = mock.MagicMock(); fd.__enter__.return_value = fd
        fd.ShowModal.return_value = wx.ID_OK; fd.GetPath.return_value = str(path)
        return fd
    wx.FileDialog.side_effect = [file_dialog(bad), file_dialog(good)]
    dialogs.do_import(p)
    assert "JSON" in gui.messageBox.call_args[0][0]
    assert [l["label"] for l in p.store.labels_for_app("player.exe")] == ["Play"]

    class FakeConflict(object):
        def __init__(self, parent, c): self.choice = "all:theirs"
        def ShowModal(self): return 0
        def Destroy(self): pass
    dialogs.ConflictDialog = FakeConflict
    dialogs.do_import(p)
    assert [l["label"] for l in p.store.labels_for_app("player.exe")] == ["Start", "Stop"]
    assert "۱" in gui.messageBox.call_args[0][0]


def test_about_actions(nvda):
    wx = mock.MagicMock(); gui = mock.MagicMock()
    sys.modules.update({"wx": wx, "gui": gui, "gui.guiHelper": gui.guiHelper, "gui.settingsDialogs": gui.settingsDialogs})
    from hamdelLabels import dialogs
    dialogs.copy_channel_link()
    sys.modules["api"].copyToClip.assert_called_with("https://t.me/Akademi_hamdel", notify=False)
    with mock.patch("os.startfile", create=True) as sf:
        dialogs.open_telegram()
        sf.assert_called_with("tg://resolve?domain=Akademi_hamdel")
    with mock.patch("os.startfile", create=True, side_effect=OSError), mock.patch("webbrowser.open") as wo:
        dialogs.open_telegram()
        wo.assert_called_with("https://t.me/Akademi_hamdel")


def test_about_project_link(nvda):
    wx = mock.MagicMock(); gui = mock.MagicMock()
    sys.modules.update({"wx": wx, "gui": gui, "gui.guiHelper": gui.guiHelper, "gui.settingsDialogs": gui.settingsDialogs})
    from hamdelLabels import dialogs, strings
    import json, os
    repo = json.load(open(os.path.join(os.path.dirname(__file__), "..", "..", "project.json"), encoding="utf-8"))["repo"]
    assert strings.PROJECT_URL == "https://github.com/" + repo
    dialogs.copy_project_link()
    sys.modules["api"].copyToClip.assert_called_with("https://github.com/" + repo, notify=False)
    with mock.patch("webbrowser.open") as wo:
        dialogs.open_project()
        wo.assert_called_with("https://github.com/" + repo)


def test_about_version_matches_manifest():
	import os, re
	here = os.path.dirname(os.path.abspath(__file__))
	manifest = open(os.path.join(here, "..", "addon", "manifest.ini"), encoding="utf-8").read()
	src = open(os.path.join(here, "..", "addon", "globalPlugins", "hamdelLabels", "__init__.py"), encoding="utf-8").read()
	assert 'ADDON_VERSION = "' not in src  # never hardcoded again
	assert re.search(r"^lastTestedNVDAVersion = 2026\.3\.3$", manifest, re.M)


class _NvdaLikeObj(FakeObj):
	"""Like most real UIA / MSAA objects: indexInParent is not supported and raises NotImplementedError."""
	@property
	def indexInParent(self):
		raise NotImplementedError

	@property
	def UIAAutomationId(self):
		raise NotImplementedError


def _fake_dialogs(nvda, calls):
	mod = types.ModuleType("hamdelLabels.dialogs")
	mod.ask_label = lambda plugin, obj, app, desc, existing: calls.append((app, desc, existing))
	sys.modules["hamdelLabels.dialogs"] = mod
	nvda.mod.dialogs = mod


def test_label_this_works_when_index_in_parent_is_not_supported(nvda):
	# Root cause of "NVDA+Shift+L does nothing": getattr(obj, "indexInParent", None) let NotImplementedError out of
	# the script, so NVDA logged an error and said nothing. The script must open the dialog anyway.
	p = make_plugin(nvda)
	root = _NvdaLikeObj(windowClass="#32769")
	win = _NvdaLikeObj(windowClass="Window", parent=root)
	_NvdaLikeObj(parent=win)
	target = _NvdaLikeObj(parent=win)
	calls = []
	_fake_dialogs(nvda, calls)
	sys.modules["api"].getFocusObject = lambda: target
	sys.modules["api"].getNavigatorObject = lambda: target
	p.script_labelThis(None)
	assert calls, nvda.messages
	app, desc, existing = calls[0]
	assert app == "notepad.exe" and desc["indexPath"] == "1" and "automationId" not in desc


def test_label_this_never_silent_on_error(nvda):
	p = make_plugin(nvda)
	obj = FakeObj(automationId="x")
	sys.modules["api"].getFocusObject = lambda: obj
	sys.modules["api"].getNavigatorObject = lambda: obj
	mod = types.ModuleType("hamdelLabels.dialogs")
	def boom(*a):
		raise RuntimeError("x")
	mod.ask_label = boom
	sys.modules["hamdelLabels.dialogs"] = mod
	nvda.mod.dialogs = mod
	p.script_labelThis(None)
	assert nvda.messages and "NVDA" in nvda.messages[-1]


def test_script_category_and_gesture(nvda):
	f = nvda.mod.GlobalPlugin.script_labelThis
	assert f.gestures == ["kb:NVDA+shift+l"]
	assert nvda.mod.GlobalPlugin.scriptCategory == "Hamdel Labels"


def test_store_keeps_game_section(nvda):
	p = make_plugin(nvda)
	pack = {"format": "hamdel-labels", "version": 1, "pack": {"name": "t"}, "targets": [
		{"platform": "android", "app": "com.game", "labels": [], "game": {"version": 1,
			"screens": [{"id": "s1", "hash": "0123456789abcdef"}],
			"regions": [{"id": "r1", "screen": "s1", "x": 0.1, "y": 0.1, "w": 0.2, "h": 0.2, "label": "Play"}]}}]}
	merged, stats = nvda.mod.core.merge(p.store.pack, pack)
	p.store.replace_pack(merged)
	data = json.load(open(str(nvda.path / "hamdelLabels.hlabels"), encoding="utf-8"))
	assert data["targets"][0]["game"]["regions"][0]["label"] == "Play"
	assert nvda.mod.core.parse(nvda.mod.core.export_pack(p.store.pack))[0] is not None
