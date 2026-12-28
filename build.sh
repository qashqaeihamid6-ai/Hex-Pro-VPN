#!/bin/bash
# Hamid VPN Pro build: Xray (AndroidLibXrayLite) + Aether core (official
# Android release binary, checksum-verified) bundled as libaether.so.
set -eux
cd "$(dirname "$0")"
TOOLCHAIN="$PWD/../vpn-app/toolchain"
export JAVA_HOME="$TOOLCHAIN/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$PWD/../vpn-app-xray/android-sdk/build-tools/35.0.0"
ANDROID_JAR="$TOOLCHAIN/android-sdk/platforms/android-34/android.jar"
XRAY="$PWD/../vpn-app-xray/xray"
rm -rf build && mkdir -p build/compiled-res build/classes build/dex
"$BT/aapt2" compile --dir app/res -o build/compiled-res/res.zip
"$BT/aapt2" link -I "$ANDROID_JAR" --manifest app/AndroidManifest.xml \
  -A assets \
  -o build/base.apk build/compiled-res/res.zip \
  --min-sdk-version 24 --target-sdk-version 34
# ZXing core 3.5.3 (Apache-2.0, Maven Central, sha1 verified) for QR decode.
javac -encoding UTF-8 -source 1.8 -target 1.8 \
  -classpath "$ANDROID_JAR":$XRAY/classes.jar:libs/zxing-core-3.5.3.jar \
  -d build/classes $(find app/src -name '*.java')
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output build/dex \
  $(find build/classes -name '*.class') $XRAY/classes.jar libs/zxing-core-3.5.3.jar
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
mkdir -p "$HOME/workspace/your_files"
# Same keystore as v1 so this installs as an upgrade over HamidXrayVPN.
"$BT/apksigner" sign --ks build.keystore --ks-pass pass:$KEYSTORE_PASS \
  --key-pass pass:$KEYSTORE_PASS \
  --out "$HOME/workspace/your_files/HamidVPN-Pro-v2.9.2.apk" build/aligned.apk
"$BT/apksigner" verify --verbose "$HOME/workspace/your_files/HamidVPN-Pro-v2.9.2.apk"
"$BT/aapt2" dump badging "$HOME/workspace/your_files/HamidVPN-Pro-v2.9.2.apk" | head -8
ls -lh "$HOME/workspace/your_files/HamidVPN-Pro-v2.9.2.apk"
echo BUILD_DONE
