package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;

public class LogsActivity extends Activity {
    private TextView logText;
    private TextView crashLogText;
    private View rawStatusDot;
    private TextView rawStatusTitle;
    private TextView rawStatusDetails;
    private View liveDot;
    private TextView liveTitle;
    private TextView liveDetails;

    private final Handler liveHandler = new Handler(Looper.getMainLooper());
    private int liveTick;
    private final Runnable liveRunnable = new Runnable() {
        @Override
        public void run() {
            updateRawStatus();
            updateLiveStatus();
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
        Button share = findViewById(R.id.btn_share_log);
        Button clear = findViewById(R.id.btn_clear_log);
        Button close = findViewById(R.id.btn_close_log);
        Button installGms = findViewById(R.id.btn_install_gms);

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

        installGms.setOnClickListener(new android.view.View.OnClickListener() {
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
        content.append("=== BOLTZ LOG ===\n");
        content.append(logText.getText().toString());
        content.append("\n=== CRASH LOGS ===\n");
        content.append(crashLogText.getText().toString());
        return content.toString();
    }

    private void loadLog() {
        updateRawStatus();
        updateLiveStatus();
        loadLogTexts();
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
        long lastRun = BoltzSettings.getLastBgRunTs(this);
        setDot(liveDot, enabled ? Color.parseColor("#22C55E") : Color.parseColor("#888888"));
        liveTitle.setText(enabled ? "Live background capture ON" : "Live background capture OFF");

        long logSize = BoltzLog.getLogSize(this);
        StringBuilder details = new StringBuilder();
        details.append("Last background run: ").append(formatTime(lastRun)).append('\n');
        details.append("Interval: 30s").append('\n');
        details.append("Auto-refresh: while LOGS is open").append('\n');
        details.append("Log size: ").append(logSize / 1024).append(" KB");
        liveDetails.setText(details.toString());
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
