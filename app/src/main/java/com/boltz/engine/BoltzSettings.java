package com.boltz.engine;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.URI;

/** User settings persisted on-device. Step 8B: Worker URL only. */
public final class BoltzSettings {
    public static final String DEFAULT_WORKER_URL =
            "https://boltz-engine-test.sadiqsaifeexboxs.workers.dev";

    private static final String PREFS = "boltz_settings";
    private static final String KEY_WORKER_URL = "worker_url";
    private static final String KEY_LAST_STATE_SUCCESS = "last_state_success";
    private static final String KEY_LAST_STATE_TS = "last_state_ts";
    private static final String KEY_LAST_STATE_CODE = "last_state_code";
    private static final String KEY_LAST_STATE_PACKAGE = "last_state_package";
    private static final String KEY_LAST_STATE_PID = "last_state_pid";

    private BoltzSettings() {
    }

    public static String getWorkerUrl(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String saved = prefs.getString(KEY_WORKER_URL, null);
        if (saved == null || saved.trim().isEmpty()) {
            return DEFAULT_WORKER_URL;
        }
        String normalized = normalizeWorkerUrl(saved);
        return normalized == null ? saved.trim() : normalized;
    }

    public static void saveWorkerUrl(Context context, String normalizedUrl) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_WORKER_URL, normalizedUrl)
                .apply();
    }

    /** Records the result of the last POST /state for the Logs raw-data light (Step 8E). */
    public static void saveLastStateResult(Context context, boolean success, int statusCode,
                                           String packageName, int pid) {
        if (context == null) {
            return;
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LAST_STATE_SUCCESS, success)
                .putLong(KEY_LAST_STATE_TS, System.currentTimeMillis())
                .putInt(KEY_LAST_STATE_CODE, statusCode)
                .putString(KEY_LAST_STATE_PACKAGE, packageName == null ? "" : packageName)
                .putInt(KEY_LAST_STATE_PID, pid)
                .apply();
    }

    public static boolean getLastStateSuccess(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_LAST_STATE_SUCCESS, false);
    }

    public static long getLastStateTs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_STATE_TS, 0L);
    }

    public static int getLastStateCode(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_LAST_STATE_CODE, -1);
    }

    public static String getLastStatePackage(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST_STATE_PACKAGE, "");
    }

    public static int getLastStatePid(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_LAST_STATE_PID, -1);
    }

    /** Returns a normalized base URL (no trailing slash), or null if invalid. */
    public static String normalizeWorkerUrl(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty() || value.contains(" ")) {
            return null;
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            if (scheme == null
                    || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                return null;
            }
            if (uri.getHost() == null || uri.getHost().isEmpty()) {
                return null;
            }
        } catch (Throwable ignored) {
            return null;
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
