package dev.walkman.zx507.modes;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * Reads the Walkman's volume step (0-120) from Sony's MasterVolumeService
 * (VolumeCtrlPanelApp), the one the volume keys set. Transaction 4 is getMasterVolume, from
 * the service's generated stub (LowGainTile also sets it).
 */
final class MasterVolume implements ServiceConnection {
    private static final String PANEL = "com.sony.walkman.volumectrlpanel";
    private static final String DESCRIPTOR = PANEL + ".IMasterVolumeService";
    private static final int TX_GET_MASTER_VOLUME = 4;

    private final Context mContext;
    private IBinder mService;
    private boolean mBound;

    MasterVolume(Context c) {
        mContext = c;
    }

    void bind() {
        if (!mBound) {
            Intent i = new Intent(PANEL + ".MasterVolumeService")
                    .setComponent(new ComponentName(PANEL, PANEL + ".MasterVolumeService"));
            mBound = mContext.bindService(i, this, Context.BIND_AUTO_CREATE);
        }
    }

    void unbind() {
        if (mBound) {
            mContext.unbindService(this);
            mBound = false;
            mService = null;
        }
    }

    /** The step, or -1. */
    int get() {
        IBinder s = mService;
        if (s == null) {
            return -1;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            s.transact(TX_GET_MASTER_VOLUME, data, reply, 0);
            reply.readException();
            int v = reply.readInt();
            return v >= 0 && v <= VolumeRing.MAX ? v : -1;
        } catch (RemoteException | RuntimeException e) {
            return -1;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        mService = service;
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        mService = null;
    }
}
