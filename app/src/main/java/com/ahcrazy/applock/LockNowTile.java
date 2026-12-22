package com.ahcrazy.applock;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** Quick Settings tile that ends every relock delay at once. Locking needs no PIN. */
public class LockNowTile extends TileService {

    @Override
    public void onStartListening() {
        Tile tile = getQsTile();
        if (tile != null) {
            tile.setState(AppLockSettings.isProtectionEnabled(this)
                    ? Tile.STATE_INACTIVE : Tile.STATE_UNAVAILABLE);
            tile.updateTile();
        }
    }

    @Override
    public void onClick() {
        // Same as turning the screen off: every opened app has to be unlocked again.
        LockStateManager.getInstance().onScreenOff();
        Toast.makeText(this, R.string.locked_now, Toast.LENGTH_SHORT).show();
    }
}
