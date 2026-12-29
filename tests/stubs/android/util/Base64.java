package android.util;
public class Base64 {
    public static final int DEFAULT = 0;
    public static final int NO_WRAP = 2;
    public static final int URL_SAFE = 8;
    public static byte[] decode(String s, int flags) {
        if ((flags & URL_SAFE) != 0) return java.util.Base64.getUrlDecoder().decode(s);
        return java.util.Base64.getMimeDecoder().decode(s);
    }
    public static String encodeToString(byte[] data, int flags) {
        if ((flags & URL_SAFE) != 0) return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(data);
        return java.util.Base64.getEncoder().encodeToString(data);
    }
}
