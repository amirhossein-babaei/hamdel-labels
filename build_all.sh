#!/usr/bin/env bash
# Build every Hamdel Labels package and publish them into site/downloads.
#
#   HAMDEL_KEY_PROPS=/path/outside/repo/keystore.properties ./build_all.sh
#
# keystore.properties (kept OUTSIDE the repository, never committed):
#   storeFile=/path/to/release.jks
#   storePassword=...
#   keyAlias=...
#   keyPassword=...
#
# Optional: AAPT2_OVERRIDE=/path/to/aapt2 (needed on ARM Linux hosts), RUN_TESTS=1.
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$PWD
VERSION=$(python3 -c "import json;print(json.load(open('site/releases.json'))['releases'][0]['version'])")
mkdir -p dist site/downloads
echo "== Hamdel Labels $VERSION"
# The GitHub repository is set once in project.json; every part must carry the same one.
python3 tools/sync_project_config.py --check
# All parts must carry the same version (releases.json, Android, NVDA add-on, extension).
grep -q "^versionName=$VERSION$" android/version.properties || { echo "android/version.properties is not $VERSION" >&2; exit 1; }
grep -q "^version = $VERSION$" nvda-addon/addon/manifest.ini || { echo "nvda-addon manifest is not $VERSION" >&2; exit 1; }
grep -q "\"version\": \"$VERSION\"" web-extension/src/manifest.base.json || { echo "extension manifest is not $VERSION" >&2; exit 1; }

# ---- Android (release, R8, v1+v2+v3 signatures) ----
GRADLE_ARGS=(--no-daemon assembleRelease)
[ -n "${AAPT2_OVERRIDE:-}" ] && GRADLE_ARGS+=("-Pandroid.aapt2FromMavenOverride=$AAPT2_OVERRIDE")
[ "${RUN_TESTS:-0}" = "1" ] && GRADLE_ARGS+=(testDebugUnitTest)
GRADLE_BIN="${GRADLE_BIN:-./gradlew}"
(cd android && "$GRADLE_BIN" "${GRADLE_ARGS[@]}")
APK_IN=$(ls android/app/build/outputs/apk/release/*.apk | head -1)
APK="dist/HamdelLabels-$VERSION.apk"
if [ -n "${HAMDEL_KEY_PROPS:-}" ]; then
  tools/sign_apk.sh "$APK_IN" "$APK" "$HAMDEL_KEY_PROPS"
else
  echo "WARNING: HAMDEL_KEY_PROPS not set, the APK is left unsigned." >&2
  cp "$APK_IN" "$APK"
fi
# Checksum published next to the APK; the app's updater refuses an APK whose SHA-256 differs.
(cd dist && sha256sum "HamdelLabels-$VERSION.apk" > "HamdelLabels-$VERSION.apk.sha256")
# Release notes for the GitHub release (Persian first); the app shows them in its update dialog.
python3 - "$VERSION" <<'PY'
import json, sys
v = sys.argv[1]
r = next(x for x in json.load(open("site/releases.json", encoding="utf-8"))["releases"] if x["version"] == v)
text = ("".join(f"- {n}\n" for n in r["notes"]["fa"]) + "\n---\n\n" + "".join(f"- {n}\n" for n in r["notes"]["en"]))
for name in (f"dist/release-notes-{v}.md", "dist/release-notes.md"):
    open(name, "w", encoding="utf-8").write(text)
PY

# ---- NVDA add-on ----
python3 nvda-addon/build.py >/dev/null
cp "nvda-addon/dist/hamdelLabels-$VERSION.nvda-addon" dist/

# ---- Browser extension ----
web-extension/build.sh >/dev/null
cp web-extension/dist/hamdel-labels-web-chrome-$VERSION.zip web-extension/dist/hamdel-labels-web-firefox-$VERSION.zip dist/

if [ "${RUN_TESTS:-0}" = "1" ]; then
  node --test tests/core.test.js
  (cd nvda-addon && python3 -m pytest -q tests)
fi

# ---- Publish to the website ----
rm -f site/downloads/*
cp "$APK" "$APK.sha256" "dist/hamdelLabels-$VERSION.nvda-addon" "dist/hamdel-labels-web-chrome-$VERSION.zip" "dist/hamdel-labels-web-firefox-$VERSION.zip" site/downloads/
python3 - "$VERSION" <<'PY'
import hashlib, json, os, sys
version = sys.argv[1]
path = "site/releases.json"
data = json.load(open(path, encoding="utf-8"))
rel = next(r for r in data["releases"] if r["version"] == version)
files = []
for platform, name in (("android", f"HamdelLabels-{version}.apk"),
                       ("windows", f"hamdelLabels-{version}.nvda-addon"),
                       ("chrome", f"hamdel-labels-web-chrome-{version}.zip"),
                       ("firefox", f"hamdel-labels-web-firefox-{version}.zip")):
    p = os.path.join("site", "downloads", name)
    files.append({"platform": platform, "name": name, "size": os.path.getsize(p),
                  "sha256": hashlib.sha256(open(p, "rb").read()).hexdigest()})
rel["files"] = files
json.dump(data, open(path, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
open(path, "a").write("\n")
with open(os.path.join("site", "downloads", "SHA256SUMS.txt"), "w") as f:
    for x in files:
        f.write(f"{x['sha256']}  {x['name']}\n")
PY
python3 tools/gen_site.py
echo "== Done. Packages in dist/ and site/downloads/"
ls -l site/downloads
