package com.boltz.engine;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.app.configuration.ClientConfiguration;

/**
 * Host application for Boltz Engine.
 *
 * BlackBox/Bcore is initialized here in the backend only. No VM screen or
 * VM controls are exposed by this class.
 */
public class BoltzApp extends Application {
    private static final String TAG = "INIT";
    private static final String GUEST_TAG = "GUEST";

    private final AppLifecycleCallback guestLifecycleCallback = new AppLifecycleCallback() {
        @Override
        public void beforeMainApplicationAttach(Application app, Context context) {
            BoltzLog.i(GUEST_TAG, "beforeMainApplicationAttach pkg=" + (app == null ? "null" : app.getPackageName()));
        }

        @Override
        public void afterMainApplicationAttach(Application app, Context context) {
            BoltzLog.i(GUEST_TAG, "afterMainApplicationAttach pkg=" + (app == null ? "null" : app.getPackageName()));
        }

        @Override
        public void beforeCreateApplication(String packageName, String processName, Context context, int userId) {
            BoltzLog.i(GUEST_TAG, "beforeCreateApplication pkg=" + packageName);
        }

        @Override
        public void beforeApplicationOnCreate(String packageName, String processName, Application application, int userId) {
            BoltzLog.i(GUEST_TAG, "beforeApplicationOnCreate pkg=" + packageName);
        }

        @Override
        public void afterApplicationOnCreate(String packageName, String processName, Application application, int userId) {
            BoltzLog.i(GUEST_TAG, "afterApplicationOnCreate pkg=" + packageName);
            try {
                String hostPkg = BlackBoxCore.getHostPkg();
                if (hostPkg == null || !hostPkg.equals(packageName)) {
                    guestContext = application != null ? application : getApplicationContext();
                    installGuestCrashHandler(packageName);
                }
            } catch (Throwable error) {
                BoltzLog.e(GUEST_TAG, "afterApplicationOnCreate host check failed", error);
            }
        }

        @Override
        public void beforeMainActivityOnCreate(Activity activity) {
            BoltzLog.i(GUEST_TAG, "beforeMainActivityOnCreate act=" + (activity == null ? "null" : activity.getClass().getName()));
        }

        @Override
        public void afterMainActivityOnCreate(Activity activity) {
            BoltzLog.i(GUEST_TAG, "afterMainActivityOnCreate act=" + (activity == null ? "null" : activity.getClass().getName()));
            attachFloatingIcon(activity);
        }

        @Override
        public void onActivityCreated(Activity activity, android.os.Bundle savedInstanceState) {
            attachFloatingIcon(activity);
        }

        @Override
        public void onActivityResumed(Activity activity) {
            attachFloatingIcon(activity);
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            GuestFloatingIcon existing = floatingIcons.remove(activity);
            if (existing != null) {
                existing.remove();
            }
        }
    };

    private final java.util.Map<Activity, GuestFloatingIcon> floatingIcons = new java.util.HashMap<>();

