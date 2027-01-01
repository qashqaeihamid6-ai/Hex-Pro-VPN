package ir.hamid.xrayvpn;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v4.0 Firefox country picker (owner design): search fa/en, automatic
 * first, flag + name + ping rows sorted fastest first, ping bands
 * green <150 / yellow 150-299 / red >=300 / gray no-response at the
 * end, retest button, navy selected highlight, confirm button.
 * v6.0: white server-list card with flags on gray-blue.
 * Ping = best TCP connect time of up to 2 sampled servers per country.
 */
public class FirefoxCountriesActivity extends Activity {

    // v6.0: Theme palette (light default / dark / AMOLED), refreshed in
    // onCreate before any view is built.
    private static int BG = Theme.bg();
    private static int CARD = Theme.card();
    private static int BORDER = Theme.border();
    private static int LILAC = Theme.violet();
    private static int TXT = Theme.txt();
    private static int MUTED = Theme.muted();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<CountryLatency.Entry> entries = new ArrayList<>();
    private LinearLayout listBox;
    private TextView statusTv, confirmTv;
    private String selected = "";
    private String query = "";
    private boolean sortByPing = true;
    private volatile boolean alive = true;
    private ExecutorService pool;

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int dir() {
        return I18n.EN ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL;
    }

    private TextView tv(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.BOLD)
                : Typeface.create("sans-serif", Typeface.NORMAL));
        t.setLayoutDirection(dir());
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutDirection(dir());
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.EN = "en".equals(Store.language(this));
        Theme.init(this);
        BG = Theme.bg();
        CARD = Theme.card();
        BORDER = Theme.border();
        LILAC = Theme.violet();
        TXT = Theme.txt();
        MUTED = Theme.muted();
        String cur = Store.firefoxCountry(this);
        selected = cur == null ? "" : cur;
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        if (Theme.light) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(dir());
        root.setBackgroundColor(BG);
        root.setPadding(dp(20), dp(16), dp(20), dp(16));

        LinearLayout head = row();
        TextView back = tv(I18n.EN ? "←" : "→", 24, TXT, true);
        back.setPadding(dp(6), dp(4), dp(6), dp(4));
        back.setOnClickListener(v -> finish());
        head.addView(back);
        TextView title = tv(I18n.EN ? "Firefox countries" : "کشورهای فایرفاکس",
                22, TXT, true);
        title.setGravity(Gravity.CENTER);
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView retest = tv("↻", 24, LILAC, true);
        retest.setPadding(dp(6), dp(4), dp(6), dp(4));
        retest.setOnClickListener(v -> load());
        head.addView(retest);
        root.addView(head);

        EditText search = new EditText(this);
        search.setHint(I18n.EN ? "Search country…" : "جستجوی کشور…");
        search.setHintTextColor(MUTED);
        search.setTextColor(TXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(CARD);
        sbg.setCornerRadius(dp(16));
        sbg.setStroke(Math.max(1, dp(1)), BORDER);
        search.setBackground(sbg);
        search.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(0, dp(14), 0, dp(10));
        search.setLayoutParams(sLp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = s.toString();
                render();
            }
            public void afterTextChanged(Editable s) {}
        });
        root.addView(search);

        LinearLayout meta = row();
        statusTv = tv("", 12, MUTED, false);
        meta.addView(statusTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView sortTv = tv(I18n.EN ? "Lowest ping ↓" : "کمترین پینگ ↓",
                13, LILAC, true);
        sortTv.setOnClickListener(v -> { sortByPing = !sortByPing; render(); });
        meta.addView(sortTv);
        root.addView(meta);

        ScrollView scroll = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setLayoutDirection(dir());
        GradientDrawable lbg = new GradientDrawable();
        lbg.setColor(CARD);
        lbg.setCornerRadius(dp(18));
        lbg.setStroke(Math.max(1, dp(1)), BORDER);
        listBox.setBackground(lbg);
        listBox.setPadding(dp(6), dp(6), dp(6), dp(6));
        scroll.addView(listBox);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scLp.setMargins(0, dp(10), 0, dp(12));
        root.addView(scroll, scLp);

        LinearLayout confirm = row();
        confirm.setGravity(Gravity.CENTER);
        GradientDrawable cbg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Theme.btnStart(), Theme.btnEnd()});
        cbg.setCornerRadius(dp(16));
        confirm.setBackground(cbg);
        confirm.setPadding(dp(16), dp(16), dp(16), dp(16));
        confirmTv = tv("", 16, Color.WHITE, true);
        confirmTv.setGravity(Gravity.CENTER);
        confirm.addView(confirmTv);
        confirm.setOnClickListener(v -> {
            Store.setFirefoxCountry(this, selected);
            finish();
        });
        root.addView(confirm);
        setContentView(root);
        render();
        load();
    }

    @Override
    protected void onDestroy() {
        alive = false;
        if (pool != null) pool.shutdownNow();
        super.onDestroy();
    }

    private void load() {
        statusTv.setText(I18n.EN ? "Loading countries…" : "در حال بارگیری کشورها…");
        new Thread(() -> {
            try {
                List<FirefoxServers.Server> all = FirefoxServers.fetch();
                Map<String, CountryLatency.Entry> byCode = new LinkedHashMap<>();
                for (FirefoxServers.Server s : all) {
                    if (s.country == null || s.country.isEmpty()
                            || "REC".equalsIgnoreCase(s.country)) continue;
                    CountryLatency.Entry e = byCode.get(s.country);
                    if (e == null) {
                        e = new CountryLatency.Entry(s.country);
                        byCode.put(s.country, e);
                    }
                    e.locked = s.locked;
                    if (s.quarantined) continue;
                    boolean dup = false;
                    for (FirefoxServers.Server x : e.samples)
                        if (x.key().equals(s.key())) dup = true;
                    if (!dup && e.samples.size() < 2) e.samples.add(s);
                }
                if (!alive) return;
                handler.post(() -> {
                    entries.clear();
                    entries.addAll(byCode.values());
                    render();
                    probeAll();
                });
            } catch (Exception ex) {
                if (!alive) return;
                handler.post(() -> statusTv.setText(I18n.EN
                        ? "Could not load the country list"
                        : "فهرست کشورها بارگیری نشد"));
            }
        }).start();
    }

    private void probeAll() {
        if (pool != null) pool.shutdownNow();
        pool = Executors.newFixedThreadPool(10);
        for (final CountryLatency.Entry e : entries) {
            e.ms = CountryLatency.PENDING;
            pool.execute(() -> {
                long best = CountryLatency.FAILED;
                for (FirefoxServers.Server s : e.samples) {
                    if (!alive || Thread.currentThread().isInterrupted()) return;
                    long ms = FirefoxServers.probe(s, 2500);
                    if (ms >= 0 && (best < 0 || ms < best)) best = ms;
                }
                e.ms = best;
                if (alive) handler.post(this::render);
            });
        }
        render();
    }

    private void render() {
        if (listBox == null) return;
        listBox.removeAllViews();
        int answered = 0;
        for (CountryLatency.Entry e : entries)
            if (e.ms >= 0) answered++;
        if (!entries.isEmpty()) {
            statusTv.setText(I18n.EN
                    ? answered + " of " + entries.size()
                            + " countries answered · 🔒 = Mozilla premium"
                    : fa(answered) + " از " + fa(entries.size())
                            + " کشور پاسخ دادند · 🔒 = کشور ویژه موزیلا");
        }
        confirmTv.setText((I18n.EN ? "Confirm  ·  " : "تأیید انتخاب  ·  ")
                + CountryLatency.name(selected, I18n.EN));
        // Automatic first, always.
        if (CountryLatency.matches("", query)
                || CountryLatency.normalize(query).isEmpty()) {
            listBox.addView(countryRow("", CountryLatency.PENDING, true));
        }
        List<CountryLatency.Entry> shown = new ArrayList<>();
        for (CountryLatency.Entry e : entries)
            if (CountryLatency.matches(e.code, query)) shown.add(e);
        if (sortByPing) {
            Collections.sort(shown, CountryLatency::compare);
        } else {
            Collections.sort(shown, (a, b) -> CountryLatency.name(a.code, I18n.EN)
                    .compareTo(CountryLatency.name(b.code, I18n.EN)));
        }
        for (CountryLatency.Entry e : shown) {
            View d = new View(this);
            d.setBackgroundColor(BORDER);
            listBox.addView(d, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
            listBox.addView(countryRow(e.code, e.ms, false, e.locked));
        }
    }

    private View countryRow(final String code, long ms, boolean auto) {
        return countryRow(code, ms, auto, false);
    }

    private View countryRow(final String code, long ms, boolean auto,
                            boolean locked) {
        boolean sel = code.equals(selected);
        LinearLayout cell = row();
        cell.setPadding(dp(14), dp(13), dp(14), dp(13));
        if (sel) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Theme.selected());
            bg.setCornerRadius(dp(14));
            cell.setBackground(bg);
        }
        TextView flag = tv(auto ? "✦" : CountryLatency.flagEmoji(code),
                20, LILAC, false);
        cell.addView(flag);
        TextView name = tv(CountryLatency.name(code, I18n.EN)
                + (locked ? (I18n.EN ? "  🔒" : "  🔒") : ""),
                16, TXT, sel);
        name.setPadding(0, 0, dp(12), 0);
        cell.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // Ping pill
        String pillText;
        int pillBg, pillFg;
        if (auto) {
            pillText = I18n.EN ? "Recommended" : "پیشنهادی";
            pillBg = Theme.selected();
            pillFg = LILAC;
        } else if (ms == CountryLatency.PENDING) {
            pillText = "…";
            pillBg = Theme.pillNeutralBg();
            pillFg = MUTED;
        } else if (ms < 0) {
            pillText = I18n.EN ? "No response" : "بی‌پاسخ";
            pillBg = Theme.pillNeutralBg();
            pillFg = MUTED;
        } else {
            pillText = ms + " ms";
            switch (CountryLatency.band(ms)) {
                case 0:
                    pillBg = Theme.pillGoodBg();
                    pillFg = Theme.pillGoodFg();
                    break;
                case 1:
                    pillBg = Theme.pillWarnBg();
                    pillFg = Theme.pillWarnFg();
                    break;
                default:
                    pillBg = Theme.pillBadBg();
                    pillFg = Theme.pillBadFg();
            }
        }
        TextView pill = tv(pillText, 13, pillFg, true);
        pill.setGravity(Gravity.CENTER);
        pill.setTextDirection(View.TEXT_DIRECTION_LTR);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(pillBg);
        pbg.setCornerRadius(dp(999));
        pill.setBackground(pbg);
        pill.setPadding(dp(14), dp(6), dp(14), dp(6));
        cell.addView(pill);
        TextView radio = tv(sel ? "◉" : "○", 20, sel ? LILAC : MUTED, false);
        radio.setPadding(dp(10), 0, 0, 0);
        cell.addView(radio);
        cell.setOnClickListener(v -> { selected = code; render(); });
        return cell;
    }

    private String fa(long n) {
        if (I18n.EN) return String.valueOf(n);
        String s = String.valueOf(n);
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray())
            sb.append(ch >= '0' && ch <= '9' ? (char) ('۰' + ch - '0') : ch);
        return sb.toString();
    }
}
