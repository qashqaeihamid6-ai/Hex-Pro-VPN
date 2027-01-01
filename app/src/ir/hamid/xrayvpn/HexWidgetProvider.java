package ir.hamid.xrayvpn;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * v4.9 home-screen widget: connection state at a glance, tap the
 * power area to toggle (same saved settings as the app), tap the
 * label to open Hex Pro VPN. State comes from the service's
 * static fields; the service calls {@link #refresh} on every
 * notification/state transition. After a process death the
 * statics read "off", which is honest — no tunnel is running.
 */
public class HexWidgetProvider extends AppWidgetProvider {

    static final String ACTION_TOGGLE =
            "ir.hamid.xrayvpn.WIDGET_TOGGLE";

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) mgr.updateAppWidget(id, buildViews(ctx));
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        if (intent != null && ACTION_TOGGLE.equals(intent.getAction())) {
            QuickToggle.toggle(ctx);
            refresh(ctx);
        }
    }

    /** Push fresh state to every placed widget (cheap; no-op when
     *  none are placed). Safe from any thread. */
    public static void refresh(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            ComponentName cn = new ComponentName(ctx, HexWidgetProvider.class);
            int[] ids = mgr.getAppWidgetIds(cn);
            if (ids == null || ids.length == 0) return;
            RemoteViews views = buildViews(ctx);
            for (int id : ids) mgr.updateAppWidget(id, views);
        } catch (Exception ignored) {
            // Widget refresh must never break connect/stop paths.
        }
    }

    // No generated R class in this build (aapt2 link without
    // --java; CI compiles sources the same way), so resource ids
    // are resolved by name once per refresh — widgets refresh
    // rarely, this is not a hot path.
    private static int id(Context ctx, String type, String name) {
        return ctx.getResources().getIdentifier(
                name, type, ctx.getPackageName());
    }

    private static RemoteViews buildViews(Context ctx) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(),
                id(ctx, "layout", "widget_hex"));
        boolean running = VpnEngineService.running;
        boolean connecting = VpnEngineService.connecting;
        boolean verified = running && VpnEngineService.exitVerified;
        String state = verified
                ? I18n.t("اتصال امن برقرار است")
                : running ? I18n.t("تونل برقرار است؛ بررسی خروجی…")
                : connecting ? I18n.t("در حال اتصال…")
                : I18n.t("آماده برای اتصال");
        String sub = "";
        if (running && !VpnEngineService.engineLabel.isEmpty()
                && !"—".equals(VpnEngineService.engineLabel)) {
            sub = I18n.t(VpnEngineService.engineLabel);
            if (!VpnEngineService.exitLoc.isEmpty()) {
                sub += " · " + NetUtil.countryFa(VpnEngineService.exitLoc);
            }
        }
        v.setTextViewText(id(ctx, "id", "widget_state"), state);
        v.setTextViewText(id(ctx, "id", "widget_sub"), sub);
        // v6.0 white widget card: navy text, teal verified,
        // blue connecting (matches the in-app power ring).
        v.setTextColor(id(ctx, "id", "widget_state"), verified ? 0xFF0B7A63
                : (running || connecting) ? 0xFF1763A6 : Theme.NAVY);
        v.setTextColor(id(ctx, "id", "widget_power"), verified ? 0xFF0B7A63
                : (running || connecting) ? 0xFF1763A6 : Theme.NAVY);
        v.setContentDescription(id(ctx, "id", "widget_root"),
                "Hex Pro VPN — " + state);

        Intent toggle = new Intent(ctx, HexWidgetProvider.class);
        toggle.setAction(ACTION_TOGGLE);
        PendingIntent togglePi = PendingIntent.getBroadcast(ctx, 0, toggle,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(id(ctx, "id", "widget_power"), togglePi);

        Intent open = new Intent(ctx, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent openPi = PendingIntent.getActivity(ctx, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(id(ctx, "id", "widget_texts"), openPi);
        return v;
    }
}
