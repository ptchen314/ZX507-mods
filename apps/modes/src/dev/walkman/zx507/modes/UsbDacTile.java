package dev.walkman.zx507.modes;

import android.content.Intent;
import android.service.quicksettings.Tile;

/** The USB DAC tile (UsbDac). Turning it on opens the USB DAC screen. */
public class UsbDacTile extends PollingTile {
    @Override
    @SuppressWarnings("deprecation") // the Intent form is the one Android 13 has
    public void onClick() {
        boolean on = !UsbDac.requested();
        UsbDac.request(on);
        if (on) {
            startActivityAndCollapse(new Intent(this, UsbDacActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        update();
    }

    @Override
    void refresh(Tile tile) {
        String state = Props.get(UsbDac.STATE);
        String error = Props.get(UsbDac.ERROR);
        boolean on = "on".equals(state);
        boolean starting = UsbDac.requested() && !on;
        tile.setState(on || starting ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (on) {
            tile.setSubtitle(getString(R.string.usbdac_on));
        } else if (starting || "stopping".equals(state)) {
            tile.setSubtitle(getString(R.string.usbdac_busy));
        } else if ("stuck".equals(state)) {
            tile.setSubtitle(getString(R.string.usbdac_failed, "USB still bound"));
        } else if (!error.isEmpty()) {
            tile.setSubtitle(getString(R.string.usbdac_failed, error));
        } else {
            tile.setSubtitle(getString(R.string.usbdac_off));
        }
    }
}
