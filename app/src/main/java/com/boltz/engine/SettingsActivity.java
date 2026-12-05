package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * SETTINGS tab.
 * Worker URL + health/snapshot test, floating-icon per-app switches,
 * and MENU HTML upload (global / per selected app).
 */
public class SettingsActivity extends Activity {
    private static final String TAG = "WORKER";
    private static final String FLOAT_TAG = "FLOAT";
    private static final int REQUEST_GLOBAL_HTML = 200;
    private static final int REQUEST_APP_HTML = 201;

    private EditText urlInput;
    private TextView status;
    private TextView response;
    private Switch masterSwitch;
    private Switch htmlSwitch;
    private Switch bgSwitch;
    private TextView bgStatus;
    private Switch pinSwitch;
    private TextView pinStatusText;
    private Button changePinButton;
    private LinearLayout selectedAppsContainer;
    private TextView globalHtmlStatus;

    private boolean suppressMasterListener;
    private String pendingHtmlPackage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (BoltzSettings.needsUnlock(this)) {
            startActivity(new Intent(this, PinLockActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_settings);

        urlInput = findViewById(R.id.worker_url_input);
        status = findViewById(R.id.settings_status);
        response = findViewById(R.id.settings_response);
        masterSwitch = findViewById(R.id.float_master_switch);
        htmlSwitch = findViewById(R.id.float_html_switch);
        bgSwitch = findViewById(R.id.bg_process_switch);
        bgStatus = findViewById(R.id.bg_process_status);
        pinSwitch = findViewById(R.id.pin_lock_switch);
        pinStatusText = findViewById(R.id.pin_status_text);
        changePinButton = findViewById(R.id.btn_change_pin);
        selectedAppsContainer = findViewById(R.id.selected_apps_container);
        globalHtmlStatus = findViewById(R.id.global_html_status);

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

        suppressMasterListener = true;
        masterSwitch.setChecked(BoltzSettings.isFloatMasterEnabled(this));
        htmlSwitch.setChecked(BoltzSettings.isMenuHtmlWebViewEnabled(this));
        bgSwitch.setChecked(BoltzSettings.isBgCaptureEnabled(this));
        pinSwitch.setChecked(BoltzSettings.isPinEnabled(this));
        suppressMasterListener = false;
        updatePinUi();
        masterSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressMasterListener) {
                return;
            }
            BoltzSettings.setFloatMasterEnabled(this, isChecked);
            BoltzLog.i(FLOAT_TAG, "master switch=" + isChecked);
            populateSelectedApps();
        });
        htmlSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressMasterListener) {
                return;
            }
            BoltzSettings.setMenuHtmlWebViewEnabled(this, isChecked);
            BoltzLog.i(FLOAT_TAG, "Menu HTML WebView enabled=" + isChecked);
            Toast.makeText(this, isChecked ? "Menu HTML WebView ON" : "Menu HTML WebView OFF (native B only)",
                    Toast.LENGTH_SHORT).show();
        });
        bgSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressMasterListener) {
                return;
            }
            BoltzSettings.setBgCaptureEnabled(this, isChecked);
            BoltzLog.i("BG", "live background capture=" + isChecked);
            Toast.makeText(this, isChecked ? "Live background capture ON (30s)"
                    : "Live background capture OFF", Toast.LENGTH_SHORT).show();
            updateBgStatus();
        });
        pinSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressMasterListener) {
                return;
            }
            // Actual state changes only after the PIN flow completes;
            // onResume refreshes these switches from stored settings.
            startPinMode(isChecked ? PinLockActivity.MODE_SETUP : PinLockActivity.MODE_REMOVE);
        });
        changePinButton.setOnClickListener(view -> {
            if (BoltzSettings.isPinEnabled(this)) {
                startPinMode(PinLockActivity.MODE_CHANGE);
            } else {
                startPinMode(PinLockActivity.MODE_SETUP);
            }
        });

        findViewById(R.id.btn_upload_global_html).setOnClickListener(view ->
                pickHtml(REQUEST_GLOBAL_HTML, null));
        findViewById(R.id.btn_remove_global_html).setOnClickListener(view -> {
            MenuHtmlStore.deleteGlobal(this);
            BoltzSettings.setGlobalMenuHtmlName(this, null);
            updateGlobalHtmlStatus();
            populateSelectedApps();
            Toast.makeText(this, "Global Menu HTML removed", Toast.LENGTH_SHORT).show();
            BoltzLog.i(FLOAT_TAG, "global Menu HTML removed");
        });

        updateGlobalHtmlStatus();
        populateSelectedApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        suppressMasterListener = true;
        if (masterSwitch != null) {
            masterSwitch.setChecked(BoltzSettings.isFloatMasterEnabled(this));
        }
        if (htmlSwitch != null) {
            htmlSwitch.setChecked(BoltzSettings.isMenuHtmlWebViewEnabled(this));
        }
        if (bgSwitch != null) {
            bgSwitch.setChecked(BoltzSettings.isBgCaptureEnabled(this));
        }
        if (pinSwitch != null) {
            pinSwitch.setChecked(BoltzSettings.isPinEnabled(this));
        }
        suppressMasterListener = false;
        updatePinUi();
        updateBgStatus();
        updateGlobalHtmlStatus();
        populateSelectedApps();
    }

    // ---- Worker URL section ----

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
        try {
            String rawTime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                    .format(new Date());
            BoltzSettings.saveLastSnapshotRaw(this,
                    "Time: " + rawTime + "\n"
                            + "App: " + getPackageName() + "\n"
                            + "PID: " + Process.myPid() + "\n"
                            + "Type: test_snapshot\n"
                            + "---\n"
                            + "settings_test_snapshot\n");
        } catch (Throwable ignored) {
            // Raw display file is best-effort.
        }
        final int mapsCount = payload.optJSONArray("maps") == null
                ? 0 : payload.optJSONArray("maps").length();
        final int memCount = payload.optJSONArray("memory") == null
                ? 0 : payload.optJSONArray("memory").length();
        BoltzWorker.postState(normalized, payload, (success, statusCode, body, message) -> {
            setStatus(message);
            response.setText(body == null || body.trim().isEmpty() ? message : body.trim());
            BoltzSettings.saveLastStateResult(
                    this, success, statusCode, getPackageName(), Process.myPid(), mapsCount, memCount);
            BoltzLog.i(TAG, "user test snapshot result success=" + success
                    + " code=" + statusCode + " " + message);
        });
    }

    // ---- Floating icon + MENU HTML section ----

    private void pickHtml(int requestCode, String packageName) {
        pendingHtmlPackage = packageName;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "text/html",
                "application/xhtml+xml",
                "text/plain"
        });
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode != REQUEST_GLOBAL_HTML && requestCode != REQUEST_APP_HTML)
                || resultCode != RESULT_OK || data == null) {
            pendingHtmlPackage = null;
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            pendingHtmlPackage = null;
            return;
        }
        boolean global = requestCode == REQUEST_GLOBAL_HTML;
        String packageName = global ? null : pendingHtmlPackage;
        pendingHtmlPackage = null;
        String displayName = queryDisplayName(uri);

        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) {
            // Copy below only needs the temporary grant.
        }

        if (global) {
            globalHtmlStatus.setText("Reading HTML file...");
        } else {
            setStatus("Saving Menu HTML...");
        }

        new Thread(() -> {
            File target = global
                    ? MenuHtmlStore.globalFile(this)
                    : MenuHtmlStore.appFile(this, packageName);
            int result = MenuHtmlStore.saveHtml(this, uri, target);
            runOnUiThread(() -> {
                if (result == MenuHtmlStore.SAVE_OK) {
                    if (global) {
                        BoltzSettings.setGlobalMenuHtmlName(this, displayName);
                    } else {
                        BoltzSettings.setAppMenuHtmlName(this, packageName, displayName);
                    }
                    String scope = global ? "ALL APPS" : packageName;
                    Toast.makeText(this, "Menu HTML saved: " + displayName, Toast.LENGTH_SHORT).show();
                    BoltzLog.i(FLOAT_TAG, "Menu HTML saved scope=" + scope + " file=" + displayName);
                } else {
                    String message;
                    if (result == MenuHtmlStore.SAVE_TOO_LARGE) {
                        message = "HTML file too large (max 2 MB).";
                    } else if (result == MenuHtmlStore.SAVE_INVALID) {
                        message = "Not an HTML file. Pick a .html file.";
                    } else {
                        message = "Could not save HTML file.";
                    }
                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                    BoltzLog.w(FLOAT_TAG, "Menu HTML save failed scope="
                            + (global ? "ALL APPS" : packageName) + " result=" + result);
                }
                updateGlobalHtmlStatus();
                populateSelectedApps();
            });
        }, "boltz-menu-html").start();
    }

    private void startPinMode(String mode) {
        Intent intent = new Intent(this, PinLockActivity.class);
        intent.putExtra(PinLockActivity.EXTRA_MODE, mode);
        startActivity(intent);
    }

    private void updatePinUi() {
        if (pinStatusText == null || changePinButton == null) {
            return;
        }
        boolean on = BoltzSettings.isPinEnabled(this);
        pinStatusText.setText(on ? "PIN is ON (4-digit)" : "PIN is OFF");
        changePinButton.setEnabled(on);
        changePinButton.setAlpha(on ? 1f : 0.4f);
    }

    private void updateBgStatus() {
        if (bgStatus == null) {
            return;
        }
        long ts = BoltzSettings.getLastBgRunTs(this);
        String when = ts <= 0
                ? "-"
                : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(ts));
        bgStatus.setText("Last background run: " + when
                + (BoltzSettings.isBgCaptureEnabled(this) ? "  •  ON (30s)" : "  •  OFF"));
    }

    private void updateGlobalHtmlStatus() {
        if (globalHtmlStatus == null) {
            return;
        }
        boolean hasGlobal = MenuHtmlStore.hasHtml(MenuHtmlStore.globalFile(this));
        if (!hasGlobal) {
            globalHtmlStatus.setText("Current: Native B menu");
        } else {
            String name = BoltzSettings.getGlobalMenuHtmlName(this);
            globalHtmlStatus.setText("Current: " + (name == null ? "global.html" : name) + " (ALL APPS)");
        }
    }

    private void populateSelectedApps() {
        if (selectedAppsContainer == null) {
            return;
        }
        selectedAppsContainer.removeAllViews();
        List<AppEntry> apps = AddedAppsStore.load(this);

        if (apps.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No apps in MY APPS yet. Add one from the APPS tab.");
            empty.setTextColor(Color.parseColor("#BDBDBD"));
            empty.setTextSize(12);
            selectedAppsContainer.addView(empty);
            return;
        }

        boolean master = BoltzSettings.isFloatMasterEnabled(this);
        for (AppEntry app : apps) {
            selectedAppsContainer.addView(buildAppRow(app, master));
        }
    }

    private View buildAppRow(AppEntry app, boolean master) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(getDrawable(R.drawable.box_border));
        int pad = dp(8);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(6);
        row.setLayoutParams(rowParams);

        TextView title = new TextView(this);
        title.setText(app.label);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(title);

        TextView pkg = new TextView(this);
        pkg.setText(app.packageName);
        pkg.setTextColor(Color.parseColor("#888888"));
        pkg.setTextSize(11);
        row.addView(pkg);

        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams switchRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        switchRowParams.topMargin = dp(4);
        switchRow.setLayoutParams(switchRowParams);

        TextView switchLabel = new TextView(this);
        switchLabel.setText("SHOW FLOATING ICON");
        switchLabel.setTextColor(Color.WHITE);
        switchLabel.setTextSize(12);
        switchRow.addView(switchLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView meta = new TextView(this);
        meta.setTextSize(11);
        meta.setTextColor(Color.parseColor("#BDBDBD"));

        Switch appSwitch = new Switch(this);
        appSwitch.setChecked(BoltzSettings.isFloatEnabledForPackage(this, app.packageName));
        appSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            BoltzSettings.setFloatEnabledForPackage(this, app.packageName, isChecked);
            BoltzLog.i(FLOAT_TAG, "app switch pkg=" + app.packageName + " enabled=" + isChecked);
            updateAppMeta(meta, app);
        });
        switchRow.addView(appSwitch);
        row.addView(switchRow);

        updateAppMeta(meta, app);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaParams.topMargin = dp(2);
        meta.setLayoutParams(metaParams);
        row.addView(meta);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsParams.topMargin = dp(6);
        buttons.setLayoutParams(buttonsParams);

        Button upload = smallButton("UPLOAD HTML");
        LinearLayout.LayoutParams uploadParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        uploadParams.rightMargin = dp(4);
        upload.setLayoutParams(uploadParams);
        upload.setOnClickListener(v -> pickHtml(REQUEST_APP_HTML, app.packageName));
        buttons.addView(upload);

        Button remove = smallButton("REMOVE HTML");
        LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        removeParams.leftMargin = dp(4);
        remove.setLayoutParams(removeParams);
        remove.setOnClickListener(v -> {
            MenuHtmlStore.deleteApp(this, app.packageName);
            BoltzSettings.setAppMenuHtmlName(this, app.packageName, null);
            BoltzLog.i(FLOAT_TAG, "Menu HTML removed pkg=" + app.packageName);
            Toast.makeText(this, "Menu HTML removed for " + app.label, Toast.LENGTH_SHORT).show();
            populateSelectedApps();
        });
        buttons.addView(remove);
        row.addView(buttons);

        return row;
    }

    private void updateAppMeta(TextView meta, AppEntry app) {
        boolean master = BoltzSettings.isFloatMasterEnabled(this);
        boolean enabled = BoltzSettings.isFloatEnabledForPackage(this, app.packageName);
        String htmlSource = MenuHtmlStore.sourceForPackage(this, app.packageName);
        String appHtmlName = BoltzSettings.getAppMenuHtmlName(this, app.packageName);
        String htmlText = htmlSource;
        if ("APP HTML".equals(htmlSource) && appHtmlName != null) {
            htmlText = "APP HTML (" + appHtmlName + ")";
        }
        meta.setText("Effective: " + (master && enabled ? "SHOWN" : "HIDDEN")
                + "  •  Menu: " + htmlText);
    }

    private Button smallButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(11);
        button.setTextColor(Color.WHITE);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                Color.parseColor("#222222")));
        return button;
    }

    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String name = cursor.getString(index);
                    if (name != null && !name.isEmpty()) {
                        return name;
                    }
                }
            }
        } catch (Throwable ignored) {
            // Fall through to uri name.
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        String lastSegment = uri.getLastPathSegment();
        return lastSegment == null ? "menu.html" : lastSegment;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void setStatus(String text) {
        if (status != null) {
            status.setText(text);
        }
    }
}
