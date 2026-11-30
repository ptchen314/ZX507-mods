package dev.walkman.zx507.modes;

import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * A tile whose state lives in system properties that init and its services change. Nothing
 * notifies an app of those, so the tile reads them twice a second while the panel shows it.
 */
abstract class PollingTile extends TileService {
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            update();
            mHandler.postDelayed(this, 500);
        }
    };

    @Override
    public void onStartListening() {
        AudioRoute.applyOnce(this);
        mHandler.removeCallbacks(mTick);
        mTick.run();
    }

    @Override
    public void onStopListening() {
        mHandler.removeCallbacks(mTick);
    }

    final void update() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        refresh(tile);
        tile.updateTile();
    }

    abstract void refresh(Tile tile);
}
