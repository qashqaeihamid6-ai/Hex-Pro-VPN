#!/bin/bash
# Fetch Hex Pro VPN third-party dependencies with SHA-256 pinning.
#
# Downloads into: libs/ (zxing, androidx-webkit), tests/ (json),
# cores/ (aether + psiphon), xray/ (AndroidLibXrayLite classes +
# native libs). Every artifact is verified against the pinned
# hash below; a mismatch aborts. NEVER fetches or touches any
# keystore/signing material.
#
# URLs can be overridden via the environment (mirrors/offline):
#   ZXING_URL JSON_URL WEBKIT_AAR_URL AETHER_ARM64_URL
#   AETHER_ARMV7_URL XRAY_AAR_URL
# Note: the Xray AAR URL follows the AndroidLibXrayLite release
# naming; if upstream renames the asset, set XRAY_AAR_URL. The
# pinned hashes are of the exact files this project builds with,
# so a different upstream build will (correctly) fail verification.
set -e
cd "$(dirname "$0")/.."

ZXING_URL="${ZXING_URL:-https://repo1.maven.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar}"
ZXING_SHA256="8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82"
JSON_URL="${JSON_URL:-https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar}"
JSON_SHA256="3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"
WEBKIT_AAR_URL="${WEBKIT_AAR_URL:-https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.11.0/webkit-1.11.0.aar}"
WEBKIT_AAR_SHA256="4801af58afed7f7f88f5a0216d3f8cafb00473475eba44974e48f957179dd110"
WEBKIT_CLASSES_SHA256="55ac4fac6536994d8013be0cfa7460aba584ca63392039b3b8a33263c90ab015"
AETHER_ARM64_URL="${AETHER_ARM64_URL:-https://github.com/CluvexStudio/Aether/releases/download/v2.5.0/aether-android-arm64.tar.gz}"
AETHER_ARM64_SHA256="24e5ada7cab528da4c876c6686c3b67f3500a70e4a146139f18a620800c12c5f"
AETHER_ARMV7_URL="${AETHER_ARMV7_URL:-https://github.com/CluvexStudio/Aether/releases/download/v2.5.0/aether-android-armv7.tar.gz}"
AETHER_ARMV7_SHA256="15b30531c8357da2181f693cd4d5cc99f17db03b1b8c0f1f3493b41e73ea4581"
AETHER_BIN_ARM64_SHA256="116ba398d5fd83fd95732293a233ba5a5c25753620f1678ccbd096501cef72a1"
AETHER_BIN_ARMV7_SHA256="5848b79c6a691f088cd09989031ea5dce1108ab35f40ac6085d7ecbfe32530a6"
PSIPHON_ARM64_SHA256="b6921388b87109837f2ee60504de6854259ae4276a085e4922f300e15e20ebcc"
PSIPHON_ARMV7_SHA256="970015b85c363127e8b8380f8311847571837e188b3a82844fa28dc864598045"
XRAY_AAR_URL="${XRAY_AAR_URL:-https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.22/libv2ray.aar}"
XRAY_AAR_SHA256="6dd2e2a0d7a07713790b96109020667594db920153c5a0e924a7dbfa166330e0"
XRAY_CLASSES_SHA256="ea6b97b3c20b91072eab892f7a3a5928c5f199f903691398d12a0463b29292fe"
XRAY_LIB_ARM64_SHA256="d3e27624033ead9b45fb597565735050310a0d01c1c27d771549e62e3ba14d86"
XRAY_LIB_ARMV7_SHA256="09db642555085deda72d0ed2b611608bd523417c02b2f5978fae41db1a230887"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

fetch() { # url dest sha256
  echo "Fetching $1"
  curl -fsSL -o "$2" "$1"
  echo "$3  $2" | sha256sum -c - >/dev/null
  echo "  sha256 OK: $2"
}
check() { # file sha256
  echo "$2  $1" | sha256sum -c - >/dev/null
  echo "  sha256 OK: $1"
}

mkdir -p libs tests cores/arm64/pt cores/armv7/pt \
  xray/jni/arm64-v8a xray/jni/armeabi-v7a

fetch "$ZXING_URL" libs/zxing-core-3.5.3.jar "$ZXING_SHA256"
fetch "$JSON_URL" tests/json.jar "$JSON_SHA256"

fetch "$WEBKIT_AAR_URL" "$TMP/webkit.aar" "$WEBKIT_AAR_SHA256"
unzip -p "$TMP/webkit.aar" classes.jar > libs/androidx-webkit-1.11.0.jar
check libs/androidx-webkit-1.11.0.jar "$WEBKIT_CLASSES_SHA256"

fetch "$AETHER_ARM64_URL" "$TMP/aether-arm64.tar.gz" "$AETHER_ARM64_SHA256"
tar -xzf "$TMP/aether-arm64.tar.gz" -C "$TMP" 
# Tarball layout: aether binary + pt/psiphon-tunnel-core (+LICENSES)
cp "$TMP/aether" cores/arm64/aether 2>/dev/null || \
  cp "$(find "$TMP" -maxdepth 2 -name aether -type f | head -1)" cores/arm64/aether
cp "$TMP/pt/psiphon-tunnel-core" cores/arm64/pt/psiphon-tunnel-core 2>/dev/null || \
  cp "$(find "$TMP" -name psiphon-tunnel-core -type f | head -1)" \
     cores/arm64/pt/psiphon-tunnel-core
check cores/arm64/aether "$AETHER_BIN_ARM64_SHA256"
check cores/arm64/pt/psiphon-tunnel-core "$PSIPHON_ARM64_SHA256"
rm -rf "$TMP/aether" "$TMP/pt"

fetch "$AETHER_ARMV7_URL" "$TMP/aether-armv7.tar.gz" "$AETHER_ARMV7_SHA256"
tar -xzf "$TMP/aether-armv7.tar.gz" -C "$TMP"
cp "$TMP/aether" cores/armv7/aether 2>/dev/null || \
  cp "$(find "$TMP" -maxdepth 2 -name aether -type f | head -1)" cores/armv7/aether
cp "$TMP/pt/psiphon-tunnel-core" cores/armv7/pt/psiphon-tunnel-core 2>/dev/null || \
  cp "$(find "$TMP" -name psiphon-tunnel-core -type f | head -1)" \
     cores/armv7/pt/psiphon-tunnel-core
check cores/armv7/aether "$AETHER_BIN_ARMV7_SHA256"
check cores/armv7/pt/psiphon-tunnel-core "$PSIPHON_ARMV7_SHA256"

fetch "$XRAY_AAR_URL" "$TMP/libv2ray.aar" "$XRAY_AAR_SHA256"
unzip -p "$TMP/libv2ray.aar" classes.jar > xray/classes.jar
unzip -p "$TMP/libv2ray.aar" jni/arm64-v8a/libgojni.so \
  > xray/jni/arm64-v8a/libgojni.so
unzip -p "$TMP/libv2ray.aar" jni/armeabi-v7a/libgojni.so \
  > xray/jni/armeabi-v7a/libgojni.so
check xray/classes.jar "$XRAY_CLASSES_SHA256"
check xray/jni/arm64-v8a/libgojni.so "$XRAY_LIB_ARM64_SHA256"
check xray/jni/armeabi-v7a/libgojni.so "$XRAY_LIB_ARMV7_SHA256"

chmod +x cores/arm64/aether cores/armv7/aether \
  cores/arm64/pt/psiphon-tunnel-core cores/armv7/pt/psiphon-tunnel-core
echo "All dependencies fetched and verified."
echo "Build with: XRAY_DIR=\$PWD/xray KEYSTORE_PASS='...' ./build.sh"
