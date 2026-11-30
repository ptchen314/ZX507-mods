package dev.walkman.zx507.modes;

import android.bluetooth.BluetoothDevice;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the phone sends, as far as an app can tell. Android 13 has no API for the A2DP
 * sink's codec, so:
 * - LDAC: the kit's decoder adapter (ldac/bco.c) keeps bluetooth.zx507.ldac, with the rate,
 *   bits and the measured bitrate, while it decodes.
 * - Others: the stack logs the stream endpoint it accepted, "bta_av_setconfig_rsp: ...
 *   sep_idx=N", where N is its codec index. The system uid may read the log.
 * - The rate: the hidden BluetoothA2dpSink.getAudioConfig.
 */
final class BtCodec {
    private static final String LDAC = "bluetooth.zx507.ldac";
    private static final Pattern SETCONFIG =
            Pattern.compile("bta_av_setconfig_rsp.*\\bsep_idx=(\\d+)");

    private BtCodec() {}

    /** The sink codec indices of Android 13's btav_a2dp_codec_index_t. */
    static String name(int sep) {
        switch (sep) {
            case 7:
                return "SBC";
            case 8:
                return "AAC";
            case 9:
                return "LDAC";
            case 10:
                return "Opus";
            default:
                return null;
        }
    }

    /** {rate, bits, kbps} while the LDAC adapter decodes, or null. */
    static int[] ldac() {
        String[] f = Props.get(LDAC).trim().split(" ");
        if (f.length < 4) {
            return null;
        }
        try {
            long age = SystemClock.elapsedRealtime() / 1000 - Long.parseLong(f[3]);
            if (age < -1 || age > 6) {
                return null; // left by a Bluetooth process that has gone
            }
            return new int[] {Integer.parseInt(f[0]), Integer.parseInt(f[1]),
                    Integer.parseInt(f[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The codec index of the last stream endpoint the sink accepted, or -1. Blocks. */
    static int lastSinkSep() {
        Process p = null;
        int sep = -1;
        try {
            p = new ProcessBuilder("/system/bin/logcat", "-d", "-b", "main", "-v", "brief",
                    "-s", "bt_bta_av:I").redirectErrorStream(true).start();
            try (BufferedReader in = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = in.readLine()) != null; ) {
                    Matcher m = SETCONFIG.matcher(line);
                    if (m.find()) {
                        sep = Integer.parseInt(m.group(1));
                    }
                }
            }
            p.waitFor(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            return sep;
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
        return sep;
    }

    /** The sample rate the sink is configured for, or -1. */
    static int sampleRate(Object sink, BluetoothDevice device) {
        try {
            Object cfg = sink.getClass().getMethod("getAudioConfig", BluetoothDevice.class)
                    .invoke(sink, device);
            if (cfg == null) {
                return -1;
            }
            return (Integer) cfg.getClass().getMethod("getSampleRate").invoke(cfg);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }
}
