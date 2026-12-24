#!/usr/bin/env bash
# Build the app (YomiPop) and install it on the phone plugged in over USB.
# Usage: ./install.sh          build the release (optimised) app and install it
#        ./install.sh build    build only, no phone needed
#        ./install.sh debug    install a debug build instead (slower; saves the
#                              last web page read to cache/ for troubleshooting)
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB="$SDK/platform-tools/adb"
VARIANT=release
[ "${1:-}" = debug ] && VARIANT=debug
APK=app/build/outputs/apk/$VARIANT/app-$VARIANT.apk

[ -d "$SDK/platforms/android-37.2" ] || { echo "Android SDK platform 37.2 not found in $SDK (see README, One-time setup)"; exit 1; }
command -v javac >/dev/null || { echo "JDK 21 missing (on Debian/Ubuntu: sudo apt install openjdk-21-jdk-headless)"; exit 1; }

# Gradle finds the SDK through local.properties; an existing one is left alone.
[ -f local.properties ] || echo "sdk.dir=$SDK" > local.properties
./gradlew --quiet ":app:assemble${VARIANT^}"

# Sign with the YomiPop release key, if this computer has it (the maintainer's
# ~/.secrets; set YOMIPOP_KEYS to use another folder). Gradle signed with the local
# debug key, which the app used to be signed with; the lineage file lets phones with
# that version update in place (APK key rotation), keeping their data.
# Without the key, the debug-signed APK is used as is.
KEYS="${YOMIPOP_KEYS:-$HOME/.secrets/personal}"
if [ -f "$KEYS/yomipop-release.p12" ]; then
    VERSION=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
    SIGNED=app/build/outputs/YomiPop-$VERSION${VARIANT/release/}.apk
    BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
    APKSIGNER="$BT/apksigner"
    [ -f "$APKSIGNER" ] || APKSIGNER="$BT/apksigner.bat"   # Windows (Git Bash)
    "$APKSIGNER" sign --in "$APK" --out "$SIGNED" \
        --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --ks-key-alias androiddebugkey \
        --next-signer --ks "$KEYS/yomipop-release.p12" --ks-pass "file:$KEYS/yomipop-release.pass" --ks-key-alias yomipop \
        --lineage "$KEYS/yomipop-release.lineage" --rotation-min-sdk-version 28
    rm -f "$SIGNED.idsig"
    APK=$SIGNED
fi
[ "${1:-}" = build ] && { echo "Built: $APK"; exit 0; }

"$ADB" get-state >/dev/null 2>&1 || { echo "No phone found: plug it in with USB debugging on"; exit 1; }
"$ADB" install -r "$APK"
echo "Installed YomiPop (japreader.app)"
