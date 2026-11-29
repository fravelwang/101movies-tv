#!/bin/bash
# 101Movies TV 壳：全量构建（清 build、重编资源与 dex、签名）。
set -euo pipefail

cd "$(dirname "$0")"
SDK="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
BT="$SDK/build-tools/35.0.0"
PLATFORM="$SDK/platforms/android-35/android.jar"
OUT=build
DIST=dist
KS=keystore.jks
KS_PASS=101movies

rm -rf "$OUT" "$DIST"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link \
  -o "$OUT/app-unsigned.apk" \
  -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  --auto-add-overlay \
  --min-sdk-version 23 \
  --target-sdk-version 28

javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -classpath "$PLATFORM" \
  -d "$OUT/classes" \
  $(find src "$OUT/gen" -name '*.java')

"$BT/d8" --lib "$PLATFORM" --min-api 23 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

cp "$OUT/app-unsigned.apk" "$OUT/app.apk"
(cd "$OUT" && zip -q -j app.apk dex/classes.dex)

"$BT/zipalign" -f 4 "$OUT/app.apk" "$OUT/app-aligned.apk"

if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias movies101 -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=101Movies, OU=TV, O=fravelwang, L=CN, C=CN"
fi

"$BT/apksigner" sign \
  --ks "$KS" --ks-key-alias movies101 \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$DIST/101Movies-1.0.2-tv.apk" \
  "$OUT/app-aligned.apk"

"$BT/apksigner" verify --print-certs "$DIST/101Movies-1.0.2-tv.apk" | head -3
ls -l "$DIST/101Movies-1.0.2-tv.apk"
sha256sum "$DIST/101Movies-1.0.2-tv.apk"
echo BUILD_OK
