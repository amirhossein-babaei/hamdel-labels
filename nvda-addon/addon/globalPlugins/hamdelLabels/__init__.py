# -*- coding: utf-8 -*-
# Hamdel Labels for NVDA
# Give names to unlabeled controls in Windows programs and share them as .hlabels files.
# Copyright (C) Team Hamdel. Licensed under the GNU GPL v2 or later.

import os

import addonHandler
import api
import config
import globalPluginHandler
import globalVars
import ui
from scriptHandler import script

from . import core
from .strings import t as _t

try:
	addonHandler.initTranslation()
except Exception:
	pass

def _read_addon_version():
	"""Version comes from manifest.ini so the About dialog always matches the installed add-on."""
	import re
	try:
		here = os.path.dirname(os.path.abspath(__file__))
		with open(os.path.join(here, "..", "..", "manifest.ini"), encoding="utf-8") as fh:
			m = re.search(r"^version\s*=\s*(\S+)", fh.read(), re.M)
		if m:
			return m.group(1)
	except Exception:
		pass
	return "0.1.3"


ADDON_VERSION = _read_addon_version()
CONF_SECTION = "hamdelLabels"
CONF_SPEC = {
	"enabled": "boolean(default=True)",
	"speakHint": "boolean(default=True)",
	"language": "string(default=fa)",
}
MAX_DEPTH = 40


def conf():
	return config.conf[CONF_SECTION]


def lang():
	try:
		return conf()["language"] if conf()["language"] in ("fa", "en") else "fa"
	except Exception:
		return "fa"


def tr(key, **kw):
	return _t(lang(), key, **kw)


def app_name(obj):
	"""The program's exe name, e.g. notepad.exe."""
	try:
		name = obj.appModule.appName
	except Exception:
		return None
	if not isinstance(name, str):
		return None
	if not name:
		return None
	return name if name.lower().endswith(".exe") else name + ".exe"


def role_name(obj):
	r = _prop(obj, "role")
	n = getattr(r, "name", None)
	if n:
		return n.lower()
	return str(r) if r is not None else None


def _prop(obj, name):
	"""An NVDA object property, or None. NVDA properties may raise more than AttributeError: most UIA and plain
	MSAA objects raise NotImplementedError for indexInParent, and some raise COMError, so getattr(obj, name, None)
	is not enough (that was why NVDA+Shift+L did nothing in most programs)."""
	try:
		return getattr(obj, name, None)
	except Exception:
		return None


def index_path(obj):
	"""Child-index path from the top-level window to obj, like 0/2/1."""
	path = []
	cur = obj
	for _ in range(MAX_DEPTH):
		parent = _prop(cur, "parent")
		if parent is None or _prop(parent, "windowClassName") == "#32769":  # desktop
			break
		idx = _prop(cur, "indexInParent")
		if not isinstance(idx, int) or isinstance(idx, bool):
			try:
				idx = parent.children.index(cur)
			except Exception:
				idx = 0
		path.insert(0, idx)
		cur = parent
	return "/".join(str(i) for i in path) if path else "0"


def describe(obj, with_path=True):
	"""Plain properties of an NVDA object, used for matching and for new labels."""
	d = {}
	aid = _prop(obj, "UIAAutomationId")
	if aid and isinstance(aid, str):
		d["automationId"] = aid
	wc = _prop(obj, "windowClassName")
	if wc:
		d["windowClass"] = wc
	rn = role_name(obj)
	if rn:
		d["controlType"] = rn
	if with_path:
		d["indexPath"] = index_path(obj)
	return d


class GlobalPlugin(globalPluginHandler.GlobalPlugin):
	scriptCategory = "Hamdel Labels"

	def __init__(self, *args, **kwargs):
		super(GlobalPlugin, self).__init__(*args, **kwargs)
		config.conf.spec[CONF_SECTION] = CONF_SPEC
		path = os.path.join(globalVars.appArgs.configPath, "hamdelLabels.hlabels")
		self.store = core.LabelStore(path)
		self._menu = None
		self.last_app = None
		if not getattr(globalVars.appArgs, "secure", False):
			try:
				from . import dialogs
				dialogs.setup(self)
			except Exception:
				pass

	def terminate(self):
		try:
			from . import dialogs
			dialogs.teardown(self)
		except Exception:
			pass
		super(GlobalPlugin, self).terminate()

	def event_gainFocus(self, obj, nextHandler):
		try:
			app = app_name(obj)
			if app and app.lower() != "nvda.exe":
				self.last_app = app
		except Exception:
			pass
		nextHandler()

	# Called for every object NVDA creates: keep it fast.
	def event_NVDAObject_init(self, obj):
		try:
			if not conf()["enabled"]:
				return
			app = app_name(obj)
			if not app:
				return
			labels = self.store.labels_for_app(app)
			if not labels:
				return
			label = core.best_label(labels, describe(obj, with_path=core.needs_index_path(labels)))
			if label is None:
				return
			obj.name = label["label"]
			if label.get("hint") and conf()["speakHint"]:
				obj.description = label["hint"]
		except Exception:
			pass

	# NVDA+Shift+L. Since NVDA 2026.2 the built-in Magnifier also has NVDA+Shift+L ("show an overview of the entire
	# screen"). Add-on scripts are found before NVDA's own commands, so this one wins while the add-on runs; anyone who
	# prefers the Magnifier command can move ours in NVDA menu > Preferences > Input gestures > Hamdel Labels.
	@script(
		description=_t("fa", "scriptDesc") + " / " + _t("en", "scriptDesc"),
		category="Hamdel Labels",
		gesture="kb:NVDA+shift+l",
	)
	def script_labelThis(self, gesture):
		try:
			obj = api.getFocusObject()
			nav = api.getNavigatorObject()
			# Prefer the navigator object when the user moved it with object navigation.
			if nav is not None and nav is not obj and _prop(nav, "appModule") is _prop(obj, "appModule"):
				obj = nav
			app = app_name(obj) if obj is not None else None
			if not app:
				ui.message(tr("noFocus"))
				return
			desc = describe(obj)
			existing = core.best_label(self.store.labels_for_app(app), desc)
			from . import dialogs
			dialogs.ask_label(self, obj, app, desc, existing)
		except Exception:
			# Never fail in silence: say something, and leave the details in NVDA's log.
			try:
				from logHandler import log
				log.exception("Hamdel Labels: NVDA+Shift+L failed")
			except Exception:
				pass
			ui.message(tr("scriptFailed"))

	def save_label(self, obj, app, desc, text, hint, existing=None):
		"""Store a label and apply it right away. Returns the label dict."""
		label = {"match": core.descriptor_to_match(desc), "label": text}
		if hint:
			label["hint"] = hint
		rn = desc.get("controlType")
		if rn:
			label["role"] = rn
		if existing is not None and core.match_key(existing["match"]) != core.match_key(label["match"]):
			t = core.find_target(self.store.pack, "windows", app)
			if t is not None:
				self.store.remove(t, existing)
		self.store.upsert(app, label)
		try:
			obj.name = text
			if hint:
				obj.description = hint
		except Exception:
			pass
		return label
