#!/bin/bash
# Builds LiveView without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# ./build.sh            build liveview.apk
# ./build.sh install    build, install over USB (adb install -r) and launch
set -e
cd "$(dirname "$0")"
export JAVA_HOME=/opt/homebrew/opt/openjdk@17; export PATH=$JAVA_HOME/bin:$PATH
SDK=$HOME/Library/Android/sdk; BT=$SDK/build-tools/34.0.0; AJ=$SDK/platforms/android-34/android.jar
# Signing key: you supply it. Nothing is stored in this repo.
#   export RIG_KEYSTORE=/path/to/your.keystore
#   export RIG_KEYSTORE_PASS=<your password>
# To make a throwaway debug key (key alias: liveview):
#   keytool -genkeypair -keystore "$RIG_KEYSTORE" -storepass "$RIG_KEYSTORE_PASS" -keypass "$RIG_KEYSTORE_PASS" -alias liveview -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=LiveView debug"
if [ -z "${RIG_KEYSTORE:-}" ] || [ -z "${RIG_KEYSTORE_PASS:-}" ]; then
  echo "build.sh: set RIG_KEYSTORE (path to a keystore) and RIG_KEYSTORE_PASS (its password) first. See the comment at the top of the signing section in this script." >&2
  exit 1
fi
[ -f "$RIG_KEYSTORE" ] || { echo "build.sh: RIG_KEYSTORE does not point to a file: $RIG_KEYSTORE" >&2; exit 1; }
KS=$RIG_KEYSTORE
rm -rf build/apk && mkdir -p build/apk/classes build/apk/dex
VER=$(date +%s)
$BT/aapt2 compile --dir res -o build/apk/res.zip
$BT/aapt2 link -o build/apk/base.apk -I $AJ --manifest AndroidManifest.xml build/apk/res.zip \
  --min-sdk-version 29 --target-sdk-version 34 --version-code $VER --version-name "1.$VER" --replace-version
javac -nowarn -Xlint:none -source 8 -target 8 -bootclasspath $AJ:$BT/core-lambda-stubs.jar -classpath $AJ -d build/apk/classes $(find src -name '*.java') 2>&1 \
  | grep -v "bootstrap classpath\|^warning: \[options\]\|^Note:\|^1 warning\|^[0-9]* warnings" || true
[ -f build/apk/classes/com/adi/liveview/MainActivity.class ] || { echo "javac failed"; exit 1; }
$BT/d8 --min-api 29 --lib $AJ --output build/apk/dex $(find build/apk/classes -name '*.class')
cp build/apk/base.apk build/apk/unsigned.apk && (cd build/apk/dex && zip -q ../unsigned.apk classes.dex)
$BT/zipalign -f 4 build/apk/unsigned.apk build/apk/aligned.apk
$BT/apksigner sign --ks "$KS" --ks-pass env:RIG_KEYSTORE_PASS --key-pass env:RIG_KEYSTORE_PASS --out liveview.apk build/apk/aligned.apk
rm -f liveview.apk.idsig
ls -la liveview.apk
if [ "$1" = "install" ]; then
  adb install -r liveview.apk
  adb shell am start -n com.adi.liveview/.MainActivity
fi
