#!/usr/bin/env bash
# Verifies the published APK against the version file and the checksum manifest.
#
# Runs in CI (see .gitlab-ci.yml) and locally under Git Bash/WSL. The APK is the artifact people
# install and update over, so this checks the things a broken build silently changes: version,
# signature, ABI, native payloads and the published SHA-256.
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$root"

props=android/version.properties
[ -f "$props" ] || { echo "missing $props" >&2; exit 1; }
version=$(sed -n 's/^versionName[[:space:]]*=[[:space:]]*//p' "$props" | tr -d '\r')
code=$(sed -n 's/^versionCode[[:space:]]*=[[:space:]]*//p' "$props" | tr -d '\r')
[ -n "$version" ] && [ -n "$code" ] || { echo "$props needs versionCode and versionName" >&2; exit 1; }

apk=${APK:-dist/OpenCode-Infinite-$version-arm64.apk}
[ -f "$apk" ] || { echo "missing $apk" >&2; exit 1; }

echo "APK      $apk"
echo "SIZE     $(wc -c < "$apk") bytes"
echo "EXPECTED $version ($code)"

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
[ -n "$sdk" ] && [ -d "$sdk" ] || { echo "ANDROID_HOME/ANDROID_SDK_ROOT is not set" >&2; exit 1; }
find_tool() {
    find "$sdk/build-tools" -type f -name "$1" 2>/dev/null | sort -V | tail -n 1
}
aapt=$(find_tool aapt2)
apksigner=$(find_tool apksigner)
[ -n "$aapt" ] || { echo "aapt2 not found under $sdk/build-tools" >&2; exit 1; }
[ -n "$apksigner" ] || { echo "apksigner not found under $sdk/build-tools" >&2; exit 1; }

# --- package identity ----------------------------------------------------------------
badging=$("$aapt" dump badging "$apk")
echo "$badging" | grep -q "package: name='ai.opencode.infinite' versionCode='$code' versionName='$version'" \
    || { echo "package/version does not match $version ($code)" >&2; echo "$badging" | head -n 3 >&2; exit 1; }
echo "PACKAGE  ai.opencode.infinite"
echo "VERSION  $version ($code)"

echo "$badging" | grep -q "^native-code: 'arm64-v8a'" \
    || { echo "APK is not an arm64-v8a-only build" >&2; exit 1; }
if echo "$badging" | grep -q "^application-debuggable"; then
    echo "release APK is marked debuggable" >&2
    exit 1
fi
echo "ABIS     arm64-v8a"

# --- signature -----------------------------------------------------------------------
"$apksigner" verify --print-certs "$apk" > /tmp/apksigner.txt \
    || { cat /tmp/apksigner.txt >&2; echo "apksigner rejected the APK" >&2; exit 1; }
grep -q "^Signer #1 certificate DN:" /tmp/apksigner.txt \
    || { echo "no signer certificate" >&2; exit 1; }
grep "^Signer #1 certificate DN:" /tmp/apksigner.txt | sed 's/^/SIGNER   /'

# --- native payloads ----------------------------------------------------------------
required=(
    lib/arm64-v8a/libopencode.so
    lib/arm64-v8a/liboci_engine.so
    lib/arm64-v8a/libwireproxy.so
    lib/arm64-v8a/librg.so
    classes.dex
    AndroidManifest.xml
)
entries=$(unzip -Z1 "$apk")
for path in "${required[@]}"; do
    echo "$entries" | grep -qx "$path" || { echo "missing $path" >&2; exit 1; }
done
if echo "$entries" | grep -q '^lib/x86_64/'; then
    echo "APK carries x86_64 payloads; a phone-only build should not" >&2
    exit 1
fi

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for path in "${required[@]}"; do
    case "$path" in
        *.so)
            unzip -p "$apk" "$path" > "$tmp/lib.so"
            magic=$(od -An -tx1 -N4 "$tmp/lib.so" | tr -d ' \n')
            [ "$magic" = "7f454c46" ] || { echo "$path is not an ELF binary" >&2; exit 1; }
            machine=$(od -An -tu2 -j18 -N2 "$tmp/lib.so" | tr -d ' \n')
            [ "$machine" = "183" ] || { echo "$path is ELF machine $machine, expected 183" >&2; exit 1; }
            echo "LIB      $path"
            ;;
    esac
done

# --- checksum -----------------------------------------------------------------------
sha=$(sha256sum "$apk" | awk '{ print $1 }')
echo "SHA256   $sha"
line=$(tr -d '\r' < dist/SHA256SUMS | grep "  $(basename "$apk")\$" || true)
[ -n "$line" ] || { echo "dist/SHA256SUMS has no entry for $(basename "$apk")" >&2; exit 1; }
published=$(echo "$line" | awk '{ print $1 }')
[ "$published" = "$sha" ] || { echo "SHA256 does not match dist/SHA256SUMS" >&2; exit 1; }
echo "CHECKSUM matches dist/SHA256SUMS"

if [ -n "${APK_NAME:-}" ] && [ "$(basename "$APK_NAME")" != "$(basename "$apk")" ]; then
    echo "APK_NAME ($APK_NAME) does not match the version file ($apk)" >&2
    exit 1
fi

echo "OK"
