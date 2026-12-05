package com.boltz.engine;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.entity.am.RunningAppProcessInfo;

public class LogsActivity extends Activity {
    private TextView logText;
    private TextView crashLogText;
    private View rawStatusDot;
    private TextView rawStatusTitle;
    private TextView rawStatusDetails;
    private View liveDot;
    private TextView liveTitle;
    private TextView liveDetails;
    private TextView latestRawText;
    private TextView captureHistoryText;
    private Button installGmsButton;

    private final Handler liveHandler = new Handler(Looper.getMainLooper());
    private int liveTick;

    private volatile boolean liveQueryRunning;
    private volatile boolean liveGuestKnown;
    private volatile boolean liveGuestRunning;
    private volatile String liveGuestPackage = "";
    private volatile int liveGuestPid = -1;
    private volatile String liveGuestMemory = "-";

    private final Runnable liveRunnable = new Runnable() {
        @Override
        public void run() {
            updateRawStatus();
            updateLiveStatus();
            updateLatestRawAndHistory();
            refreshLiveGuestStateAsync();
            liveTick++;
            if (liveTick % 5 == 0) {
                loadLogTexts();
            }
            liveHandler.postDelayed(this, 2000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_logs);

        logText = findViewById(R.id.log_text);
        crashLogText = findViewById(R.id.crash_log_text);
        rawStatusDot = findViewById(R.id.raw_status_dot);
        rawStatusTitle = findViewById(R.id.raw_status_title);
        rawStatusDetails = findViewById(R.id.raw_status_details);
        liveDot = findViewById(R.id.live_dot);
        liveTitle = findViewById(R.id.live_title);
        liveDetails = findViewById(R.id.live_details);
        latestRawText = findViewById(R.id.latest_raw_text);
        captureHistoryText = findViewById(R.id.capture_history_text);
        Button share = findViewById(R.id.btn_share_log);
        Button clear = findViewById(R.id.btn_clear_log);
        Button close = findViewById(R.id.btn_close_log);
        installGmsButton = findViewById(R.id.btn_install_gms);

        loadLog();

        share.setOnClickListener(view -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Boltz Engine logs");
            send.putExtra(Intent.EXTRA_TEXT, buildShareText());
            startActivity(Intent.createChooser(send, "Share Boltz logs"));
        });

        clear.setOnClickListener(view -> {
            BoltzLog.clear(this);
            loadLog();
        });

        installGmsButton.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View view) {
                BoltzBackend.installGms(new BoltzBackend.Callback() {
                    @Override
                    public void onResult(boolean success, String message) {
                        BoltzLog.i("GMS", "user installGms result success=" + success + " " + message);
                        loadLog();
                    }
                });
            }
        });

        close.setOnClickListener(view -> finish());
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadLog();
        liveHandler.removeCallbacks(liveRunnable);
        liveHandler.postDelayed(liveRunnable, 2000L);
    }

    @Override
    protected void onPause() {
        liveHandler.removeCallbacks(liveRunnable);
        super.onPause();
    }

    private String buildShareText() {
        StringBuilder content = new StringBuilder();
        content.append("=== RAW DATA STATUS ===\n");
        content.append(rawStatusTitle.getText().toString()).append('\n');
        content.append(rawStatusDetails.getText().toString()).append('\n');
        content.append("=== LIVE PROCESSING ===\n");
        content.append(liveTitle.getText().toString()).append('\n');
        content.append(liveDetails.getText().toString()).append('\n');
        content.append("=== LATEST RAW SNAPSHOT ===\n");
        content.append(latestRawText.getText().toString()).append('\n');
        content.append("=== CAPTURE HISTORY ===\n");
        content.append(captureHistoryText.getText().toString()).append('\n');
        content.append("=== BOLTZ LOG ===\n");
        content.append(logText.getText().toString());
        content.append("\n=== CRASH LOGS ===\n");
        content.append(crashLogText.getText().toString());
        return content.toString();
    }

    private void loadLog() {
        updateRawStatus();
        updateLiveStatus();
        updateLatestRawAndHistory();
        refreshGmsButton();
        loadLogTexts();
    }

    private void updateLatestRawAndHistory() {
        String raw = BoltzSettings.getLastSnapshotRaw(this);
        latestRawText.setText(isBlank(raw) ? "No snapshot captured yet." : raw);
        String history = BoltzSettings.getCaptureHistory(this);
        captureHistoryText.setText(isBlank(history) ? "No history yet." : history);
    }

    private void refreshGmsButton() {
        new Thread(() -> {
            boolean installed = false;
            try {
                installed = BlackBoxCore.get().isInstallGms(BoltzBackend.USER_ID);
            } catch (Throwable ignored) {
                installed = false;
            }
            final boolean finalInstalled = installed;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || installGmsButton == null) {
                    return;
                }
                installGmsButton.setText(finalInstalled ? "GMS INSTALLED" : "INSTALL GMS");
                installGmsButton.setEnabled(!finalInstalled);
            });
        }, "boltz-gms-check").start();
    }

    private void loadLogTexts() {
        logText.setText(BoltzLog.readAll(this));

        String crashLogs = BoltzLog.readDirectory(BlackBoxCore.getContext(), "crash_logs");
        crashLogText.setText(crashLogs == null || crashLogs.isEmpty()
                ? "No crash logs yet."
                : crashLogs);
    }

    private void updateLiveStatus() {
        boolean enabled = BoltzSettings.isBgCaptureEnabled(this);
        long lastBgRun = BoltzSettings.getLastBgRunTs(this);
        long lastStateTs = BoltzSettings.getLastStateTs(this);
        long lastCapture = Math.max(lastBgRun, lastStateTs);

        String app = liveGuestPackage;
        if (isBlank(app)) {
            app = BoltzSettings.getLastBgRunPackage(this);
        }
        if (isBlank(app)) {
            String lastStatePkg = BoltzSettings.getLastStatePackage(this);
            if (!isBlank(lastStatePkg) && !lastStatePkg.equals(getPackageName())) {
                app = lastStatePkg;
            }
        }

        int pid = liveGuestPid;
        if (pid <= 0) {
            pid = BoltzSettings.getLastBgRunPid(this);
        }
        if (pid <= 0) {
            int lastStatePid = BoltzSettings.getLastStatePid(this);
            if (!isBlank(BoltzSettings.getLastStatePackage(this))
                    && !BoltzSettings.getLastStatePackage(this).equals(getPackageName())) {
                pid = lastStatePid;
            }
        }

        String state;
        String title;
        int dotColor;
        if (!liveGuestKnown) {
            state = "CHECKING...";
            title = enabled ? "LIVE — CHECKING GUEST" : "LIVE — BACKGROUND OFF";
            dotColor = enabled ? Color.parseColor("#EAB308") : Color.parseColor("#888888");
        } else if (liveGuestRunning) {
            state = "RUNNING";
            title = "LIVE — RUNNING";
            dotColor = Color.parseColor("#22C55E");
        } else {
            state = "NOT RUNNING";
            title = enabled ? "LIVE — WAITING FOR GUEST" : "LIVE — BACKGROUND OFF";
            dotColor = enabled ? Color.parseColor("#EAB308") : Color.parseColor("#888888");
        }
        if (!enabled) {
            // Background OFF: clear the current app immediately. The finished
            // session stays visible under "Last app" and in CAPTURE HISTORY.
            state = "OFF";
            title = "LIVE — BACKGROUND OFF";
            dotColor = Color.parseColor("#888888");
            app = "-";
            pid = -1;
        }
        setDot(liveDot, dotColor);
        liveTitle.setText(title);

        String lastHistoryApp = "-";
        String history = BoltzSettings.getCaptureHistory(this);
        if (!isBlank(history)) {
            String[] lines = history.split("\n");
            String lastLine = lines[lines.length - 1].trim();
            String[] parts = lastLine.split("\\s+");
            if (parts.length >= 3) {
                lastHistoryApp = parts[2];
            }
        }

        long logSize = BoltzLog.getLogSize(this);
        StringBuilder details = new StringBuilder();
        details.append("App: ").append(isBlank(app) ? "-" : app).append('\n');
        details.append("State: ").append(state).append('\n');
        details.append("PID: ").append(pid > 0 ? String.valueOf(pid) : "-").append('\n');
        details.append("Memory: ").append(enabled && liveGuestRunning
                ? (isBlank(liveGuestMemory) ? "-" : liveGuestMemory) : "-").append('\n');
        details.append("Last app: ").append(lastHistoryApp).append('\n');
        details.append("Last capture: ").append(formatTime(lastCapture)).append('\n');
        details.append("Background: ").append(enabled ? "ON (30s)" : "OFF")
                .append("  •  Log: ").append(logSize / 1024).append(" KB");
        liveDetails.setText(details.toString());
    }

    private void refreshLiveGuestStateAsync() {
        if (liveQueryRunning) {
            return;
        }
        liveQueryRunning = true;
        new Thread(() -> {
            String candidate = "";
            boolean running = false;
            int pid = -1;
            String memory = "-";
            try {
                candidate = BoltzSettings.getLastBgRunPackage(this);
                if (isBlank(candidate)) {
                    String lastStatePkg = BoltzSettings.getLastStatePackage(this);
                    if (!isBlank(lastStatePkg) && !lastStatePkg.equals(getPackageName())) {
                        candidate = lastStatePkg;
                    }
                }
                if (isBlank(candidate)) {
                    for (AppEntry entry : AddedAppsStore.load(this)) {
                        if (entry != null && !isBlank(entry.packageName)
                                && !entry.packageName.equals(getPackageName())) {
                            candidate = entry.packageName;
                            break;
                        }
                    }
                }

                if (!isBlank(candidate)) {
                    try {
                        RunningAppProcessInfo info = BlackBoxCore.getBActivityManager()
                                .getRunningAppProcesses(candidate, 0);
                        if (info != null && info.mAppProcessInfoList != null) {
                            for (ActivityManager.RunningAppProcessInfo proc : info.mAppProcessInfoList) {
                                if (proc != null && proc.pid > 0) {
                                    running = true;
                                    pid = proc.pid;
                                    break;
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                        // Binder may be unavailable from this process; state
                        // simply stays NOT RUNNING/UNKNOWN below.
                    }
                }
                if (running) {
                    memory = readProcInfo(pid);
                }
            } catch (Throwable ignored) {
                running = false;
                pid = -1;
                memory = "-";
            }
            final String finalCandidate = candidate;
            final boolean finalRunning = running;
            final int finalPid = pid;
            final String finalMemory = memory;
            liveGuestPackage = finalCandidate;
            liveGuestPid = finalPid;
            liveGuestRunning = finalRunning;
            liveGuestKnown = true;
            liveGuestMemory = finalMemory;
            liveQueryRunning = false;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    updateLiveStatus();
                }
            });
        }, "boltz-live-guest").start();
    }

    private static String readProcInfo(int pid) {
        if (pid <= 0) {
            return "-";
        }
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(new File("/proc/" + pid + "/status")),
                StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("VmRSS:") || line.startsWith("VmSize:")
                        || line.startsWith("Threads:")) {
                    if (result.length() > 0) {
                        result.append("  ");
                    }
                    result.append(line.trim());
                }
            }
        } catch (Throwable ignored) {
            return "-";
        }
        return result.length() == 0 ? "-" : result.toString();
    }

    private static void setDot(View dot, int color) {
        if (dot == null) {
            return;
        }
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        dot.setBackground(drawable);
    }

    private void updateRawStatus() {
        long ts = BoltzSettings.getLastStateTs(this);
        boolean success = BoltzSettings.getLastStateSuccess(this);
        int code = BoltzSettings.getLastStateCode(this);
        String pkg = BoltzSettings.getLastStatePackage(this);
        int pid = BoltzSettings.getLastStatePid(this);
        int maps = BoltzSettings.getLastStateMaps(this);
        int mem = BoltzSettings.getLastStateMem(this);
        String worker = BoltzSettings.getWorkerUrl(this);

        int dotColor;
        String title;
        if (ts <= 0) {
            dotColor = Color.parseColor("#888888");
            title = "No snapshot sent yet";
        } else if (success) {
            dotColor = Color.parseColor("#22C55E");
            title = "Raw data received successfully";
        } else {
            dotColor = Color.parseColor("#EF4444");
            title = "Last snapshot failed";
        }

        setDot(rawStatusDot, dotColor);
        rawStatusTitle.setText(title);

        StringBuilder details = new StringBuilder();
        details.append("Last snapshot: ").append(formatTime(ts)).append('\n');
        details.append("Package: ").append(isBlank(pkg) ? "-" : pkg).append('\n');
        details.append("PID: ").append(pid > 0 ? String.valueOf(pid) : "-").append('\n');
        details.append("HTTP: ").append(code >= 0 ? String.valueOf(code) : "-").append('\n');
        details.append("Maps: ").append(maps >= 0 ? String.valueOf(maps) : "-").append('\n');
        details.append("Memory lines: ").append(mem >= 0 ? String.valueOf(mem) : "-").append('\n');
        details.append("Worker: ").append(isBlank(worker) ? "-" : worker);
        rawStatusDetails.setText(details.toString());
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String formatTime(long ts) {
        if (ts <= 0) {
            return "-";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(ts));
    }
}
