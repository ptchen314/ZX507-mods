#!/usr/bin/env bash
# Host test of the Low gain switch (docs/low-gain.md):
#   1. The tables as lowgain-gsi.sh makes them, from Walkman One's gain_l and the stock
#      vendor image, through the same not-louder checks.
#   2. zx507-lowgain.sh against stubs: getprop/setprop/log, files in place of
#      /proc/icx_audio_cxd3778gf_data, and a fake load_volume_table that loads Sony's normal
#      or EU tables by its argument. Boot order, switching, the EU limit, a broken table and
#      Sony's loader running at the wrong moment, each checked for the state it reports,
#      the tables the "driver" ends up with and how often Sony's loader ran.
#   3. With <system.img>: that image's own toybox, under qemu-aarch64 with the image's bionic,
#      must put each table in with one write() and without O_TRUNC (the driver's table lock,
#      see zx507-lowgain.sh).
#
# Needs python3, debugfs, unzip, readelf and, for 3, qemu-user and unshare.
# Usage: tuning/test/run.sh <gain_l-dir> <stock-vendor.img> [<system.img>]
set -euo pipefail
GAIN="$1"
VENDOR="$2"
IMG="${3:-}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
TABLE="python3 -I $ROOT/scripts/dac-table.py"

for f in ov_1295.tbl ov_dsd_1295.tbl; do
	debugfs -R "dump /usr/share/audio_dac/$f $T/$f" "$VENDOR" 2>/dev/null
	[ -s "$T/$f" ] || { echo "$VENDOR: no /usr/share/audio_dac/$f" >&2; exit 1; }
done
$TABLE from-zx300 ovt "$GAIN/ov_127x.tbl" "$T/ov_1295.tbl" "$T/lo.tbl" effects-off >/dev/null
$TABLE from-zx300 ovt_dsd "$GAIN/ov_dsd_127x.tbl" "$T/ov_dsd_1295.tbl" "$T/lod.tbl" >/dev/null
$TABLE not-louder ovt "$T/lo.tbl" "$T/ov_1295.tbl" >/dev/null
$TABLE not-louder ovt_dsd "$T/lod.tbl" "$T/ov_dsd_1295.tbl" >/dev/null
echo "ok   tables pass not-louder"

S="$T/s"
mkdir -p "$S/bin" "$S/props" "$S/tuning" "$S/proc"
cp "$T/lo.tbl" "$S/tuning/ov_lowgain.tbl"
cp "$T/lod.tbl" "$S/tuning/ov_dsd_lowgain.tbl"
printf '#!/bin/sh\ncat "%s/props/$1" 2>/dev/null\n' "$S" >"$S/bin/getprop"
printf '#!/bin/sh\nprintf %%s "$2" >"%s/props/$1"\n' "$S" >"$S/bin/setprop"
printf '#!/bin/sh\n:\n' >"$S/bin/log"
cat >"$S/sony" <<EOF
#!/bin/sh
echo "\$1" >>"$S/sony.calls"
if [ "\$1" = 01000000 ]; then echo EU >"$S/proc/ovt"; echo EU >"$S/proc/ovt_dsd"
else cp "$T/ov_1295.tbl" "$S/proc/ovt"; cp "$T/ov_dsd_1295.tbl" "$S/proc/ovt_dsd"; fi
EOF
chmod +x "$S/bin/"* "$S/sony"

run() {
	ZX507_TUNING_DIR="$S/tuning" ZX507_TUNING_PROC="$S/proc" ZX507_TUNING_SONY="$S/sony" \
		PATH="$S/bin:$PATH" sh "$ROOT/tuning/zx507-lowgain.sh"
}
p() { printf %s "$2" >"$S/props/$1"; }
sony() { "$S/sony" "$1"; : >"$S/sony.calls"; } # Sony's loader as init runs it, not counted
holds() {
	if cmp -s "$S/proc/ovt" "$T/lo.tbl" && cmp -s "$S/proc/ovt_dsd" "$T/lod.tbl"; then echo lowgain
	elif cmp -s "$S/proc/ovt" "$T/ov_1295.tbl" && cmp -s "$S/proc/ovt_dsd" "$T/ov_dsd_1295.tbl"; then echo sony
	elif grep -qx EU "$S/proc/ovt" 2>/dev/null; then echo sony-eu
	else echo none; fi
}
fail=0
check() { # <case> <state> <tables> <runs of Sony's loader by the script>
	local st h c
	st=$(cat "$S/props/sys.zx507.tuning.lowgain.state" 2>/dev/null || true)
	h=$(holds)
	c=$(wc -l <"$S/sony.calls")
	if [ "$st $h $c" = "$2 $3 $4" ]; then
		echo "ok   $1: $st, $h tables, Sony's loader run $c times"
	else
		echo "FAIL $1: $st, $h tables, $c runs (want $2, $3, $4)"
		fail=1
	fi
}

