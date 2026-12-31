package ir.hamid.xrayvpn;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.VpnService;
import android.os.Build;

import java.util.List;

/**
 * v4.9 shared one-tap toggle for the home-screen widget and the
 * Quick Settings tile. Stopping is always safe. Starting replays
 * exactly the saved preferences the main screen would use
 * (engine/scan/Psiphon region+protocol+workers/selected profile)
 * and only when the system VPN permission is already granted;
 * otherwise it opens the app so the permission dialog can run
 * there (a widget/tile cannot show it). No new authority: this
 * is the same START intent MainActivity.launchService sends.
 */
final class QuickToggle {

    private QuickToggle() {}

    static boolean isActive() {
        return VpnEngineService.running || VpnEngineService.connecting;
    }

    static void toggle(Context ctx) {
        if (isActive()) {
            Intent stop = new Intent(ctx, VpnEngineService.class);
            stop.setAction(VpnEngineService.ACTION_STOP);
            ctx.startService(stop);
            return;
        }
        if (VpnService.prepare(ctx) != null) {
            Intent open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(open);
            return;
        }
        SharedPreferences prefs =
                ctx.getSharedPreferences("hamid_vpn_pro", Context.MODE_PRIVATE);
        String engine = prefs.getString("engine", "auto");
        if ("aether".equals(engine)) engine = "auto"; // v4.6 legacy
        Intent i = new Intent(ctx, VpnEngineService.class);
        i.setAction(VpnEngineService.ACTION_START);
        i.putExtra(VpnEngineService.EXTRA_ENGINE, engine);
        i.putExtra(VpnEngineService.EXTRA_SCAN,
                prefs.getString("scan", "balanced"));
        i.putExtra(VpnEngineService.EXTRA_RESCAN, false);
        i.putExtra(VpnEngineService.EXTRA_NEW_KEY, false);
        i.putExtra(VpnEngineService.EXTRA_PSIPHON_REGION,
                prefs.getString("psiphon_region", ""));
        i.putExtra(VpnEngineService.EXTRA_PSIPHON_PROTOCOL,
                prefs.getString("psiphon_protocol", "auto"));
        i.putExtra(VpnEngineService.EXTRA_PSIPHON_WORKERS,
                prefs.getInt("psiphon_workers", 0));
        String link = Store.selectedLink(ctx);
        if (link != null && !link.isEmpty()) {
            List<Profile> profiles = Store.load(ctx);
            for (Profile p : profiles) {
                if (link.equals(p.link)) {
                    i.putExtra(VpnEngineService.EXTRA_PROFILE_LINK, p.link);
                    i.putExtra(VpnEngineService.EXTRA_PROFILE_NAME, p.name);
                    break;
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }
}