    private void attachFloatingIcon(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            String hostPkg = BlackBoxCore.getHostPkg();
            String guestPackage = activity.getPackageName();
            if (hostPkg != null && hostPkg.equals(guestPackage)) {
                // Never draw the icon on the Boltz host's own screen.
                return;
            }

            boolean master = BoltzSettings.isFloatMasterEnabled(this);
            boolean allowed = BoltzSettings.isFloatEnabledForPackage(this, guestPackage);
            if (!master || !allowed) {
                GuestFloatingIcon existing = floatingIcons.remove(activity);
                if (existing != null) {
                    existing.remove();
                }
                BoltzLog.i("FLOAT", "skipped pkg=" + guestPackage
                        + " master=" + master + " allowed=" + allowed);
                return;
            }

            int version = BoltzSettings.getFloatSettingsVersion(this);
            GuestFloatingIcon existing = floatingIcons.get(activity);
            if (existing != null) {
                if (existing.matchesSettingsVersion(version)) {
                    return;
                }
                existing.remove();
                floatingIcons.remove(activity);
            }

            floatingIcons.put(activity, new GuestFloatingIcon(activity, this));
            BoltzLog.i("FLOAT", "attached to " + activity.getClass().getName()
                    + " pkg=" + guestPackage);
        } catch (Throwable error) {
            BoltzLog.e("FLOAT", "attach failed", error);
        }
    }

    private Context guestContext;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        BoltzLog.init(base);
        BoltzLog.i(TAG, "attachBaseContext start pkg=" + base.getPackageName());

        try {
            BlackBoxCore.get().closeCodeInit();
        } catch (Throwable error) {
            BoltzLog.w(TAG, "closeCodeInit failed: " + error.getMessage());
        }

        try {
            BlackBoxCore.get().onBeforeMainApplicationAttach(this, base);
        } catch (Throwable error) {
            BoltzLog.e(TAG, "onBeforeMainApplicationAttach failed", error);
        }

        try {
            BlackBoxCore.get().doAttachBaseContext(base, new BoltzClientConfiguration(base.getPackageName()));
            BoltzLog.i(TAG, "doAttachBaseContext complete");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "doAttachBaseContext failed", error);
        }

        try {
            BlackBoxCore.get().onAfterMainApplicationAttach(this, base);
            BoltzLog.i(TAG, "onAfterMainApplicationAttach complete");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "onAfterMainApplicationAttach failed", error);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        BoltzLog.i(TAG, "onCreate start");
        try {
            BlackBoxCore.get().doCreate();
            BoltzLog.i(TAG, "BlackBox doCreate complete");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "BlackBox doCreate failed", error);
        }

        try {
            BlackBoxCore.get().addAppLifecycleCallback(guestLifecycleCallback);
            BoltzLog.i(TAG, "guest lifecycle callback registered");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "guest lifecycle callback failed", error);
        }

        startBackgroundProcessing();
    }

    private HandlerThread bgThread;
    private Handler bgHandler;
    private String bgLastGuestPackage;
    private int bgLastGuestPid = -1;
    private boolean bgWasRunning;

    private final Runnable bgRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                boolean enabled = BoltzSettings.isBgCaptureEnabled(getApplicationContext());
                if (!enabled) {
                    if (bgWasRunning) {
                        appendBgHistory(bgLastGuestPackage, bgLastGuestPid);
                        bgWasRunning = false;
                        bgLastGuestPackage = null;
                        bgLastGuestPid = -1;
                    }
                } else {
                    int pid = BlackBoxCore.getAppPid();
                    String pkg = BlackBoxCore.getAppPackageName();
                    String hostPkg = null;
                    try {
                        hostPkg = BlackBoxCore.getHostPkg();
                    } catch (Throwable ignored) {
                        // Host package unknown in this process; treat as not guest.
                    }
                    boolean guestRunning = pid > 0 && pkg != null && hostPkg != null && !hostPkg.equals(pkg);
                    if (guestRunning) {
                        bgWasRunning = true;
                        bgLastGuestPackage = pkg;
                        bgLastGuestPid = pid;
                        BoltzSettings.saveLastBgRun(getApplicationContext(), pkg, pid);
                        BoltzLog.i("BG", "live capture pkg=" + pkg + " pid=" + pid);
                        BoltzBackend.captureGuestMemoryAndSend(getApplicationContext());
                    } else if (bgWasRunning) {
                        appendBgHistory(bgLastGuestPackage, bgLastGuestPid);
                        bgWasRunning = false;
                        bgLastGuestPackage = null;
                        bgLastGuestPid = -1;
                    }
                }
            } catch (Throwable error) {
                BoltzLog.e("BG", "background capture failed", error);
            } finally {
                if (bgHandler != null) {
                    bgHandler.postDelayed(this, 30000L);
                }
            }
        }
    };

    private void appendBgHistory(String pkg, int pid) {
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        String line = time + "  " + (pkg == null ? "-" : pkg) + "  PID " + pid + "  ended";
        BoltzSettings.appendCaptureHistory(getApplicationContext(), line);
        BoltzLog.i("BG", "history: " + line);
    }

    private void startBackgroundProcessing() {
        try {
            if (bgHandler != null) {
                return;
            }
            bgThread = new HandlerThread("boltz-bg");
            bgThread.start();
            bgHandler = new Handler(bgThread.getLooper());
            bgHandler.postDelayed(bgRunnable, 30000L);
            BoltzLog.i(TAG, "background processing loop started");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "background processing loop failed", error);
        }
    }

    private void installGuestCrashHandler(final String packageName) {
        final Thread.UncaughtExceptionHandler current = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable throwable) {
                try {
                    if (guestContext != null) {
                        File crashDir = new File(guestContext.getFilesDir(), "crash_logs");
                        if (!crashDir.exists() && !crashDir.mkdirs()) {
                            // Ignore directory creation failures.
                        }
                        File crashFile = new File(crashDir,
                                "boltz_guest_" + packageName + "_" + System.currentTimeMillis() + ".log");
                        try (FileWriter writer = new FileWriter(crashFile)) {
                            writer.write("=== BOLTZ GUEST CRASH ===\n");
                            writer.write("Timestamp: " + new java.util.Date() + "\n");
                            writer.write("Package: " + packageName + "\n");
                            writer.write("Thread: " + thread.getName() + "\n");
                            writer.write("Error: " + (throwable == null ? "unknown" : throwable.getMessage()) + "\n");
                            writer.write("=== STACK TRACE ===\n");
                            writer.write(throwable == null ? "" : throwable.toString());
                            writer.write("\n=== END ===\n");
                        }
                    }
                    BoltzLog.e(GUEST_TAG, "Crash in thread " + thread.getName() + " pkg=" + packageName, throwable);
                } catch (Throwable ignored) {
                    // Never crash while crashing.
                } finally {
                    if (current != null) {
                        current.uncaughtException(thread, throwable);
                    }
                }
            }
        });
    }

    private static final class BoltzClientConfiguration extends ClientConfiguration {
        private final String hostPackageName;

        BoltzClientConfiguration(String hostPackageName) {
            this.hostPackageName = hostPackageName;
        }

        @Override
        public String getHostPackageName() {
            return hostPackageName;
        }

        @Override
        public boolean isHideRoot() {
            return false;
        }

        @Override
        public boolean isEnableDaemonService() {
            return false;
        }

        @Override
        public boolean isUseVpnNetwork() {
            return false;
        }

        @Override
        public boolean isDisableFlagSecure() {
            return false;
        }
    }
}
