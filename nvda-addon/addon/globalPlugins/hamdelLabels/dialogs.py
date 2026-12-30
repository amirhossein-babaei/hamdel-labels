# -*- coding: utf-8 -*-
# Hamdel Labels for NVDA: dialogs, settings panel and Tools menu.
# Copyright (C) Team Hamdel. Licensed under the GNU GPL v2 or later.

import io
import os
import webbrowser

import api
import config
import gui
import ui
import wx
from gui import guiHelper, settingsDialogs

from . import core
from .strings import CHANNEL_TG, CHANNEL_WEB, PROJECT_URL


def _plugin_tr():
	from . import tr
	return tr


def tr(key, **kw):
	return _plugin_tr()(key, **kw)


def _lang():
	from . import lang
	return lang()


def _layout_dir(win):
	try:
		win.SetLayoutDirection(wx.Layout_RightToLeft if _lang() == "fa" else wx.Layout_LeftToRight)
	except Exception:
		pass


class LabelDialog(wx.Dialog):
	def __init__(self, parent, info, label="", hint=""):
		super(LabelDialog, self).__init__(parent, title=tr("dialogTitle"))
		_layout_dir(self)
		main = wx.BoxSizer(wx.VERTICAL)
		helper = guiHelper.BoxSizerHelper(self, orientation=wx.VERTICAL)
		helper.addItem(wx.StaticText(self, label=info))
		self.labelEdit = helper.addLabeledControl(tr("labelField"), wx.TextCtrl)
		self.labelEdit.SetValue(label or "")
		self.hintEdit = helper.addLabeledControl(tr("hintField"), wx.TextCtrl)
		self.hintEdit.SetValue(hint or "")
		buttons = helper.addDialogDismissButtons(self.CreateButtonSizer(wx.OK | wx.CANCEL))
		# Search only this dialog (wx.Window.FindWindowById without a parent looks through every NVDA window).
		for bid, key in ((wx.ID_OK, "save"), (wx.ID_CANCEL, "cancel")):
			b = wx.Window.FindWindowById(bid, self)
			if b is not None:
				b.SetLabel(tr(key))
		self.Bind(wx.EVT_BUTTON, self.onOk, id=wx.ID_OK)
		main.Add(helper.sizer, border=guiHelper.BORDER_FOR_DIALOGS, flag=wx.ALL)
		main.Fit(self)
		self.SetSizer(main)
		self.CentreOnScreen()
		self.labelEdit.SetFocus()

	def onOk(self, evt):
		if not self.labelEdit.GetValue().strip():
			ui.message(tr("emptyLabel"))
			gui.messageBox(tr("emptyLabel"), tr("dialogTitle"), wx.OK | wx.ICON_WARNING, self)
			self.labelEdit.SetFocus()
			return
		evt.Skip()


def ask_label(plugin, obj, app, desc, existing):
	def show():
		try:
			_show_label_dialog(plugin, obj, app, desc, existing)
		except Exception:
			try:
				from logHandler import log
				log.exception("Hamdel Labels: label dialog failed")
			except Exception:
				pass
			ui.message(tr("scriptFailed"))
	wx.CallAfter(show)


def _show_label_dialog(plugin, obj, app, desc, existing):
	kind = desc.get("controlType") or ""
	info = tr("dialogInfo", kind=kind, app=app)
	if not desc.get("automationId"):
		info += "\n" + tr("noId")
	d = LabelDialog(gui.mainFrame, info, existing["label"] if existing else "", existing.get("hint", "") if existing else "")
	gui.mainFrame.prePopup()
	try:
		if d.ShowModal() == wx.ID_OK:
			text = d.labelEdit.GetValue().strip()
			hint = d.hintEdit.GetValue().strip()
			plugin.save_label(obj, app, desc, text, hint, existing)
			wx.CallLater(300, ui.message, tr("saved", x=text))
	finally:
		d.Destroy()
		gui.mainFrame.postPopup()


