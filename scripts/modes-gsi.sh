#!/usr/bin/env bash
# The USB DAC and Bluetooth receiver modes (devlog 2026-11-28), both off until switched on
# from their quick-settings tiles:
#
# - USB DAC: the computer sees a UAC2 sound card and the Walkman plays it. Needs a kernel
#   with patch 0005 (kernel/build.sh builds it in). /system/bin/uac2bridge (usbdac/build.sh,
#   built here), /system/bin/zx507-usbdac.sh and gsi-init/zx507-usbdac.rc. Without the
#   kernel's UAC2 function the start fails cleanly and USB is put back.
# - Bluetooth receiver: a phone streams to the Walkman. gsi-init/zx507-btreceiver.rc swaps
#   the GSI's A2DP source/AVRCP target for A2DP sink/AVRCP controller, and
#   gsi-overlays/btreceiver (ZX507BtReceiver, static) lets the sink take audio focus when the
#   phone starts. SBC, AAC and Opus. LDAC takes a decoder library (libldacBT_bco.so) that
#   neither AOSP nor the stock firmware has: ldac-gsi.sh adds one, with LDAC_DECODER=.
# - apps/modes (ZX507Modes, system uid, platform-signed): the two tiles, and a third, Low
#   gain, which stays unavailable unless lowgain-gsi.sh adds its tables.
#
# uac2bridge and ZX507Modes are built from source here (gcc-aarch64-linux-gnu; the SDK's
# android-35 and build-tools 35.0.0, ANDROID_SDK) unless tools/prebuilt/ holds builds pinned
# in kit/prebuilt.sha256.
#
# Usage: scripts/modes-gsi.sh <in.img> <out.img>

set -euo pipefail
IN="$1"
OUT="$2"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PART_BYTES=3145728000 # system_b
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

BRIDGE=/system/bin/uac2bridge
DACSH=/system/bin/zx507-usbdac.sh
DACRC=/system/etc/init/zx507-usbdac.rc
BTRC=/system/etc/init/zx507-btreceiver.rc
OVL=/system/product/overlay/ZX507BtReceiver
APP=/system/priv-app/ZX507Modes
SYSTEM_PROP=/system/build.prop

exists() { debugfs -R "stat $1" "$OUT" 2>/dev/null | grep -q '^Inode:'; }
pinned() { [ -s "$ROOT/tools/prebuilt/$1" ] && grep -q " $1\$" "$ROOT/kit/prebuilt.sha256"; }

cp --reflink=auto "$IN" "$OUT"
printf '%s\0' u:object_r:system_file:s0 >"$WORK/ctx-system"
printf '%s\0' u:object_r:phhsu_exec:s0 >"$WORK/ctx-phhsu"
for f in $BRIDGE $DACSH $DACRC $BTRC $OVL $APP; do
	! exists $f || { echo "$IN: already has $f" >&2; exit 1; }
done
exists /system/bin/tinymix || { echo "$IN: no /system/bin/tinymix (zx507-usbdac.sh needs it)" >&2; exit 1; }

if [ -z "${KIT_FROM_SOURCE:-}" ] && pinned uac2bridge; then
	"$ROOT/scripts/prebuilt.sh" uac2bridge "$WORK/uac2bridge"
else
	"$ROOT/usbdac/build.sh" "$WORK/uac2bridge" >/dev/null
fi
if [ -z "${KIT_FROM_SOURCE:-}" ] && pinned ZX507Modes.apk; then
	"$ROOT/scripts/prebuilt.sh" ZX507Modes.apk "$WORK/modes.apk"
else
	"$ROOT/apps/modes/build.sh" "$WORK/modes.apk" >/dev/null 2>&1 ||
		{ "$ROOT/apps/modes/build.sh" "$WORK/modes.apk"; exit 1; }
fi

debugfs -R "dump /system/framework/framework-res.apk $WORK/framework-res.apk" "$OUT" 2>/dev/null
"$ROOT/scripts/build-overlay.sh" btreceiver "$WORK/framework-res.apk" "$WORK/btreceiver.apk" >/dev/null

# Receiver mode off puts back the GSI's own Bluetooth roles, read from the image.
debugfs -R "dump $SYSTEM_PROP $WORK/system.prop" "$OUT" 2>/dev/null
prop() {
	local v
	v=$(sed -n "s/^$1=//p" "$WORK/system.prop" | tail -n 1)
	[ -n "$v" ] || { echo "$IN: $SYSTEM_PROP sets no $1" >&2; exit 1; }
	echo "$v"
}
src=$(prop bluetooth.profile.a2dp.source.enabled)
tgt=$(prop bluetooth.profile.avrcp.target.enabled)
cod=$(prop bluetooth.device.class_of_device)
for p in bluetooth.profile.a2dp.sink.enabled bluetooth.profile.avrcp.controller.enabled; do
	! grep -q "^$p=true" "$WORK/system.prop" || { echo "$IN: $p is already on" >&2; exit 1; }
done
sed -e "s/@A2DP_SOURCE@/$src/" -e "s/@AVRCP_TARGET@/$tgt/" -e "s/@CLASS_OF_DEVICE@/$cod/" \
	"$ROOT/gsi-init/zx507-btreceiver.rc" >"$WORK/btreceiver.rc"
! grep -q @ "$WORK/btreceiver.rc" || { echo "unfilled placeholder in zx507-btreceiver.rc" >&2; exit 1; }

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
	file "$WORK/uac2bridge" $BRIDGE 755 2000 phhsu
	file "$ROOT/usbdac/zx507-usbdac.sh" $DACSH 755 2000 phhsu
	file "$ROOT/gsi-init/zx507-usbdac.rc" $DACRC 644 0 system
	file "$WORK/btreceiver.rc" $BTRC 644 0 system
	dir $OVL
	file "$WORK/btreceiver.apk" $OVL/ZX507BtReceiver.apk 644 0 system
	dir $APP
	file "$WORK/modes.apk" $APP/ZX507Modes.apk 644 0 system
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
echo "$OUT: USB DAC and Bluetooth receiver modes"
