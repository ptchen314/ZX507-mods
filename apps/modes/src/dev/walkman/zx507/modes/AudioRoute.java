package dev.walkman.zx507.modes;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.util.Log;

import java.util.List;

/**
 * Keeps music on the Walkman's own output while headphones are in.
 *
 * A screen viewer over adb (scrcpy by default) records the "remote submix", and while that
 * recording runs Android 13's audio policy sends all media to the submix instead of the
 * headphone jack: the Walkman goes silent and the computer plays it. A preferred device for
 * the media strategy comes first in that policy whenever it is connected, so this sets the
 * wired headphone output (both jacks report as one) as that device. The viewer then records
 * silence. With the headphones out, routing is Android's own.
 *
 * Side effect: with headphones in, music stays on them even if Bluetooth headphones connect.
 * persist.sys.zx507.keep_audio=false takes the preference away.
 *
 * AudioService keeps the preference until a reboot (and puts it back if audioserver
 * restarts), so it is set at boot and whenever a tile or page of this app starts. The calls
 * are system APIs, by reflection; the system uid holds MODIFY_AUDIO_ROUTING.
 */
final class AudioRoute {
    private static final String TAG = "ZX507AudioRoute";
    private static final String SWITCH = "persist.sys.zx507.keep_audio";
    private static final int ROLE_OUTPUT = 2; // AudioDeviceAttributes.ROLE_OUTPUT

    private static boolean sApplied;

    private AudioRoute() {}

    /** Once per process: AudioService keeps it from then on. */
    static synchronized void applyOnce(Context c) {
        if (!sApplied) {
            sApplied = true;
            apply(c);
        }
    }

    static void apply(Context c) {
        try {
            AudioManager am = c.getSystemService(AudioManager.class);
            Object strategy = mediaStrategy();
            if (am == null || strategy == null) {
                Log.w(TAG, "no media strategy");
                return;
            }
            Class<?> strategyClass = Class.forName("android.media.audiopolicy.AudioProductStrategy");
            if ("false".equals(Props.get(SWITCH))) {
                AudioManager.class.getMethod("removePreferredDeviceForStrategy", strategyClass)
                        .invoke(am, strategy);
                return;
            }
            Class<?> attrs = Class.forName("android.media.AudioDeviceAttributes");
            Object headphones = attrs.getConstructor(int.class, int.class, String.class)
                    .newInstance(ROLE_OUTPUT, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, "");
            AudioManager.class.getMethod("setPreferredDeviceForStrategy", strategyClass, attrs)
                    .invoke(am, strategy, headphones);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "cannot set the media output", e);
        }
    }

    private static Object mediaStrategy() throws ReflectiveOperationException {
        AudioAttributes media = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).build();
        List<?> all = (List<?>) AudioManager.class.getMethod("getAudioProductStrategies")
                .invoke(null);
        for (Object s : all) {
            if ((Boolean) s.getClass().getMethod("supportsAudioAttributes", AudioAttributes.class)
                    .invoke(s, media)) {
                return s;
            }
        }
        return null;
    }
}
