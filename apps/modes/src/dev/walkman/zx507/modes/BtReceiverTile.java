package dev.walkman.zx507.modes;

import android.content.Intent;
import android.service.quicksettings.Tile;

/** The Bluetooth receiver tile (BtReceiver). Turning it on opens the receiver screen. */
public class BtReceiverTile extends PollingTile {
    @Override
    @SuppressWarnings("deprecation") // the Intent form is the one Android 13 has
    public void onClick() {
        boolean on = !BtReceiver.isOn();
        if (BtReceiver.set(this, on) && on) {
            startActivityAndCollapse(new Intent(this, BtReceiverActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        update();
    }

    @Override
    void refresh(Tile tile) {
        boolean on = BtReceiver.isOn();
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(getString(BtReceiver.isRestarting() ? R.string.btreceiver_restarting
                : on ? R.string.btreceiver_on : R.string.btreceiver_off));
    }
}
