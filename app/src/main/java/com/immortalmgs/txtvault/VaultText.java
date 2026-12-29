package com.immortalmgs.txtvault;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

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

    private static final class Token {
        final String value;
        final boolean quoted;
        final int next;

        Token(String value, boolean quoted, int next) {
            this.value = value;
            this.quoted = quoted;
            this.next = next;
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
                String label = field.label == null ? "Field" : field.label;
                label = label.replaceAll("[\\r\\n]+", " ").replace(':', ' ');
                output.append("\n  ").append(label).append(": ").append(formatValue(field.value));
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
                if (object.has("site") || object.has("password") ||
                        object.has("accountLabel") || object.has("url")) {
                    List<VaultEntry> result = new ArrayList<>();
                    result.add(VaultEntry.fromJson(object));
                    return result;
                }
                // Valid JSON that is not a vault payload is not a readable
                // password line and should not produce a bogus entry.
                return new ArrayList<>();
            } catch (EncryptedExportException error) {
                throw error;
            } catch (JSONException ignored) {
                // A readable site name can itself begin with [ or {.
                // Fall through to the line parser for that legacy case.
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
            try {
                boolean indented = raw.length() > 0 && Character.isWhitespace(raw.charAt(0));
                int arrow = findArrowOutsideQuotes(line);
                int colon = line.indexOf(':');
                String label = colon > 0 ? line.substring(0, colon).trim() : "";
                boolean continuation = current != null && colon > 0 &&
                        (arrow < 0 || colon < arrow) && (indented || isKnownLabel(label));
                if (continuation) {
                    applyDetail(current, label, parseTextValue(line.substring(colon + 1)));
                    continue;
                }
                if (arrow >= 0) {
                    String prefix = line.substring(0, arrow).trim();
                    String password = parseTextValue(line.substring(arrow + 2));
                    List<Token> tokens;
                    try {
                        tokens = parsePrefixTokens(prefix);
                    } catch (JSONException error) {
                        if (prefix.contains("=")) throw error;
                        // Preserve a literal unmatched quote in an older site.
                        tokens = new ArrayList<>();
                        tokens.add(new Token(prefix, false, prefix.length()));
                    }
                    if (tokens.isEmpty()) continue;
                    boolean legacyLabels = tokens.size() > 1 && hasLegacyLabel(tokens);
                    VaultEntry entry = legacyLabels
                            ? makeLegacyEntry(tokens, password)
                            : new VaultEntry(parseFriendlySite(prefix), password);
                    if (entry.site.length() == 0) continue;
                    result.add(entry);
                    current = entry;
                    continue;
                }
                if (colon > 0) {
                    String site = parseFriendlySite(line.substring(0, colon));
                    String password = parseTextValue(line.substring(colon + 1));
                    if (site.length() > 0 && password.length() > 0) {
                        current = new VaultEntry(site, password);
                        result.add(current);
                    }
                }
            } catch (Exception ignored) {
                // One malformed line must not discard other valid passwords.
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
            if (character == '"') {
                quoted = !quoted;
                continue;
            }
            if (!quoted && character == '-' && line.charAt(index + 1) == '>') return index;
        }
        int first = 0;
        while (first < line.length() && Character.isWhitespace(line.charAt(first))) first++;
        if (first < line.length() && line.charAt(first) != '"') return line.indexOf("->");
        return -1;
    }

    private static Token readQuotedToken(String line, int start) throws JSONException {
        int cursor = start;
        while (cursor < line.length() && Character.isWhitespace(line.charAt(cursor))) cursor++;
        if (cursor >= line.length() || line.charAt(cursor) != '"') {
            throw new JSONException("Expected a quoted value");
        }
        int startQuote = cursor++;
        while (cursor < line.length()) {
            char character = line.charAt(cursor);
            if (character == '\\') {
                cursor += 2;
                continue;
            }
            if (character == '"') {
                String raw = line.substring(startQuote, cursor + 1);
                String value = new JSONArray("[" + raw + "]").getString(0);
                return new Token(value, true, cursor + 1);
            }
            cursor++;
        }
        throw new JSONException("Unclosed quoted value");
    }

    private static Token readToken(String line, int start) throws JSONException {
        int cursor = start;
        while (cursor < line.length() && Character.isWhitespace(line.charAt(cursor))) cursor++;
        if (cursor >= line.length()) throw new JSONException("Missing value");
        if (line.charAt(cursor) == '"') return readQuotedToken(line, cursor);
        int startValue = cursor;
        while (cursor < line.length() && !Character.isWhitespace(line.charAt(cursor))) cursor++;
        return new Token(line.substring(startValue, cursor), false, cursor);
    }

    private static List<Token> parsePrefixTokens(String prefix) throws JSONException {
        List<Token> tokens = new ArrayList<>();
        int cursor = 0;
        while (cursor < prefix.length()) {
            while (cursor < prefix.length() && Character.isWhitespace(prefix.charAt(cursor))) cursor++;
            if (cursor >= prefix.length()) break;
            Token token = readToken(prefix, cursor);
            tokens.add(token);
            cursor = token.next;
        }
        return tokens;
    }

    private static String parseTextValue(String text) throws JSONException {
        String value = text.trim();
        if (value.length() == 0) return "";
        if (value.charAt(0) == '"') {
            Token token = readQuotedToken(value, 0);
            if (value.substring(token.next).trim().length() > 0) {
                throw new JSONException("Unexpected text after quoted value");
            }
            return token.value;
        }
        return value;
    }

    private static boolean hasLegacyLabel(List<Token> tokens) {
        for (int index = 1; index < tokens.size(); index++) {
            if (tokens.get(index).value.contains("=")) return true;
        }
        return false;
    }

    private static VaultEntry makeLegacyEntry(List<Token> tokens, String password) {
        VaultEntry entry = new VaultEntry(tokens.get(0).value, password);
        List<Token> labelValues = new ArrayList<>();
        for (int index = 1; index < tokens.size(); index++) {
            Token token = tokens.get(index);
            if (!token.quoted && token.value.contains("=")) {
                StringBuilder parts = new StringBuilder(token.value);
                while (index + 1 < tokens.size() && !tokens.get(index + 1).quoted &&
                        !tokens.get(index + 1).value.contains("=")) {
                    parts.append(' ').append(tokens.get(++index).value);
                }
                labelValues.add(new Token(parts.toString(), token.quoted, token.next));
            } else {
                labelValues.add(token);
            }
        }
        for (Token token : labelValues) {
            int separator = token.value.indexOf('=');
            if (separator > 0) {
                applyDetail(entry, token.value.substring(0, separator), token.value.substring(separator + 1));
            }
        }
        return entry;
    }

    private static String parseFriendlySite(String prefix) throws JSONException {
        String value = prefix.trim();
        if (value.length() == 0) return "";
        if (value.charAt(0) == '"') {
            try {
                String parsed = parseTextValue(value);
                return parsed.length() == 0 ? "Untitled" : parsed;
            } catch (JSONException ignored) {
                return value;
            }
        }
        return value;
    }

    private static boolean isKnownLabel(String label) {
        String normalized = label.toLowerCase(Locale.US).replace('_', ' ').replace('-', ' ').trim();
        return normalized.equals("account") || normalized.equals("account label") ||
                normalized.equals("accountlabel") || normalized.equals("account type") ||
                normalized.equals("accounttype") || normalized.equals("category") ||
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

    private static String formatValue(String value) {
        String text = value == null ? "" : value;
        if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0 ||
                !text.equals(text.trim()) || text.startsWith("\"")) {
            return JSONObject.quote(text);
        }
        return text;
    }

    private static String formatName(String value) {
        String text = value == null || value.trim().length() == 0 ? "Untitled" : value;
        if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0 || text.contains("\"") ||
                !text.equals(text.trim()) || text.contains(" -> ")) {
            return JSONObject.quote(text);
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
