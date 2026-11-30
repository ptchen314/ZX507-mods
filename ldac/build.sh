#!/usr/bin/env bash
# Builds the LDAC receiver's two programs with the NDK (r27c, NDK=):
#   <out>/zx507-ldacdec      32-bit helper that runs Sony's decoder (ldacdec.c)
#   <out>/libldacBT_bco.so   64-bit library the Bluetooth stack loads (bco.c)
# API 28, so both also run on the stock firmware (Android 9) for testing. Neither contains
# anything of Sony's: the decoder is loaded at run time from the patched library
# (patch-lib.py), which scripts/ldac-gsi.sh adds to your own image.
#
# Usage: ldac/build.sh <out-dir>
set -euo pipefail
OUT="$1"
HERE="$(cd "$(dirname "$0")" && pwd)"
NDK="${NDK:-$HOME/.cache/android-ndk/android-ndk-r27c}" # the kit's default, as in make-install.sh
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -x "$TC/clang" ] || { echo "no NDK at $NDK (set NDK=)" >&2; exit 1; }
mkdir -p "$OUT"
CFLAGS=(-O2 -Wall -Wextra -Werror -fvisibility=hidden -ffile-prefix-map="$HERE"=ldac
	-fno-ident -Wl,--build-id=none)
"$TC/armv7a-linux-androideabi28-clang" "${CFLAGS[@]}" -rdynamic -o "$OUT/zx507-ldacdec" \
	"$HERE/ldacdec.c" -ldl -llog
"$TC/aarch64-linux-android28-clang" "${CFLAGS[@]}" -shared -fPIC -Wl,-soname,libldacBT_bco.so \
	-o "$OUT/libldacBT_bco.so" "$HERE/bco.c" -llog
"$TC/llvm-strip" --strip-unneeded "$OUT/zx507-ldacdec" "$OUT/libldacBT_bco.so"
