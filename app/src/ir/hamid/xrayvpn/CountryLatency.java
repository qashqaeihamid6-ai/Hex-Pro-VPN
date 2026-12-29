package ir.hamid.xrayvpn;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** v4.0 country latency model: sorting, search, ping bands.
 *  A failed probe is -1, pending is -2; never shown as 0 ms. */
public final class CountryLatency {
    static final long PENDING = -2, FAILED = -1;

    public static final class Entry {
        public final String code;
        final List<FirefoxServers.Server> samples = new ArrayList<>();
        public long ms = PENDING;
        public boolean locked = false;
        public Entry(String code) { this.code = code; }
    }

    /** 0 green <150, 1 yellow 150-299, 2 red >=300, 3 gray failed. */
    public static int band(long ms) {
        if (ms < 0) return 3;
        if (ms < 150) return 0;
        if (ms < 300) return 1;
        return 2;
    }

    public static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT)
                .replace('ي', 'ی').replace('ك', 'ک')
                .replace("‌", "").replace(" ", "").trim();
    }

    public static String name(String code, boolean en) {
        if (code == null || code.isEmpty())
            return en ? "Automatic" : "انتخاب خودکار";
        String n = new Locale("", code).getDisplayCountry(
                en ? Locale.ENGLISH : new Locale("fa"));
        return n == null || n.isEmpty() ? code : n;
    }

    public static boolean matches(String code, String query) {
        String q = normalize(query);
        return q.isEmpty() || normalize(code).contains(q)
                || normalize(name(code, true)).contains(q)
                || normalize(name(code, false)).contains(q);
    }

    /** Fastest first; pending/failed sink to the end, code tiebreak. */
    public static int compare(Entry x, Entry y) {
        long a = x.ms < 0 ? Long.MAX_VALUE : x.ms;
        long b = y.ms < 0 ? Long.MAX_VALUE : y.ms;
        int d = Long.compare(a, b);
        return d != 0 ? d : x.code.compareTo(y.code);
    }

    public static String flagEmoji(String code) {
        if (code == null || code.length() != 2) return "🌐";
        StringBuilder sb = new StringBuilder();
        for (char ch : code.toUpperCase(Locale.ROOT).toCharArray()) {
            if (ch < 'A' || ch > 'Z') return "🌐";
            sb.appendCodePoint(0x1F1E6 + (ch - 'A'));
        }
        return sb.toString();
    }
}
