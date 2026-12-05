package com.boltz.engine;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.entity.pm.InstallResult;

/**
 * Backend bridge for importing an already-installed phone app into BlackBox
 * and launching it inside the VM. No visible VM controls are exposed here.
 */
public final class BoltzBackend {
    public static final int USER_ID = 0;

    private static final String IMPORT_TAG = "IMPORT";
    private static final String LAUNCH_TAG = "LAUNCH";

    private static final Object LAUNCH_LOCK = new Object();
    private static String launchingPackage;
    private static long launchingUntilMs;

    private static boolean tryBeginLaunch(AppEntry app) {
        String pkg = app == null || app.packageName == null ? "" : app.packageName;
        synchronized (LAUNCH_LOCK) {
            long now = System.currentTimeMillis();
            if (launchingPackage != null && !launchingPackage.isEmpty() && now < launchingUntilMs) {
                return false;
            }
            launchingPackage = pkg;
            launchingUntilMs = now + 8000L;
            return true;
        }
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private BoltzBackend() {
    }

    public interface Callback {
        void onResult(boolean success, String message);
    }

    public static boolean isImported(AppEntry app) {
        try {
            if (app == null || app.packageName == null || app.packageName.isEmpty()) {
                return false;
            }
            return BlackBoxCore.get().isInstalled(app.packageName, USER_ID);
        } catch (Throwable error) {
            BoltzLog.w(IMPORT_TAG, "isImported failed: " + error.getMessage());
            return false;
        }
    }

    /** Total bytes used by this package's copy inside the VM (APK + libs + guest data). */
    public static long measureVmSize(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return 0L;
        }
        long total = 0L;
        try {
            total += dirSize(BEnvironment.getAppDir(packageName));
            total += dirSize(BEnvironment.getDataDir(packageName, USER_ID));
            total += dirSize(BEnvironment.getDeDataDir(packageName, USER_ID));
            total += dirSize(BEnvironment.getExternalDataDir(packageName, USER_ID));
        } catch (Throwable error) {
            BoltzLog.w(IMPORT_TAG, "measureVmSize failed pkg=" + packageName + ": " + error.getMessage());
        }
        return total;
    }

    private static long dirSize(File dir) {
        if (dir == null || !dir.exists()) {
            return 0L;
        }
        long total = 0L;
        java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        stack.push(dir);
        while (!stack.isEmpty()) {
            File current = stack.pop();
            try {
                String canonical = current.getCanonicalPath();
                if (!seen.add(canonical)) {
                    continue;
                }
            } catch (Throwable ignored) {
                // Fall through with the plain path.
            }
            if (current.isDirectory()) {
                File[] children = current.listFiles();
                if (children != null) {
                    for (File child : children) {
                        stack.push(child);
                    }
                }
            } else if (current.isFile()) {
                total += current.length();
            }
        }
        return total;
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        long kb = bytes / 1024L;
        if (kb < 1024L) {
            return kb + " KB";
        }
        long mb = bytes / (1024L * 1024L);
        if (mb < 1024L) {
            return mb + " MB";
        }
        long gbTenths = (bytes * 10L) / (1024L * 1024L * 1024L);
        return (gbTenths / 10) + "." + (gbTenths % 10) + " GB";
    }

