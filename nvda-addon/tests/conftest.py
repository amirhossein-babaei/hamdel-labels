# Fake NVDA modules so the add-on can be tested without NVDA (which only runs on Windows).
import os, sys, types
from unittest import mock
import pytest

ADDON = os.path.join(os.path.dirname(__file__), "..", "addon", "globalPlugins")
sys.path.insert(0, os.path.abspath(ADDON))


class FakeConf(dict):
    def __init__(self):
        super().__init__()
        self.spec = {}

    def __getitem__(self, k):
        if k not in self and k in self.spec:
            defaults = {}
            for key, v in self.spec[k].items():
                d = v.split("default=")[1].rstrip(")")
                defaults[key] = {"True": True, "False": False}.get(d, d)
            dict.__setitem__(self, k, defaults)
        return dict.__getitem__(self, k)


def install_fakes(tmp_path):
    messages = []
    m = {}
    m["addonHandler"] = types.SimpleNamespace(initTranslation=lambda: None)
    m["api"] = types.SimpleNamespace(getFocusObject=lambda: None, getNavigatorObject=lambda: None,
                                     copyToClip=mock.Mock(), getForegroundObject=lambda: None)
    m["config"] = types.SimpleNamespace(conf=FakeConf())

    class GlobalPlugin(object):
        def __init__(self, *a, **k): pass
        def terminate(self): pass
    m["globalPluginHandler"] = types.SimpleNamespace(GlobalPlugin=GlobalPlugin)
    m["globalVars"] = types.SimpleNamespace(appArgs=types.SimpleNamespace(configPath=str(tmp_path), secure=True))
    m["ui"] = types.SimpleNamespace(message=messages.append)

    def script(**kw):
        def deco(f):
            f.gestures = [kw.get("gesture")]
            f.__doc__ = kw.get("description")
            return f
        return deco
    m["scriptHandler"] = types.SimpleNamespace(script=script)
    for name, mod in m.items():
        sys.modules[name] = mod
    return messages


@pytest.fixture
def nvda(tmp_path):
    for k in list(sys.modules):
        if k.startswith("hamdelLabels"):
            del sys.modules[k]
    messages = install_fakes(tmp_path)
    import hamdelLabels
    return types.SimpleNamespace(mod=hamdelLabels, messages=messages, path=tmp_path)


class FakeObj(object):
    """Minimal NVDAObject stand-in."""
    def __init__(self, app="notepad", automationId=None, windowClass="Button", role="BUTTON", parent=None, name=""):
        self.appModule = types.SimpleNamespace(appName=app)
        if automationId is not None:
            self.UIAAutomationId = automationId
        self.windowClassName = windowClass
        self.role = types.SimpleNamespace(name=role)
        self.parent = parent
        self.children = []
        self.name = name
        self.description = ""
        if parent is not None:
            parent.children.append(self)
