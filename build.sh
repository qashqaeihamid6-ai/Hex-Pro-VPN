#!/bin/bash
# Hamid VPN Pro build: Xray (AndroidLibXrayLite) + Aether core (official
# Android release binary, checksum-verified) bundled as libaether.so.
#
# Signing: the keystore password is read ONLY from the KEYSTORE_PASS
# environment variable. It is never hardcoded and never printed.
#   KEYSTORE_PASS='...' ./build.sh
# No shell command tracing is used anywhere in this script, so the
# signing command and its environment cannot leak into build logs.
#
# Toolchain paths can be overridden via the environment; the defaults
# below are the previous hardcoded locations:
#   TOOLCHAIN    (default: ../vpn-app/toolchain)
#   JAVA_HOME    (default: $TOOLCHAIN/jdk)
#   BUILD_TOOLS  (default: ../vpn-app-xray/android-sdk/build-tools/35.0.0)
#   ANDROID_JAR  (default: $TOOLCHAIN/android-sdk/platforms/android-34/android.jar)
#   XRAY_DIR     (default: ../vpn-app-xray/xray)
#   KEYSTORE     (default: build.keystore)
#   OUTPUT_APK   (default: ~/workspace/your_files/HamidVPN-Pro-v3.3.apk)
set -e
cd "$(dirname "$0")"

if [ -z "${KEYSTORE_PASS:-}" ]; then
  echo "ERROR: KEYSTORE_PASS is not set." >&2
  echo "Set it in the environment before building, e.g.:" >&2
  echo "  KEYSTORE_PASS='...' ./build.sh" >&2
  echo "The password is intentionally not stored in this script." >&2
  exit 1
fi

TOOLCHAIN="${TOOLCHAIN:-$PWD/../vpn-app/toolchain}"
export JAVA_HOME="${JAVA_HOME:-$TOOLCHAIN/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="${BUILD_TOOLS:-${BT:-$PWD/../vpn-app-xray/android-sdk/build-tools/35.0.0}}"
ANDROID_JAR="${ANDROID_JAR:-$TOOLCHAIN/android-sdk/platforms/android-34/android.jar}"
XRAY="${XRAY_DIR:-${XRAY:-$PWD/../vpn-app-xray/xray}}"
KEYSTORE="${KEYSTORE:-build.keystore}"
OUTPUT_APK="${OUTPUT_APK:-$HOME/workspace/your_files/HamidVPN-Pro-v3.3.apk}"

rm -rf build && mkdir -p build/compiled-res build/classes build/dex
"$BT/aapt2" compile --dir app/res -o build/compiled-res/res.zip
"$BT/aapt2" link -I "$ANDROID_JAR" --manifest app/AndroidManifest.xml \
  -A assets \
  -o build/base.apk build/compiled-res/res.zip \
  --min-sdk-version 24 --target-sdk-version 34
# ZXing core 3.5.3 (Apache-2.0, Maven Central, sha1 verified) for QR decode.
javac -encoding UTF-8 -source 1.8 -target 1.8 \
  -classpath "$ANDROID_JAR:$XRAY/classes.jar:libs/zxing-core-3.5.3.jar" \
  -d build/classes $(find app/src -name '*.java')
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output build/dex \
  $(find build/classes -name '*.class') "$XRAY/classes.jar" libs/zxing-core-3.5.3.jar
cd build
zip -q base.apk -j dex/classes.dex
mkdir -p lib/arm64-v8a lib/armeabi-v7a
cp "$XRAY/jni/arm64-v8a/libgojni.so" lib/arm64-v8a/
cp "$XRAY/jni/armeabi-v7a/libgojni.so" lib/armeabi-v7a/
# Aether core v2.5.0 official Android binaries (sha256 verified at download).
cp ../cores/arm64/aether lib/arm64-v8a/libaether.so
cp ../cores/armv7/aether lib/armeabi-v7a/libaether.so
# Psiphon tunnel core from the same official Aether release tarballs
# (pt/psiphon-tunnel-core), bundled as libpsiphon.so in nativeLibraryDir
# where the Aether core looks for it via --native-lib-dir.
cp ../cores/arm64/pt/psiphon-tunnel-core lib/arm64-v8a/libpsiphon.so
cp ../cores/armv7/pt/psiphon-tunnel-core lib/armeabi-v7a/libpsiphon.so
chmod +x lib/arm64-v8a/libaether.so lib/armeabi-v7a/libaether.so \
  lib/arm64-v8a/libpsiphon.so lib/armeabi-v7a/libpsiphon.so
zip -q -r base.apk lib
cd ..
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
mkdir -p "$(dirname "$OUTPUT_APK")"
# Same keystore as v1 so this installs as an upgrade over HamidXrayVPN.
# Password comes from the environment only (env:), never from argv text
# written in this script, and is never echoed.
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASS \
  --key-pass env:KEYSTORE_PASS \
  --out "$OUTPUT_APK" build/aligned.apk
"$BT/apksigner" verify --verbose "$OUTPUT_APK"
"$BT/aapt2" dump badging "$OUTPUT_APK" | head -8
ls -lh "$OUTPUT_APK"
echo BUILD_DONE
