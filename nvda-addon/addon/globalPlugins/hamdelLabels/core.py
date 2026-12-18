# -*- coding: utf-8 -*-
# Hamdel Labels for NVDA: .hlabels format, validation, merging and matching.
# This module does not import NVDA, so it can be tested on its own.
# Copyright (C) Team Hamdel. Licensed under the GNU GPL v2 or later.

import io
import json
import os
import re
import threading
from datetime import datetime, timezone

FORMAT = "hamdel-labels"
VERSION = 1
PLATFORMS = ("android", "windows", "web")
MATCH_FIELDS = ("resourceId", "className", "text", "contentDescription", "indexPath",
                "automationId", "windowClass", "controlType", "selector", "xpath", "nearText")
PACK_FIELDS = ("name", "description", "author", "language", "created", "updated")
FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"
_INDEX_PATH = re.compile(r"^[0-9]+(/[0-9]+)*$")


def fa_num(n):
	return "".join(FA_DIGITS[int(c)] if c.isdigit() else c for c in str(n))


def now_iso():
	return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def empty_pack(name="My labels", language="fa"):
	t = now_iso()
	return {"format": FORMAT, "version": VERSION,
		"pack": {"name": name, "language": language, "created": t, "updated": t}, "targets": []}


def norm_app(platform, app):
	a = (app or "").strip().lower()
	if platform == "web":
		a = re.sub(r"^https?://", "", a).split("/")[0]
		if a.startswith("www."):
			a = a[4:]
	if platform == "windows" and a.endswith(".exe"):
		a = a[:-4]
	return a


def match_key(m):
	return json.dumps(sorted((k, v) for k, v in (m or {}).items() if v not in (None, "")), ensure_ascii=False)


class Problem(object):
	def __init__(self, path, fa, en):
		self.path, self.fa, self.en = path, fa, en

	def text(self, lang):
		return self.fa if lang == "fa" else self.en

	def __repr__(self):
		return "Problem(%r)" % self.path


def _is_str(v):
	return isinstance(v, str)


