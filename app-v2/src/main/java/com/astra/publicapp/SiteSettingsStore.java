package com.astra.publicapp;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

/** Durable, namespaced settings snapshots for site adapters; never stores credentials. */
public final class SiteSettingsStore {
    private final SharedPreferences preferences;
    private final String key;

    public SiteSettingsStore(Context context, String siteId) {
        if (siteId == null || !siteId.matches("[A-Za-z0-9_.-]{1,64}"))
            throw new IllegalArgumentException("invalid site id");
        preferences = context.getApplicationContext().getSharedPreferences(
                "astra_site_settings_v1", Context.MODE_PRIVATE);
        key = siteId + ".settings";
        // Migrate LoreMotion's original per-site key without discarding existing user choices.
        if ("loremotion".equals(siteId) && !preferences.contains(key)) {
            String legacy = context.getApplicationContext()
                    .getSharedPreferences("astra_loremotion", Context.MODE_PRIVATE)
                    .getString("form_settings_v1", "");
            if (legacy != null && !legacy.isEmpty()) {
                try { preferences.edit().putString(key, new JSONObject(legacy).toString()).commit(); }
                catch (Exception ignored) { }
            }
        }
    }

    public boolean save(String json) {
        if (json == null || json.length() > 65536) return false;
        try {
            JSONObject value = new JSONObject(json);
            if (!value.has("controls") && !value.has("aspect")) return false;
            String aspect = value.optString("aspect", "");
            if (!aspect.isEmpty() && !aspect.matches("(16:9|9:16|1:1|4:3)")) return false;
            return preferences.edit().putString(key, value.toString()).commit();
        } catch (Exception e) {
            return false;
        }
    }

    public String load() {
        return preferences.getString(key, "");
    }

    public void clear() {
        preferences.edit().remove(key).apply();
    }
}
