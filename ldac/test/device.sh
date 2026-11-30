#!/usr/bin/env bash
# The LDAC receiver on a unit, over adb, on any firmware with 32-bit support (stock 4.06.00
# or the Android 13 image): bco-test drives libldacBT_bco.so, which starts zx507-ldacdec,
# on the 96 kHz/990 kbps and 44.1 kHz/303 kbps streams from `KEEP=<dir> ldac/test/run.sh`.
# Prints decode speed, checks the PCM on the computer (drive.py check), and removes
# everything it pushed. Needs nothing on the unit but adb shell.
#
# Usage: [ADB=adb] ldac/test/device.sh <dir from KEEP=>
set -euo pipefail
D="$(cd "$1" && pwd)"
HERE="$(cd "$(dirname "$0")" && pwd)"
ADB="${ADB:-adb}"
T=/data/local/tmp/zx507-ldac-test
host() { [[ "$ADB" == *.exe ]] && wslpath -w "$1" || echo "$1"; } # adb.exe from WSL
trap '"$ADB" shell rm -rf $T >/dev/null 2>&1 || true' EXIT

echo "unit: $("$ADB" shell getprop ro.build.version.release) ($("$ADB" shell getprop ro.product.cpu.abilist | tr -d '\r'))"
"$ADB" shell "rm -rf $T && mkdir $T"
for f in zx507-ldacdec libldacBT_bco.so libldacBTBC.so bco-test 96000.pkts 44100.pkts; do
	"$ADB" push "$(host "$D/$f")" "$T/$f" >/dev/null
done
"$ADB" shell "chmod 755 $T/zx507-ldacdec $T/bco-test"
fail=0
for rate in 96000 44100; do
	echo "== $rate Hz"
	"$ADB" shell "cd $T && ZX507_LDACDEC=$T/zx507-ldacdec ZX507_LDACDEC_LIB=$T/libldacBTBC.so ./bco-test ./libldacBT_bco.so $rate $rate.pkts $rate.s32" || fail=1
	"$ADB" pull "$T/$rate.s32" "$(host "$D/$rate.s32")" >/dev/null
	python3 -I "$HERE/drive.py" check $rate "$D/$rate.s32" || fail=1
done
[ $fail = 0 ] && echo "all passed on the unit" || { echo "FAILED" >&2; exit 1; }
