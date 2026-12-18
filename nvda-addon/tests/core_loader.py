import os, sys
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "addon", "globalPlugins")))
# core.py has no NVDA imports, but importing the package runs __init__; load core directly.
import importlib.util, types
pkg = types.ModuleType("hamdelLabels"); pkg.__path__ = [os.path.join(sys.path[0], "hamdelLabels")]
sys.modules.setdefault("hamdelLabels", pkg)
