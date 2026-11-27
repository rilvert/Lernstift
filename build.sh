#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")"

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$sdk" ]]; then
    echo "Set ANDROID_SDK_ROOT to an Android SDK with platform 34 and build-tools 34.0.0." >&2
    exit 1
fi
tools="$sdk/build-tools/34.0.0"
platform="$sdk/platforms/android-34/android.jar"
java_bin="${JAVA_HOME:+$JAVA_HOME/bin/}"
export PATH="${java_bin:+$java_bin:}$PATH"

mkdir -p .build
work_dir="$(mktemp -d .build/package.XXXXXXXX)"
trap 'rm -rf -- "$work_dir"' EXIT
mkdir "$work_dir/classes" "$work_dir/dex" "$work_dir/generated"

"$tools/aapt2" compile --dir app/res -o "$work_dir/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest app/AndroidManifest.xml \
    --java "$work_dir/generated" -o "$work_dir/unsigned.apk" "$work_dir/resources.zip"
javac --release 8 -encoding UTF-8 -classpath "$platform" \
    -d "$work_dir/classes" app/java/de/lernstift/*.java "$work_dir/generated/de/lernstift/overlay/R.java"
jar --create --file "$work_dir/classes.jar" -C "$work_dir/classes" .
"$tools/d8" --lib "$platform" --min-api 31 --release \
    --output "$work_dir/dex" "$work_dir/classes.jar"
apk="$PWD/$work_dir/unsigned.apk"
(cd "$work_dir/dex" && "$tools/aapt" add "$apk" classes.dex)
"$tools/zipalign" -f 4 "$apk" "$work_dir/aligned.apk"

key=.build/local-signing.p12
if [[ ! -f "$key" ]]; then
    keytool -genkeypair -keystore "$key" -storepass android -alias lernstift \
        -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Lernstift Local Build'
    chmod 600 "$key"
fi
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android \
    --v4-signing-enabled false --out "$work_dir/Lernstift.apk" "$work_dir/aligned.apk"
"$tools/apksigner" verify --verbose "$work_dir/Lernstift.apk"
mv -- "$work_dir/Lernstift.apk" Lernstift.apk
