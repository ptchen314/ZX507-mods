#!/usr/bin/env bash
# Build uac2bridge, the USB DAC mode's audio pump (gadget card 2 capture -> codec card 1
# playback, following the host's rate and correcting clock drift), as a static arm64
# binary with tinyalsa compiled in.
#
# uac2bridge.c and tinyalsa-xruns.patch are from remove/ZX500-USB-DAC (GPL-2.0). The patch is
# unchanged. uac2bridge.c (upstream sha256 77bb991e...) adds the kit's sys.zx507.usbdac.info
# status property, for the ZX507 Modes USB DAC page, leaves the volume to the Walkman's own
# keys (the computer's volume is not applied, its mute is), and keeps the codec's analog
# mutes off while it runs (Sony's volume service sets them on its own); diff it against
# upstream to see the change.
# tinyalsa (BSD-3-Clause) is the commit that project builds against, fetched from
# GitHub's codeload and pinned by sha256.
#
# Needs gcc-aarch64-linux-gnu and libc6-dev-arm64-cross (Debian/Ubuntu package names).
#
# Usage: usbdac/build.sh <out-file>

set -euo pipefail
OUT="$(realpath -m "$1")"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
CC_BIN="${CC:-aarch64-linux-gnu-gcc}"
COMMIT=e43025bbf702eb7dd8edd48c1eb50530c60f1de8
SHA=dc75977453304fcce0b91cbfd2b27942641c93479f87898d230cdc440a042d4f
TGZ="$ROOT/tools/tinyalsa-dl/tinyalsa-$COMMIT.tar.gz"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

command -v "$CC_BIN" >/dev/null || { echo "no $CC_BIN (apt install gcc-aarch64-linux-gnu libc6-dev-arm64-cross)" >&2; exit 1; }
mkdir -p "$(dirname "$TGZ")"
if [ ! -s "$TGZ" ]; then
	curl -sSfL -o "$TGZ.part" "https://codeload.github.com/tinyalsa/tinyalsa/tar.gz/$COMMIT"
	mv "$TGZ.part" "$TGZ"
fi
[ "$(sha256sum "$TGZ" | cut -d' ' -f1)" = "$SHA" ] || { echo "$TGZ: unexpected sha256" >&2; exit 1; }

tar -xzf "$TGZ" -C "$WORK"
TA="$WORK/tinyalsa-$COMMIT"
(cd "$TA" && patch -s -p1 <"$HERE/tinyalsa-xruns.patch")

# The source path would otherwise end up in assert() strings.
"$CC_BIN" -O2 -Wall -Wextra -Werror -Wno-deprecated-declarations -static -s \
	-ffile-prefix-map="$WORK/"= -ffile-prefix-map="$HERE/"= \
	-I"$TA/include" -o "$WORK/uac2bridge" \
	"$HERE/uac2bridge.c" "$TA/src/pcm.c" "$TA/src/pcm_hw.c" "$TA/src/pcm_plugin.c" \
	"$TA/src/mixer.c" "$TA/src/mixer_hw.c" "$TA/src/mixer_plugin.c" "$TA/src/limits.c" \
	"$TA/src/snd_card_plugin.c" -ldl -lpthread 2>"$WORK/cc.log" ||
	{ cat "$WORK/cc.log" >&2; exit 1; }
# Static glibc warns that dlopen needs the shared libc at run time; tinyalsa only
# dlopens its plugins, which the bridge never asks for.
grep -v -E "Using 'dlopen' in statically linked|^/usr/.*: in function" "$WORK/cc.log" >&2 || true
file "$WORK/uac2bridge" | grep -q 'ARM aarch64.*statically linked' ||
	{ echo "uac2bridge is not a static arm64 binary" >&2; exit 1; }
cp "$WORK/uac2bridge" "$OUT"
sha256sum "$OUT"
