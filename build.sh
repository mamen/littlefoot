#!/bin/bash
# Builds build/littlefoot.apk with only the Android SDK and a JDK. No Gradle, no downloads.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
TOOLS="$SDK/build-tools/${BUILD_TOOLS:-36.0.0}"
JAR="$SDK/platforms/${PLATFORM:-android-36}/android.jar"

rm -rf build
mkdir -p build/classes

"$TOOLS/aapt2" compile --dir res -o build/res.zip
# Releases set these from the Git tag; otherwise the versions in the manifest are used.
VERSION=()
if [ -n "${VERSION_NAME:-}" ]; then
    VERSION=(--replace-version --version-name "$VERSION_NAME" --version-code "$VERSION_CODE")
fi
"$TOOLS/aapt2" link -I "$JAR" --manifest AndroidManifest.xml ${VERSION[@]+"${VERSION[@]}"} \
    -o build/unsigned.apk build/res.zip
javac --release 11 -Xlint:-options -cp "$JAR" -d build/classes src/at/mamen/littlefoot/*.java
"$TOOLS/d8" --release --min-api 21 --lib "$JAR" --output build build/classes/at/mamen/littlefoot/*.class
(cd build && zip -q unsigned.apk classes.dex)
"$TOOLS/zipalign" -f 4 build/unsigned.apk build/aligned.apk

# Local signing key. Keep it: Android only accepts updates signed with the same key.
if [ ! -f debug.keystore ]; then
    keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
        -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Littlefoot Debug"
fi
"$TOOLS/apksigner" sign --ks debug.keystore --ks-pass pass:android \
    --out build/littlefoot.apk build/aligned.apk
echo "Built build/littlefoot.apk ($(wc -c < build/littlefoot.apk | tr -d ' ') bytes)"
