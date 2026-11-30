#!/system/bin/sh
# Low gain on the Android 13 GSI (docs/low-gain.md): Walkman One's low-gain volume curves for
# the NW-ZX300, in this unit's table layout, checked when the image was built to be at or
# below Sony's own at every register of every step (scripts/lowgain-gsi.sh). Off until
# persist.sys.zx507.tuning.lowgain=true (the ZX507 Modes tile, or adb).
#
# init runs this (zx507-lowgain.rc) when the switch changes and each time Sony's own table
# loader, load_volume_table, has finished: that runs at boot, and again when Sony's apps set
# the region's volume limit (vendor.safe_volume.enabled), and each run puts Sony's tables
# back. Then:
#
#   switch true, Sony's loader has run, no EU limit  ->  ov_lowgain.tbl and ov_dsd_lowgain.tbl
#   switch true, EU limit (dacdat loads the *_cew tables for exactly 01000000)
#                                                    ->  Sony's EU tables stay: Walkman One's
#                                                        EU ones fail the not-louder check
#   switch false after low gain went in             ->  Sony's loader again, as init runs it
#
# sys.zx507.tuning.lowgain.state: on, off, eu, waiting (Sony's loader has not run yet),
# failed (see logcat, tag zx507-lowgain). Turning low gain on only lowers the level. Turning
# it off raises it back to Sony's at the same step, so the tile turns the volume down first
# (lowgain-off-steps).
#
# The driver (cxd3778gf_table.c) takes its table lock at the first write to a
# /proc/icx_audio_cxd3778gf_data file and drops it only once the whole table is in, so a
# writer that stops halfway would leave the codec hung. Each table goes in with a single
# write() (dd bs=<size>), and nothing here reads those files, which locks the same way.

D=${ZX507_TUNING_DIR:-/system/etc/zx507/tuning}
P=${ZX507_TUNING_PROC:-/proc/icx_audio_cxd3778gf_data}
SONY=${ZX507_TUNING_SONY:-/vendor/bin/load_volume_table}
SWITCH=persist.sys.zx507.tuning.lowgain
STATE=sys.zx507.tuning.lowgain.state
EU=01000000

say() { log -t zx507-lowgain "$1"; }
state() { setprop $STATE "$1"; }

put() { # <file> <table> <bytes>
	[ "$(stat -c %s "$D/$1" 2>/dev/null)" = "$3" ] || { say "$D/$1 is not $3 bytes"; return 1; }
	dd if="$D/$1" of="$P/$2" bs="$3" count=1 conv=notrunc 2>/dev/null ||
		{ say "the driver refused $1"; return 1; }
}

sony() { # Sony's own loader, with the argument init gives it
	"$SONY" "$(getprop vendor.safe_volume.enabled)" >/dev/null 2>&1 ||
		{ say "load_volume_table failed"; return 1; }
}

apply() { # <switch value>
	if [ "$1" != true ]; then
		case "$(getprop $STATE)" in
		on | failed)
			if sony; then state off; say "Sony's tables back"; else state failed; fi ;;
		*) state off ;;
		esac
		return
	fi
	# Before Sony's loader has run there is nothing to lay over; its "stopped" runs this.
	[ "$(getprop init.svc.load_volume_table)" = stopped ] || { state waiting; return; }
	if [ "$(getprop vendor.safe_volume.enabled)" = $EU ]; then
		state eu
		say "EU volume limit on: Sony's tables stay"
		return
	fi
	if put ov_lowgain.tbl ovt 15738 && put ov_dsd_lowgain.tbl ovt_dsd 6300; then
		state on
		say "low gain on"
	else
		sony
		state failed
	fi
}

# init does not start a oneshot service that is still running, so a change that comes in
# while this runs is picked up here.
last=
while :; do
	want=$(getprop $SWITCH)
	now="$want $(getprop vendor.safe_volume.enabled) $(getprop init.svc.load_volume_table)"
	[ "$now" != "$last" ] || break
	apply "$want"
	last=$now
done
