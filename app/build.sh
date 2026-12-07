#!/bin/bash
# Build Last App (framework-only Android app, NO AndroidX) with the house
# raw toolchain lane, mirroring Multitasking View / Paper Texture:
# aapt2 + javac + d8 + zipalign + apksigner, signed with the family cert.
# Toolchain: meta-muse-widget tools/sdk (build-tools 35.0.0, platform
# android-35) + Temurin JDK 21 (local-rea tools).
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-$HOME/workspace/meta-muse-widget/tools/sdk}"
export JAVA_HOME="$HOME/workspace/custom-skills/local-rea/tools/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
# Family signing cert (the Muse Phone Bridge keystore), used read-only;
# the keystore itself is never copied into this project or committed.
KS="${FAMILY_KS:-$HOME/workspace/muse-device-assistance/app/keystore/musephonebridge.keystore}"
KS_PASS_FILE="${FAMILY_KS_PASS_FILE:-$HOME/workspace/muse-device-assistance/app/keystore/keystore-password.txt}"
KS_ALIAS="musephonebridge"
VERSION_CODE=2
VERSION_NAME="0.2.0"
PKG_PATH="com/jonathancruzate/lastapp"

[ -f "$KS" ] || { echo "MISSING family keystore: $KS" >&2; exit 1; }
PASS="$(cat "$KS_PASS_FILE")"

rm -rf build
mkdir -p build/gen build/classes build/dex

echo "== aapt2 compile + link =="
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java build/gen \
  --min-sdk-version 29 --target-sdk-version 35 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  build/res.zip

echo "== javac =="
find src build/gen -name "*.java" > build/sources.txt
javac -source 11 -target 11 -cp "$ANDROID_JAR" -d build/classes @build/sources.txt

echo "== guard: every app class compiled non-empty =="
CLASS_COUNT="$(find build/classes/$PKG_PATH -name '*.class' | wc -l)"
if [ "$CLASS_COUNT" -lt 4 ]; then
  echo "GUARD FAIL: only $CLASS_COUNT app classes compiled" >&2; exit 1
fi
echo "app classes: $CLASS_COUNT"

echo "== d8 =="
"$BT/d8" --release --min-api 29 --lib "$ANDROID_JAR" \
  --output build/dex $(find build/classes -name "*.class")

echo "== guard: dex defines every app class, references no androidx =="
"$BT/dexdump" -f build/dex/classes.dex > build/dexdump.txt
for cls in $(cd build/classes && find $PKG_PATH -name '*.class' | sed 's#/#.#g; s#\.class$##'); do
  case "$cls" in *\$*) continue;; esac
  grep -q "Class descriptor.*L$(echo "$cls" | tr '.' '/');" build/dexdump.txt \
    || { echo "GUARD FAIL: $cls missing from dex" >&2; exit 1; }
done
if grep -q "Landroidx/" build/dexdump.txt; then
  echo "GUARD FAIL: androidx reference in dex" >&2; exit 1
fi
echo "dex guards passed"

echo "== package =="
cp build/unsigned.apk build/staged.apk
(cd build/dex && zip -q ../staged.apk classes.dex)
"$BT/zipalign" -f 4 build/staged.apk build/aligned.apk

echo "== sign (family cert) =="
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --ks-key-alias "$KS_ALIAS" \
  --out "Last-App-$VERSION_NAME.apk" build/aligned.apk
"$BT/apksigner" verify --print-certs "Last-App-$VERSION_NAME.apk" | head -4

echo "== badging =="
"$BT/aapt" dump badging "Last-App-$VERSION_NAME.apk" | grep -E "^package:|^sdkVersion|^targetSdkVersion|^uses-permission|^application-label:" || true
ls -la "Last-App-$VERSION_NAME.apk"
sha256sum "Last-App-$VERSION_NAME.apk"
