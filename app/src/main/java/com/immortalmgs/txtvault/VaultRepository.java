package com.immortalmgs.txtvault;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.SecretKey;

/** Local-only native Android storage. */
public final class VaultRepository {
    public static final String PREFS_NAME = ".txt_native_vault";
    public static final String VAULT_KEY = ".txt_vault_v2";
    public static final String THEME_KEY = ".txt_theme";

    private VaultRepository() {}

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static JSONObject loadRecord(Context context) throws JSONException {
        String raw = preferences(context).getString(VAULT_KEY, null);
        return raw == null || raw.length() == 0 ? null : new JSONObject(raw);
    }

    public static void saveRecord(Context context, JSONObject record) throws IOException, JSONException {
        boolean saved = preferences(context).edit().putString(VAULT_KEY, record.toString()).commit();
        if (!saved) throw new IOException("Could not write vault storage");
    }

    public static void clearRecord(Context context) {
        preferences(context).edit().remove(VAULT_KEY).apply();
    }

    public static JSONObject createRecord(List<VaultEntry> entries, SecretKey key, byte[] salt,
                                          int iterations, boolean plain) throws Exception {
        JSONObject record = new JSONObject();
        record.put("version", 2);
        record.put("mode", plain ? "plain" : "encrypted");
        if (plain) {
            JSONArray array = new JSONArray();
            for (VaultEntry entry : entries) array.put(entry.toJson());
            record.put("entries", array);
            return record;
        }
        if (key == null || salt == null) throw new IllegalArgumentException("Missing vault key");
        byte[] iv = VaultCrypto.randomBytes(12);
        record.put("salt", VaultCrypto.encode(salt));
        record.put("iv", VaultCrypto.encode(iv));
        record.put("iterations", iterations);
        record.put("ciphertext", VaultCrypto.encrypt(VaultText.toJson(entries), key, iv));
        return record;
    }

    public static List<VaultEntry> decryptEntries(JSONObject record, SecretKey key) throws Exception {
        byte[] iv = VaultCrypto.decode(record.getString("iv"));
        String plaintext = VaultCrypto.decrypt(record.getString("ciphertext"), iv, key);
        return VaultText.parse(plaintext);
    }

    public static List<VaultEntry> plainEntries(JSONObject record) throws JSONException {
        List<VaultEntry> result = new ArrayList<>();
        JSONArray array = record.optJSONArray("entries");
        if (array == null) return result;
        for (int index = 0; index < array.length(); index++) {
            JSONObject object = array.optJSONObject(index);
            if (object != null) result.add(VaultEntry.fromJson(object));
        }
        return result;
    }

    public static boolean isDark(Context context) {
        return "dark".equals(preferences(context).getString(THEME_KEY, "light"));
    }

    public static void setDark(Context context, boolean dark) {
        preferences(context).edit().putString(THEME_KEY, dark ? "dark" : "light").apply();
    }
}