class ConflictDialog(wx.Dialog):
	CHOICES = ("mine", "theirs", "both", "all:mine", "all:theirs", "all:both")

	def __init__(self, parent, conflict):
		super(ConflictDialog, self).__init__(parent, title=tr("conflictTitle"))
		_layout_dir(self)
		self.choice = "mine"
		helper = guiHelper.BoxSizerHelper(self, orientation=wx.VERTICAL)
		helper.addItem(wx.StaticText(self, label=tr("conflictText", app=conflict["app"],
			mine=conflict["mine"]["label"], theirs=conflict["theirs"]["label"])))
		keys = ("keepMine", "takeTheirs", "keepBoth", "allMine", "allTheirs", "allBoth")
		for value, key in zip(self.CHOICES, keys):
			b = wx.Button(self, label=tr(key))
			b.Bind(wx.EVT_BUTTON, lambda e, v=value: self._pick(v))
			helper.addItem(b)
		sizer = wx.BoxSizer(wx.VERTICAL)
		sizer.Add(helper.sizer, border=guiHelper.BORDER_FOR_DIALOGS, flag=wx.ALL)
		sizer.Fit(self)
		self.SetSizer(sizer)

	def _pick(self, v):
		self.choice = v
		self.EndModal(wx.ID_OK)


def do_import(plugin):
	with wx.FileDialog(gui.mainFrame, tr("importTitle"), wildcard=tr("fileFilter"),
			style=wx.FD_OPEN | wx.FD_FILE_MUST_EXIST) as fd:
		if fd.ShowModal() != wx.ID_OK:
			return
		path = fd.GetPath()
	try:
		with io.open(path, "r", encoding="utf-8") as f:
			text = f.read()
	except Exception as e:
		gui.messageBox(str(e), tr("error"), wx.OK | wx.ICON_ERROR)
		return
	pack, problems = core.parse(text)
	if pack is None:
		msg = tr("importInvalid") + "\n" + "\n".join("• " + p.text(_lang()) for p in problems[:30])
		gui.messageBox(msg, tr("error"), wx.OK | wx.ICON_ERROR)
		return
	state = {"all": None}

	def resolve(c):
		if state["all"]:
			return state["all"]
		d = ConflictDialog(gui.mainFrame, c)
		try:
			d.ShowModal()
			v = d.choice
		finally:
			d.Destroy()
		if v.startswith("all:"):
			state["all"] = v[4:]
			return state["all"]
		return v

	merged, stats = core.merge(plugin.store.pack, pack, resolve)
	plugin.store.replace_pack(merged)
	n = core.fa_num if _lang() == "fa" else str
	msg = tr("importDone", a=n(stats["added"]), r=n(stats["replaced"]), k=n(stats["kept"]), b=n(stats["both"]))
	gui.messageBox(msg, tr("menu"), wx.OK | wx.ICON_INFORMATION)


def do_export(plugin, app=None):
	text = core.export_pack(plugin.store.pack, "windows" if app else None, app)
	if app and not core.find_target(plugin.store.pack, "windows", app):
		gui.messageBox(tr("noAppLabels"), tr("menu"), wx.OK | wx.ICON_INFORMATION)
		return
	name = (app.rsplit(".", 1)[0] if app else "my-windows-labels") + ".hlabels"
	with wx.FileDialog(gui.mainFrame, tr("exportTitle"), defaultFile=name, wildcard=tr("fileFilter"),
			style=wx.FD_SAVE | wx.FD_OVERWRITE_PROMPT) as fd:
		if fd.ShowModal() != wx.ID_OK:
			return
		path = fd.GetPath()
	with io.open(path, "w", encoding="utf-8") as f:
		f.write(text)
	ui.message(tr("exported"))


