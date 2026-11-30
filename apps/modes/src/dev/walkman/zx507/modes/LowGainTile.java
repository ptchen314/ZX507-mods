package dev.walkman.zx507.modes;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.service.quicksettings.Tile;
import android.util.Log;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

/**
 * Low gain: Walkman One's low-gain volume curves, in an image built with LOW_GAIN_TABLES=
 * (scripts/lowgain-gsi.sh; the tile is unavailable without them).
 * persist.sys.zx507.tuning.lowgain is the switch. zx507-lowgain.sh loads the tables and
 * reports in sys.zx507.tuning.lowgain.state (on, off, eu, waiting, failed).
 *
 * Every register of every step of low gain is at or below Sony's, so turning it on only
 * makes the Walkman quieter. Turning it off puts Sony's curve back at the same step, so the
 * tile first turns the volume down, through Sony's own MasterVolumeService, to the step that
 * lowgain-off-steps gives for it: there Sony's tables are nowhere louder than low gain was.
 * If that does not work, low gain stays on and the tile says why.
 */
public class LowGainTile extends PollingTile {
    private static final String TAG = "ZX507LowGain";
    private static final String SWITCH = "persist.sys.zx507.tuning.lowgain";
    private static final String STATE = "sys.zx507.tuning.lowgain.state";
    private static final String STEPS = "/system/etc/zx507/tuning/lowgain-off-steps";
    private static final int MAX_STEP = 120;

    // IMasterVolumeService (VolumeCtrlPanelApp), from its generated stub.
    private static final String PANEL = "com.sony.walkman.volumectrlpanel";
    private static final String DESCRIPTOR = PANEL + ".IMasterVolumeService";
    private static final int TX_SET_MASTER_VOLUME = 3; // int (int): 1 set, 2 alert showing
    private static final int TX_GET_MASTER_VOLUME = 4;

    private int[] mSteps; // null: not in this build
    private IBinder mVolume;
    private String mNote; // the last switch-off, until the next click

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            mVolume = service;
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mVolume = null;
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mSteps = readSteps();
        if (mSteps != null) {
            Intent service = new Intent(PANEL + ".MasterVolumeService")
                    .setComponent(new ComponentName(PANEL, PANEL + ".MasterVolumeService"));
            if (!bindService(service, mConnection, Context.BIND_AUTO_CREATE)) {
                Log.w(TAG, "cannot bind " + service.getComponent());
            }
        }
    }

    @Override
    public void onDestroy() {
        if (mSteps != null) {
            unbindService(mConnection);
        }
        super.onDestroy();
    }

    /** 121 steps, each at or below its own; anything else and the tile stays unavailable. */
    private static int[] readSteps() {
        int[] steps = new int[MAX_STEP + 1];
        try (BufferedReader in = new BufferedReader(new FileReader(STEPS))) {
            for (int s = 0; s <= MAX_STEP; s++) {
                String line = in.readLine();
                steps[s] = line == null ? -1 : Integer.parseInt(line.trim());
                if (steps[s] < 0 || steps[s] > s) {
                    Log.w(TAG, STEPS + ": bad step " + s);
                    return null;
                }
            }
            return in.readLine() == null ? steps : null;
        } catch (IOException | NumberFormatException e) {
            return null;
        }
    }

    @Override
    public void onClick() {
        if (mSteps == null) {
            return;
        }
        if (!"true".equals(Props.get(SWITCH))) {
            mNote = null;
            Props.set(SWITCH, "true");
        } else if ("eu".equals(Props.get(STATE))) {
            // Low gain never went in: Sony's tables are already the ones in the driver.
            mNote = null;
            Props.set(SWITCH, "false");
        } else {
            mNote = turnDown();
            if (mNote.startsWith("!")) {
                mNote = mNote.substring(1);
            } else {
                Props.set(SWITCH, "false");
            }
        }
        update();
    }

    /** The note for the tile; "!" first means low gain has to stay on. */
    private String turnDown() {
        if (mVolume == null) {
            return "!" + getString(R.string.lowgain_no_volume);
        }
        try {
            int now = call(TX_GET_MASTER_VOLUME, -1);
            if (now < 0 || now > MAX_STEP) {
                return "!" + getString(R.string.lowgain_no_volume);
            }
            int target = mSteps[now];
            if (target == now) {
                return getString(R.string.lowgain_off);
            }
            if (call(TX_SET_MASTER_VOLUME, target) == 2) {
                return "!" + getString(R.string.lowgain_alert);
            }
            int after = call(TX_GET_MASTER_VOLUME, -1);
            if (after < 0 || after > target) {
                return "!" + getString(R.string.lowgain_no_volume);
            }
            return getString(R.string.lowgain_turned_down, now, after);
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "IMasterVolumeService", e);
            return "!" + getString(R.string.lowgain_no_volume);
        }
    }

    private int call(int code, int arg) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            if (arg >= 0) {
                data.writeInt(arg);
            }
            mVolume.transact(code, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    @Override
    void refresh(Tile tile) {
        if (mSteps == null) {
            tile.setState(Tile.STATE_UNAVAILABLE);
            tile.setSubtitle(getString(R.string.lowgain_unavailable));
            return;
        }
        boolean on = "true".equals(Props.get(SWITCH));
        String state = Props.get(STATE);
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        int text;
        if (!on) {
            text = R.string.lowgain_off;
        } else if ("on".equals(state)) {
            text = R.string.lowgain_on;
        } else if ("eu".equals(state)) {
            text = R.string.lowgain_eu;
        } else if ("waiting".equals(state)) {
            text = R.string.lowgain_waiting;
        } else if ("failed".equals(state)) {
            text = R.string.lowgain_failed;
        } else {
            text = R.string.lowgain_busy;
        }
        tile.setSubtitle(mNote != null ? mNote : getString(text));
    }
}
