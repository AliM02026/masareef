#!/bin/bash
set -e
SDK=/usr/lib/android-sdk
BT=$SDK/build-tools/debian
AJ=$SDK/platforms/android-23/android.jar
ROOT=$(cd "$(dirname "$0")" && pwd)
OUT=$ROOT/build
rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/classes"
aapt package -f -m -J "$OUT/gen" -M "$ROOT/AndroidManifest.xml" -S "$ROOT/res" -I "$AJ"
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$AJ" -d "$OUT/classes" $(find "$ROOT/src" "$OUT/gen" -name '*.java')
"$BT/dx" --dex --min-sdk-version=23 --output="$OUT/classes.dex" "$OUT/classes"
aapt package -f -M "$ROOT/AndroidManifest.xml" -S "$ROOT/res" -A "$ROOT/assets" -I "$AJ" -F "$OUT/unsigned.apk"
(cd "$OUT" && aapt add -k unsigned.apk classes.dex >/dev/null)
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
apksigner sign --ks "$KEYSTORE" --ks-pass pass:"$KSPASS" --out "$OUT/Masareef.apk" "$OUT/aligned.apk"
apksigner verify --print-certs "$OUT/Masareef.apk" | head -2
ls -la "$OUT/Masareef.apk"
