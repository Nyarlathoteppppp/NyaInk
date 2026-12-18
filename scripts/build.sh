#!/usr/bin/env bash
# Standalone SDK build, no Maven / Gradle downloads.
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
tools="$sdk/build-tools/34.0.0"
platform="$sdk/platforms/android-34/android.jar"
if [[ ! -f "$platform" || ! -x "$tools/d8" ]]; then
    echo "Set ANDROID_HOME to an SDK with platforms;android-34 and build-tools;34.0.0" >&2
    exit 1
fi
mkdir -p build
work="$(mktemp -d "$PWD/build/compile.XXXXXXXX")"
trap 'rm -r "$work"' EXIT
src=app/src/main
mkdir "$work/assets"
for asset in startup.png mascot.png owner.txt; do
    if [[ -f "private/$asset" ]]; then
        cp "private/$asset" "$work/assets/"
    fi
done
"$tools/aapt2" compile --dir "$src/res" -o "$work/res.zip"
"$tools/aapt2" link -I "$platform" -A "$work/assets" --manifest "$src/AndroidManifest.xml" --java "$work/gen" -o "$work/base.apk" "$work/res.zip"
mkdir "$work/classes"
find "$src/java" "$work/gen" -name '*.java' -print0 | xargs -0 javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$platform:$tools/core-lambda-stubs.jar" -d "$work/classes"
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 26 --lib "$platform" --output "$work" "$work/classes.jar"
(cd "$work" && zip -q -0 base.apk classes.dex)
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
key="${NYAINK_KEYSTORE:-$HOME/.android/nyaink-debug.keystore}"
if [[ ! -f "$key" ]]; then
    mkdir -p "$(dirname "$key")"
    keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias androiddebugkey -dname 'CN=NyaInk Debug' -keyalg RSA -keysize 2048 -validity 10000
fi
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --out "$work/NyaInk-debug.apk" "$work/aligned.apk"
"$tools/apksigner" verify "$work/NyaInk-debug.apk"
mv "$work/NyaInk-debug.apk" build/
echo "Built and verified build/NyaInk-debug.apk"
