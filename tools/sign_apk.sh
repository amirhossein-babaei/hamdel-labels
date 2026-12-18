#!/usr/bin/env bash
# Sign an APK with v1 + v2 + v3 signature schemes using apksigner.
# Usage: sign_apk.sh <in.apk> <out.apk> <keystore.properties>
# The keystore and its properties file must live OUTSIDE the repository.
set -euo pipefail
IN="$1"; OUT="$2"; PROPS="$3"
prop() { grep "^$1=" "$PROPS" | head -1 | cut -d= -f2-; }
BT="${ANDROID_HOME:?ANDROID_HOME not set}/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
export HAMDEL_STORE_PASS="$(prop storePassword)" HAMDEL_KEY_PASS="$(prop keyPassword)"
cp "$IN" "$OUT.tmp"
java -jar "$BT/lib/apksigner.jar" sign \
  --ks "$(prop storeFile)" --ks-key-alias "$(prop keyAlias)" \
  --ks-pass env:HAMDEL_STORE_PASS --key-pass env:HAMDEL_KEY_PASS \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --min-sdk-version 24 --out "$OUT" "$OUT.tmp"
rm -f "$OUT.tmp" "$OUT.idsig"
# --min-sdk-version 23 makes apksigner also check the v1 (JAR) signature
java -jar "$BT/lib/apksigner.jar" verify --min-sdk-version 23 --verbose --print-certs "$OUT"
