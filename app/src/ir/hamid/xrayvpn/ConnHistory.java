package ir.hamid.xrayvpn;

import java.util.ArrayList;
import java.util.List;

/**
 * v4.9 connection history (shirokhorshid-android server-history /
 * data-transfer-stats ideas only, GPL-3.0, no code copied; see
 * assets/licenses/SHIROKHORSHID-IDEA-CREDIT.txt).
 *
 * One entry per finished tunnel session: when it ended, which
 * engine, exit country, how long it ran, bytes down/up through
 * the tunnel and the last measured ping. Stored as a compact
 * pipe-separated string in prefs (newest first, capped) — no IP
 * addresses are ever recorded, so history is safe to screenshot.
 * Pure Java: encode/decode/aggregate are JVM-tested.
 */
public final class ConnHistory {

    public static final int MAX_ENTRIES = 30;

    public static final class Entry {
        public final long endedAtMs;
        public final String engine;
        public final String country; // ISO code or ""
        public final long durationSec;
        public final long downBytes;
        public final long upBytes;
        public final long pingMs; // -1 unknown

        public Entry(long endedAtMs, String engine, String country,
                     long durationSec, long downBytes, long upBytes,
                     long pingMs) {
            this.endedAtMs = endedAtMs;
            this.engine = clean(engine);
            this.country = clean(country);
            this.durationSec = Math.max(0, durationSec);
            this.downBytes = Math.max(0, downBytes);
            this.upBytes = Math.max(0, upBytes);
            this.pingMs = pingMs;
        }
    }

    private ConnHistory() {}

    /** Strip separators/control chars so a field can never break
     *  the encoding (engine/country are app-generated, but a
     *  corrupt pref must not corrupt the whole history). */
    private static String clean(String v) {
        if (v == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length() && sb.length() < 40; i++) {
            char c = v.charAt(i);
            if (c == '|' || c == '\n' || c == '\r' || c < 0x20) continue;
            sb.append(c);
        }
        return sb.toString().trim();
    }

    public static String encode(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        if (entries == null) return "";
        int n = 0;
        for (Entry e : entries) {
            if (e == null || n >= MAX_ENTRIES) continue;
            if (n > 0) sb.append('\n');
            sb.append(e.endedAtMs).append('|')
                    .append(e.engine).append('|')
                    .append(e.country).append('|')
                    .append(e.durationSec).append('|')
                    .append(e.downBytes).append('|')
                    .append(e.upBytes).append('|')
                    .append(e.pingMs);
            n++;
        }
        return sb.toString();
    }

    /** Tolerant decode: malformed lines are skipped, never fatal. */
    public static List<Entry> decode(String raw) {
        List<Entry> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            if (out.size() >= MAX_ENTRIES) break;
            String[] f = line.split("\\|", -1);
            if (f.length != 7) continue;
            try {
                out.add(new Entry(
                        Long.parseLong(f[0].trim()), f[1], f[2],
                        Long.parseLong(f[3].trim()),
                        Long.parseLong(f[4].trim()),
                        Long.parseLong(f[5].trim()),
                        Long.parseLong(f[6].trim())));
            } catch (NumberFormatException ignored) {
                // skip corrupt line, keep the rest of the history
            }
        }
        return out;
    }

    /** Prepend a finished session and re-encode (capped). */
    public static String prepend(String raw, Entry entry) {
        List<Entry> list = decode(raw);
        list.add(0, entry);
        return encode(list);
    }

    public static long totalDown(List<Entry> entries) {
        long t = 0;
        if (entries != null) for (Entry e : entries) t += e.downBytes;
        return t;
    }

    public static long totalUp(List<Entry> entries) {
        long t = 0;
        if (entries != null) for (Entry e : entries) t += e.upBytes;
        return t;
    }

    public static long totalDurationSec(List<Entry> entries) {
        long t = 0;
        if (entries != null) for (Entry e : entries) t += e.durationSec;
        return t;
    }

    /**
     * Bar heights (0..1) for the history chart, oldest-to-newest
     * so time flows left-to-right in the chart view regardless of
     * UI direction. Scaled by the longest session in the window;
     * a zero-duration session still gets a visible minimum bar.
     */
    public static float[] chartFractions(List<Entry> entries, int maxBars) {
        if (entries == null || entries.isEmpty() || maxBars <= 0) {
            return new float[0];
        }
        int n = Math.min(entries.size(), maxBars);
        long max = 1;
        for (int i = 0; i < n; i++) {
            max = Math.max(max, entries.get(i).durationSec);
        }
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(n - 1 - i); // reverse: oldest first
            out[i] = Math.max(0.06f, (float) e.durationSec / max);
        }
        return out;
    }
}
