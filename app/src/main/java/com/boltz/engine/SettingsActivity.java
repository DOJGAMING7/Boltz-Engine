package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * SETTINGS tab. Step 8B scope: Worker URL only (save + test /health).
 * Bearer token and per-app floating-icon switches come in later steps.
 */
public class SettingsActivity extends Activity {
    private static final String TAG = "WORKER";

    private EditText urlInput;
    private TextView status;
    private TextView response;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        urlInput = findViewById(R.id.worker_url_input);
        status = findViewById(R.id.settings_status);
        response = findViewById(R.id.settings_response);

        urlInput.setText(BoltzSettings.getWorkerUrl(this));
        urlInput.setSelection(urlInput.getText().length());

        findViewById(R.id.tab_apps).setOnClickListener(view -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        });
        findViewById(R.id.tab_logs).setOnClickListener(view ->
                startActivity(new Intent(this, LogsActivity.class)));
        findViewById(R.id.tab_settings).setOnClickListener(view ->
                setStatus("You are on the SETTINGS tab."));

        findViewById(R.id.btn_save_url).setOnClickListener(view -> saveUrl());
        findViewById(R.id.btn_test_connection).setOnClickListener(view -> testConnection());
        findViewById(R.id.btn_send_test_snapshot).setOnClickListener(view -> sendTestSnapshot());
    }

    private void saveUrl() {
        String normalized = BoltzSettings.normalizeWorkerUrl(urlInput.getText().toString());
        if (normalized == null) {
            setStatus("Invalid Worker URL. Use https://your-worker.example");
            response.setText("Enter a valid URL, then tap SAVE URL.");
            BoltzLog.w(TAG, "save rejected: invalid Worker URL");
            return;
        }
        BoltzSettings.saveWorkerUrl(this, normalized);
        urlInput.setText(normalized);
        setStatus("Saved: " + normalized);
        response.setText("Saved. Tap TEST CONNECTION to check /health.");
        BoltzLog.i(TAG, "saved Worker URL: " + normalized);
    }

    private void testConnection() {
        String normalized = BoltzSettings.normalizeWorkerUrl(urlInput.getText().toString());
        if (normalized == null) {
            setStatus("Invalid Worker URL. Use https://your-worker.example");
            response.setText("Enter a valid URL, then tap TEST CONNECTION.");
            BoltzLog.w(TAG, "test rejected: invalid Worker URL");
            return;
        }

        setStatus("Testing " + normalized + "/health ...");
        response.setText("Waiting for Worker...");
        BoltzWorker.testHealth(normalized, (success, statusCode, body, message) -> {
            setStatus(message);
            response.setText(body == null || body.trim().isEmpty() ? message : body.trim());
            BoltzLog.i(TAG, "user test result success=" + success
                    + " code=" + statusCode + " " + message);
        });
    }

    private void sendTestSnapshot() {
        String normalized = BoltzSettings.normalizeWorkerUrl(urlInput.getText().toString());
        if (normalized == null) {
            setStatus("Invalid Worker URL. Use https://your-worker.example");
            response.setText("Enter a valid URL, then tap SEND TEST SNAPSHOT.");
            BoltzLog.w(TAG, "test snapshot rejected: invalid Worker URL");
            return;
        }

        JSONObject payload;
        try {
            payload = BoltzBackend.buildSnapshotPayload(
                    "test_snapshot",
                    getPackageName(),
                    "Boltz Engine",
                    Process.myPid(),
                    "settings_test_snapshot");
        } catch (Throwable error) {
            setStatus("Snapshot failed: " + error.getMessage());
            response.setText("Could not build test snapshot.");
            BoltzLog.e(TAG, "build test snapshot failed", error);
            return;
        }

        setStatus("Sending test snapshot to " + normalized + "/state ...");
        response.setText("Waiting for Worker...");
        BoltzWorker.postState(normalized, payload, (success, statusCode, body, message) -> {
            setStatus(message);
            response.setText(body == null || body.trim().isEmpty() ? message : body.trim());
            BoltzSettings.saveLastStateResult(
                    this, success, statusCode, getPackageName(), Process.myPid());
            BoltzLog.i(TAG, "user test snapshot result success=" + success
                    + " code=" + statusCode + " " + message);
        });
    }

    private void setStatus(String text) {
        if (status != null) {
            status.setText(text);
        }
    }
}