def validate(d):
	"""Return a list of Problem (empty when valid)."""
	e = []
	add = lambda p, fa, en: e.append(Problem(p, fa, en))
	if not isinstance(d, dict):
		add("", "محتوای فایل باید یک شیء JSON باشد.", "The file must contain a JSON object.")
		return e
	if d.get("format") != FORMAT:
		add("format", "این فایل برچسب همدل نیست (فیلد format باید «hamdel-labels» باشد).",
			'Not a Hamdel Labels file (format must be "hamdel-labels").')
	if d.get("version") != VERSION or isinstance(d.get("version"), bool):
		add("version", "نسخه‌ی فایل پشتیبانی نمی‌شود. فقط نسخه‌ی ۱ خوانده می‌شود.", "Unsupported file version. Only version 1 is supported.")
	for k in d:
		if k not in ("format", "version", "pack", "targets"):
			add(k, "فیلد ناشناخته «%s» در فایل هست." % k, 'Unknown field "%s".' % k)
	pack = d.get("pack")
	if not isinstance(pack, dict):
		add("pack", "بخش اطلاعات بسته (pack) نیست.", "The pack section is missing.")
	else:
		if not _is_str(pack.get("name")) or not pack.get("name").strip():
			add("pack.name", "بسته نام ندارد.", "The pack has no name.")
		for k, v in pack.items():
			if k not in PACK_FIELDS:
				add("pack." + k, "فیلد ناشناخته «%s» در اطلاعات بسته." % k, 'Unknown pack field "%s".' % k)
			elif not _is_str(v):
				add("pack." + k, "فیلد «%s» در اطلاعات بسته باید متن باشد." % k, 'Pack field "%s" must be text.' % k)
	targets = d.get("targets")
	if not isinstance(targets, list):
		add("targets", "فهرست برنامه‌ها (targets) نیست.", "The targets list is missing.")
		return e
	for ti, t in enumerate(targets):
		tn, tp = fa_num(ti + 1), "targets[%d]" % ti
		if not isinstance(t, dict):
			add(tp, "برنامه‌ی شماره‌ی %s درست نیست." % tn, "Target %d is not an object." % (ti + 1))
			continue
		app = t.get("app") if _is_str(t.get("app")) else ""
		for k in t:
			if k not in ("platform", "app", "appVersion", "labels"):
				add(tp + "." + k, "فیلد ناشناخته «%s» در برنامه‌ی شماره‌ی %s." % (k, tn), 'Unknown field "%s" in target %d.' % (k, ti + 1))
		if t.get("platform") not in PLATFORMS:
			add(tp + ".platform", "سکوی برنامه‌ی شماره‌ی %s باید android یا windows یا web باشد." % tn,
				"Target %d platform must be android, windows or web." % (ti + 1))
		if not app.strip():
			add(tp + ".app", "برنامه‌ی شماره‌ی %s نام برنامه یا دامنه ندارد." % tn, "Target %d has no app name or domain." % (ti + 1))
		if "appVersion" in t and not _is_str(t["appVersion"]):
			add(tp + ".appVersion", "نسخه‌ی برنامه‌ی شماره‌ی %s باید متن باشد." % tn, "Target %d appVersion must be text." % (ti + 1))
		labels = t.get("labels")
		app_fa = app or tn
		app_en = app or "target %d" % (ti + 1)
		if not isinstance(labels, list):
			add(tp + ".labels", "برنامه‌ی %s فهرست برچسب ندارد." % app_fa, "Target %s has no labels list." % app_en)
			continue
		for li, l in enumerate(labels):
			ln, lp = fa_num(li + 1), "%s.labels[%d]" % (tp, li)
			where, where_en = " در برنامه‌ی " + app_fa, " in " + app_en
			if not isinstance(l, dict):
				add(lp, "برچسب شماره‌ی %s%s درست نیست." % (ln, where), "Label %d%s is not an object." % (li + 1, where_en))
				continue
			for k in l:
				if k not in ("match", "label", "hint", "role"):
					add(lp + "." + k, "فیلد ناشناخته «%s» در برچسب شماره‌ی %s%s." % (k, ln, where), 'Unknown field "%s" in label %d%s.' % (k, li + 1, where_en))
			if not _is_str(l.get("label")) or not l.get("label").strip():
				add(lp + ".label", "برچسب شماره‌ی %s%s متن ندارد." % (ln, where), "Label %d%s has no text." % (li + 1, where_en))
			for k in ("hint", "role"):
				if k in l and not _is_str(l[k]):
					add(lp + "." + k, "فیلد «%s» در برچسب شماره‌ی %s%s باید متن باشد." % (k, ln, where), 'Field "%s" in label %d%s must be text.' % (k, li + 1, where_en))
			m = l.get("match")
			if not isinstance(m, dict) or not m:
				add(lp + ".match", "برچسب شماره‌ی %s%s مشخص نمی‌کند روی کدام کنترل است (match خالی است)." % (ln, where),
					"Label %d%s does not say which control it is for (empty match)." % (li + 1, where_en))
				continue
			for k, v in m.items():
				if k not in MATCH_FIELDS:
					add(lp + ".match." + k, "فیلد ناشناخته «%s» در مشخصات برچسب شماره‌ی %s%s." % (k, ln, where), 'Unknown match field "%s" in label %d%s.' % (k, li + 1, where_en))
				elif not _is_str(v):
					add(lp + ".match." + k, "مقدار «%s» در برچسب شماره‌ی %s%s باید متن باشد." % (k, ln, where), 'Match field "%s" in label %d%s must be text.' % (k, li + 1, where_en))
			ip = m.get("indexPath")
			if _is_str(ip) and not _INDEX_PATH.match(ip):
				add(lp + ".match.indexPath", "مسیر indexPath در برچسب شماره‌ی %s%s باید مثل 0/2/1 باشد." % (ln, where), "indexPath in label %d%s must look like 0/2/1." % (li + 1, where_en))
	return e


def parse(text):
	"""Parse text. Returns (pack, problems); pack is None when invalid."""
	if isinstance(text, bytes):
		text = text.decode("utf-8", "replace")
	if text.startswith("\ufeff"):
		text = text[1:]
	if not text.strip():
		return None, [Problem("", "فایل خالی است.", "The file is empty.")]
	try:
		d = json.loads(text)
	except ValueError:
		return None, [Problem("", "این فایل JSON درستی نیست و خوانده نشد. شاید ناقص دانلود شده یا فایل برچسب همدل نیست.",
			"This file is not valid JSON. It may be incomplete or not a Hamdel Labels file.")]
	problems = validate(d)
	return (None if problems else d), problems


def find_target(pack, platform, app):
	n = norm_app(platform, app)
	for t in pack["targets"]:
		if t["platform"] == platform and norm_app(platform, t["app"]) == n:
			return t
	return None


def count_labels(pack):
	return sum(len(t["labels"]) for t in pack["targets"])


def _same(a, b):
	return a["label"] == b["label"] and a.get("hint", "") == b.get("hint", "") and a.get("role", "") == b.get("role", "")


def conflicts(mine, theirs):
	out = []
	for tt in theirs["targets"]:
		t = find_target(mine, tt["platform"], tt["app"])
		if not t:
			continue
		for tl in tt["labels"]:
			for ml in t["labels"]:
				if match_key(ml["match"]) == match_key(tl["match"]):
					if not _same(ml, tl):
						out.append({"platform": tt["platform"], "app": tt["app"], "mine": ml, "theirs": tl})
					break
	return out


