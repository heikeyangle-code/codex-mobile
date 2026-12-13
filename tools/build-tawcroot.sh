#!/usr/bin/env bash
# Build libtawcroot.so from source (wmww/tawc @ pinned tag v8, MIT license).
# Output: static, non-PIE (ET_EXEC) aarch64 binary named libtawcroot.so so Android's
# legacy jniLibs extractor unpacks it into executable nativeLibraryDir.
set -euo pipefail

TAWC_REPO="https://github.com/wmww/tawc"
TAWC_REF="${TAWC_REF:-v8}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${1:-$ROOT/app/src/main/jniLibs/arm64-v8a}"

if [ -z "${ANDROID_NDK_HOME:-}" ] || [ ! -d "${ANDROID_NDK_HOME:-}" ]; then
  for base in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "/usr/local/lib/android/sdk" "/opt/android-sdk"; do
    [ -n "$base" ] && [ -d "$base/ndk" ] || continue
    ANDROID_NDK_HOME="$(find "$base/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n1)"
    [ -n "$ANDROID_NDK_HOME" ] && break
  done
fi
if [ -z "${ANDROID_NDK_HOME:-}" ] || [ ! -d "${ANDROID_NDK_HOME:-}" ]; then
  echo "Android NDK required: set ANDROID_NDK_HOME or install ndk;27.2.12479018 under ANDROID_HOME/ndk" >&2
  exit 2
fi
export ANDROID_NDK_HOME
echo "NDK: $ANDROID_NDK_HOME"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
git clone --depth 1 --branch "$TAWC_REF" "$TAWC_REPO" "$WORK/tawc"
echo "tawc @ $TAWC_REF = $(git -C "$WORK/tawc" rev-parse HEAD)"

( cd "$WORK/tawc/tawcroot" && bash ./build.sh --abi=aarch64 )

BIN="$WORK/tawc/app/src/main/jniLibs/arm64-v8a/libtawcroot.so"
if [ ! -f "$BIN" ]; then
  echo "Upstream tawcroot build did not produce expected binary: $BIN" >&2
  find "$WORK/tawc/app" -name 'libtawcroot.so' -o -name 'tawcroot' 2>/dev/null | head -5 >&2
  exit 1
fi

if ! file "$BIN" | grep -q 'ELF 64-bit.*ARM aarch64'; then
  echo "Wrong architecture: $(file "$BIN")" >&2
  exit 1
fi
if file "$BIN" | grep -q 'dynamically linked'; then
  echo "Binary must be statically linked for Android: $(file "$BIN")" >&2
  exit 1
fi
if readelf -h "$BIN" | grep -q 'Type:[[:space:]]*DYN'; then
  echo "Binary must be non-PIE (ET_EXEC) for tawcroot seccomp fixed return addresses" >&2
  exit 1
fi

mkdir -p "$OUT"
install -m 0755 "$BIN" "$OUT/libtawcroot.so"
echo "Installed $OUT/libtawcroot.so ($(stat -c %s "$OUT/libtawcroot.so") bytes)"