class ManageDialog(wx.Dialog):
	def __init__(self, parent, plugin):
		super(ManageDialog, self).__init__(parent, title=tr("manageTitle"))
		_layout_dir(self)
		self.plugin = plugin
		self.items = []
		helper = guiHelper.BoxSizerHelper(self, orientation=wx.VERTICAL)
		self.search = helper.addLabeledControl(tr("search"), wx.TextCtrl)
		self.search.Bind(wx.EVT_TEXT, lambda e: self.refresh())
		self.list = helper.addLabeledControl(tr("list"), wx.ListBox, size=(500, 300))
		row = guiHelper.ButtonHelper(wx.HORIZONTAL)
		row.addButton(self, label=tr("edit")).Bind(wx.EVT_BUTTON, self.onEdit)
		row.addButton(self, label=tr("delete")).Bind(wx.EVT_BUTTON, self.onDelete)
		row.addButton(self, id=wx.ID_CLOSE, label=tr("close")).Bind(wx.EVT_BUTTON, lambda e: self.Close())
		helper.addItem(row)
		self.SetEscapeId(wx.ID_CLOSE)
		sizer = wx.BoxSizer(wx.VERTICAL)
		sizer.Add(helper.sizer, border=guiHelper.BORDER_FOR_DIALOGS, flag=wx.ALL)
		sizer.Fit(self)
		self.SetSizer(sizer)
		self.refresh()
		self.list.SetFocus()

	def refresh(self):
		q = self.search.GetValue().strip().lower()
		self.items = []
		names = []
		for t in self.plugin.store.pack["targets"]:
			for l in t["labels"]:
				text = "%s — %s" % (l["label"], t["app"])
				if q and q not in text.lower() and q not in (l.get("hint") or "").lower():
					continue
				self.items.append((t, l))
				names.append(text)
		self.list.Set(names)
		if names:
			self.list.SetSelection(0)

	def _selected(self):
		i = self.list.GetSelection()
		return self.items[i] if 0 <= i < len(self.items) else None

	def onEdit(self, evt):
		sel = self._selected()
		if not sel:
			return
		t, l = sel
		d = LabelDialog(self, t["app"], l["label"], l.get("hint", ""))
		if d.ShowModal() == wx.ID_OK:
			l["label"] = d.labelEdit.GetValue().strip()
			hint = d.hintEdit.GetValue().strip()
			if hint:
				l["hint"] = hint
			else:
				l.pop("hint", None)
			self.plugin.store.save()
			ui.message(tr("saved", x=l["label"]))
		d.Destroy()
		self.refresh()

	def onDelete(self, evt):
		sel = self._selected()
		if not sel:
			return
		t, l = sel
		if gui.messageBox(tr("confirmDelete", x=l["label"]), tr("manageTitle"), wx.YES_NO | wx.ICON_QUESTION, self) != wx.YES:
			return
		self.plugin.store.remove(t, l)
		ui.message(tr("deleted", x=l["label"]))
		self.refresh()


class AboutDialog(wx.Dialog):
	def __init__(self, parent):
		from . import ADDON_VERSION
		super(AboutDialog, self).__init__(parent, title=tr("aboutTitle"))
		_layout_dir(self)
		helper = guiHelper.BoxSizerHelper(self, orientation=wx.VERTICAL)
		text = wx.TextCtrl(self, value=tr("aboutText", v=ADDON_VERSION, url=PROJECT_URL), size=(460, 160),
			style=wx.TE_MULTILINE | wx.TE_READONLY)
		helper.addItem(text)
		row = guiHelper.ButtonHelper(wx.HORIZONTAL)
		row.addButton(self, label=tr("copyLink")).Bind(wx.EVT_BUTTON, self.onCopy)
		row.addButton(self, label=tr("openTg")).Bind(wx.EVT_BUTTON, self.onOpen)
		row.addButton(self, label=tr("openProject")).Bind(wx.EVT_BUTTON, lambda e: open_project())
		row.addButton(self, label=tr("copyProject")).Bind(wx.EVT_BUTTON, lambda e: copy_project_link())
		row.addButton(self, id=wx.ID_CLOSE, label=tr("close")).Bind(wx.EVT_BUTTON, lambda e: self.Close())
		helper.addItem(row)
		self.SetEscapeId(wx.ID_CLOSE)
		sizer = wx.BoxSizer(wx.VERTICAL)
		sizer.Add(helper.sizer, border=guiHelper.BORDER_FOR_DIALOGS, flag=wx.ALL)
		sizer.Fit(self)
		self.SetSizer(sizer)
		text.SetFocus()

	def onCopy(self, evt):
		copy_channel_link()

	def onOpen(self, evt):
		open_telegram()


