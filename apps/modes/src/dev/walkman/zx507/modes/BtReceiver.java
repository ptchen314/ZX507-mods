package dev.walkman.zx507.modes;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;

/**
 * Bluetooth receiver mode: a phone streams to the Walkman (A2DP sink, AVRCP controller) in
 * place of the Walkman streaming to headphones. persist.sys.zx507.bt_receiver is the switch;
 * zx507-btreceiver.rc sets the bluetooth.profile.* properties from it, which the Bluetooth
 * stack reads when it starts, so a running Bluetooth is turned off and on again. The tile
 * and the receiver screen share this, in one process.
 */
final class BtReceiver {
    private static final String SWITCH = "persist.sys.zx507.bt_receiver";
    private static final String SINK = "bluetooth.profile.a2dp.sink.enabled";
    private static volatile boolean sRestarting;

    private BtReceiver() {}

    static boolean isOn() {
        return "true".equals(Props.get(SWITCH));
    }

    static boolean isRestarting() {
        return sRestarting;
    }

    static BluetoothAdapter adapter(Context c) {
        BluetoothManager bm = c.getSystemService(BluetoothManager.class);
        return bm == null ? null : bm.getAdapter();
    }

    /** Returns false while a restart is still running. */
    static boolean set(Context c, boolean on) {
        if (sRestarting) {
            return false;
        }
        Props.set(SWITCH, on ? "true" : "false");
        BluetoothAdapter adapter = adapter(c);
        // A stack still turning on has read the profiles already, so it needs the restart too.
        // (On 2026-11-30 a tap 3 s after the previous one found it turning on, skipped the
        // restart, and the receiver stayed an A2DP source with the switch on.)
        int state = adapter == null ? BluetoothAdapter.STATE_OFF : adapter.getState();
        if (state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_TURNING_ON) {
            sRestarting = true;
            new Thread(() -> restart(adapter), "zx507-bt-restart").start();
        }
        return true;
    }

    @SuppressWarnings("deprecation") // enable/disable stay open to system apps on Android 13
    private static void restart(BluetoothAdapter adapter) {
        try {
            boolean on;
            do {
                on = isOn();
                // init applies the profile properties right after the switch changes.
                for (int i = 0; i < 30 && !String.valueOf(on).equals(Props.get(SINK)); i++) {
                    sleep(100);
                }
                waitWhile(adapter, BluetoothAdapter.STATE_TURNING_ON, 100);
                adapter.disable();
                waitUntil(adapter, BluetoothAdapter.STATE_OFF, 100);
                adapter.enable();
                // Done only once it is on: until then a tap would see it off and skip the
                // restart it needs.
                waitUntil(adapter, BluetoothAdapter.STATE_ON, 150);
            } while (on != isOn()); // the switch moved meanwhile (adb, another screen)
        } finally {
            sRestarting = false;
        }
    }

    private static void waitWhile(BluetoothAdapter adapter, int state, int tenths) {
        for (int i = 0; i < tenths && adapter.getState() == state; i++) {
            sleep(100);
        }
    }

    private static void waitUntil(BluetoothAdapter adapter, int state, int tenths) {
        for (int i = 0; i < tenths && adapter.getState() != state; i++) {
            sleep(100);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
