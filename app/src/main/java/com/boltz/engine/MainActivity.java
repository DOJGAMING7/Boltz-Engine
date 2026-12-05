package com.boltz.engine;

import android.app.Activity;
import android.app.AlertDialog;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import top.niunaijun.blackbox.utils.AbiUtils;

/**
 * APPS tab (Boltz Home).
 *
 * Home shows ONLY apps the user added (see AddedAppsStore). It never
 * auto-lists every phone app and row taps never auto-launch.
 * Use ADD FROM PHONE (picker) or INSTALL FROM FILE (SAF) to add apps,
 * then INSTALL / OPEN / REMOVE per app row.
 */
public class MainActivity extends Activity {
    private static final String TAG = "APPS";
    private static final int REQUEST_PICK_APK = 100;

    private final List<AppEntry> apps = new ArrayList<>();
    private HomeAppAdapter adapter;
    private TextView status;
    private TextView emptyText;
    private TextView myAppsTitle;
    private boolean launchingUi;
    private long launchingUntilUi;
    private String launchingLabel;
    private boolean launchCallbackDone;
    private final Handler launchHandler = new Handler(Looper.getMainLooper());
    private final Runnable launchUnblockRunnable = () -> releaseLaunchIfReady();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (BoltzSettings.needsUnlock(this)) {
            startActivity(new Intent(this, PinLockActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);

        status = findViewById(R.id.status_text);
        emptyText = findViewById(R.id.empty_text);
        myAppsTitle = findViewById(R.id.my_apps_title);
        adapter = new HomeAppAdapter(this, apps, new HomeAppAdapter.Listener() {
            @Override
            public void onInstall(AppEntry app) {
                installApp(app);
            }

            @Override
            public void onOpen(AppEntry app) {
                openApp(app);
            }

            @Override
            public void onRemove(AppEntry app) {
                removeApp(app);
            }

            @Override
            public void onEdit(AppEntry app) {
                showRenameDialog(app);
            }

            @Override
            public void onPrepare(AppEntry app) {
                prepareApp(app);
            }

            @Override
            public void onStop(AppEntry app) {
                stopApp(app);
            }
        });

        ListView list = findViewById(R.id.app_list);
        list.setAdapter(adapter);

        findViewById(R.id.tab_apps).setOnClickListener(view ->
                setStatus("You are on the APPS tab."));
        findViewById(R.id.tab_logs).setOnClickListener(view ->
                startActivity(new Intent(this, LogsActivity.class)));
        findViewById(R.id.tab_settings).setOnClickListener(view ->
                startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.btn_add_phone).setOnClickListener(view ->
                startActivity(new Intent(this, AddAppActivity.class)));
        findViewById(R.id.btn_add_file).setOnClickListener(view -> pickApkFile());

        requestHostNotificationsOnce();
        reloadAddedApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (BoltzSettings.needsUnlock(this)) {
            startActivity(new Intent(this, PinLockActivity.class));
            finish();
            return;
        }
        reloadAddedApps();
    }

    private void reloadAddedApps() {
        List<AppEntry> loaded = AddedAppsStore.load(this);
        apps.clear();
        apps.addAll(loaded);
        adapter.notifyDataSetChanged();
        updateHomeUi();
        refreshImportedStates();
    }

    private void refreshImportedStates() {
        if (apps.isEmpty()) {
            return;
        }
        new Thread(() -> {
            for (AppEntry app : apps) {
                app.imported = BoltzBackend.isImported(app);
                app.vmSizeBytes = app.imported ? BoltzBackend.measureVmSize(app.packageName) : 0L;
            }
            runOnUiThread(() -> {
                adapter.notifyDataSetChanged();
                updateHomeUi();
            });
        }, "boltz-imported-check").start();
    }

    private void updateHomeUi() {
        myAppsTitle.setText("MY APPS (" + apps.size() + ")");
        emptyText.setVisibility(apps.isEmpty() ? View.VISIBLE : View.GONE);
        if (apps.isEmpty()) {
            setStatus("No apps added yet. Tap ADD FROM PHONE or INSTALL FROM FILE.");
        }
    }

    private void setStatus(String text) {
        if (status != null) {
            status.setText(text);
        }
    }

    private void installApp(AppEntry app) {
        if (app.abiUnsupported) {
            setStatus("Not supported: 32-bit only app cannot install in the 64-bit box.");
            BoltzLog.w(TAG, "Install blocked (32-bit only): " + app.packageName);
            return;
        }
        setStatus("Installing in Boltz: " + app.label + "...");
        BoltzLog.i(TAG, "Install requested: " + app.packageName);
        BoltzBackend.importApp(app, (success, message) -> {
            setStatus(message);
            BoltzLog.i(TAG, "Install result: " + success + " " + message);
            if (success) {
                app.imported = true;
                AddedAppsStore.save(this, apps);
                adapter.notifyDataSetChanged();
            }
        });
    }

    private void openApp(AppEntry app) {
        long now = System.currentTimeMillis();
        if (launchingUi && now < launchingUntilUi) {
            String message = "LAUNCHING: " + launchingLabel + " — clicks blocked, please wait…";
            setStatus(message);
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            BoltzLog.i(TAG, "Open blocked while launching: " + app.packageName);
            return;
        }
        launchingUi = true;
        launchCallbackDone = false;
        launchingUntilUi = now + 6000L;
        launchingLabel = app.label;
        setAppActionsBlocked(true);
        launchHandler.removeCallbacks(launchUnblockRunnable);
        launchHandler.postDelayed(launchUnblockRunnable, 6000L);

        setStatus("LAUNCHING: " + app.label + " — clicks blocked, please wait…");
        BoltzLog.i(TAG, "Open requested: " + app.packageName);
        BoltzBackend.openApp(app, (success, message) -> {
            launchCallbackDone = true;
            setStatus(message);
            BoltzLog.i(TAG, "Open result: " + success + " " + message);
            if (success) {
                app.imported = true;
                AddedAppsStore.save(this, apps);
                adapter.notifyDataSetChanged();
                new Thread(() -> {
                    app.vmSizeBytes = BoltzBackend.measureVmSize(app.packageName);
                    runOnUiThread(() -> adapter.notifyDataSetChanged());
                }, "boltz-vmsize").start();
            }
            releaseLaunchIfReady();
        });
    }

    private void releaseLaunchIfReady() {
        if (!launchingUi) {
            return;
        }
        long now = System.currentTimeMillis();
        if (launchCallbackDone && now >= launchingUntilUi) {
            launchingUi = false;
            launchingLabel = null;
            setAppActionsBlocked(false);
        } else {
            launchHandler.postDelayed(launchUnblockRunnable, 500L);
        }
    }

    private void setAppActionsBlocked(boolean blocked) {
        adapter.setLaunchBlocked(blocked);
        View addPhone = findViewById(R.id.btn_add_phone);
        View addFile = findViewById(R.id.btn_add_file);
        if (addPhone != null) {
            addPhone.setEnabled(!blocked);
        }
        if (addFile != null) {
            addFile.setEnabled(!blocked);
        }
    }

    private void prepareApp(AppEntry app) {
        if (!app.imported) {
            setStatus("Install first, then PREPARE: " + app.label);
            Toast.makeText(this, "Install this app first, then tap PREPARE", Toast.LENGTH_SHORT).show();
            return;
        }
        setStatus("Preparing (extracting libs/files): " + app.label + "...");
        BoltzLog.i("PREPARE", "user prepare requested: " + app.packageName);
        BoltzBackend.prepareApp(this, app, (success, message) -> {
            setStatus(message);
            BoltzLog.i("PREPARE", "user prepare result: " + success + " " + message);
            if (success) {
                app.prepared = true;
                AddedAppsStore.save(this, apps);
            }
            adapter.notifyDataSetChanged();
        });
    }

    private void stopApp(AppEntry app) {
        setStatus("Stopping: " + app.label + "...");
        BoltzLog.i("STOP", "stop requested: " + app.packageName);
        BoltzBackend.stopApp(app, (success, message) -> {
            setStatus(message);
            BoltzLog.i("STOP", "stop result: " + success + " " + message);
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        });
    }

    private void removeApp(AppEntry app) {
        if (launchingUi && System.currentTimeMillis() < launchingUntilUi) {
            setStatus("LAUNCHING: " + launchingLabel + " — clicks blocked, please wait…");
            return;
        }
        setStatus("Checking Boltz copy size...");
        new Thread(() -> {
            boolean imported = BoltzBackend.isImported(app);
            long size = imported ? BoltzBackend.measureVmSize(app.packageName) : 0L;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                AlertDialog.Builder builder = new AlertDialog.Builder(this);
                builder.setTitle("REMOVE " + app.label);
                if (imported) {
                    builder.setMessage(app.packageName
                            + "\nBoltz copy size: " + BoltzBackend.formatBytes(size)
                            + "\n\nDeleting the Boltz copy also deletes this app's data/saves inside Boltz. "
                            + "The copy on your phone is not touched.");
                    builder.setPositiveButton("DELETE BOLTZ COPY", (d, w) -> deleteAppCopy(app));
                    builder.setNeutralButton("KEEP COPY", (d, w) ->
                            removeFromListOnly(app, "Removed from My Apps (Boltz copy kept): " + app.label));
                } else {
                    builder.setMessage(app.packageName
                            + "\n\nNo Boltz copy installed. Remove from My Apps list only?");
                    builder.setPositiveButton("REMOVE", (d, w) ->
                            removeFromListOnly(app, "Removed from My Apps: " + app.label));
                }
                builder.setNegativeButton("CANCEL", null);
                builder.show();
            });
        }, "boltz-remove-check").start();
    }

    private void deleteAppCopy(AppEntry app) {
        setStatus("Deleting Boltz copy: " + app.label + "...");
        BoltzLog.i(TAG, "Delete copy requested: " + app.packageName);
        BoltzBackend.removeAppCompletely(app, (success, message) -> {
            BoltzLog.i(TAG, "Delete copy result: " + success + " " + message);
            if (success) {
                removeFromListOnly(app, message);
            } else {
                setStatus(message);
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void removeFromListOnly(AppEntry app, String statusMessage) {
        AddedAppsStore.remove(this, app);
        MenuHtmlStore.deleteApp(this, app.packageName);
        BoltzSettings.setAppMenuHtmlName(this, app.packageName, null);
        BoltzSettings.removeFloatForPackage(this, app.packageName);
        apps.remove(app);
        adapter.notifyDataSetChanged();
        updateHomeUi();
        setStatus(statusMessage);
        BoltzLog.i(TAG, "Removed from My Apps: " + app.packageName);
    }

    private void showRenameDialog(AppEntry app) {
        if (launchingUi && System.currentTimeMillis() < launchingUntilUi) {
            setStatus("LAUNCHING: " + launchingLabel + " — clicks blocked, please wait…");
            return;
        }
        EditText input = new EditText(this);
        input.setText(app.label);
        input.setSelection(app.label == null ? 0 : app.label.length());
        input.setSingleLine(true);

        new AlertDialog.Builder(this)
                .setTitle("EDIT NAME")
                .setMessage(app.packageName)
                .setView(input)
                .setPositiveButton("SAVE", (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty()) {
                        Toast.makeText(this, "Name cannot be empty", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (AddedAppsStore.updateLabel(this, app, newName)) {
                        int index = apps.indexOf(app);
                        if (index >= 0) {
                            AppEntry renamed = new AppEntry(
                                    newName, app.packageName, app.split, app.sourceType,
                                    app.fileUri, app.fileName, app.abiUnsupported);
                            renamed.imported = app.imported;
                            renamed.prepared = app.prepared;
                            renamed.vmSizeBytes = app.vmSizeBytes;
                            apps.set(index, renamed);
                        }
                        adapter.notifyDataSetChanged();
                        setStatus("Renamed to: " + newName);
                        BoltzLog.i(TAG, "Renamed " + app.packageName + " -> " + newName);
                    } else {
                        Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void requestHostNotificationsOnce() {
        try {
            if (Build.VERSION.SDK_INT < 33 || BoltzSettings.isNotificationsAsked(this)) {
                return;
            }
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                BoltzSettings.setNotificationsAsked(this, true);
                return;
            }
            BoltzSettings.setNotificationsAsked(this, true);
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
            BoltzLog.i(TAG, "requested host POST_NOTIFICATIONS once");
        } catch (Throwable error) {
            BoltzLog.w(TAG, "host notification request failed: " + error.getMessage());
        }
    }

    private void pickApkFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.android.package-archive",
                "application/octet-stream"
        });
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_PICK_APK);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_APK || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable error) {
            BoltzLog.w(TAG, "takePersistableUriPermission failed: " + error.getMessage());
        }

        setStatus("Reading selected file...");
        new Thread(() -> {
            AppEntry entry = createFileEntry(uri);
            runOnUiThread(() -> {
                if (entry == null) {
                    setStatus("Could not read that APK file. Pick a valid .apk file.");
                    Toast.makeText(this, "Could not read APK file", Toast.LENGTH_SHORT).show();
                    return;
                }
                boolean added = AddedAppsStore.add(this, entry);
                if (added) {
                    apps.add(entry);
                    adapter.notifyDataSetChanged();
                    updateHomeUi();
                    setStatus("Added from file: " + entry.label + ". Tap INSTALL to import it.");
                    BoltzLog.i(TAG, "Added from file: " + entry.packageName + " uri=" + entry.fileUri);
                } else {
                    setStatus("That file is already in My Apps: " + entry.label);
                }
                refreshImportedStates();
            });
        }, "boltz-pick-file").start();
    }

    private AppEntry createFileEntry(Uri uri) {
        String displayName = queryDisplayName(uri);
        long declaredSize = queryFileSize(uri);
        BoltzLog.i(TAG, "createFileEntry name=" + displayName + " declaredSize=" + declaredSize);
        File tempFile = null;
        try {
            tempFile = new File(getCacheDir(), "picked_" + System.currentTimeMillis() + ".apk");
            try (InputStream input = getContentResolver().openInputStream(uri);
                 java.io.BufferedOutputStream output = new java.io.BufferedOutputStream(
                         new FileOutputStream(tempFile))) {
                if (input == null) {
                    return null;
                }
                byte[] buffer = new byte[65536];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                }
            }
            long copiedSize = tempFile.length();
            BoltzLog.i(TAG, "createFileEntry copiedSize=" + copiedSize);

            boolean abiUnsupported = false;
            try {
                abiUnsupported = !AbiUtils.isSupport(tempFile);
            } catch (Throwable ignored) {
                abiUnsupported = false;
            }
            BoltzLog.i(TAG, "createFileEntry abiUnsupported=" + abiUnsupported);

            PackageManager packageManager = getPackageManager();
            PackageInfo info = packageManager.getPackageArchiveInfo(tempFile.getAbsolutePath(), 0);
            if (info == null || info.packageName == null) {
                return null;
            }

            String label = stripApkExtension(displayName);
            boolean split = false;
            if (info.applicationInfo != null) {
                try {
                    CharSequence loaded = info.applicationInfo.loadLabel(packageManager);
                    if (loaded != null && loaded.length() > 0) {
                        label = loaded.toString();
                    }
                } catch (Throwable ignored) {
                    // Keep the stripped file name as the display label.
                }
                split = info.applicationInfo.splitSourceDirs != null
                        && info.applicationInfo.splitSourceDirs.length > 0;
            }
            if (label == null || label.isEmpty()) {
                label = info.packageName;
            }

            return new AppEntry(label, info.packageName, split,
                    AppEntry.SOURCE_FILE, uri.toString(), displayName, abiUnsupported);
        } catch (OutOfMemoryError error) {
            BoltzLog.e(TAG, "createFileEntry out of memory", error);
            return null;
        } catch (Throwable error) {
            BoltzLog.e(TAG, "createFileEntry failed", error);
            return null;
        } finally {
            if (tempFile != null) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
        }
    }

    private static String stripApkExtension(String name) {
        if (name == null) {
            return "";
        }
        String lower = name.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".apk")) {
            return name.substring(0, name.length() - 4);
        }
        return name;
    }

    private long queryFileSize(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.SIZE}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) {
                    return cursor.getLong(index);
                }
            }
        } catch (Throwable ignored) {
            // Unknown size is fine.
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return -1L;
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
        return lastSegment == null ? "picked.apk" : lastSegment;
    }
}
