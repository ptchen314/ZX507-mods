#!/usr/bin/env bash
# Let W.music play on the Android 13 GSI:
#
# - install libwmtrackshim.so and point the image's own libspmedia_walkman.so at it
#   (scripts/patch-spmedia.py, audio-shim/). Without this the player dies with SIGSEGV in
#   NativeAudioTrackSinkFilter::setup() -> RefBase::incStrong on its first track.
# - scripts/WmusicCodecFix.java: BluetoothControl reads Android 13's List-typed codec
#   capabilities as the arrays Android 9 returned, so the first LDAC check with Bluetooth
#   headphones no longer throws out of the playback service (docs/sony-apps-on-a13.md).
#
# Run on an image that already has the Sony apps (add-sony-apps.sh).
#
# Usage: scripts/wmusic-audio.sh <in.img> <out.img>

set -euo pipefail
IN="$1"
OUT="$2"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BT="$ROOT/tools/build-tools-dl/x/android-14"
KEYS="$ROOT/tools/aosp-testkeys"
DEXLIB2="$ROOT/tools/dexlib2-dl/dexlib2-2.5.2.jar:$ROOT/tools/dexlib2-dl/guava-27.1-android.jar"
PART_BYTES=3145728000 # system_b
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

SP=/system/lib64/libspmedia_walkman.so
SHIM=/system/lib64/libwmtrackshim.so
WM=/system/priv-app/HighResMediaPlayerApp/HighResMediaPlayerApp.apk

cp --reflink=auto "$IN" "$OUT"
printf '%s\0' u:object_r:system_lib_file:s0 >"$WORK/ctx-lib"
printf '%s\0' u:object_r:system_file:s0 >"$WORK/ctx-system"

if [ -n "${KIT_FROM_SOURCE:-}" ]; then
	"$ROOT/audio-shim/build.sh" "$OUT" "$WORK/libwmtrackshim.so"
else
	"$ROOT/scripts/prebuilt.sh" libwmtrackshim.so "$WORK/libwmtrackshim.so"
fi
debugfs -R "dump $SP $WORK/libspmedia_walkman.so" "$OUT" 2>/dev/null
env -u PYTHONHOME -u PYTHONPATH /usr/bin/python3 -I "$ROOT/scripts/patch-spmedia.py" \
	"$WORK/libspmedia_walkman.so" "$WORK/libspmedia_walkman.patched.so"

debugfs -R "dump $WM $WORK/wm.apk" "$OUT" 2>/dev/null
[ -s "$WORK/wm.apk" ] || { echo "$IN: no $WM (add-sony-apps.sh)" >&2; exit 1; }
java -Xmx2g -cp "$DEXLIB2" "$ROOT/scripts/WmusicCodecFix.java" "$WORK/wm.apk" "$WORK/wm-unsigned.apk"
"$BT/zipalign" -p -f 4 "$WORK/wm-unsigned.apk" "$WORK/wm-aligned.apk"
"$BT/apksigner" sign --key "$KEYS/platform.pk8" --cert "$KEYS/platform.x509.pem" \
	--out "$WORK/wm-patched.apk" "$WORK/wm-aligned.apk"
"$BT/apksigner" verify "$WORK/wm-patched.apk"

{
	echo "rm $SP"
	echo "write $WORK/libspmedia_walkman.patched.so $SP"
	echo "write $WORK/libwmtrackshim.so $SHIM"
	for f in $SP $SHIM; do
		cat <<CMDS
sif $f mode 0100644
sif $f uid 0
sif $f gid 0
ea_set -f $WORK/ctx-lib $f security.selinux
CMDS
	done
	cat <<CMDS
rm $WM
write $WORK/wm-patched.apk $WM
sif $WM mode 0100644
sif $WM uid 0
sif $WM gid 0
ea_set -f $WORK/ctx-system $WM security.selinux
CMDS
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
echo "$OUT: W.music AudioTrack shim installed, Bluetooth codec lists read as arrays"
