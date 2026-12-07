#!/usr/bin/env bash
set -euo pipefail
SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
TOOLS="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
OUT="$ROOT/app/build/outputs/apk/debug"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$OUT" "$WORK/classes" "$WORK/dex" "$WORK/tests"
for tool in aapt2 d8 zipalign apksigner; do test -x "$TOOLS/$tool"; done
test -f "$ANDROID_JAR"
echo "::group::DSP regression tests"
javac --release 8 -d "$WORK/tests" app/src/main/java/com/nexdrum/musicalworld/SpectralGate.java ci/SpectralGateChecks.java
java -cp "$WORK/tests" com.nexdrum.musicalworld.SpectralGateChecks
javac --release 8 -d "$WORK/tests" app/src/main/java/com/nexdrum/musicalworld/PlaylistOrder.java ci/PlaylistChecks.java
java -cp "$WORK/tests" com.nexdrum.musicalworld.PlaylistChecks
echo "::endgroup::"
echo "::group::Compile Android sources"
mapfile -t SOURCES < <(find app/src/main/java -name '*.java' -type f | sort)
javac -encoding UTF-8 --release 8 -classpath "$ANDROID_JAR" -d "$WORK/classes" "${SOURCES[@]}"
jar cf "$WORK/classes.jar" -C "$WORK/classes" .
"$TOOLS/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$WORK/dex" "$WORK/classes.jar"
echo "::endgroup::"
echo "::group::Package and sign APK"
# The Gradle namespace normally supplies the manifest package; supply it here instead.
sed 's/<manifest /<manifest package="com.nexdrum.musicalworld" /' app/src/main/AndroidManifest.xml > "$WORK/AndroidManifest.xml"
"$TOOLS/aapt2" compile --dir app/src/main/res -o "$WORK/resources.zip"
"$TOOLS/aapt2" link -I "$ANDROID_JAR" --auto-add-overlay -R "$WORK/resources.zip" --manifest "$WORK/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --version-code 7 --version-name 0.1.6 -o "$WORK/unsigned.apk"
zip -j "$WORK/unsigned.apk" "$WORK/dex/"*.dex
"$TOOLS/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
KEY="${DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
mkdir -p "$(dirname "$KEY")"
if [[ ! -f "$KEY" ]]; then
  keytool -genkeypair -keystore "$KEY" -storetype JKS -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" -noprompt
fi
"$TOOLS/apksigner" sign --ks "$KEY" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out "$OUT/app-debug.apk" "$WORK/aligned.apk"
"$TOOLS/apksigner" verify --verbose "$OUT/app-debug.apk"
"$TOOLS/zipalign" -c 4 "$OUT/app-debug.apk"
"$TOOLS/aapt2" dump badging "$OUT/app-debug.apk"
echo "::endgroup::"
echo "APK: $OUT/app-debug.apk"
