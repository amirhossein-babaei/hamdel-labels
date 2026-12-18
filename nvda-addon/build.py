#!/usr/bin/env python3
"""Package the NVDA add-on into dist/hamdelLabels-<version>.nvda-addon."""
import os, re, zipfile
here = os.path.dirname(os.path.abspath(__file__))
src = os.path.join(here, "addon")
version = re.search(r"^version\s*=\s*(\S+)", open(os.path.join(src, "manifest.ini"), encoding="utf-8").read(), re.M).group(1)
os.makedirs(os.path.join(here, "dist"), exist_ok=True)
out = os.path.join(here, "dist", "hamdelLabels-%s.nvda-addon" % version)
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for root, dirs, files in os.walk(src):
        dirs[:] = [d for d in dirs if d != "__pycache__"]
        for f in sorted(files):
            if f.endswith((".pyc", ".pyo")):
                continue
            p = os.path.join(root, f)
            z.write(p, os.path.relpath(p, src))
z = zipfile.ZipFile(out)
print(out)
for n in z.namelist():
    print("  ", n)