    /**
     * Fully removes an app's VM copy (uninstalls it from the box, deleting
     * the copied APK/libs and guest data). The original app/file on the
     * phone is never touched.
     */
    public static void removeAppCompletely(AppEntry app, Callback callback) {
        EXECUTOR.execute(() -> {
            boolean success;
            String message;
            String pkg = app == null ? null : app.packageName;
            long sizeBefore = measureVmSize(pkg);
            try {
                BlackBoxCore core = BlackBoxCore.get();
                boolean installed = !isBlank(pkg) && isImported(app);
                BoltzLog.i("REMOVE", "deleting VM copy pkg=" + pkg
                        + " installed=" + installed + " size=" + formatBytes(sizeBefore));
                if (installed) {
                    core.uninstallPackageAsUser(pkg, USER_ID);
                }
                core.clearSplitSourceDirs(pkg);
                boolean stillInstalled = isImported(app);
                if (stillInstalled) {
                    success = false;
                    message = "Delete failed: Boltz copy still installed: " + app.label;
                    BoltzLog.e("REMOVE", "still installed after uninstall pkg=" + pkg, null);
                } else {
                    success = true;
                    message = installed
                            ? "Removed and Boltz copy deleted (freed ~" + formatBytes(sizeBefore) + ")"
                            : "Removed from My Apps (no Boltz copy was installed)";
                    BoltzLog.i("REMOVE", "deleted VM copy pkg=" + pkg + " freed=" + formatBytes(sizeBefore));
                }
            } catch (Throwable error) {
                BoltzLog.e("REMOVE", "removeAppCompletely failed pkg=" + pkg, error);
                success = false;
                message = "Delete failed: " + error.getMessage();
            }
            post(callback, success, message);
        });
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /** Imports (only) an app into the VM. Does not launch it. */
    public static void importApp(AppEntry app, Callback callback) {
        EXECUTOR.execute(() -> {
            boolean success;
            String message;
            try {
                BlackBoxCore core = BlackBoxCore.get();
                boolean alreadyImported = isImported(app);
                BoltzLog.i(IMPORT_TAG, "importApp package=" + app.packageName + " alreadyImported=" + alreadyImported);
                if (alreadyImported) {
                    success = true;
                    message = "Already installed in Boltz: " + app.label;
                } else {
                    InstallResult result = doImport(core, app);
                    success = result != null && result.success;
                    String detail = result == null ? "null result" : result.msg;
                    BoltzLog.i(IMPORT_TAG, "importApp package=" + app.packageName
                            + " success=" + success + " msg=" + detail);
                    message = success
                            ? "Installed in Boltz: " + app.label
                            : "Install failed: " + (detail == null ? "unknown error" : detail);
                }
            } catch (OutOfMemoryError error) {
                BoltzLog.e(IMPORT_TAG, "importApp out of memory for " + app.packageName, error);
                success = false;
                message = "Install failed: out of memory (large or heavy APK).";
            } catch (Throwable error) {
                BoltzLog.e(IMPORT_TAG, "importApp failed for " + app.packageName, error);
                success = false;
                message = "Install failed: " + error.getMessage();
            }
            post(callback, success, message);
        });
    }

    public static void openInstalledApp(AppEntry app, Callback callback) {
        openApp(app, callback);
    }

    public static void openApp(AppEntry app, Callback callback) {
        if (!tryBeginLaunch(app)) {
            String label = app == null ? "app" : app.label;
            String pkg = app == null ? "null" : app.packageName;
            String message = "Already starting: " + label + " — please wait…";
            BoltzLog.i(LAUNCH_TAG, "blocked open while launching pkg=" + pkg);
            post(callback, false, message);
            return;
        }
        EXECUTOR.execute(() -> {
            boolean success = false;
            String message;

            try {
                BlackBoxCore core = BlackBoxCore.get();
                boolean alreadyImported = isImported(app);
                BoltzLog.i(IMPORT_TAG, "package=" + app.packageName + " alreadyImported=" + alreadyImported);

                if (!alreadyImported) {
                    InstallResult result = doImport(core, app);
                    boolean importSuccess = result != null && result.success;
                    String detail = result == null ? "null result" : result.msg;
                    BoltzLog.i(IMPORT_TAG, "package=" + app.packageName
                            + " success=" + importSuccess
                            + " resultPackage=" + (result == null ? "null" : result.packageName)
                            + " msg=" + detail);

                    if (!importSuccess) {
                        message = "Import failed: " + (detail == null ? "unknown error" : detail);
                        post(callback, false, message);
                        return;
                    }
                }

                success = core.launchApk(app.packageName, USER_ID);
                message = success
                        ? "Launch requested: " + app.label
                        : "Launch failed: " + app.packageName;
                BoltzLog.i(LAUNCH_TAG, "package=" + app.packageName + " success=" + success);

                if (success) {
                    int guestPid = BlackBoxCore.getAppPid();
                    String procStatus = readProcessStatus(guestPid);
                    BoltzLog.i("MEMORY", "app=" + app.packageName + " pid=" + guestPid + " procStatus=" + procStatus);
                }
            } catch (OutOfMemoryError error) {
                BoltzLog.e(LAUNCH_TAG, "Open out of memory for " + app.packageName, error);
                success = false;
                message = "Open failed: out of memory (large or heavy app).";
            } catch (Throwable error) {
                BoltzLog.e(LAUNCH_TAG, "Open failed for " + app.packageName, error);
                success = false;
                message = "Open failed: " + error.getMessage();
            }

            post(callback, success, message);
        });
    }

    /**
     * Captures the current guest process memory/status and writes it as a
     * separate MEMORY log entry. Safe to call from the floating icon menu.
     */
    public static void captureGuestMemory() {
        EXECUTOR.execute(() -> {
            try {
                int guestPid = BlackBoxCore.getAppPid();
                String pkg = BlackBoxCore.getAppPackageName();
                String procStatus = readProcessStatus(guestPid);
                BoltzLog.i("MEMORY", "snapshot app=" + pkg + " pid=" + guestPid + " procStatus=" + procStatus);
                try {
                    BoltzSettings.saveLastSnapshotRaw(
                            BlackBoxCore.getContext(),
                            buildRawText("capture", pkg, guestPid, procStatus));
                } catch (Throwable ignored) {
                    // Raw file is best-effort; the MEMORY log above is primary.
                }
            } catch (Throwable error) {
                BoltzLog.e("MEMORY", "snapshot failed", error);
            }
        });
    }

    /**
     * Captures the current guest process memory/status, logs it as a separate
     * MEMORY entry, builds the Worker snapshot JSON, and POSTs it to /state.
     * The hostContext is used for settings so the saved Worker URL is found
     * even when called from inside the guest window.
     */
    public static void captureGuestMemoryAndSend(Context hostContext) {
        final Context context = hostContext;
        EXECUTOR.execute(() -> {
            String pkg = null;
            int guestPid = -1;
            try {
                guestPid = BlackBoxCore.getAppPid();
                pkg = BlackBoxCore.getAppPackageName();
                String procStatus = readProcessStatus(guestPid);
                BoltzLog.i("MEMORY", "snapshot app=" + pkg + " pid=" + guestPid + " procStatus=" + procStatus);

                JSONObject payload = buildSnapshotPayload("snapshot", pkg, pkg, guestPid, procStatus);
                BoltzSettings.saveLastSnapshotRaw(
                        context, buildRawText("snapshot", pkg, guestPid, procStatus));
                String workerUrl = BoltzSettings.getWorkerUrl(context);
                final String snapshotPkg = pkg;
                final int snapshotPid = guestPid;
                final int mapsCount = payload.optJSONArray("maps") == null
                        ? 0 : payload.optJSONArray("maps").length();
                final int memCount = payload.optJSONArray("memory") == null
                        ? 0 : payload.optJSONArray("memory").length();
                BoltzWorker.postState(workerUrl, payload, (success, statusCode, body, message) -> {
                    BoltzLog.i("WORKER", "floating snapshot result success=" + success
                            + " code=" + statusCode + " " + message);
                    BoltzSettings.saveLastStateResult(
                            context, success, statusCode, snapshotPkg, snapshotPid, mapsCount, memCount);
                });
            } catch (Throwable error) {
                BoltzLog.e("WORKER", "captureGuestMemoryAndSend failed", error);
                BoltzSettings.saveLastStateResult(context, false, -1, pkg, guestPid);
            }
        });
    }

    static String buildRawText(String type, String packageName, int pid, String procStatus) {
        StringBuilder result = new StringBuilder();
        result.append("Time: ")
                .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()))
                .append('\n');
        result.append("App: ").append(packageName == null ? "-" : packageName).append('\n');
        result.append("PID: ").append(pid).append('\n');
        result.append("Type: ").append(type == null ? "snapshot" : type).append('\n');
        result.append("---\n");
        result.append(procStatus == null ? "" : procStatus);
        return result.toString();
    }

    static JSONObject buildSnapshotPayload(String type, String packageName, String label,
                                           int pid, String procStatus) {
        JSONObject root = new JSONObject();
        try {
            String safePackage = packageName == null ? "" : packageName;
            String safeLabel = label == null || label.isEmpty() ? safePackage : label;

            JSONObject app = new JSONObject();
            app.put("packageName", safePackage);
            app.put("label", safeLabel);

            JSONObject process = new JSONObject();
            process.put("pid", pid);

            JSONArray memory = new JSONArray();
            if (procStatus != null) {
                for (String line : procStatus.split("\n")) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        memory.put(trimmed);
                    }
                }
            }

            root.put("type", type);
            root.put("app", app);
            root.put("process", process);
            root.put("timestamp", System.currentTimeMillis());
            root.put("maps", new JSONArray());
            root.put("memory", memory);
        } catch (Throwable error) {
            BoltzLog.e("WORKER", "buildSnapshotPayload failed", error);
        }
        return root;
    }

    public static void installGms(final Callback callback) {
        EXECUTOR.execute(() -> {
            try {
                if (BlackBoxCore.get().isInstallGms(USER_ID)) {
                    BoltzLog.i("GMS", "already installed in VM, skipping install");
                    post(callback, true, "Google Play Services already installed");
                    return;
                }
            } catch (Throwable ignored) {
                // Fall through to the normal install attempt below.
            }

            boolean supported = false;
            boolean ok = false;
            String message;

            try {
                supported = BlackBoxCore.get().isSupportGms();
                BoltzLog.i("GMS", "support=" + supported);
            } catch (Throwable error) {
                BoltzLog.e("GMS", "isSupportGms failed", error);
            }

            if (!supported) {
                message = "Google Play Services is not supported on this device.";
                post(callback, false, message);
                return;
            }

            try {
                InstallResult result = BlackBoxCore.get().installGms(USER_ID);
                ok = result != null && result.success;
                String detail = result == null ? "null result" : result.msg;
                BoltzLog.i("GMS", "success=" + ok + " msg=" + detail);
                message = ok
                        ? "GMS install done: " + (detail == null ? "done" : detail)
                        : "GMS install failed: " + (detail == null ? "unknown error" : detail);
            } catch (Throwable error) {
                BoltzLog.e("GMS", "installGms failed", error);
                ok = false;
                message = "GMS install failed: " + error.getMessage();
            }

            post(callback, ok, message);
        });
    }

    private static InstallResult doImport(BlackBoxCore core, AppEntry app) {
        if (app.isFileSource() && app.fileUri != null) {
            return core.installPackageAsUser(Uri.parse(app.fileUri), USER_ID);
        }
        return core.installPackageAsUser(app.packageName, USER_ID);
    }

    private static String readProcessStatus(int pid) {
        if (pid <= 0) {
            return "pid_unavailable";
        }
        File statusFile = new File("/proc/" + pid + "/status");
        if (!statusFile.exists()) {
            return "status_unavailable";
        }
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(statusFile)))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("Vm") || line.startsWith("Threads")) {
                    result.append(line).append('\n');
                }
            }
        } catch (Throwable error) {
            return "read_failed:" + error.getMessage();
        }
        return result.length() == 0 ? "empty" : result.toString();
    }

    private static void post(Callback callback, boolean success, String message) {
        if (callback == null) {
            return;
        }
        final boolean finalSuccess = success;
        final String finalMessage = message;
        MAIN.post(() -> callback.onResult(finalSuccess, finalMessage));
    }
}
