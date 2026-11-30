#!/usr/bin/env bash
# Low gain (docs/low-gain.md): Walkman One's low-gain volume curves for the NW-ZX300 as a
# switch, off until turned on from ZX507 Modes' "Low gain" tile. Takes the owner's copy of
# Walkman One's gain_l tables (etc/.mod/gain/gain_l/ in its system image) and the stock
# vendor image. Neither is in this repository, and the image that comes out holds tables
# derived from both, so it is for the owner's own unit.
#
# - dac-table.py from-zx300 puts them in this unit's layout: from ov_127x.tbl the first half,
#   the curve the driver uses while Sony's sound effects are off (the effects-on half stays
#   Sony's), and ov_dsd_127x.tbl. Both must pass not-louder against the vendor's
#   ov_1295.tbl and ov_dsd_1295.tbl: every register of every step of every table at or below
#   Sony's. Walkman One's EU-limited (_cew) tables fail it against Sony's EU ones, so they are
#   not used, and with the EU limit on Sony's tables stay.
# - dac-table.py down-steps: for each volume step, the step at which Sony's tables are no
#   louder than low gain was. The tile turns the volume down to it before switching off.
# - Writes /system/etc/zx507/tuning/{ov_lowgain.tbl,ov_dsd_lowgain.tbl,lowgain-off-steps},
#   /system/bin/zx507-lowgain.sh (tuning/) and /system/etc/init/zx507-lowgain.rc.
#
# Usage: scripts/lowgain-gsi.sh <in.img> <out.img> <stock-vendor.img> <gain_l-dir>

set -euo pipefail
IN="$1"
OUT="$2"
VENDOR="$3"
GAIN="$4"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PART_BYTES=3145728000 # system_b
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

DIR=/system/etc/zx507/tuning
SH=/system/bin/zx507-lowgain.sh
RC=/system/etc/init/zx507-lowgain.rc
TABLE="python3 -I $ROOT/scripts/dac-table.py"

exists() { debugfs -R "stat $1" "$OUT" 2>/dev/null | grep -q '^Inode:'; }

for f in ov_127x.tbl ov_dsd_127x.tbl; do
	[ -s "$GAIN/$f" ] || { echo "$GAIN: no $f (Walkman One's etc/.mod/gain/gain_l)" >&2; exit 1; }
done
for f in usr/share/audio_dac/ov_1295.tbl usr/share/audio_dac/ov_dsd_1295.tbl bin/dacdat bin/load_volume_table; do
	debugfs -R "dump /$f $WORK/$(basename "$f")" "$VENDOR" 2>/dev/null
	[ -s "$WORK/$(basename "$f")" ] || { echo "$VENDOR: no /$f" >&2; exit 1; }
done
# zx507-lowgain.sh runs Sony's loader as init does, and keeps out of the EU tables the way
# 4.06.00's dacdat picks them.
grep -q 'dacdat auto \$PRODDEV \$midupper \$1' "$WORK/load_volume_table" &&
	grep -q '^PRODDEV=icx1295$' "$WORK/load_volume_table" ||
	{ echo "$VENDOR: /bin/load_volume_table is not 4.06.00's" >&2; exit 1; }
strings "$WORK/dacdat" | grep -qx 01000000 &&
	strings "$WORK/dacdat" | grep -qx /vendor/usr/share/audio_dac/ov_1295_cew.tbl ||
	{ echo "$VENDOR: /bin/dacdat does not pick its EU tables as 4.06.00's does" >&2; exit 1; }

$TABLE from-zx300 ovt "$GAIN/ov_127x.tbl" "$WORK/ov_1295.tbl" "$WORK/ov_lowgain.tbl" effects-off |
	sed "s|$WORK/||g; s|$GAIN/||g"
$TABLE not-louder ovt "$WORK/ov_lowgain.tbl" "$WORK/ov_1295.tbl" | tail -n 1 | sed "s|$WORK/||g"
$TABLE from-zx300 ovt_dsd "$GAIN/ov_dsd_127x.tbl" "$WORK/ov_dsd_1295.tbl" "$WORK/ov_dsd_lowgain.tbl" |
	sed "s|$WORK/||g; s|$GAIN/||g"
$TABLE not-louder ovt_dsd "$WORK/ov_dsd_lowgain.tbl" "$WORK/ov_dsd_1295.tbl" | tail -n 1 | sed "s|$WORK/||g"
$TABLE down-steps "$WORK/ov_lowgain.tbl" "$WORK/ov_dsd_lowgain.tbl" "$WORK/ov_1295.tbl" \
	"$WORK/ov_dsd_1295.tbl" "$WORK/lowgain-off-steps" | sed "s|$WORK/||g"
[ "$(stat -c %s "$WORK/ov_lowgain.tbl")" = 15738 ] && [ "$(stat -c %s "$WORK/ov_dsd_lowgain.tbl")" = 6300 ] &&
	[ "$(wc -l <"$WORK/lowgain-off-steps")" = 121 ] || { echo "unexpected table sizes" >&2; exit 1; }

cp --reflink=auto "$IN" "$OUT"
for f in $DIR $SH $RC; do
	! exists $f || { echo "$IN: already has $f" >&2; exit 1; }
done
exists /system/priv-app/ZX507Modes || { echo "$IN: no ZX507Modes (modes-gsi.sh has its tile)" >&2; exit 1; }
printf '%s\0' u:object_r:system_file:s0 >"$WORK/ctx-system"
printf '%s\0' u:object_r:phhsu_exec:s0 >"$WORK/ctx-phhsu"

file() { # <src> <dest> <mode> <gid> <ctx>
	cat <<EOF
write $1 $2
sif $2 mode 0100$3
sif $2 uid 0
sif $2 gid $4
ea_set -f $WORK/ctx-$5 $2 security.selinux
EOF
}
dir() {
	cat <<EOF
mkdir $1
sif $1 mode 040755
ea_set -f $WORK/ctx-system $1 security.selinux
EOF
}
{
	exists /system/etc/zx507 || dir /system/etc/zx507
	dir $DIR
	for f in ov_lowgain.tbl ov_dsd_lowgain.tbl lowgain-off-steps; do
		file "$WORK/$f" $DIR/$f 644 0 system
	done
	file "$ROOT/tuning/zx507-lowgain.sh" $SH 755 2000 phhsu
	file "$ROOT/gsi-init/zx507-lowgain.rc" $RC 644 0 system
} >"$WORK/cmds"

truncate -s "$PART_BYTES" "$OUT"
resize2fs "$OUT" >/dev/null
debugfs -w -f "$WORK/cmds" "$OUT" >"$WORK/debugfs.log" 2>&1
if grep -vE '^(debugfs [0-9.]+ \(|debugfs: |Allocated inode: [0-9]+$|$)' "$WORK/debugfs.log" | grep -q .; then
	cat "$WORK/debugfs.log" >&2
	exit 1
fi
e2fsck -fn "$OUT" >/dev/null
resize2fs -M "$OUT" >/dev/null
blocks=$(dumpe2fs -h "$OUT" 2>/dev/null | awk -F: '/^Block count/{gsub(/ /,"",$2); print $2}')
truncate -s $((blocks * 4096)) "$OUT"
e2fsck -fn "$OUT" >/dev/null
echo "$OUT: low gain switch"
