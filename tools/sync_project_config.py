#!/usr/bin/env python3
"""Copy the GitHub repository from project.json (the one place it is set) into every part.

Android reads project.json at build time (BuildConfig.PROJECT_REPO) and the website generator
reads it directly; the NVDA add-on, the browser extension and the site script get it written here.
  tools/sync_project_config.py          write it everywhere
  tools/sync_project_config.py --check  fail if any file differs (used by build_all.sh)
"""
import json, os, re, sys
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
repo = json.load(open(os.path.join(ROOT, "project.json"), encoding="utf-8"))["repo"]
assert re.fullmatch(r"[A-Za-z0-9-]+/[A-Za-z0-9._-]+", repo), "repo must look like owner/name"
url = "https://github.com/" + repo
FILES = {
    "nvda-addon/addon/globalPlugins/hamdelLabels/strings.py": [(r'PROJECT_REPO = "[^"]*"', f'PROJECT_REPO = "{repo}"')],
    "web-extension/src/ui.js": [(r'var PROJECT_REPO = "[^"]*"', f'var PROJECT_REPO = "{repo}"')],
    "site/assets/site.js": [(r'var PROJECT_REPO = "[^"]*"', f'var PROJECT_REPO = "{repo}"')],
    "web-extension/src/options.html": [(r'id="open-project" href="[^"]*"', f'id="open-project" href="{url}"')],
    "web-extension/src/popup.html": [(r'id="open-project" href="[^"]*"', f'id="open-project" href="{url}"')],
    "nvda-addon/addon/doc/fa/readme.html": [(r'<a href="https://github.com/[^"]*">github.com/[^<]*</a>', f'<a href="{url}">github.com/{repo}</a>')],
    "nvda-addon/addon/doc/en/readme.html": [(r'<a href="https://github.com/[^"]*">github.com/[^<]*</a>', f'<a href="{url}">github.com/{repo}</a>')],
}
check = "--check" in sys.argv
bad = []
for rel, subs in FILES.items():
    p = os.path.join(ROOT, rel)
    s = open(p, encoding="utf-8").read()
    n = s
    for pat, rep in subs:
        if not re.search(pat, n):
            sys.exit(f"{rel}: marker not found ({pat})")
        n = re.sub(pat, rep, n)
    if n != s:
        bad.append(rel)
        if not check:
            open(p, "w", encoding="utf-8").write(n)
if check and bad:
    sys.exit("Out of sync with project.json: " + ", ".join(bad) + " (run tools/sync_project_config.py)")
print(("checked" if check else "synced"), repo)
