#!/usr/bin/env bash
# Make the tiny APKs used by the updater's unit tests (android/app/src/test/resources/apks/).
# They are signed ONLY with throw-away test keys made here, never with the release key,
# so none of them can ever be installed over the real app.
#   test-a-102.apk     org.hamdel.labels, versionCode 102, test key A
#   test-a-100.apk     org.hamdel.labels, versionCode 100, test key A (not newer)
#   test-b-102.apk     org.hamdel.labels, versionCode 102, test key B (different key)
#   other-a-102.apk    org.example.other, versionCode 102, test key A (different package)
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?}"
BT="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
AAPT2="${AAPT2_OVERRIDE:-$BT/aapt2}"
JAR="$ANDROID_HOME/platforms/$(ls "$ANDROID_HOME/platforms" | sort -V | tail -1)/android.jar"
OUT=android/app/src/test/resources/apks; mkdir -p "$OUT"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
for k in a b; do
  keytool -genkeypair -keystore "$W/$k.p12" -storetype PKCS12 -storepass testpass -keypass testpass -alias t \
    -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Test Key ${k^^}" >/dev/null 2>&1
done
mk() { # name package versionCode key
  mkdir -p "$W/$1"
  printf '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="%s" android:versionCode="%s" android:versionName="t"><uses-sdk android:minSdkVersion="24" android:targetSdkVersion="34"/><application/></manifest>' "$2" "$3" > "$W/$1/AndroidManifest.xml"
  "$AAPT2" link -o "$W/$1/u.apk" --manifest "$W/$1/AndroidManifest.xml" -I "$JAR"
  java -jar "$BT/lib/apksigner.jar" sign --ks "$W/$4.p12" --ks-pass pass:testpass --ks-key-alias t \
    --min-sdk-version 24 --out "$OUT/$1.apk" "$W/$1/u.apk"
  rm -f "$OUT/$1.apk.idsig"
}
mk test-a-102 org.hamdel.labels 102 a
mk test-a-100 org.hamdel.labels 100 a
mk test-b-102 org.hamdel.labels 102 b
mk other-a-102 org.example.other 102 a
ls -l "$OUT"
