#!/system/bin/sh
# USB DAC mode on the Android 13 GSI: the computer sees a UAC2 sound card ("ZX500 USB-DAC",
# stereo 24-bit, 44.1k-384k chosen by the host) and /system/bin/uac2bridge plays it out of
# the CXD3778GF. Adapted from remove/ZX500-USB-DAC's usb-dac.sh (GPL-2.0), which runs under
# KernelSU on stock; here init runs it (/system/etc/init/zx507-usbdac.rc):
#
#   sys.zx507.usbdac=1  ->  service zx507-usbdac       this script, "start"
#                           sys.zx507.usbdac.state=bound
#                       ->  service zx507-uac2bridge   the bridge, a child of init; it keeps
#                           sys.zx507.usbdac.info (rate, volume, mute) for the Modes app
#   sys.zx507.usbdac=0  ->  stop the bridge, service zx507-usbdac-off: this script, "stop"
#
# The ZX507 Modes quick-settings tile sets sys.zx507.usbdac; so can `adb shell setprop`.
# Nothing persists: after a reboot USB is back to MTP/adb. While the DAC is up, USB is the
# DAC only (no MTP, no adb over USB).
#
# Sound path: "start" pauses media playback until the codec's hi-res output is free (W.music
# holds it), saves the codec controls it changes (the mutes, output device, standby) and
# selects headphone out with the amp for the jack in use. "stop" puts them back, the amp
# chosen again from the jack and the analog mutes off, so the Walkman plays afterwards.
# While it runs, the bridge keeps the analog mutes off.
#
# Volume: the Walkman's own keys, as in W.music; the DAC starts at the level the Walkman was
# at. The computer's slider is not applied (the gadget offers it as a hardware volume, so
# the computer sends full scale and the bridge ignores the value); its mute is. Neither this
# script nor the bridge writes the master volume: Sony's volume service keeps its own level
# and steps from it on the next key press, so any level written behind it (the original
# lowered a high one to 30 %, and the computer's slider was applied) became a jump to the
# service's level, up to 120, at the first press. Any failure leaves the DAC gadget unbound
# and Android's own USB setting restored.
#
# Taking USB: on the ZX500 the vendor's USB HAL owns the gadget (sys.usb.configfs=2), and
# setting sys.usb.config does nothing. The script sets Android to charging, saves the HAL's
# links, and swaps the gadget in configfs; "stop" puts the links back. The original's
# sys.usb.config path stays for sys.usb.configfs=1.

G=/config/usb_gadget/g1
UDC=ci_hdrc.0
F=$G/functions/uac2.0
SAVE=/dev/.zx507-usbdac              # tmpfs: what to put back
MIXSAVE=/dev/.zx507-usbdac.mixer     # tmpfs: the codec controls before the start

state() { setprop sys.zx507.usbdac.state "$1"; }
fail() {
	echo "zx507-usbdac: $1" >&2
	setprop sys.zx507.usbdac.error "$1"
	# The rc's sys.zx507.usbdac=0 trigger stops the bridge and runs "stop", which unbinds
	# the gadget and puts USB back.
	setprop sys.zx507.usbdac 0
	exit 1
}

mixer() { tinymix -D 1 "$@" >/dev/null 2>&1; }

# The codec controls the start or the computer changes, by number: 13 playback mute,
# 15 analog playback mute, 16 analog stream mute, 24 output device, 34 standby. The start
# saves them from its mixer snapshot and stop puts them back (34 last: standby on suspends
# the codec, which then only stores the others). Sony's sound service keeps its own idea of
# these and does not write them again: without this, the end of USB DAC left the Walkman
# silent (analog playback mute on with music playing). The two analog mutes are always put
# back off, the state Android plays in; the service sets them on again itself if it wants
# them. The master volume (9) is not among them: only Sony's service writes it, in this mode
# too, so it is already where the service thinks. tinymix prints a switch as On/Off but
# takes it only as 1/0, so the values are saved as numbers.
PATH_CTLS="13 15 16 24 34"
save_path() { # <tinymix -D 1 snapshot>
	printf '%s\n' "$1" | awk -v ids=" $PATH_CTLS " '
		index(ids, " " $1 " ") { v = $NF; if (v == "On") v = 1; else if (v == "Off") v = 0
			print $1, v }' >$MIXSAVE
	[ "$(wc -l <$MIXSAVE)" -eq 5 ] || { rm -f $MIXSAVE; return 1; }
}
restore_path() {
	[ -s $MIXSAVE ] || return 0
	standby=
	while read -r id val; do
		case "$id" in
		15 | 16) val=0 ;;
		34) standby=$val; continue ;;
		esac
		mixer "$id" "$val"
	done <$MIXSAVE
	mixer 26 "$(pick_amp)"
	[ -n "$standby" ] && mixer 34 "$standby"
	rm -f $MIXSAVE
}

