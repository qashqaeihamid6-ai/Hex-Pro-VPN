package ir.hamid.xrayvpn;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypted profile backup (v4.5): AES-256-GCM with a key in the
 * AndroidKeyStore (alias "hex_profile_backup", same pattern as
 * Store's Firefox session key). The key never leaves the device, so
 * an exported blob is only decryptable by this app install on this
 * phone — it protects profiles at rest / in a shared file against
 * casual reading, it is NOT a portable backup across devices or
 * reinstalls. A passphrase-derived key would be needed for that;
 * deliberately not improvised here.
 *
 * Blob format: "HXP1" magic | 1-byte IV length | IV | ciphertext
 * (GCM tag appended by the cipher). Pure pack/unpack and
 * key-parameterised encrypt/decrypt helpers are separate from the
 * KeyStore so they are unit-testable on the JVM.
 */
public final class ProfileBackup {

    public static final int MAX_BLOB_BYTES = 5 * 1024 * 1024;
    private static final byte[] MAGIC = {'H', 'X', 'P', '1'};
    private static final String KEY_ALIAS = "hex_profile_backup";

    private ProfileBackup() {}

    // ---------- pure format helpers (unit-testable) ----------

    public static byte[] pack(byte[] iv, byte[] ciphertext) {
        if (iv == null || iv.length == 0 || iv.length > 255) {
            throw new IllegalArgumentException("bad IV");
        }
        if (ciphertext == null || ciphertext.length == 0) {
            throw new IllegalArgumentException("empty ciphertext");
        }
        byte[] out = new byte[MAGIC.length + 1 + iv.length + ciphertext.length];
        System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
        out[MAGIC.length] = (byte) iv.length;
        System.arraycopy(iv, 0, out, MAGIC.length + 1, iv.length);
        System.arraycopy(ciphertext, 0, out,
                MAGIC.length + 1 + iv.length, ciphertext.length);
        return out;
    }

    /** Returns {iv, ciphertext}; throws on bad magic / truncation. */
    public static byte[][] unpack(byte[] blob) {
        if (blob == null || blob.length < MAGIC.length + 1 + 1) {
            throw new IllegalArgumentException("backup too short");
        }
        if (blob.length > MAX_BLOB_BYTES) {
            throw new IllegalArgumentException("backup too large");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (blob[i] != MAGIC[i]) {
                throw new IllegalArgumentException("not a Hex Pro backup");
            }
        }
        int ivLen = blob[MAGIC.length] & 0xFF;
        int ctStart = MAGIC.length + 1 + ivLen;
        if (ivLen == 0 || ctStart >= blob.length) {
            throw new IllegalArgumentException("backup truncated");
        }
        return new byte[][]{
                Arrays.copyOfRange(blob, MAGIC.length + 1, ctStart),
                Arrays.copyOfRange(blob, ctStart, blob.length)};
    }

    public static byte[] encryptWithKey(SecretKey key, byte[] plaintext)
            throws Exception {
        if (plaintext == null || plaintext.length == 0
                || plaintext.length > MAX_BLOB_BYTES) {
            throw new IllegalArgumentException("bad plaintext size");
        }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key);
        return pack(c.getIV(), c.doFinal(plaintext));
    }

    public static byte[] decryptWithKey(SecretKey key, byte[] blob)
            throws Exception {
        byte[][] parts = unpack(blob);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key,
                new GCMParameterSpec(128, parts[0]));
        return c.doFinal(parts[1]); // AEADBadTagException if tampered
    }

    // ---------- profile JSON (pure) ----------

    public static byte[] profilesToJson(List<Profile> profiles)
            throws Exception {
        JSONArray arr = new JSONArray();
        if (profiles != null) {
            for (Profile p : profiles) {
                if (p == null) continue;
                JSONObject o = new JSONObject();
                o.put("name", p.name == null ? "" : p.name);
                o.put("link", p.link == null ? "" : p.link);
                o.put("ping", p.ping);
                arr.put(o);
            }
        }
        return arr.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static List<Profile> profilesFromJson(byte[] json)
            throws Exception {
        List<Profile> out = new ArrayList<>();
        JSONArray arr = new JSONArray(
                new String(json, StandardCharsets.UTF_8));
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            String link = o.optString("link");
            if (link.isEmpty()) continue; // skip junk, keep the rest
            out.add(new Profile(o.optString("name"), link,
                    o.optLong("ping", -1)));
        }
        return out;
    }

    // ---------- AndroidKeyStore-backed API ----------

    private static SecretKey backupKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(KEY_ALIAS)) {
            KeyGenerator kg = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT
                            | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(
                            KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            return kg.generateKey();
        }
        return (SecretKey) ks.getKey(KEY_ALIAS, null);
    }

    /** Encrypt profiles for export; see class doc for the limits. */
    public static byte[] exportProfiles(List<Profile> profiles)
            throws Exception {
        return encryptWithKey(backupKey(), profilesToJson(profiles));
    }

    /** Decrypt an exported blob back into profiles. */
    public static List<Profile> importProfiles(byte[] blob)
            throws Exception {
        return profilesFromJson(decryptWithKey(backupKey(), blob));
    }
}
