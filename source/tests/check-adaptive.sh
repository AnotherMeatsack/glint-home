#!/usr/bin/env bash
# Glint 1.5 adaptive checks: resizes, rotation, recreation, folds (AdaptiveCheck) and the Layout & motion sheet with
# edit-bar Undo (AppearanceCheck). Disposable emulators only: AdaptiveCheck resizes the display and sets a forced fold,
# then restores both.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${1:?Pass a disposable emulator serial, for example emulator-5554}"
case "$1" in emulator-*) ;; *) echo "These launcher checks run on an emulator." >&2; exit 2;; esac
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
JDK="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export JAVA_HOME="$JDK"
bt="$SDK/build-tools/36.1.0"
android="$SDK/platforms/android-36/android.jar"
adb="$SDK/platform-tools/adb"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
mkdir "$out/classes" "$out/dex"
"$bt/aapt2" link -o "$out/test.apk" -I "$android" --manifest tests/AndroidManifest.xml
"$JDK/bin/javac" -source 11 -target 11 -classpath "$android:build/classes" -d "$out/classes" tests/AdaptiveCheck.java tests/AppearanceCheck.java
"$JDK/bin/jar" cf "$out/test.jar" -C "$out/classes" .
"$bt/d8" --lib "$android" --classpath build/classes.jar --output "$out/dex" "$out/test.jar"
(cd "$out/dex" && zip -q "$out/test.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/test.apk" "$out/aligned.apk"
if [[ -z "${GLINT_KEYSTORE:-}" ]]; then
  GLINT_KEYSTORE=build/debug.keystore
  export GLINT_SIGNING_PASSWORD=android
fi
"$bt/apksigner" sign --ks "$GLINT_KEYSTORE" --ks-pass env:GLINT_SIGNING_PASSWORD --out "$out/signed.apk" "$out/aligned.apk"
"$adb" -s "$1" install --no-incremental -r build/Glint.apk
"$adb" -s "$1" install --no-incremental -r "$out/signed.apk"
for check in AdaptiveCheck AppearanceCheck; do
  result="$("$adb" -s "$1" shell am instrument -w "dev.glint.launcher.tests/dev.glint.launcher.$check")"
  echo "$result"
  [[ "$result" == *"result=passed"* ]]
done
