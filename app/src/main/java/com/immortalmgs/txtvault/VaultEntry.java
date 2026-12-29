package com.immortalmgs.txtvault;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Native model for one saved login. */
public final class VaultEntry {
    public String id;
    public String site = "";
    public String accountLabel = "";
    public String url = "";
    public String password = "";
    public String notes = "";
    public long updated = System.currentTimeMillis();
    public final List<Field> fields = new ArrayList<>();

    public VaultEntry() {
        id = UUID.randomUUID().toString();
    }

    public VaultEntry(String site, String password) {
        this();
        this.site = site == null ? "" : site;
        this.password = password == null ? "" : password;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("id", id);
        object.put("site", site);
        object.put("accountLabel", accountLabel);
        object.put("url", url);
        object.put("password", password);
        object.put("notes", notes);
        object.put("updated", updated);
        JSONArray fieldsJson = new JSONArray();
        for (Field field : fields) fieldsJson.put(field.toJson());
        object.put("fields", fieldsJson);
        return object;
    }

    public static VaultEntry fromJson(JSONObject object) throws JSONException {
        VaultEntry entry = new VaultEntry();
        entry.id = object.optString("id", entry.id);
        entry.site = object.optString("site", object.optString("website", "Untitled"));
        entry.accountLabel = object.optString("accountLabel",
                object.optString("account", object.optString("label", "")));
        entry.url = object.optString("url", "");
        entry.password = object.optString("password", "");
        entry.notes = object.optString("notes", "");
        entry.updated = object.optLong("updated", System.currentTimeMillis());
        JSONArray fieldsJson = object.optJSONArray("fields");
        if (fieldsJson != null) {
            for (int index = 0; index < fieldsJson.length(); index++) {
                JSONObject field = fieldsJson.optJSONObject(index);
                if (field != null) entry.fields.add(Field.fromJson(field));
            }
        }
        return entry;
    }

    public static final class Field {
        public String label;
        public String value;

        public Field(String label, String value) {
            this.label = label == null || label.trim().length() == 0 ? "Field" : label;
            this.value = value == null ? "" : value;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject object = new JSONObject();
            object.put("label", label);
            object.put("value", value);
            return object;
        }

        public static Field fromJson(JSONObject object) throws JSONException {
            return new Field(object.optString("label", "Field"), object.optString("value", ""));
        }
    }
}