def merge(mine, theirs, resolve="mine"):
	"""Merge theirs into a copy of mine. resolve: "mine"|"theirs"|"both" or a function(conflict)->str."""
	out = json.loads(json.dumps(mine))
	stats = {"added": 0, "replaced": 0, "kept": 0, "both": 0, "duplicates": 0}
	choose = resolve if callable(resolve) else (lambda c: resolve)
	for tt in theirs["targets"]:
		t = find_target(out, tt["platform"], tt["app"])
		if t is None:
			t = {"platform": tt["platform"], "app": tt["app"], "labels": []}
			if tt.get("appVersion"):
				t["appVersion"] = tt["appVersion"]
			out["targets"].append(t)
		for tl in tt["labels"]:
			key = match_key(tl["match"])
			idx = next((i for i, l in enumerate(t["labels"]) if match_key(l["match"]) == key), None)
			if idx is None:
				t["labels"].append(json.loads(json.dumps(tl)))
				stats["added"] += 1
				continue
			ex = t["labels"][idx]
			if _same(ex, tl):
				stats["duplicates"] += 1
				continue
			c = choose({"platform": tt["platform"], "app": tt["app"], "mine": ex, "theirs": tl})
			if c == "theirs":
				t["labels"][idx] = json.loads(json.dumps(tl))
				stats["replaced"] += 1
			elif c == "both":
				t["labels"].append(json.loads(json.dumps(tl)))
				stats["both"] += 1
			else:
				stats["kept"] += 1
	out["pack"]["updated"] = now_iso()
	return out, stats


def export_pack(pack, platform=None, app=None):
	out = json.loads(json.dumps(pack))
	if platform and app:
		t = find_target(pack, platform, app)
		out["targets"] = [t] if t else []
	out["pack"]["updated"] = now_iso()
	return json.dumps(out, ensure_ascii=False, indent=2) + "\n"


def score(rule, node):
	"""Number of matching fields, or -1 if any field differs. Web-only fields never match here."""
	n = 0
	for k, v in rule.items():
		if k in ("selector", "xpath"):
			return -1
		if node.get(k) != v:
			return -1
		n += 1
	return n


def best_label(labels, node):
	best, best_score = None, 0
	for l in labels:
		s = score(l["match"], node)
		if s > best_score:
			best, best_score = l, s
	return best


def needs_index_path(labels):
	return any("indexPath" in l["match"] for l in labels)


def descriptor_to_match(desc):
	"""Choose the most stable identifying fields for a new label."""
	m = {}
	if desc.get("automationId"):
		m["automationId"] = desc["automationId"]
		if desc.get("controlType"):
			m["controlType"] = desc["controlType"]
		return m
	for k in ("windowClass", "controlType", "indexPath"):
		if desc.get(k):
			m[k] = desc[k]
	return m


class LabelStore(object):
	"""The user's labels, kept in one .hlabels file. Thread-safe."""

	def __init__(self, path):
		self.path = path
		self._lock = threading.RLock()
		self.pack = self._load()
		self._rebuild_index()

	def _load(self):
		if not os.path.isfile(self.path):
			return empty_pack("My Windows labels")
		with io.open(self.path, "r", encoding="utf-8") as f:
			pack, problems = parse(f.read())
		if pack is None:
			try:
				os.replace(self.path, self.path + ".broken")
			except OSError:
				pass
			return empty_pack("My Windows labels")
		return pack

	def _rebuild_index(self):
		idx = {}
		for t in self.pack["targets"]:
			if t["platform"] == "windows":
				idx.setdefault(norm_app("windows", t["app"]), []).extend(t["labels"])
		self._index = idx

	def labels_for_app(self, app):
		return self._index.get(norm_app("windows", app), ())

	def save(self):
		with self._lock:
			tmp = self.path + ".tmp"
			d = os.path.dirname(self.path)
			if d and not os.path.isdir(d):
				os.makedirs(d)
			with io.open(tmp, "w", encoding="utf-8") as f:
				f.write(json.dumps(self.pack, ensure_ascii=False, indent=2) + "\n")
			os.replace(tmp, self.path)
			self._rebuild_index()

	def upsert(self, app, label):
		with self._lock:
			t = find_target(self.pack, "windows", app)
			if t is None:
				t = {"platform": "windows", "app": app, "labels": []}
				self.pack["targets"].append(t)
			key = match_key(label["match"])
			for i, l in enumerate(t["labels"]):
				if match_key(l["match"]) == key:
					t["labels"][i] = label
					break
			else:
				t["labels"].append(label)
			self.pack["pack"]["updated"] = now_iso()
			self.save()

	def remove(self, target, label):
		with self._lock:
			if label in target["labels"]:
				target["labels"].remove(label)
			if not target["labels"] and target in self.pack["targets"]:
				self.pack["targets"].remove(target)
			self.save()

	def replace_pack(self, pack):
		with self._lock:
			self.pack = pack
			self.save()
