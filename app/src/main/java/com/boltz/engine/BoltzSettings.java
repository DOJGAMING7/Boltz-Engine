package com.boltz.engine;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

/** User settings persisted on-device: Worker URL, floating icon, MENU HTML. */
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
    private static final String KEY_LAST_STATE_MAPS = "last_state_maps";
    private static final String KEY_LAST_STATE_MEM = "last_state_mem";
    private static final String KEY_FLOAT_MASTER = "float_master_enabled";
    private static final String KEY_FLOAT_APPS = "float_enabled_packages";
    private static final String KEY_FLOAT_VERSION = "float_settings_version";
    private static final String KEY_MENU_HTML_GLOBAL_NAME = "menu_html_global_name";
    private static final String KEY_MENU_HTML_APP_PREFIX = "menu_html_pkg_";
    private static final String KEY_MENU_HTML_WEBVIEW = "menu_html_webview_enabled";
    private static final String KEY_BG_ENABLED = "bg_capture_enabled";
    private static final String KEY_LAST_BG_RUN = "last_bg_run_ts";
    private static final String KEY_PIN_ENABLED = "pin_enabled";
    private static final String KEY_PIN_HASH = "pin_hash";
    private static final String KEY_PIN_SALT = "pin_salt";
    private static final String KEY_NOTIF_ASKED = "host_notif_asked";

    /** True once the user has unlocked Boltz in this process. */
    public static volatile boolean sessionUnlocked;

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
        saveLastStateResult(context, success, statusCode, packageName, pid, -1, -1);
    }

    public static void saveLastStateResult(Context context, boolean success, int statusCode,
                                           String packageName, int pid,
                                           int mapsCount, int memoryCount) {
        if (context == null) {
            return;
        }
        long now = System.currentTimeMillis();
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LAST_STATE_SUCCESS, success)
                .putLong(KEY_LAST_STATE_TS, now)
                .putInt(KEY_LAST_STATE_CODE, statusCode)
                .putString(KEY_LAST_STATE_PACKAGE, packageName == null ? "" : packageName)
                .putInt(KEY_LAST_STATE_PID, pid)
                .putInt(KEY_LAST_STATE_MAPS, mapsCount)
                .putInt(KEY_LAST_STATE_MEM, memoryCount)
                .apply();
        // File mirror: visible immediately in other processes (guest proxy
        // writes, host Logs reads), unlike the SharedPreferences cache.
        String body = "success=" + success + "\n"
                + "ts=" + now + "\n"
                + "code=" + statusCode + "\n"
                + "package=" + (packageName == null ? "" : packageName) + "\n"
                + "pid=" + pid + "\n"
                + "maps=" + mapsCount + "\n"
                + "mem=" + memoryCount + "\n";
        writeSmallText(new File(context.getFilesDir(), "last_state.txt"), body);
    }

    public static boolean getLastStateSuccess(Context context) {
        String value = readPropsValue(context, "last_state.txt", "success");
        if (value != null) {
            return Boolean.parseBoolean(value);
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_LAST_STATE_SUCCESS, false);
    }

    public static long getLastStateTs(Context context) {
        String value = readPropsValue(context, "last_state.txt", "ts");
        if (value != null) {
            try {
                return Long.parseLong(value);
            } catch (Throwable ignored) {
            }
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_STATE_TS, 0L);
    }

    public static int getLastStateCode(Context context) {
        String value = readPropsValue(context, "last_state.txt", "code");
        if (value != null) {
            try {
                return Integer.parseInt(value);
            } catch (Throwable ignored) {
            }
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_LAST_STATE_CODE, -1);
    }

    public static String getLastStatePackage(Context context) {
        String value = readPropsValue(context, "last_state.txt", "package");
        if (value != null) {
            return value;
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST_STATE_PACKAGE, "");
    }

    public static int getLastStatePid(Context context) {
        String value = readPropsValue(context, "last_state.txt", "pid");
        if (value != null) {
            try {
                return Integer.parseInt(value);
            } catch (Throwable ignored) {
            }
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_LAST_STATE_PID, -1);
    }

    public static int getLastStateMaps(Context context) {
        String value = readPropsValue(context, "last_state.txt", "maps");
        if (value != null) {
            try {
                return Integer.parseInt(value);
            } catch (Throwable ignored) {
            }
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_LAST_STATE_MAPS, -1);
    }

    public static int getLastStateMem(Context context) {
        String value = readPropsValue(context, "last_state.txt", "mem");
        if (value != null) {
            try {
                return Integer.parseInt(value);
            } catch (Throwable ignored) {
            }
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_LAST_STATE_MEM, -1);
    }

    private static String readPropsValue(Context context, String fileName, String key) {
        if (context == null) {
            return null;
        }
        File file = new File(context.getFilesDir(), fileName);
        if (!file.exists()) {
            return null;
        }
        java.util.Properties props = new java.util.Properties();
        try (FileInputStream input = new FileInputStream(file)) {
            props.load(input);
        } catch (Throwable ignored) {
            return null;
        }
        return props.getProperty(key);
    }

    // ---- Floating icon settings (Step 8D) ----

    public static boolean isFloatMasterEnabled(Context context) {
        // File mirror is checked first: it is visible immediately in the
        // guest proxy process, unlike the SharedPreferences in-memory cache.
        File marker = floatMasterFile(context);
        if (marker != null && marker.exists()) {
            return "1".equals(readSmallText(marker));
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_FLOAT_MASTER, true);
    }

    public static void setFloatMasterEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_FLOAT_MASTER, enabled)
                .apply();
        writeSmallText(floatMasterFile(context), enabled ? "1" : "0");
        bumpFloatVersion(context);
    }

    public static boolean isFloatEnabledForPackage(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        File marker = floatAllowedFile(context, packageName);
        if (marker != null && marker.exists()) {
            return true;
        }
        Set<String> enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_FLOAT_APPS, new HashSet<>());
        return enabled != null && enabled.contains(packageName);
    }

    public static void setFloatEnabledForPackage(Context context, String packageName, boolean enabled) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> copy = new HashSet<>(prefs.getStringSet(KEY_FLOAT_APPS, new HashSet<>()));
        File marker = floatAllowedFile(context, packageName);
        if (enabled) {
            copy.add(packageName);
            writeSmallText(marker, "1");
        } else {
            copy.remove(packageName);
            if (marker != null) {
                //noinspection ResultOfMethodCallIgnored
                marker.delete();
            }
        }
        prefs.edit().putStringSet(KEY_FLOAT_APPS, copy).apply();
        bumpFloatVersion(context);
    }

    public static void removeFloatForPackage(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> copy = new HashSet<>(prefs.getStringSet(KEY_FLOAT_APPS, new HashSet<>()));
        boolean changed = copy.remove(packageName);
        File marker = floatAllowedFile(context, packageName);
        if (marker != null && marker.exists()) {
            changed = marker.delete() || changed;
        }
        if (changed) {
            prefs.edit().putStringSet(KEY_FLOAT_APPS, copy).apply();
            bumpFloatVersion(context);
        }
    }

    private static File floatMasterFile(Context context) {
        if (context == null) {
            return null;
        }
        return new File(context.getFilesDir(), "float_master_enabled.txt");
    }

    private static File floatAllowedFile(Context context, String packageName) {
        if (context == null || packageName == null) {
            return null;
        }
        File dir = new File(context.getFilesDir(), "float_allowed");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String safe = packageName.replaceAll("[^A-Za-z0-9._-]", "_");
        return new File(dir, safe + ".enabled");
    }

    private static String readSmallText(File file) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file)))) {
            String line = reader.readLine();
            return line == null ? "" : line.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void writeSmallText(File file, String value) {
        if (file == null) {
            return;
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            // SharedPreferences mirror above still applies.
        }
    }

    public static int getFloatSettingsVersion(Context context) {
        if (context == null) {
            return 0;
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_FLOAT_VERSION, 0);
    }

    private static void bumpFloatVersion(Context context) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int next = prefs.getInt(KEY_FLOAT_VERSION, 0) + 1;
        prefs.edit().putInt(KEY_FLOAT_VERSION, next).apply();
    }

    // ---- MENU HTML metadata (Step 8D) ----

    public static String getGlobalMenuHtmlName(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_MENU_HTML_GLOBAL_NAME, null);
    }

    public static void setGlobalMenuHtmlName(Context context, String originalName) {
        SharedPreferences.Editor editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (originalName == null || originalName.isEmpty()) {
            editor.remove(KEY_MENU_HTML_GLOBAL_NAME);
        } else {
            editor.putString(KEY_MENU_HTML_GLOBAL_NAME, originalName);
        }
        editor.apply();
        bumpFloatVersion(context);
    }

    public static String getAppMenuHtmlName(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return null;
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_MENU_HTML_APP_PREFIX + packageName, null);
    }

    public static void setAppMenuHtmlName(Context context, String packageName, String originalName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        SharedPreferences.Editor editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        String key = KEY_MENU_HTML_APP_PREFIX + packageName;
        if (originalName == null || originalName.isEmpty()) {
            editor.remove(key);
        } else {
            editor.putString(key, originalName);
        }
        editor.apply();
        bumpFloatVersion(context);
    }

    public static boolean isMenuHtmlWebViewEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_MENU_HTML_WEBVIEW, true);
    }

    public static void setMenuHtmlWebViewEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MENU_HTML_WEBVIEW, enabled)
                .apply();
        bumpFloatVersion(context);
    }

    public static boolean isBgCaptureEnabled(Context context) {
        // File mirror first: visible immediately in the guest proxy process.
        File marker = new File(context.getFilesDir(), "bg_capture_enabled.txt");
        if (marker.exists()) {
            return "1".equals(readSmallText(marker));
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_BG_ENABLED, false);
    }

    public static void setBgCaptureEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BG_ENABLED, enabled)
                .apply();
        writeSmallText(new File(context.getFilesDir(), "bg_capture_enabled.txt"),
                enabled ? "1" : "0");
    }

    public static long getLastBgRunTs(Context context) {
        String value = readPropsValue(context, "last_bg_run.txt", "ts");
        if (value != null) {
            try {
                return Long.parseLong(value);
            } catch (Throwable ignored) {
            }
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_BG_RUN, 0L);
    }

    public static String getLastBgRunPackage(Context context) {
        String value = readPropsValue(context, "last_bg_run.txt", "package");
        return value == null ? "" : value;
    }

    public static int getLastBgRunPid(Context context) {
        String value = readPropsValue(context, "last_bg_run.txt", "pid");
        if (value != null) {
            try {
                return Integer.parseInt(value);
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    public static void saveLastBgRun(Context context) {
        saveLastBgRun(context, "", -1);
    }

    public static void saveLastBgRun(Context context, String packageName, int pid) {
        if (context == null) {
            return;
        }
        long now = System.currentTimeMillis();
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_BG_RUN, now)
                .apply();
        String body = "ts=" + now + "\n"
                + "package=" + (packageName == null ? "" : packageName) + "\n"
                + "pid=" + pid + "\n";
        writeSmallText(new File(context.getFilesDir(), "last_bg_run.txt"), body);
    }

    // ---- Latest raw snapshot + capture history (FIX4) ----

    public static void saveLastSnapshotRaw(Context context, String rawText) {
        if (context == null || rawText == null) {
            return;
        }
        writeSmallText(new File(context.getFilesDir(), "last_snapshot_raw.txt"), rawText);
    }

    public static String getLastSnapshotRaw(Context context) {
        if (context == null) {
            return "";
        }
        String text = readWholeText(new File(context.getFilesDir(), "last_snapshot_raw.txt"));
        return text == null ? "" : text;
    }

    public static synchronized void appendCaptureHistory(Context context, String line) {
        if (context == null || line == null || line.trim().isEmpty()) {
            return;
        }
        File file = new File(context.getFilesDir(), "capture_history.txt");
        java.util.List<String> lines = new java.util.ArrayList<>();
        String existing = readWholeText(file);
        if (existing != null && !existing.trim().isEmpty()) {
            for (String old : existing.split("\n")) {
                if (!old.trim().isEmpty()) {
                    lines.add(old.trim());
                }
            }
        }
        lines.add(line.trim());
        while (lines.size() > 20) {
            lines.remove(0);
        }
        StringBuilder body = new StringBuilder();
        for (String l : lines) {
            body.append(l).append('\n');
        }
        writeSmallText(file, body.toString());
    }

    public static String getCaptureHistory(Context context) {
        if (context == null) {
            return "";
        }
        String text = readWholeText(new File(context.getFilesDir(), "capture_history.txt"));
        return text == null ? "" : text.trim();
    }

    private static String readWholeText(File file) {
        if (file == null || !file.exists()) {
            return null;
        }
        try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                if (output.size() > 256 * 1024) {
                    break;
                }
            }
            return new String(output.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isNotificationsAsked(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_NOTIF_ASKED, false);
    }

    public static void setNotificationsAsked(Context context, boolean asked) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_NOTIF_ASKED, asked)
                .apply();
    }

    // ---- 4-digit PIN lock (no fingerprint) ----

    public static boolean isPinEnabled(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_PIN_ENABLED, false)
                && prefs.getString(KEY_PIN_HASH, null) != null;
    }

    public static boolean needsUnlock(Context context) {
        return isPinEnabled(context) && !sessionUnlocked;
    }

    public static void setPin(Context context, String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String saltHex = bytesToHex(salt);
        String hashHex = bytesToHex(sha256(saltHex + ":" + pin));
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PIN_ENABLED, true)
                .putString(KEY_PIN_SALT, saltHex)
                .putString(KEY_PIN_HASH, hashHex)
                .apply();
    }

    public static boolean verifyPin(Context context, String pin) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String saltHex = prefs.getString(KEY_PIN_SALT, null);
        String expectedHex = prefs.getString(KEY_PIN_HASH, null);
        if (saltHex == null || expectedHex == null || pin == null) {
            return false;
        }
        byte[] expected = hexToBytes(expectedHex);
        byte[] actual = sha256(saltHex + ":" + pin);
        return expected != null && MessageDigest.isEqual(expected, actual);
    }

    public static void clearPin(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PIN_ENABLED)
                .remove(KEY_PIN_HASH)
                .remove(KEY_PIN_SALT)
                .apply();
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable error) {
            return new byte[0];
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            result.append(String.format("%02x", b & 0xff));
        }
        return result.toString();
    }

    private static byte[] hexToBytes(String hex) {
        if (hex == null || (hex.length() % 2) != 0) {
            return null;
        }
        byte[] result = new byte[hex.length() / 2];
        for (int i = 0; i < result.length; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                return null;
            }
            result[i] = (byte) ((hi << 4) + lo);
        }
        return result;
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
