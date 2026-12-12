#!/bin/bash
# Builds padline.apk with the Android SDK command-line tools alone (no Gradle).
# Usage: ANDROID_SDK=~/Library/Android/sdk ./build.sh
# Needs JDK 11 or 17 on PATH: the d8 in build-tools 33 crashes on JDK 21 class files.
set -euo pipefail
cd "$(dirname "$0")"

SDK=${ANDROID_SDK:-$HOME/Library/Android/sdk}
BT=$SDK/build-tools/${BUILD_TOOLS:-33.0.0}
JAR=$SDK/platforms/${PLATFORM:-android-34}/android.jar
OUT=build

rm -rf "$OUT" && mkdir -p "$OUT/classes"
javac --release 11 -Xlint:-options -cp "$JAR" -d "$OUT/classes" $(find src -name '*.java')
"$BT/d8" --release --min-api 33 --lib "$JAR" --output "$OUT" $(find "$OUT/classes" -name '*.class')
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link --manifest AndroidManifest.xml -A assets -I "$JAR" -o "$OUT/unsigned.apk" "$OUT/res.zip"
(cd "$OUT" && zip -q unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KEY=${KEYSTORE:-$HOME/.android/padline-debug.keystore}
if [[ ! -f $KEY ]]; then
  mkdir -p "$(dirname "$KEY")"
  keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias padline \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Padline Debug" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEY" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/padline.apk" "$OUT/aligned.apk"
echo "built $OUT/padline.apk"
