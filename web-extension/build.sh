#!/usr/bin/env bash
# Build the Hamdel Labels browser extension for Chrome/Edge and Firefox.
set -euo pipefail
cd "$(dirname "$0")"
VERSION=$(python3 -c "import json;print(json.load(open('src/manifest.base.json'))['version'])")
rm -rf build dist && mkdir -p build dist src/lib
cp ../shared/js/hlabels-core.js src/lib/hlabels-core.js
for target in chrome firefox; do
  out="build/$target"; mkdir -p "$out"
  cp -r src/_locales src/icons src/lib src/*.js src/*.html src/*.css "$out/"
  python3 - "$target" "$out/manifest.json" <<'PY'
import json, sys
target, out = sys.argv[1], sys.argv[2]
m = json.load(open("src/manifest.base.json", encoding="utf-8"))
if target == "chrome":
    m["background"] = {"service_worker": "background.js"}
    m["minimum_chrome_version"] = "110"
else:
    m["background"] = {"scripts": ["lib/hlabels-core.js", "background.js"]}
    m["browser_specific_settings"] = {"gecko": {"id": "hamdel-labels@team-hamdel", "strict_min_version": "115.0"}}
json.dump(m, open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
PY
  (cd "$out" && rm -f ../../dist/x.zip && python3 -c "
import os, zipfile, sys
z = zipfile.ZipFile(sys.argv[1], 'w', zipfile.ZIP_DEFLATED)
for root, _, files in os.walk('.'):
    for f in sorted(files):
        p = os.path.join(root, f)[2:]
        z.write(p, p)
z.close()" "../../dist/hamdel-labels-web-$target-$VERSION.zip")
done
ls -l dist
