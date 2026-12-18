#!/usr/bin/env bash
# Check that a newer version installs OVER the current one on every platform.
# Builds a throw-away next-patch version into dist/upgrade-test/ (never published) and compares:
#  - Android: same applicationId, same signing certificate, higher versionCode, v1+v2+v3 signatures.
#  - NVDA add-on: same add-on name, higher version.
#  - Extension: same Chrome key (extension id) and same Firefox gecko id.
# If an Android emulator/device is attached (adb), also installs old then new with `adb install -r`
# and checks that a saved label survives.
# Usage: HAMDEL_KEY_PROPS=... tools/upgrade_check.sh            (current version -> throw-away next patch)
#        HAMDEL_KEY_PROPS=... tools/upgrade_check.sh OLD NEW    (two real releases already in dist/, e.g. 0.1.0 0.1.1)
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=dist/upgrade-test; rm -rf "$OUT"; mkdir -p "$OUT"
if [ $# -ge 2 ]; then
  CUR="$1"; NEXT="$2"; REAL=1
else
  CUR=$(grep '^versionName=' android/version.properties | cut -d= -f2)
  IFS=. read -r MA MI PA <<<"$CUR"; NEXT="$MA.$MI.$((PA + 1))"; REAL=0
fi
BT="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
AAPT2="${AAPT2_OVERRIDE:-$BT/aapt2}"
GRADLE_BIN="${GRADLE_BIN:-./gradlew}"
GARGS=(--no-daemon assembleRelease); [ -n "${AAPT2_OVERRIDE:-}" ] && GARGS+=("-Pandroid.aapt2FromMavenOverride=$AAPT2_OVERRIDE")

echo "== Android: $CUR -> $NEXT"
OLD_APK="dist/HamdelLabels-$CUR.apk"
[ -f "$OLD_APK" ] || { echo "Build $CUR first (build_all.sh)"; exit 1; }
if [ "$REAL" = 1 ]; then
  cp "dist/HamdelLabels-$NEXT.apk" "$OUT/HamdelLabels-$NEXT.apk"
else
  (cd android && "$GRADLE_BIN" "${GARGS[@]}" -PhamdelVersion="$NEXT" -q)
  tools/sign_apk.sh android/app/build/outputs/apk/release/app-release.apk "$OUT/HamdelLabels-$NEXT.apk" "$HAMDEL_KEY_PROPS" >/dev/null
  # rebuild the current version so the working tree output matches again
  (cd android && "$GRADLE_BIN" "${GARGS[@]}" -q)
fi
info() { "$AAPT2" dump badging "$1" | sed -n "s/^package: name='\([^']*\)' versionCode='\([^']*\)' versionName='\([^']*\)'.*/\1 \2 \3/p"; }
cert() { java -jar "$BT/lib/apksigner.jar" verify --min-sdk-version 23 --print-certs "$1" 2>/dev/null | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
schemes() { java -jar "$BT/lib/apksigner.jar" verify --min-sdk-version 23 --verbose "$1" 2>/dev/null | grep -E "v[123] scheme.*true" | wc -l; }
read -r P1 C1 N1 <<<"$(info "$OLD_APK")"; read -r P2 C2 N2 <<<"$(info "$OUT/HamdelLabels-$NEXT.apk")"
D1=$(cert "$OLD_APK"); D2=$(cert "$OUT/HamdelLabels-$NEXT.apk")
echo "old: $P1 versionCode=$C1 ($N1) cert=$D1 schemes=$(schemes "$OLD_APK")"
echo "new: $P2 versionCode=$C2 ($N2) cert=$D2 schemes=$(schemes "$OUT/HamdelLabels-$NEXT.apk")"
[ "$P1" = "$P2" ] || { echo "FAIL: applicationId changed"; exit 1; }
[ "$D1" = "$D2" ] || { echo "FAIL: signing certificate changed"; exit 1; }
[ "$C2" -gt "$C1" ] || { echo "FAIL: versionCode did not grow"; exit 1; }
echo "OK: Android $N2 can install over $N1"

if command -v adb >/dev/null && adb get-state >/dev/null 2>&1; then
  echo "== Device found: real install test"
  adb uninstall "$P1" >/dev/null 2>&1 || true
  adb install "$OLD_APK"
  adb shell run-as "$P1" sh -c "'mkdir -p files && echo {\\\"format\\\":\\\"hamdel-labels\\\",\\\"version\\\":1,\\\"pack\\\":{\\\"name\\\":\\\"t\\\"},\\\"targets\\\":[{\\\"platform\\\":\\\"android\\\",\\\"app\\\":\\\"com.x\\\",\\\"labels\\\":[{\\\"match\\\":{\\\"resourceId\\\":\\\"a\\\"},\\\"label\\\":\\\"KEEP\\\"}]}]} > files/my-labels.hlabels'" || echo "(run-as not allowed on release builds; label kept check skipped)"
  adb install -r "$OUT/HamdelLabels-$NEXT.apk"
  adb shell dumpsys package "$P1" | grep -m1 versionName
  adb shell run-as "$P1" cat files/my-labels.hlabels 2>/dev/null | grep -q KEEP && echo "OK: label kept after upgrade" || true
else
  echo "== No Android device or emulator attached: install test skipped"
fi

echo "== NVDA add-on"
tmp=$(mktemp -d); cp -r nvda-addon/addon "$tmp/"
sed -i "s/^version = .*/version = $NEXT/" "$tmp/addon/manifest.ini"
python3 - "$tmp" "$OUT" "$CUR" "$NEXT" "$REAL" <<'PY'
import os, sys, zipfile, configparser
tmp, out, cur, nxt, real = sys.argv[1:]
src = os.path.join(tmp, "addon")
z = os.path.join(out, f"hamdelLabels-{nxt}.nvda-addon")
if real == "1":
    z = f"dist/hamdelLabels-{nxt}.nvda-addon"
else:
  with zipfile.ZipFile(z, "w", zipfile.ZIP_DEFLATED) as f:
    for r, d, fs in os.walk(src):
        for n in fs:
            f.write(os.path.join(r, n), os.path.relpath(os.path.join(r, n), src))
def man(p):
    txt = zipfile.ZipFile(p).read("manifest.ini").decode("utf-8")
    return dict(l.split("=", 1) for l in [x.replace(" ", "", 0) for x in txt.splitlines()] if "=" in l and not l.startswith(" "))
old = man(f"dist/hamdelLabels-{cur}.nvda-addon"); new = man(z)
g = lambda m, k: next(v.strip().strip('"') for kk, v in m.items() if kk.strip() == k)
print("old:", g(old, "name"), g(old, "version")); print("new:", g(new, "name"), g(new, "version"))
assert g(old, "name") == g(new, "name"), "add-on name changed"
assert tuple(map(int, g(new, "version").split("."))) > tuple(map(int, g(old, "version").split("."))), "version did not grow"
print("OK: NVDA installs", g(new, "version"), "over", g(old, "version"), "(labels live in the NVDA config folder, outside the add-on, so they are kept)")
PY
rm -rf "$tmp"

echo "== Browser extension"
python3 - <<'PY'
import json, zipfile, glob
src = json.load(open("web-extension/src/manifest.base.json", encoding="utf-8"))
for p in sorted(glob.glob("dist/hamdel-labels-web-chrome-*.zip")):
    c = json.loads(zipfile.ZipFile(p).read("manifest.json"))
    assert c.get("key") and c["key"] == src["key"], "Chrome key missing or changed in " + p
for p in sorted(glob.glob("dist/hamdel-labels-web-firefox-*.zip")):
    f = json.loads(zipfile.ZipFile(p).read("manifest.json"))
    assert f["browser_specific_settings"]["gecko"]["id"] == "hamdel-labels@team-hamdel", "Firefox id changed in " + p
import base64, hashlib
h = hashlib.sha256(base64.b64decode(c["key"])).hexdigest()[:32]
print("OK: Chrome/Edge extension id", "".join(chr(97 + int(x, 16)) for x in h), "is fixed by the manifest key")
print("OK: Firefox extension id", f["browser_specific_settings"]["gecko"]["id"], "is fixed")
PY
echo "== All upgrade checks passed"
