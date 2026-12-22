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
VERSION_CODE=4
VERSION_NAME="0.2.2"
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

echo "== vendored Shizuku 13.1.5 (optional boost, v0.2.2) =="
# House pattern (Device Assistance v1.57.0): official
# dev.rikka.shizuku 13.1.5 AAR+POM vendored in libs-src/ (hashes in
# docs/BUILD_NOTES.md), extracted classes.jar in libs/ (local-only
# build input, gitignored). Extract on demand so a fresh clone
# builds from the vendored AARs. androidx.annotation is the
# Shizuku POM runtime dependency, compile-time only in practice.
mkdir -p libs
for a in api provider aidl shared; do
  jar="libs/shizuku-$a-13.1.5.jar"
  if [ ! -f "$jar" ]; then
    if [ ! -f "libs-src/shizuku-$a-13.1.5.aar" ]; then
      echo "MISSING vendored Shizuku artifact: libs-src/shizuku-$a-13.1.5.aar" >&2
      echo "Fetch dev.rikka.shizuku:$a:13.1.5 from Maven Central; SHA-256 in docs/BUILD_NOTES.md" >&2
      exit 1
    fi
    unzip -p "libs-src/shizuku-$a-13.1.5.aar" classes.jar > "$jar"
    echo "extracted $jar"
  fi
done
if [ ! -f libs/androidx-annotation-jvm-1.9.1.jar ]; then
  if [ ! -f libs-src/androidx.annotation-jvm-1.9.1.jar ]; then
    echo "MISSING vendored androidx.annotation jar in libs-src/" >&2; exit 1
  fi
  cp libs-src/androidx.annotation-jvm-1.9.1.jar libs/androidx-annotation-jvm-1.9.1.jar
fi
LIB_JARS="$(ls libs/*.jar)"
LIB_CP="$(echo "$LIB_JARS" | tr '\n' ':' | sed 's/:$//')"

echo "== javac =="
find src build/gen -name "*.java" > build/sources.txt
javac -source 11 -target 11 -cp "$ANDROID_JAR:$LIB_CP" -d build/classes @build/sources.txt

echo "== guard: every app class compiled non-empty =="
CLASS_COUNT="$(find build/classes/$PKG_PATH -name '*.class' | wc -l)"
if [ "$CLASS_COUNT" -lt 4 ]; then
  echo "GUARD FAIL: only $CLASS_COUNT app classes compiled" >&2; exit 1
fi
echo "app classes: $CLASS_COUNT"

echo "== d8 =="
"$BT/d8" --release --min-api 29 --lib "$ANDROID_JAR" \
  --output build/dex $(find build/classes -name "*.class") $LIB_JARS

echo "== guard: dex defines every app class + Shizuku, androidx annotation only =="
"$BT/dexdump" -f build/dex/classes.dex > build/dexdump.txt
for cls in $(cd build/classes && find $PKG_PATH -name '*.class' | sed 's#/#.#g; s#\.class$##'); do
  case "$cls" in *\$*) continue;; esac
  grep -q "Class descriptor.*L$(echo "$cls" | tr '.' '/');" build/dexdump.txt \
    || { echo "GUARD FAIL: $cls missing from dex" >&2; exit 1; }
done
for libcls in "Lrikka/shizuku/Shizuku;" "Lrikka/shizuku/ShizukuProvider;"; do
  grep -q "Class descriptor.*$libcls" build/dexdump.txt \
    || { echo "GUARD FAIL: library class $libcls missing from dex" >&2; exit 1; }
done
# AndroidX discipline (Device Assistance pattern): defined androidx
# classes are annotation only (compile-time, stripped or inert);
# app classes may reference androidx/annotation only.
if grep "Class descriptor  : 'Landroidx/" build/dexdump.txt \
     | grep -qvE "'Landroidx/annotation/"; then
  echo "GUARD FAIL: androidx class defined outside annotation" >&2; exit 1
fi
awk -v pkg="com/jonathancruzate/lastapp" '
  /^Class #[0-9]+/ {cur=""}
  /Class descriptor/ {cur=$0}
  cur ~ ("L" pkg "/") && /Landroidx\// && !/Landroidx\/annotation\// {print "app ref: "$0"  <<<  "cur; bad=1}
  END {exit bad}
' build/dexdump.txt || { echo "GUARD FAIL: app class references androidx beyond annotation" >&2; exit 1; }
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
