#!/usr/bin/env bash
# Run against an exported public candidate on a disposable emulator only.
set -euo pipefail
: "${1:?Pass the exported kit source directory}"
: "${2:?Pass a disposable emulator serial}"
case "$2" in emulator-*) ;; *) echo 'Emulator required' >&2; exit 2;; esac
src="$(cd "$1" && pwd)"
fixture="$(cd "$(dirname "$0")/icon-pack" && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}"
JDK="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export JAVA_HOME="$JDK"
bt="$SDK/build-tools/36.1.0"; android="$SDK/platforms/android-36/android.jar"; adb="$SDK/platform-tools/adb"
out="$(mktemp -d)"; trap 'rm -rf "$out"' EXIT
mkdir "$out/classes" "$out/dex"
"$bt/aapt2" compile --dir "$fixture/res" -o "$out/fixture.zip"
"$bt/aapt2" link -o "$out/fixture.apk" -I "$android" --manifest "$fixture/AndroidManifest.xml" "$out/fixture.zip"
"$bt/zipalign" -f 4 "$out/fixture.apk" "$out/fixture-aligned.apk"
"$bt/apksigner" sign --ks "$src/build/debug.keystore" --ks-pass pass:android --out "$out/fixture-signed.apk" "$out/fixture-aligned.apk"
"$bt/aapt2" link -o "$out/test.apk" -I "$android" --manifest "$src/tests/AndroidManifest.xml"
"$JDK/bin/javac" -source 11 -target 11 -classpath "$android:$src/build/classes" -d "$out/classes" "$src/tests/DockIconCheck.java" "$src/tests/DockDragCheck.java" "$src/tests/StackResizeCheck.java"
"$JDK/bin/jar" cf "$out/test.jar" -C "$out/classes" .
"$bt/d8" --lib "$android" --classpath "$src/build/classes.jar" --output "$out/dex" "$out/test.jar"
(cd "$out/dex" && zip -q "$out/test.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/test.apk" "$out/aligned.apk"
"$bt/apksigner" sign --ks "$src/build/debug.keystore" --ks-pass pass:android --out "$out/signed.apk" "$out/aligned.apk"
"$adb" -s "$2" install --no-incremental -r "$src/build/Glint.apk"
"$adb" -s "$2" install --no-incremental -r "$out/fixture-signed.apk"
"$adb" -s "$2" install --no-incremental -r "$out/signed.apk"
result="$("$adb" -s "$2" shell am instrument -w dev.glint.launcher.tests/dev.glint.launcher.DockIconCheck)"
echo "$result"; [[ "$result" == *"result=passed"* ]] || exit 1
"$adb" -s "$2" shell am force-stop dev.glint.launcher
result="$("$adb" -s "$2" shell am instrument -w -e phase restart dev.glint.launcher.tests/dev.glint.launcher.DockIconCheck)"
echo "$result"; [[ "$result" == *"result=passed"* ]] || exit 1

result="$("$adb" -s "$2" shell am instrument -w dev.glint.launcher.tests/dev.glint.launcher.DockDragCheck)"
echo "$result"; [[ "$result" == *"result=passed"* ]] || exit 1

result="$("$adb" -s "$2" shell am instrument -w dev.glint.launcher.tests/dev.glint.launcher.StackResizeCheck)"
echo "$result"; [[ "$result" == *"result=passed"* ]] || exit 1
