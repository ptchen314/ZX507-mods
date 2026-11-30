#!/usr/bin/env bash
# LDAC for the Bluetooth receiver (docs/ldac-receiver.md), from a decoder you supply: Sony's
# 32-bit libldacBTBC.so out of a NW-ZX300 or NW-WM1A/WM1Z firmware you have. Not part of a
# default build: build-image.sh runs this only with LDAC_DECODER=<that file>, and nothing of
# Sony's is in this repository or its releases. The image it makes holds Sony's library: keep
# it to yourself.
#
# - /system/lib/libldacBTBC.so: the decoder, made loadable by ldac/patch-lib.py. Directly in
#   /system/lib: the helper's linker namespace (a /system/bin program's, isolated) reaches only
#   its search path, not subdirectories of it.
# - /system/bin/zx507-ldacdec (ldac/ldacdec.c): runs it, 32-bit.
# - libldacBT_bco.so (ldac/bco.c) in the Bluetooth APEX's lib64: what the A2DP sink dlopens
#   for LDAC. The Bluetooth stack runs in that APEX's linker namespace, which searches only
#   the APEX's own lib64 (linkerconfig InitializeWithApex). The GSI sets ro.apex.updatable=false,
#   so apexd bind-mounts the flattened copy, /system/system_ext/apex/com.android.btservices, on
#   /apex/com.android.btservices, and the packed /system/apex/com.android.btservices.apex is
#   never mounted. The library goes into the flattened lib64 as a plain file, with the label of
#   its neighbours (devlog 2026-11-29).
# - libbluetooth_jni.so in that lib64, with the Opus sink taken out (ldac/no-opus-sink.py).
#   A Pixel switches to Opus at every stream start while the peer offers it, so LDAC never
#   stayed. Without it, the phone picks LDAC by itself. Images without LDAC keep the Opus sink.
#
# Needs the receiver mode (modes-gsi.sh) before it, and the NDK (ldac/build.sh).
#
# Usage: scripts/ldac-gsi.sh <in.img> <out.img> <libldacBTBC.so>

set -euo pipefail
IN="$1"
OUT="$2"
DEC="$3"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PART_BYTES=3145728000 # system_b
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

APEXLIB=/system/system_ext/apex/com.android.btservices/lib64
BCO=$APEXLIB/libldacBT_bco.so
HELPER=/system/bin/zx507-ldacdec
LIB32=/system/lib/libldacBTBC.so
exists() { debugfs -R "stat $1" "$OUT" 2>/dev/null | grep -q '^Inode:'; }
ctx() { printf '%s\0' "u:object_r:$1:s0" >"$WORK/ctx-$1"; }
ctx system_file
ctx system_lib_file

cp --reflink=auto "$IN" "$OUT"
for f in $HELPER $LIB32 /system/lib/zx507 $BCO; do ! exists $f || { echo "$IN: already has $f" >&2; exit 1; }; done
exists /system/etc/init/zx507-btreceiver.rc || { echo "$IN: no receiver mode (modes-gsi.sh)" >&2; exit 1; }
exists $APEXLIB/libbluetooth_jni.so || { echo "$IN: no flattened Bluetooth APEX at $APEXLIB" >&2; exit 1; }
# With ro.apex.updatable=true apexd would mount the packed APEX instead, which this leaves alone.
debugfs -R "dump /system/build.prop $WORK/build.prop" "$OUT" 2>/dev/null
grep -qx 'ro.apex.updatable=false' "$WORK/build.prop" ||
	{ echo "$IN: /system/build.prop lacks ro.apex.updatable=false; the flattened APEX would not be used" >&2; exit 1; }
label=$(debugfs -R "ea_get $APEXLIB/libbluetooth_jni.so security.selinux" "$OUT" 2>/dev/null | tr -d '\0' |
	sed -n 's/.*\(u:object_r:[a-z_]*:s0\).*/\1/p')
[ "$label" = u:object_r:system_lib_file:s0 ] ||
	{ echo "$APEXLIB/libbluetooth_jni.so is labelled '$label', not system_lib_file" >&2; exit 1; }

"$ROOT/ldac/build.sh" "$WORK/bin"
python3 -I "$ROOT/ldac/patch-lib.py" "$DEC" "$WORK/libldacBTBC.so"
JNI=$APEXLIB/libbluetooth_jni.so
debugfs -R "dump $JNI $WORK/jni.orig" "$OUT" 2>/dev/null
python3 -I "$ROOT/ldac/no-opus-sink.py" "$WORK/jni.orig" "$WORK/libbluetooth_jni.so"

file() { # <src> <dest> <mode> <gid> <ctx>
	cat <<CMDS
write $1 $2
sif $2 mode 0100$3
sif $2 uid 0
sif $2 gid $4
ea_set -f $WORK/ctx-$5 $2 security.selinux
CMDS
}
{
	file "$WORK/bin/libldacBT_bco.so" $BCO 644 0 system_lib_file
	file "$WORK/bin/zx507-ldacdec" $HELPER 755 2000 system_file
	file "$WORK/libldacBTBC.so" $LIB32 644 0 system_lib_file
	echo "rm $JNI"
	file "$WORK/libbluetooth_jni.so" $JNI 644 0 system_lib_file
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
echo "$OUT: LDAC for the Bluetooth receiver (Sony's decoder: keep this image to yourself)"