# An enum control's current value: tinymix prints every option and marks the current one,
# "jack status btl: >none btl". (Matching "btl" anywhere in that line, as before, picked the
# balanced amp with only the 3.5 mm jack in, and that jack stayed silent.)
cur_enum() { tinymix -D 1 "$1" 2>/dev/null | tr ' ' '\n' | sed -n 's/^>//p'; }

# The amp for whichever jack is in use: 4.4 mm balanced, else 3.5 mm, else balanced.
pick_amp() {
	case "$(cur_enum 33)" in btl) echo smaster-btl; return ;; esac
	case "$(cur_enum 32)" in *pin) echo smaster-se; return ;; esac
	echo smaster-btl
}

# The codec's hi-res path: card 1 device 0 (the bridge's) and device 2 (its low-power twin),
# which Sony's sound service uses for W.music's hi-res playback. While device 2 is open the
# bridge cannot open device 0 ("cannot set hw params: Invalid argument") and the DAC stays
# silent, so the start pauses media playback and waits for both to close. Android's own
# mixer is on device 1, a separate input of the codec, and may stay open.
hires_busy() {
	for d in 0 2; do
		case "$(head -1 /proc/asound/card1/pcm${d}p/sub0/status 2>/dev/null)" in
		closed | '') ;;
		*) return 0 ;;
		esac
	done
	return 1
}
free_hires() {
	hires_busy || return 0
	cmd media_session dispatch pause >/dev/null 2>&1 || input keyevent KEYCODE_MEDIA_PAUSE
	i=0
	while hires_busy; do
		i=$((i + 1))
		[ "$i" -le 80 ] || return 1
		sleep 0.1
	done
}

# configfs can accept a write and keep the old value: write, then read back. One write():
# configfs stores each write() whole, and toybox printf writes the value and the newline
# separately, so a string ends up empty and a number fails on "\n" (EINVAL). mksh's echo
# builtin writes once.
put() { echo "$2" >"$1" 2>/dev/null && [ "$(cat "$1" 2>/dev/null)" = "$2" ]; }

unbind_udc() {
	[ -e $G/UDC ] || return 1
	for i in 1 2 3; do
		printf '\n' >$G/UDC 2>/dev/null
		[ -z "$(cat $G/UDC 2>/dev/null)" ] && return 0
		sleep 0.1
	done
	return 1
}

wait_prop() { # <name> <value> <tenths of a second>
	i=0
	while [ "$(getprop "$1")" != "$2" ]; do
		i=$((i + 1))
		[ "$i" -le "$3" ] || return 1
		sleep 0.1
	done
}

usb_default() {
	c=$(getprop persist.sys.usb.config)
	case "$c" in '' | none) c=adb ;; esac
	echo "$c"
}

# Who builds the gadget. sys.usb.configfs=1: init, from sys.usb.config (init.usb.configfs.rc).
# The ZX500's vendor sets 2 on boot: its USB HAL (android.hardware.usb@1.1-service.imx,
# IUsbGadget 1.0) builds the gadget when Android's UsbDeviceManager asks, and init ignores
# sys.usb.config. Then this script takes the gadget over in configfs itself.
init_usb() { [ "$(getprop sys.usb.configfs)" = 1 ]; }

# The HAL's gadget has nothing but adb (or nothing at all), and is bound if it has anything.
hal_charging() {
	n=0
	for l in $G/configs/b.1/*; do
		[ -L "$l" ] || continue
		case "$(readlink "$l")" in */ffs.adb) n=1 ;; *) return 1 ;; esac
	done
	[ "$n" = 0 ] || [ -n "$(cat $G/UDC 2>/dev/null)" ]
}

# configfs resolves a symlink's target from the writer's working directory, so the links
# are saved as name and function, and made again with absolute targets.
save_links() {
	: >$SAVE/links
	for l in $G/configs/b.1/*; do
		[ -L "$l" ] || continue
		t=$(readlink "$l")
		printf '%s %s\n' "${l##*/}" "${t##*/}" >>$SAVE/links
	done
	cat $G/configs/b.1/strings/0x409/configuration >$SAVE/configuration 2>/dev/null
}

