#!/bin/sh
# Copies Mozilla Readability (Apache-2.0, the code behind Firefox Reader View)
# into the app's assets. YomiPop runs it inside a hidden WebView to pull an
# article's text out of a web page. Needs npm (sudo apt install npm).
# Usage: tools/fetch-readability.sh [version]   (default: the pinned one below)
set -eu
VERSION="${1:-0.6.0}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/assets/readability"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cd "$TMP"
npm pack --silent "@mozilla/readability@$VERSION" >/dev/null
tar xzf mozilla-readability-*.tgz
mkdir -p "$OUT"
cp package/Readability.js package/LICENSE.md "$OUT/"
echo "@mozilla/readability $VERSION" > "$OUT/VERSION"
echo "Readability $VERSION -> $OUT"
