package com.immortalmgs.txtvault;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Readable text, JSON, and encrypted .txt import/export compatibility. */
public final class VaultText {
    private VaultText() {}

    public static final class EncryptedExportException extends Exception {
        public final JSONObject record;

        EncryptedExportException(JSONObject record) {
            super("Encrypted export");
            this.record = record;
        }
    }

    public static String toReadableText(List<VaultEntry> entries) {
        StringBuilder output = new StringBuilder();
        for (VaultEntry entry : entries) {
            if (output.length() > 0) output.append('\n');
            output.append(formatName(entry.site)).append(" -> ").append(formatValue(entry.password));
            if (entry.accountLabel.length() > 0) {
                output.append("\n  Account: ").append(formatValue(entry.accountLabel));
            }
            if (entry.url.length() > 0) output.append("\n  URL: ").append(formatValue(entry.url));
            for (VaultEntry.Field field : entry.fields) {
                output.append("\n  ").append(field.label.replace(':', ' '))
                        .append(": ").append(formatValue(field.value));
            }
            if (entry.notes.length() > 0) output.append("\n  Notes: ").append(formatValue(entry.notes));
        }
        return output.toString();
    }

    public static String toJson(List<VaultEntry> entries) throws JSONException {
        JSONArray array = new JSONArray();
        for (VaultEntry entry : entries) array.put(entry.toJson());
        return array.toString();
    }

    public static List<VaultEntry> parse(String source) throws Exception {
        String text = source == null ? "" : source.replace("\uFEFF", "").trim();
        if (text.length() == 0) return new ArrayList<>();
        if (text.startsWith("[") || text.startsWith("{")) {
            try {
                if (text.startsWith("[")) return parseJsonArray(new JSONArray(text));
                JSONObject object = new JSONObject(text);
                if (".txt-encrypted".equals(object.optString("format"))) {
                    throw new EncryptedExportException(object);
                }
                JSONArray array = object.optJSONArray("entries");
                if (array == null) array = object.optJSONArray("passwords");
                if (array == null) array = object.optJSONArray("items");
                if (array != null) return parseJsonArray(array);
                if (object.has("site") || object.has("password") || object.has("accountLabel")) {
                    List<VaultEntry> result = new ArrayList<>();
                    result.add(VaultEntry.fromJson(object));
                    return result;
                }
            } catch (EncryptedExportException error) {
                throw error;
            } catch (JSONException error) {
                throw new IllegalArgumentException("Invalid JSON export", error);
            }
        }
        return parseReadable(text);
    }

    private static List<VaultEntry> parseJsonArray(JSONArray array) throws JSONException {
        List<VaultEntry> result = new ArrayList<>();
        for (int index = 0; index < array.length(); index++) {
            JSONObject object = array.optJSONObject(index);
            if (object != null) result.add(VaultEntry.fromJson(object));
        }
        return result;
    }

