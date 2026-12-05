package com.boltz.engine;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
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

    private ScrollView logScroll;
    private ScrollView crashScroll;
    private ScrollView rawScroll;
    private ScrollView historyScroll;
    private Button tabLogButton;
    private Button tabCrashButton;
    private Button tabRawButton;
    private Button tabHistoryButton;
    private int currentTab;
    private boolean followLog = true;
    private boolean followCrash = true;
    private boolean followRaw = true;
    private boolean followHistory = true;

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
        if (BoltzSettings.needsUnlock(this)) {
            startActivity(new Intent(this, PinLockActivity.class));
            finish();
            return;
        }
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
        logScroll = findViewById(R.id.panel_log);
        crashScroll = findViewById(R.id.panel_crash);
        rawScroll = findViewById(R.id.panel_raw);
        historyScroll = findViewById(R.id.panel_history);
        tabLogButton = findViewById(R.id.tab_btn_log);
        tabCrashButton = findViewById(R.id.tab_btn_crash);
        tabRawButton = findViewById(R.id.tab_btn_raw);
        tabHistoryButton = findViewById(R.id.tab_btn_history);

        logScroll.setOnScrollChangeListener((v, x, y, ox, oy) ->
                followLog = !v.canScrollVertically(1));
        crashScroll.setOnScrollChangeListener((v, x, y, ox, oy) ->
                followCrash = !v.canScrollVertically(1));
        rawScroll.setOnScrollChangeListener((v, x, y, ox, oy) ->
                followRaw = !v.canScrollVertically(1));
        historyScroll.setOnScrollChangeListener((v, x, y, ox, oy) ->
                followHistory = !v.canScrollVertically(1));

        tabLogButton.setOnClickListener(v -> showTab(0));
        tabCrashButton.setOnClickListener(v -> showTab(1));
        tabRawButton.setOnClickListener(v -> showTab(2));
        tabHistoryButton.setOnClickListener(v -> showTab(3));
        findViewById(R.id.btn_jump_bottom).setOnClickListener(v -> jumpToBottom());
        showTab(0);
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
        setPanelText(rawScroll, latestRawText,
                isBlank(raw) ? "No snapshot captured yet." : raw, followRaw);
        String history = BoltzSettings.getCaptureHistory(this);
        setPanelText(historyScroll, captureHistoryText,
                isBlank(history) ? "No history yet." : history, followHistory);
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

    private void showTab(int tab) {
        currentTab = tab;
        logScroll.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        crashScroll.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        rawScroll.setVisibility(tab == 2 ? View.VISIBLE : View.GONE);
        historyScroll.setVisibility(tab == 3 ? View.VISIBLE : View.GONE);
        styleTabButton(tabLogButton, tab == 0);
        styleTabButton(tabCrashButton, tab == 1);
        styleTabButton(tabRawButton, tab == 2);
        styleTabButton(tabHistoryButton, tab == 3);
    }

    private void styleTabButton(Button button, boolean selected) {
        button.setBackgroundTintList(ColorStateList.valueOf(
                selected ? Color.WHITE : Color.parseColor("#222222")));
        button.setTextColor(selected ? Color.BLACK : Color.WHITE);
    }

    private void jumpToBottom() {
        ScrollView active = currentTab == 0 ? logScroll
                : currentTab == 1 ? crashScroll
                : currentTab == 2 ? rawScroll : historyScroll;
        active.post(() -> {
            int bottom = Math.max(0, active.getChildAt(0).getHeight() - active.getHeight());
            active.scrollTo(0, bottom);
        });
        if (currentTab == 0) {
            followLog = true;
        } else if (currentTab == 1) {
            followCrash = true;
        } else if (currentTab == 2) {
            followRaw = true;
        } else {
            followHistory = true;
        }
    }

    private void setPanelText(ScrollView scroll, TextView text, String value, boolean followBottom) {
        int oldY = scroll.getScrollY();
        text.setText(value);
        scroll.post(() -> {
            if (followBottom) {
                View child = scroll.getChildAt(0);
                int bottom = child == null
                        ? 0
                        : Math.max(0, child.getHeight() - scroll.getHeight());
                scroll.scrollTo(0, bottom);
            } else {
                scroll.scrollTo(0, oldY);
            }
        });
    }

    private void loadLogTexts() {
        setPanelText(logScroll, logText, BoltzLog.readAll(this), followLog);

        String crashLogs = BoltzLog.readDirectory(BlackBoxCore.getContext(), "crash_logs");
        setPanelText(crashScroll, crashLogText,
                crashLogs == null || crashLogs.isEmpty() ? "No crash logs yet." : crashLogs,
                followCrash);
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
