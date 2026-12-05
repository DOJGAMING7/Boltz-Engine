package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import top.niunaijun.blackbox.BlackBoxCore;

public class LogsActivity extends Activity {
    private TextView logText;
    private TextView crashLogText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_logs);

        logText = findViewById(R.id.log_text);
        crashLogText = findViewById(R.id.crash_log_text);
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

    private String buildShareText() {
        StringBuilder content = new StringBuilder();
        content.append("=== BOLTZ LOG ===\n");
        content.append(logText.getText().toString());
        content.append("\n=== CRASH LOGS ===\n");
        content.append(crashLogText.getText().toString());
        return content.toString();
    }

    private void loadLog() {
        logText.setText(BoltzLog.readAll(this));

        String crashLogs = BoltzLog.readDirectory(BlackBoxCore.getContext(), "crash_logs");
        crashLogText.setText(crashLogs == null || crashLogs.isEmpty()
                ? "No crash logs yet."
                : crashLogs);
    }
}