    private static List<VaultEntry> parseReadable(String text) {
        List<VaultEntry> result = new ArrayList<>();
        VaultEntry current = null;
        String[] lines = text.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.length() == 0 || line.startsWith("#")) continue;
            boolean indented = raw.length() > 0 && Character.isWhitespace(raw.charAt(0));
            int arrow = findArrowOutsideQuotes(line);
            int colon = line.indexOf(':');
            String label = colon > 0 ? line.substring(0, colon).trim() : "";
            boolean continuation = current != null && colon > 0 &&
                    (arrow < 0 || colon < arrow) && (indented || isKnownLabel(label));
            if (continuation) {
                applyDetail(current, label, unquote(line.substring(colon + 1).trim()));
                continue;
            }
            if (arrow >= 0) {
                String site = unquote(line.substring(0, arrow).trim());
                String password = unquote(line.substring(arrow + 2).trim());
                if (site.length() > 0 && password.length() > 0) {
                    current = new VaultEntry(site, password);
                    result.add(current);
                }
                continue;
            }
            if (colon > 0) {
                String site = unquote(line.substring(0, colon).trim());
                String password = unquote(line.substring(colon + 1).trim());
                if (site.length() > 0 && password.length() > 0) {
                    current = new VaultEntry(site, password);
                    result.add(current);
                }
            }
        }
        return result;
    }

    private static int findArrowOutsideQuotes(String line) {
        boolean quoted = false;
        boolean escaped = false;
        for (int index = 0; index < line.length() - 1; index++) {
            char character = line.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quoted && character == '\\') {
                escaped = true;
                continue;
            }
            if (character == '"') quoted = !quoted;
            if (!quoted && character == '-' && line.charAt(index + 1) == '>') return index;
        }
        return -1;
    }

    private static boolean isKnownLabel(String label) {
        String normalized = label.toLowerCase(Locale.US).replace('_', ' ').replace('-', ' ').trim();
        return normalized.equals("account") || normalized.equals("account label") ||
                normalized.equals("account type") || normalized.equals("category") ||
                normalized.equals("url") || normalized.equals("notes") || normalized.equals("note") ||
                normalized.equals("email") || normalized.equals("username") ||
                normalized.equals("phone") || normalized.equals("phone number");
    }

    private static void applyDetail(VaultEntry entry, String label, String value) {
        String normalized = label.toLowerCase(Locale.US).replace('_', ' ').replace('-', ' ').trim();
        if (normalized.equals("account") || normalized.equals("account label") ||
                normalized.equals("accountlabel") || normalized.equals("accounttype") ||
                normalized.equals("account type") || normalized.equals("category")) {
            entry.accountLabel = value;
        } else if (normalized.equals("url")) {
            entry.url = value;
        } else if (normalized.equals("notes") || normalized.equals("note")) {
            entry.notes = value;
        } else {
            entry.fields.add(new VaultEntry.Field(label, value));
        }
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            try {
                return new JSONArray("[" + value + "]").getString(0);
            } catch (JSONException ignored) {
                return value;
            }
        }
        return value;
    }

    private static String formatValue(String value) {
        String text = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ');
        if (text.length() == 0 || !text.equals(text.trim()) || text.startsWith("\"")) {
            return JSONObject.quote(text);
        }
        return text;
    }

    private static String formatName(String value) {
        String text = value == null || value.trim().length() == 0 ? "Untitled" : value;
        if (text.contains(" -> ") || text.contains("\"") || !text.equals(text.trim())) {
            return JSONObject.quote(text.replace('\n', ' ').replace('\r', ' '));
        }
        return text;
    }

    public static JSONObject encryptExport(String plaintext, String password) throws Exception {
        byte[] salt = VaultCrypto.randomBytes(16);
        byte[] iv = VaultCrypto.randomBytes(12);
        javax.crypto.SecretKey key = VaultCrypto.deriveKey(password, salt, VaultCrypto.PBKDF2_ITERATIONS);
        JSONObject payload = new JSONObject();
        payload.put("text", plaintext);
        JSONObject record = new JSONObject();
        record.put("format", ".txt-encrypted");
        record.put("version", 1);
        record.put("salt", VaultCrypto.encode(salt));
        record.put("iv", VaultCrypto.encode(iv));
        record.put("iterations", VaultCrypto.PBKDF2_ITERATIONS);
        record.put("ciphertext", VaultCrypto.encrypt(payload.toString(), key, iv));
        return record;
    }

    public static String decryptExport(JSONObject record, String password) throws Exception {
        byte[] salt = VaultCrypto.decode(record.getString("salt"));
        byte[] iv = VaultCrypto.decode(record.getString("iv"));
        int iterations = record.optInt("iterations", VaultCrypto.PBKDF2_ITERATIONS);
        javax.crypto.SecretKey key = VaultCrypto.deriveKey(password, salt, iterations);
        String payload = VaultCrypto.decrypt(record.getString("ciphertext"), iv, key);
        return new JSONObject(payload).getString("text");
    }
}