: >"$S/sony.calls"
p persist.sys.zx507.tuning.lowgain true
run; check "on at boot, before Sony's loader" waiting none 0
sony 00000000; p init.svc.load_volume_table stopped; p vendor.safe_volume.enabled 00000000
run; check "Sony's loader done" on lowgain 0
p persist.sys.zx507.tuning.lowgain false
run; check "switched off" off sony 1
sony 00000000
run; check "Sony's loader again while off" off sony 0
p persist.sys.zx507.tuning.lowgain true
run; check "switched on" on lowgain 0
p vendor.safe_volume.enabled 01000000; sony 01000000
run; check "EU limit set while on" eu sony-eu 0
p persist.sys.zx507.tuning.lowgain false
run; check "switched off with the EU limit" off sony-eu 0
p vendor.safe_volume.enabled 00000000; sony 00000000
head -c 100 "$T/lod.tbl" >"$S/tuning/ov_dsd_lowgain.tbl"
p persist.sys.zx507.tuning.lowgain true
run; check "short ov_dsd_lowgain.tbl" failed sony 1
cp "$T/lod.tbl" "$S/tuning/ov_dsd_lowgain.tbl"; : >"$S/sony.calls"
p persist.sys.zx507.tuning.lowgain false
run; check "switched off after the failure" off sony 1
: >"$S/sony.calls"; p init.svc.load_volume_table running; p persist.sys.zx507.tuning.lowgain true
run; check "switched on while Sony's loader runs" waiting sony 0
p init.svc.load_volume_table stopped
run; check "then it stops" on lowgain 0

if [ -n "$IMG" ]; then
	R="$T/root"
	mkdir -p "$R/system/bin" "$R/system/lib64" "$R/t" "$T/rt"
	debugfs -R "dump /system/apex/com.android.runtime.apex $T/rt.apex" "$IMG" 2>/dev/null
	unzip -q -o "$T/rt.apex" apex_payload.img -d "$T"
	debugfs -R "rdump / $T/rt" "$T/apex_payload.img" 2>/dev/null
	cp "$T/rt/bin/linker64" "$R/system/bin/"
	debugfs -R "dump /system/bin/toybox $R/system/bin/toybox" "$IMG" 2>/dev/null
	chmod +x "$R/system/bin/toybox"
	need() {
		local dst="$R/system/lib64/$1" f
		[ -s "$dst" ] && return
		for f in "$T/rt/lib64/bionic/$1" "$T/rt/lib64/$1"; do
			[ -s "$f" ] && { cp "$f" "$dst"; break; }
		done
		[ -s "$dst" ] || debugfs -R "dump /system/lib64/$1 $dst" "$IMG" 2>/dev/null
		[ -s "$dst" ] || { echo "$1 not in the image" >&2; exit 1; }
		for f in $(readelf -d "$dst" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do need "$f"; done
	}
	for f in $(readelf -d "$R/system/bin/toybox" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do need "$f"; done
	cp "$T/lo.tbl" "$R/t/ov_lowgain.tbl"
	cp "$T/lod.tbl" "$R/t/ov_dsd_lowgain.tbl"
	for x in "ov_lowgain.tbl ovt 15738" "ov_dsd_lowgain.tbl ovt_dsd 6300"; do
		set -- $x
		: >"$R/t/$2"
		# What zx507-lowgain.sh runs, with the image's own dd; a PID namespace for bionic.
		unshare -rpf qemu-aarch64 -strace -L "$R" "$R/system/bin/toybox" dd if="/t/$1" of="/t/$2" \
			bs="$3" count=1 conv=notrunc >/dev/null 2>"$T/strace"
		open=$(grep -E "openat\(.*\"/t/$2\"" "$T/strace")
		fd=$(sed -n 's/.* = \([0-9]*\)$/\1/p' <<<"$open")
		writes=$(grep -cE "^[0-9]+ write\($fd," "$T/strace" || true)
		whole=$(grep -cE "^[0-9]+ write\($fd,0x[0-9a-f]+,$3\) = $3$" "$T/strace" || true)
		if [ "$writes $whole" = "1 1" ] && ! grep -q O_TRUNC <<<"$open" && cmp -s "$R/t/$1" "$R/t/$2"; then
			echo "ok   toybox dd: $2 in one write() of $3 bytes, no O_TRUNC"
		else
			echo "FAIL toybox dd: $2: $writes writes, $whole whole, open: $open"
			fail=1
		fi
	done
fi
[ "$fail" = 0 ] && echo "all passed"
exit "$fail"
