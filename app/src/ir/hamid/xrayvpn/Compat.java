package ir.hamid.xrayvpn;

import android.util.Base64;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** API-24-safe replacements for APIs added in API 26 (issue 4, v3.3). */
public final class Compat {
    private Compat() {}

    public static String join(String sep, List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    public static String join(String sep, String[] parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(sep);
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    /** Process.waitFor(timeout) is API 26; poll exitValue instead. */
    public static boolean waitFor(Process p, long timeout, TimeUnit unit)
            throws InterruptedException {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        while (true) {
            try {
                p.exitValue();
                return true;
            } catch (IllegalThreadStateException stillRunning) {
                if (System.nanoTime() >= deadline) return false;
                Thread.sleep(50);
            }
        }
    }

    public static String b64(byte[] data) {
        return Base64.encodeToString(data, Base64.NO_WRAP);
    }

    public static byte[] b64UrlDecode(String s) {
        return Base64.decode(s, Base64.URL_SAFE | Base64.NO_WRAP);
    }
}
