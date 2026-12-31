package ir.hamid.xrayvpn;

import android.annotation.TargetApi;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * v4.9 Quick Settings tile: one tap toggles the VPN with the
 * saved settings (see QuickToggle); the tile shows
 * active/inactive from the service's static state. TileService
 * is API 24+, matching minSdk. requestListeningState (API 26+)
 * is guarded so older phones simply refresh on panel open.
 */
@TargetApi(24)
public class HexTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        QuickToggle.toggle(this);
        // State flips asynchronously (connect worker); show the
        // target state now, the service refreshes again on its
        // own transitions via requestUpdate.
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean active = QuickToggle.isActive();
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel("Hex Pro VPN");
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(VpnEngineService.running
                    ? I18n.t(VpnEngineService.engineLabel)
                    : VpnEngineService.connecting
                            ? I18n.t("در حال اتصال…") : "");
        }
        try {
            int iconId = getResources().getIdentifier(
                    "ic_tile", "drawable", getPackageName());
            if (iconId != 0) {
                tile.setIcon(Icon.createWithResource(this, iconId));
            }
        } catch (Exception ignored) {
            // Keep the system default tile icon.
        }
        tile.updateTile();
    }

    /** Ask the system to rebind the tile so its state refreshes
     *  (API 26+; no-op below, and never fatal). */
    public static void requestUpdate(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            TileService.requestListeningState(ctx,
                    new ComponentName(ctx, HexTileService.class));
        } catch (Exception ignored) {
            // Tile not added / system busy: panel open refreshes.
        }
    }
}
