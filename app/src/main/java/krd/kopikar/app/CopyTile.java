package krd.kopikar.app;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

public class CopyTile extends TileService {
    @Override public void onStartListening() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(CopyService.instance != null ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }

    @Override public void onClick() {
        if (CopyService.instance != null) CopyService.instance.startFromTile();
        else Toast.makeText(this, "سەرەتا کۆپیکار لە ڕێکخستنەکان چالاک بکە", Toast.LENGTH_LONG).show();
    }
}