# Put the HAL's gadget back as it was, then Android's own functions (MTP and so on, which
# the start set to charging). If the copy does not bind, the HAL builds it again: Android
# skips a request for the functions it already has, so it is asked for MTP first.
give_back() {
	f=$(cat $SAVE/functions 2>/dev/null)
	bound=1
	if [ -s $SAVE/links ]; then
		while read -r name func; do
			[ -n "$func" ] && ln -s "$G/functions/$func" "$G/configs/b.1/$name"
		done <$SAVE/links
		[ -s $SAVE/configuration ] &&
			put $G/configs/b.1/strings/0x409/configuration "$(cat $SAVE/configuration)"
		bound=0
		for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
			echo $UDC >$G/UDC 2>/dev/null
			[ "$(cat $G/UDC 2>/dev/null)" = $UDC ] && { bound=1; break; }
			sleep 0.1
		done
	fi
	if [ "$bound" = 0 ]; then
		echo "zx507-usbdac: the saved gadget did not bind; asking Android for it" >&2
		[ -n "$f" ] || { svc usb setFunctions mtp >/dev/null 2>&1; sleep 1; }
	fi
	[ "$bound" = 1 ] && [ -z "$f" ] || svc usb setFunctions $f >/dev/null 2>&1
}

start() {
	state starting
	setprop sys.zx507.usbdac.error ""
	setprop sys.zx507.usbdac.info ""     # the bridge's status line (uac2bridge.c)
	[ -x /system/bin/uac2bridge ] || fail "no /system/bin/uac2bridge"
	[ -e $G/UDC ] || fail "no USB gadget at $G"
	free_hires || fail "the hi-res output is in use (W.music?)"

	# Before USB is touched: one mixer snapshot.
	snap=
	for i in 1 2 3 4 5 6 7 8 9 10; do
		snap=$(tinymix -D 1 2>/dev/null) && [ -n "$snap" ] && break
		sleep 0.1
	done
	hw=$(printf '%s\n' "$snap" | awk '$4=="master" && $5=="volume"{print $NF}')
	case "$hw" in '' | *[!0-9]*) fail "cannot read master volume" ;; esac
	[ "$hw" -le 120 ] || fail "master volume $hw out of range"
	case "$(printf '%s\n' "$snap" | awk '$4=="playback" && $5=="mute"{print $NF}')" in
	On) mute=1 ;;
	Off) mute=0 ;;
	*) fail "cannot read playback mute" ;;
	esac
	save_path "$snap" || fail "cannot save the codec controls"

	# Remember what to put back, then let init take the ordinary gadget down. $SAVE
	# existing is what tells "stop" that USB has to be given back.
	mkdir -p $SAVE || fail "cannot create $SAVE"
	cat $G/strings/0x409/product >$SAVE/product 2>/dev/null
	cat $G/strings/0x409/serialnumber >$SAVE/serial 2>/dev/null
	state usb-down
	if init_usb; then
		setprop sys.usb.config none
		wait_prop sys.usb.state none 50 || fail "USB did not go to none"
	else
		# Charging first: with nothing but adb applied, Android has nothing to restore
		# when it sees this gadget disconnect, and leaves configfs alone.
		f=$(svc usb getFunctions 2>/dev/null)
		case "$f" in *[!a-z,]*) fail "cannot read Android's USB functions ($f)" ;; esac
		printf '%s\n' "$f" >$SAVE/functions
		if [ -n "$f" ]; then
			svc usb setFunctions >/dev/null 2>&1 || fail "cannot set USB to charging"
			i=0
			until hal_charging; do
				i=$((i + 1))
				[ "$i" -le 50 ] || fail "USB did not go to charging"
				sleep 0.1
			done
			sleep 1 # the HAL binds last; let it finish before taking the gadget
		fi
		save_links
	fi
	unbind_udc || fail "cannot unbind the UDC"
	for l in $G/configs/b.1/*; do [ -L "$l" ] && rm -f "$l"; done

	serial=$(getprop ro.serialno)
	[ -n "$serial" ] || fail "no serial number"
	# Hosts cache per-device audio settings by serial; the DAC gets its own.
	put $G/strings/0x409/serialnumber "${serial}DAC" || fail "serialnumber readback mismatch"
	put $G/strings/0x409/product "ZX500 USB-DAC" || fail "product readback mismatch"
	mkdir -p $F || fail "cannot create the uac2 function"
	put $F/c_chmask 3 || fail "c_chmask readback mismatch"
	put $F/c_srate 48000 || fail "c_srate readback mismatch"
	put $F/c_ssize 3 || fail "c_ssize readback mismatch"
	# The hardware volume the computer sees: -60..0 dB, at 0 dB. The bridge does not apply it
	# (the Walkman's keys set the level), but offering it keeps the computer from scaling the
	# samples itself. c_volume_max first: the kernel clamps c_volume to it.
	put $F/c_volume_max 0 || fail "c_volume_max readback mismatch"
	put $F/c_volume 0 || fail "c_volume readback mismatch"
	put $F/c_mute "$mute" || fail "c_mute readback mismatch"
	put $G/configs/b.1/strings/0x409/configuration "USB-DAC" || fail "configuration readback mismatch"
	ln -s $F $G/configs/b.1/f1 || fail "config link failed"
	# The vendor's HAL retries binding an unbound gadget by itself; it may get there first.
	echo $UDC >$G/UDC 2>/dev/null || [ "$(cat $G/UDC 2>/dev/null)" = $UDC ] || fail "UDC bind failed"

	# Output path: headphone out, the amp for whichever jack is in use. The current mute
	# state is kept (seeded into the Feature Unit above), never forced off. stop puts these
	# back (restore_path).
	amp=$(pick_amp)
	mixer 24 headphone
	mixer 26 "$amp"
	mixer 15 0
	mixer 16 0
	mixer 34 0

	if ! init_usb; then
		# Android debounces the disconnect above for a second; if the host took longer to
		# enumerate, and USB debugging is off, Android rebuilds its own gadget over this one.
		sleep 1.5
		[ -L $G/configs/b.1/f1 ] && [ "$(cat $G/UDC 2>/dev/null)" = $UDC ] ||
			fail "Android took USB back"
	fi

	state bound
	wait_prop init.svc.zx507-uac2bridge running 40 || fail "bridge did not start"
	state on
	echo "zx507-usbdac: on, amp $amp, volume $hw (the Walkman's keys), UDC $(cat $G/UDC)"
}

stop() {
	# The bridge is already stopped (rc). Unbind first: never leave a bound function with
	# nobody reading it.
	if [ -d $F ] || [ "$(cat $G/configs/b.1/strings/0x409/configuration 2>/dev/null)" = USB-DAC ]; then
		unbind_udc || { state stuck; echo "zx507-usbdac: UDC still bound" >&2; exit 1; }
		for l in $G/configs/b.1/*; do [ -L "$l" ] && rm -f "$l"; done
		rmdir $F 2>/dev/null
	fi
	restore_path
	# Give USB back to Android, unless the start failed before it took USB.
	if [ -d $SAVE ]; then
		[ -s $SAVE/product ] && put $G/strings/0x409/product "$(cat $SAVE/product)"
		[ -s $SAVE/serial ] && put $G/strings/0x409/serialnumber "$(cat $SAVE/serial)"
		if init_usb; then
			rm -rf $SAVE
			setprop sys.usb.config none
			wait_prop sys.usb.state none 50
			setprop sys.usb.config "$(usb_default)"
		else
			give_back
			rm -rf $SAVE
		fi
	fi
	setprop sys.zx507.usbdac.info ""
	state off
}

status() {
	echo "requested=$(getprop sys.zx507.usbdac) state=$(getprop sys.zx507.usbdac.state)" \
		"error=$(getprop sys.zx507.usbdac.error)"
	echo "bridge=$(getprop init.svc.zx507-uac2bridge) usb=$(getprop sys.usb.state) UDC=$(cat $G/UDC 2>/dev/null)"
	echo "host rate=$(tinymix -D 2 2>/dev/null | awk '/Capture Current Rate/{print $NF}')" \
		"volume=$(tinymix -D 2 2>/dev/null | awk '/Capture Host Volume/{print $NF}') (not applied)" \
		"mute=$(tinymix -D 2 2>/dev/null | awk '/Capture Host Mute/{print $NF}')"
	echo "bridge info (rate volume mute)=$(getprop sys.zx507.usbdac.info)"
}

case "${1:-status}" in
start) start ;;
stop) stop ;;
status) status ;;
*) echo "usage: $0 start|stop|status" >&2; exit 1 ;;
esac
