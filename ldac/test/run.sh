#!/usr/bin/env bash
# Host test of the LDAC receiver, under qemu-user with the image's own bionic:
#   1. AOSP's LDAC encoder (external/libldac, pinned) encodes a two-tone test signal at
#      44.1, 48, 88.2 and 96 kHz, at the highest (HQ: 990 kbps, 909 at 44.1/88.2 kHz) and
#      lowest (MQ: 330, 303) settings.
#   2. zx507-ldacdec, with your patched libldacBTBC.so, decodes each stream over the pipe
#      protocol; drive.py check fits both tones (level and SNR, per channel).
#   3. libldacBT_bco.so, driven as the Bluetooth stack drives it (bco-test), decodes the
#      96 kHz stream through the helper; the same check.
#
# Needs qemu-user, gcc, debugfs, the NDK (NDK=) and python3.
# Usage: ldac/test/run.sh <libldacBTBC.so> <system.img>
set -euo pipefail
LIB="$1"
IMG="$2"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
NDK="${NDK:-$HOME/Android/android-ndk-r27c}"
LDAC_COMMIT=77c9c4f7ac081edc22f94877e592ee101499f21e # android13-release
W="$(mktemp -d)"
trap 'rm -rf "$W"' EXIT

# AOSP's encoder, for the host.
SRC="$ROOT/tools/libldac-dl/$LDAC_COMMIT"
if [ ! -f "$SRC/inc/ldacBT.h" ]; then
	mkdir -p "$SRC"
	curl -fsSL "https://android.googlesource.com/platform/external/libldac/+archive/$LDAC_COMMIT.tar.gz" |
		tar -xz -C "$SRC"
fi
gcc -O2 -w -I"$SRC/inc" -I"$SRC/src" -o "$W/ldacenc" "$HERE/ldacenc.c" "$SRC/src/ldacBT.c" \
	"$SRC/src/ldaclib.c" -lm

# The receiver, and the arm64 driver.
"$HERE/../build.sh" "$W/out"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android28-clang" -O2 -Wall \
	-o "$W/bco-test" "$HERE/bco-test.c" -ldl
python3 -I "$HERE/../patch-lib.py" "$LIB" "$W/libldacBTBC.so"

# A sysroot from the image: the runtime APEX's bionic and linker, liblog and its needs.
R="$W/root"
mkdir -p "$R/system/bin" "$R/system/lib" "$R/system/lib64" "$W/rt"
debugfs -R "dump /system/apex/com.android.runtime.apex $W/rt.apex" "$IMG" 2>/dev/null
unzip -q -o "$W/rt.apex" apex_payload.img -d "$W"
debugfs -R "rdump / $W/rt" "$W/apex_payload.img" 2>/dev/null
cp "$W/rt/bin/linker" "$W/rt/bin/linker64" "$R/system/bin/"
need() { # <lib> <lib|lib64>
	local dst="$R/system/$2/$1" f
	[ -s "$dst" ] && return
	for f in "$W/rt/$2/bionic/$1" "$W/rt/$2/$1"; do
		[ -s "$f" ] && { cp "$f" "$dst"; break; }
	done
	[ -s "$dst" ] || debugfs -R "dump /system/$2/$1 $dst" "$IMG" 2>/dev/null
	[ -s "$dst" ] || { echo "$1 ($2) not in the image" >&2; exit 1; }
	for f in $(readelf -d "$dst" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do need "$f" "$2"; done
}
for b in lib lib64; do for l in libc.so libm.so libdl.so liblog.so; do need $l $b; done; done
# Its own PID namespace: 32-bit bionic aborts on a PID above 65535, which the host may hand out.
printf '#!/bin/sh\nexec /usr/bin/unshare -rpf /usr/bin/qemu-arm -L %s %s "$@"\n' "$R" \
	"$W/out/zx507-ldacdec" >"$W/helper.sh"
chmod +x "$W/helper.sh"

fail=0
for rate in 44100 48000 88200 96000; do
	python3 -I "$HERE/drive.py" tone $rate 3 "$W/tone$rate.s32"
	for q in 0 2; do
		echo "== $rate Hz, eqmid $q"
		"$W/ldacenc" $rate $q "$W/tone$rate.s32" "$W/s.pkts"
		python3 -I "$HERE/drive.py" decode $rate "$W/s.pkts" "$W/d.s32" -- "$W/helper.sh" "$W/libldacBTBC.so" &&
			python3 -I "$HERE/drive.py" check $rate "$W/d.s32" || fail=1
	done
done

echo "== libldacBT_bco.so, 96000 Hz, eqmid 0"
"$W/ldacenc" 96000 0 "$W/tone96000.s32" "$W/s.pkts"
ZX507_LDACDEC="$W/helper.sh" ZX507_LDACDEC_LIB="$W/libldacBTBC.so" \
	qemu-aarch64 -L "$R" "$W/bco-test" "$W/out/libldacBT_bco.so" 96000 "$W/s.pkts" "$W/b.s32" &&
	python3 -I "$HERE/drive.py" check 96000 "$W/b.s32" || fail=1

if [ -n "${KEEP:-}" ]; then # for ldac/test/device.sh; holds the patched Sony library, keep it local
	mkdir -p "$KEEP"
	cp "$W/out/zx507-ldacdec" "$W/out/libldacBT_bco.so" "$W/libldacBTBC.so" "$W/bco-test" "$KEEP/"
	"$W/ldacenc" 96000 0 "$W/tone96000.s32" "$KEEP/96000.pkts"
	"$W/ldacenc" 44100 2 "$W/tone44100.s32" "$KEEP/44100.pkts"
fi
[ $fail = 0 ] && echo "all passed" || { echo "FAILED" >&2; exit 1; }
