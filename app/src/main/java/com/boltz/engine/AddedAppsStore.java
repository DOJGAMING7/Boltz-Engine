package com.boltz.engine;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Persists the user-added apps shown on the Boltz Home ("MY APPS") list.
 * Home no longer auto-lists every phone app; only apps the user adds
 * (from phone picker or from file) are stored here.
 */
public final class AddedAppsStore {
    private static final String PREFS = "boltz_added_apps";
    private static final String KEY = "apps_json";

    private AddedAppsStore() {
    }

    public static String keyFor(AppEntry app) {
        if (app == null) {
            return "";
        }
        if (app.isFileSource() && app.fileUri != null) {
            return "FILE:" + app.fileUri;
        }
        return "PHONE:" + app.packageName;
    }

    public static List<AppEntry> load(Context context) {
        List<AppEntry> result = new ArrayList<>();
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String json = prefs.getString(KEY, null);
            if (json == null || json.isEmpty()) {
                return result;
            }
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                AppEntry entry = new AppEntry(
                        obj.optString("label", obj.optString("packageName", "")),
                        obj.optString("packageName", ""),
                        obj.optBoolean("split", false),
                        obj.optInt("sourceType", AppEntry.SOURCE_PHONE),
                        obj.optString("fileUri", null),
                        obj.optString("fileName", null),
                        obj.optBoolean("abiUnsupported", false));
                entry.imported = obj.optBoolean("imported", false);
                entry.prepared = obj.optBoolean("prepared", false);
                result.add(entry);
            }
        } catch (Throwable error) {
            BoltzLog.e("APPS", "load added apps failed", error);
        }
        return result;
    }

    public static void save(Context context, List<AppEntry> apps) {
        try {
            JSONArray array = new JSONArray();
            for (AppEntry app : apps) {
                JSONObject obj = new JSONObject();
                obj.put("label", app.label);
                obj.put("packageName", app.packageName);
                obj.put("split", app.split);
                obj.put("sourceType", app.sourceType);
                obj.put("fileUri", app.fileUri);
                obj.put("fileName", app.fileName);
                obj.put("abiUnsupported", app.abiUnsupported);
                obj.put("imported", app.imported);
                obj.put("prepared", app.prepared);
                array.put(obj);
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY, array.toString())
                    .apply();
        } catch (Throwable error) {
            BoltzLog.e("APPS", "save added apps failed", error);
        }
    }

    /** Adds an entry if an entry with the same identity is not already present. */
    public static boolean add(Context context, AppEntry entry) {
        List<AppEntry> apps = load(context);
        String key = keyFor(entry);
        for (AppEntry existing : apps) {
            if (keyFor(existing).equals(key)) {
                return false;
            }
        }
        apps.add(entry);
        save(context, apps);
        return true;
    }

    public static void remove(Context context, AppEntry entry) {
        List<AppEntry> apps = load(context);
        String key = keyFor(entry);
        apps.removeIf(existing -> keyFor(existing).equals(key));
        save(context, apps);
    }

    /** Replaces the display label of the stored entry with the same identity. */
    public static boolean updateLabel(Context context, AppEntry entry, String newLabel) {
        if (entry == null || newLabel == null || newLabel.trim().isEmpty()) {
            return false;
        }
        List<AppEntry> apps = load(context);
        String key = keyFor(entry);
        for (int i = 0; i < apps.size(); i++) {
            AppEntry existing = apps.get(i);
            if (keyFor(existing).equals(key)) {
                AppEntry renamed = new AppEntry(
                        newLabel.trim(),
                        existing.packageName,
                        existing.split,
                        existing.sourceType,
                        existing.fileUri,
                        existing.fileName,
                        existing.abiUnsupported);
                renamed.imported = existing.imported;
                renamed.prepared = existing.prepared;
                renamed.vmSizeBytes = existing.vmSizeBytes;
                apps.set(i, renamed);
                save(context, apps);
                return true;
            }
        }
        return false;
    }
}
