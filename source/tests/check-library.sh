#!/usr/bin/env bash
# Installs the matching instrumentation package on an explicitly selected test emulator.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${1:?Pass a disposable emulator serial, for example emulator-5554}"
case "$1" in emulator-*) ;; *) echo "This launcher check runs on an emulator." >&2; exit 2;; esac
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
"$JDK/bin/javac" -source 11 -target 11 -classpath "$android:build/classes" -d "$out/classes" tests/LibraryMotionCheck.java tests/HomeHistoryCheck.java tests/DockIconCheck.java tests/DockDragCheck.java tests/StackResizeCheck.java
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
result="$("$adb" -s "$1" shell am instrument -w dev.glint.launcher.tests/dev.glint.launcher.LibraryMotionCheck)"
echo "$result"
[[ "$result" == *"result=passed"* ]]

recovery="$("$adb" -s "$1" shell am instrument -w dev.glint.launcher.tests/dev.glint.launcher.HomeHistoryCheck)"
echo "$recovery"
[[ "$recovery" == *"result=passed"* ]]