def copy_channel_link():
	try:
		api.copyToClip(CHANNEL_WEB, notify=False)
	except TypeError:
		api.copyToClip(CHANNEL_WEB)
	ui.message(tr("linkCopied"))


def copy_project_link():
	try:
		api.copyToClip(PROJECT_URL, notify=False)
	except TypeError:
		api.copyToClip(PROJECT_URL)
	ui.message(tr("projectCopied"))


def open_project():
	webbrowser.open(PROJECT_URL)


def open_telegram():
	try:
		os.startfile(CHANNEL_TG)
	except Exception:
		webbrowser.open(CHANNEL_WEB)


def _show(dialog_factory):
	def run():
		d = dialog_factory()
		gui.mainFrame.prePopup()
		try:
			d.ShowModal()
		finally:
			d.Destroy()
			gui.mainFrame.postPopup()
	wx.CallAfter(run)


class HamdelSettingsPanel(settingsDialogs.SettingsPanel):
	title = "Hamdel Labels"

	def makeSettings(self, settingsSizer):
		from . import CONF_SECTION
		c = config.conf[CONF_SECTION]
		helper = guiHelper.BoxSizerHelper(self, sizer=settingsSizer)
		self.enabled = helper.addItem(wx.CheckBox(self, label=tr("enabled")))
		self.enabled.SetValue(c["enabled"])
		self.speakHint = helper.addItem(wx.CheckBox(self, label=tr("speakHint")))
		self.speakHint.SetValue(c["speakHint"])
		self.langChoice = helper.addLabeledControl(tr("language"), wx.Choice, choices=[tr("langFa"), tr("langEn")])
		self.langChoice.SetSelection(1 if c["language"] == "en" else 0)

	def onSave(self):
		from . import CONF_SECTION
		c = config.conf[CONF_SECTION]
		c["enabled"] = self.enabled.GetValue()
		c["speakHint"] = self.speakHint.GetValue()
		c["language"] = "en" if self.langChoice.GetSelection() == 1 else "fa"


def _open_settings():
	# popupSettingsDialog is the public name (NVDA 2024.1+); _popupSettingsDialog is gone when deprecated APIs are off.
	popup = getattr(gui.mainFrame, "popupSettingsDialog", None) or getattr(gui.mainFrame, "_popupSettingsDialog")
	popup(settingsDialogs.NVDASettingsDialog, HamdelSettingsPanel)


def setup(plugin):
	tools = gui.mainFrame.sysTrayIcon.toolsMenu
	menu = wx.Menu()
	entries = (
		("manage", lambda e: _show(lambda: ManageDialog(gui.mainFrame, plugin))),
		("import", lambda e: wx.CallAfter(do_import, plugin)),
		("exportAll", lambda e: wx.CallAfter(do_export, plugin)),
		("exportApp", lambda e: wx.CallAfter(do_export, plugin, plugin.last_app)),
		("settings", lambda e: wx.CallAfter(_open_settings)),
		("about", lambda e: _show(lambda: AboutDialog(gui.mainFrame))),
	)
	for key, handler in entries:
		item = menu.Append(wx.ID_ANY, tr(key))
		gui.mainFrame.sysTrayIcon.Bind(wx.EVT_MENU, handler, item)
	plugin._menu = tools.AppendSubMenu(menu, "Hamdel Labels")
	settingsDialogs.NVDASettingsDialog.categoryClasses.append(HamdelSettingsPanel)


def teardown(plugin):
	try:
		settingsDialogs.NVDASettingsDialog.categoryClasses.remove(HamdelSettingsPanel)
	except ValueError:
		pass
	if plugin._menu is not None:
		try:
			gui.mainFrame.sysTrayIcon.toolsMenu.Remove(plugin._menu)
		except Exception:
			pass
		plugin._menu = None
