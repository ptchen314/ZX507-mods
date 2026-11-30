package dev.walkman.zx507.modes;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * At boot: keep music on the Walkman's headphone output (AudioRoute), and make ZX507 Home the
 * home app the first time (HomeDefault).
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            AudioRoute.apply(context);
            HomeDefault.claimOnce(context, goAsync());
        }
    }
}
