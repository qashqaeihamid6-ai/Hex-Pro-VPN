# Building Hex Pro VPN

## Requirements

- JDK 17 (Temurin or equivalent)
- Android SDK: platform `android-34` (or `android-35`, see below),
  build-tools 35.0.0 (`aapt2`, `d8`, `zipalign`, `apksigner`)
- `curl`, `unzip`, `tar`, `sha256sum` for dependency fetching
- Your own signing keystore for a release APK (never committed)

## 1. Fetch dependencies

```sh
./scripts/fetch-deps.sh
```

Downloads ZXing, AndroidX WebKit, org.json (tests only), the
Aether + Psiphon cores, and AndroidLibXrayLite (Xray), each
verified against a pinned SHA-256. URLs can be overridden via
environment variables (see the script header). The script never
fetches or touches signing material.

Layout after fetching: `libs/` (zxing + androidx-webkit jars),
`tests/json.jar`, `cores/` (aether + psiphon binaries),
`xray/` (classes.jar + libgojni.so per ABI) — all git-ignored,
none of them tracked in the repo. Compiled test classes
(`tests/classes/`, `*.class`) are likewise never tracked;
`build.sh`/CI compile them into a temp dir.

The only tracked binaries are the launcher-icon PNGs under
`app/res/mipmap-xxxhdpi/` and `app/res/drawable-xxxhdpi/`:
they are project artwork, not a third-party dependency, so
fetch-deps cannot supply them and `aapt2` needs them to link
`@mipmap/ic_launcher`. Everything else in the repo is text.

## 2. Run the JVM tests

`build.sh` runs them automatically before building. Manually:

```sh
# pure-Java classes + TestMain, org.json + ZXing jars,
# android.util.Base64 stub, android.jar for keystore references
javac -encoding UTF-8 \
  -classpath "$ANDROID_JAR:tests/json.jar:libs/zxing-core-3.5.3.jar" \
  -d /tmp/test-classes <pure sources> \
  tests/stubs/android/util/Base64.java tests/TestMain.java
java -classpath "/tmp/test-classes:tests/json.jar:libs/zxing-core-3.5.3.jar:$ANDROID_JAR" TestMain
```

CI (`.github/workflows/ci.yml`) does exactly this plus a full
source compile and an `aapt2` resource link — no signing, no APK.

## 3. Build the APK

```sh
XRAY_DIR="$PWD/xray" KEYSTORE_PASS='...' ./build.sh
```

- The keystore password is read **only** from `KEYSTORE_PASS`;
  it is never hardcoded or printed. `KEYSTORE` defaults to
  `build.keystore` (git-ignored; bring your own).
- Output defaults to `~/workspace/your_files/HamidVPN-Pro-v5.2.apk`
  (`OUTPUT_APK` to override).
- Toolchain paths are overridable: `TOOLCHAIN`, `JAVA_HOME`,
  `BUILD_TOOLS`, `ANDROID_JAR`, `XRAY_DIR`, `TARGET_SDK`.
- `SKIP_TESTS=1` skips the pre-build JVM tests (not recommended).

## targetSdk

The manifest targets SDK 34 because the current toolchain ships
only the `android-34` platform jar. `build.sh` automatically
selects the `android-35` jar and `--target-sdk-version 35` when
that jar exists in the toolchain; bump `targetSdkVersion` in
`app/AndroidManifest.xml` at the same time and re-test on a real
phone (edge-to-edge / FGS behaviour changes at 35).

## Licensing

See `assets/licenses/THIRD-PARTY-NOTICES.txt`. Note the open
owner decision there: the project source is MIT, but the APK
bundles AGPL-3.0 (Aether) and GPL-3.0 (Psiphon) binaries.
