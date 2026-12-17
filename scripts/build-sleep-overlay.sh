#!/usr/bin/env bash
# Android 9 dynamic RRO, with a separate target for the local test fixture.
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
tools="$sdk/build-tools/34.0.0"
platform="$sdk/platforms/android-34/android.jar"
key="${NYAINK_KEYSTORE:-$HOME/.android/nyaink-debug.keystore}"
target="${1:-android}"
case "$target" in
    android)
        package=io.nyaink.sleepoverlay
        output=NyaInk-sleep.apk ;;
    io.nyaink.sleepfixture)
        package=io.nyaink.fixtureoverlay
        output=fixture-overlay.apk ;;
    *)
        echo "Usage: $0 [android|io.nyaink.sleepfixture]" >&2
        exit 2 ;;
esac
if [[ ! -f "$key" ]]; then
    echo "Run ./scripts/build.sh to create the NyaInk debug keystore first." >&2
    exit 1
fi

mkdir -p build/T1
work="$(mktemp -d "$PWD/build/T1/overlay.XXXXXXXX")"
trap 'rm -r "$work"' EXIT
mkdir -p "$work/res/drawable"
cp private/startup.png "$work/res/drawable/black_sleep.png"
"$tools/aapt2" compile --no-crunch --dir "$work/res" -o "$work/res.zip"
"$tools/aapt2" link -I "$platform" --manifest sleep-overlay/AndroidManifest.xml \
    --rename-manifest-package "$package" --rename-resources-package "$package" \
    --rename-overlay-target-package "$target" -o "$work/base.apk" "$work/res.zip"
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --out "$work/$output" "$work/aligned.apk"
"$tools/apksigner" verify "$work/$output"
mv "$work/$output" build/T1/
echo "Built and verified build/T1/$output ($target:drawable/black_sleep)"
