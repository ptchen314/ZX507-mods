package dev.walkman.zx507.modes;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

/**
 * What a long press on one of the app's tiles opens. SystemUI asks the package for one
 * activity that handles QS_TILE_PREFERENCES and names the tile in EXTRA_COMPONENT_NAME, so
 * this one sends the USB DAC and receiver tiles to their pages, DSEE all apps to Sony's
 * Sound adjustment (where DSEE Ultimate is switched on), and Low gain to the app's settings,
 * which is what a long press opened before.
 */
public class TilePrefs extends Activity {
    private static final String SOUND_ADJUSTMENT = "com.sony.walkman.soundeffectapp";

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ComponentName tile = getIntent().getParcelableExtra(Intent.EXTRA_COMPONENT_NAME);
        String cls = tile == null ? "" : tile.getClassName();
        Intent next = null;
        if (cls.equals(UsbDacTile.class.getName())) {
            next = new Intent(this, UsbDacActivity.class);
        } else if (cls.equals(BtReceiverTile.class.getName())) {
            next = new Intent(this, BtReceiverActivity.class);
        } else if (cls.equals(DseeTile.class.getName())) {
            next = getPackageManager().getLaunchIntentForPackage(SOUND_ADJUSTMENT);
        }
        if (next == null) {
            next = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null));
        }
        startActivity(next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }
}
