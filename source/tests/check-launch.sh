#!/usr/bin/env bash
# Build the launch regression against an exported public source; use a disposable emulator only.
set -euo pipefail
: "${1:?Pass an exported public source directory}"
: "${2:?Pass a disposable emulator serial}"
case "$2" in emulator-*) ;; *) echo 'Emulator required' >&2; exit 2;; esac
src="$(cd "$1" && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}"
JDK="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export JAVA_HOME="$JDK"
bt="$SDK/build-tools/36.1.0"; android="$SDK/platforms/android-36/android.jar"; adb="$SDK/platform-tools/adb"
out="$(mktemp -d)"; trap 'rm -rf "$out"' EXIT
mkdir "$out/classes" "$out/dex"
"$bt/aapt2" link -o "$out/test.apk" -I "$android" --manifest "$src/tests/AndroidManifest.xml"
"$JDK/bin/javac" -source 11 -target 11 -classpath "$android:$src/build/classes" -d "$out/classes" "$src/tests/LaunchMotionCheck.java"
"$JDK/bin/jar" cf "$out/test.jar" -C "$out/classes" .
"$bt/d8" --lib "$android" --classpath "$src/build/classes.jar" --output "$out/dex" "$out/test.jar"
(cd "$out/dex" && zip -q "$out/test.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/test.apk" "$out/aligned.apk"
"$bt/apksigner" sign --ks "$src/build/debug.keystore" --ks-pass pass:android --out "$out/signed.apk" "$out/aligned.apk"
"$adb" -s "$2" install --no-incremental -r "$src/build/Glint.apk"
"$adb" -s "$2" install --no-incremental -r "$out/signed.apk"
result="$("$adb" -s "$2" shell am instrument -w dev.glint.launcher.tests/dev.glint.launcher.LaunchMotionCheck)"
echo "$result"; [[ "$result" == *"result=passed"* ]] || exit 1
