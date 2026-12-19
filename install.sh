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
[ "${1:-}" = build ] && { echo "Built: $APK"; exit 0; }

"$ADB" get-state >/dev/null 2>&1 || { echo "No phone found: plug it in with USB debugging on"; exit 1; }
"$ADB" install -r "$APK"
echo "Installed YomiPop (japreader.app)"
