package dev.walkman.zx507.modes;

import android.app.AlertDialog;
import android.media.AudioManager;
import android.os.PowerManager;
import android.service.quicksettings.Tile;
import android.util.Log;

/**
 * Auto DSEE: Sony's DSEE Ultimate for every app, not only W.music, with the source's rate
 * deciding: 44.1/48 kHz goes through DSEE, anything higher skips it at its own rate.
 *
 * DSEE runs in the vendor audio HAL (audio.primary.icx1295.so), on two filter chains:
 * HighRes for the direct output (W.music's) and StdRes for Android's mixer. The DSEE filter
 * takes 44.1 or 48 kHz input only and raises it four times (Dsx::ResolveLibConfig), so on the
 * HighRes chain it already skips hi-res by itself. Two things kept it off the StdRes chain:
 * - The HAL enables it there only if persist.vendor.audio.mixerthread.res reads "std" when
 *   the HAL starts (SoundServiceBridge::ResolveRegData; "FCM[StdRes]: Disables DSEE"
 *   otherwise). That is the vendor's default.
 * - The kit ran the mixer at up to 192 kHz (persist.sys.zx507.highres_mixer=true,
 *   gsi-init/zx507-audio.rc): everything reached the HAL at 192 kHz.
 *
 * On sets persist.sys.zx507.highres_mixer=false. From the next boot:
 * - the mixer is the vendor's standard one, 48 kHz 16 bit, and init sets mixerthread.res=std:
 *   44.1/48 kHz apps (streaming, the receiver with SBC/AAC) get DSEE when it is on in Sony's
 *   Sound adjustment;
 * - init binds a policy manager that opens a direct output for PCM above 48 kHz (AOSP's
 *   threshold is 192 kHz; scripts/compat-gsi.sh): a hi-res track plays at its own rate on
 *   the vendor's direct port, the HighRes chain, which skips DSEE for it. The port takes one
 *   stream at a time (W.music's included); a second hi-res track goes to the mixer, at
 *   48 kHz, as do formats the port does not take (float).
 * Off puts the hi-res mixer back and DSEE on W.music only. USB DAC is the same either way.
 *
 * Both are set at boot, so a change waits for a restart; the tile offers one. Its state is
 * the request; the mixer's actual rate (AudioManager's OUTPUT_SAMPLE_RATE) says whether the
 * restart is still due.
 */
public class DseeTile extends PollingTile {
    private static final String TAG = "ZX507Dsee";
    private static final String SWITCH = "persist.sys.zx507.highres_mixer";
    private static final int STD_RATE = 48000;

    /** True when every app is to get DSEE: the standard mixer from the next boot. */
    static boolean requested() {
        return "false".equals(Props.get(SWITCH));
    }

    /** The primary mixer's rate now, 0 if unknown. */
    private int mixerRate() {
        AudioManager am = getSystemService(AudioManager.class);
        String rate = am == null ? null : am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE);
        try {
            return rate == null ? 0 : Integer.parseInt(rate);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A restart is due: the mixer running now is not the one asked for. */
    private boolean pending() {
        int rate = mixerRate();
        return rate > 0 && (rate <= STD_RATE) != requested();
    }

    @Override
    public void onClick() {
        Props.set(SWITCH, requested() ? "true" : "false");
        update();
        if (pending()) {
            offerRestart();
        }
    }

    private void offerRestart() {
        AlertDialog dialog = new AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.dsee_label)
                .setMessage(requested() ? R.string.dsee_restart_on : R.string.dsee_restart_off)
                .setPositiveButton(R.string.dsee_restart_now, (d, w) -> restart())
                .setNegativeButton(R.string.dsee_restart_later, null)
                .create();
        showDialog(dialog);
    }

    private void restart() {
        try {
            getSystemService(PowerManager.class).reboot(null);
        } catch (RuntimeException e) {
            Log.w(TAG, "reboot", e);
        }
    }

    @Override
    void refresh(Tile tile) {
        boolean on = requested();
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(getString(pending() ? R.string.dsee_pending
                : on ? R.string.dsee_on : R.string.dsee_off));
    }
}
