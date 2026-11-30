#!/system/bin/sh
# Quick Settings starts with the five tiles of gsi-overlays/qstiles, then ZX507
# Modes' three (USB DAC, BT receiver, Low gain), so the modes are there without
# the tile editor. The five come first: the collapsed shade shows the first four.
# On a debuggable build SystemUI appends its memory tile (dbg:mem) to the default
# and stores the list before boot completes, so the list is written once here
# without it. Tiles the owner arranges later are left alone.
#
# The Modes tiles are not in the overlay's default: before the first unlock the
# app's services may not resolve, and SystemUI drops and saves back tiles it
# finds unavailable. At boot completed they resolve.

FIVE=internet,bt,dnd,rotation,battery
M=dev.walkman.zx507.modes
TILES="$FIVE,custom($M/.UsbDacTile),custom($M/.BtReceiverTile),custom($M/.LowGainTile)"

[ "$(getprop persist.zx507.qs_tiles_default)" = 1 ] && exit 0
case "$(settings get secure sysui_qs_tiles)" in
null | "$FIVE" | "$FIVE,dbg:mem")
	settings put secure sysui_qs_tiles "$TILES"
	log -p i -t zx507-qstiles "Quick Settings set to $TILES"
	;;
esac
setprop persist.zx507.qs_tiles_default 1
