#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
JDK="${JAVA_HOME:-}"
if [[ -z "$JDK" && -d '/Applications/Android Studio.app/Contents/jbr/Contents/Home' ]]; then
  JDK='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
fi
: "${JDK:?Set JAVA_HOME to your JDK directory}"
export JAVA_HOME="$JDK"
BT="$SDK/build-tools/36.1.0"
ANDROID="$SDK/platforms/android-36/android.jar"
# Deleted Java classes must disappear from the next in-place install.
rm -rf build/classes build/dex build/generated
mkdir -p build/classes build/dex build/generated
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$ANDROID" --manifest AndroidManifest.xml --java build/generated -A assets build/res.zip
"$JDK/bin/javac" -source 11 -target 11 -classpath "${ANDROID}:libs/*" -d build/classes java/dev/glint/launcher/*.java build/generated/dev/glint/launcher/R.java
"$JDK/bin/jar" cf build/classes.jar -C build/classes .
JAVA_HOME="$JDK" "$BT/d8" --release --lib "$ANDROID" --output build/dex build/classes.jar libs/*.jar
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes*.dex)
python3 - <<'RESOURCES'
from pathlib import Path
from zipfile import ZipFile
with ZipFile('build/unsigned.apk','a') as target:
 seen=set(target.namelist())
 for path in Path('libs').glob('*.jar'):
  with ZipFile(path) as source:
   for name in source.namelist():
    if name.endswith('/') or name.endswith('.class') or name=='META-INF/MANIFEST.MF':continue
    if name.startswith('META-INF/') and ('LICENSE' in name or 'NOTICE' in name):
     target.writestr('assets/licenses/'+path.stem+'/'+name.split('/')[-1],source.read(name))
    if name not in seen:
     target.writestr(name,source.read(name));seen.add(name)
RESOURCES
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [[ -n "${GLINT_KEYSTORE:-}" ]]; then
  : "${GLINT_SIGNING_PASSWORD:?Supply the keystore password via the environment}"
else
  GLINT_KEYSTORE=build/debug.keystore
  export GLINT_SIGNING_PASSWORD=android
  if [[ ! -f "$GLINT_KEYSTORE" ]]; then
    "$JDK/bin/keytool" -genkeypair -keystore "$GLINT_KEYSTORE" -alias debug -storepass:env GLINT_SIGNING_PASSWORD -keypass:env GLINT_SIGNING_PASSWORD -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Local Android Development'
  fi
fi
"$BT/apksigner" sign --ks "$GLINT_KEYSTORE" --ks-pass env:GLINT_SIGNING_PASSWORD --out build/Glint.apk build/aligned.apk
"$BT/apksigner" verify --print-certs build/Glint.apk
