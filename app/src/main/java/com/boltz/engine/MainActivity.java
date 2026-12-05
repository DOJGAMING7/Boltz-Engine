package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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

        reloadAddedApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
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
            String message = "Already starting: " + launchingLabel + " — please wait…";
            setStatus(message);
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            BoltzLog.i(TAG, "Open blocked while launching: " + app.packageName);
            return;
        }
        launchingUi = true;
        launchingUntilUi = now + 8000L;
        launchingLabel = app.label;
        adapter.setLaunchBlocked(true);

        setStatus("Opening " + app.label + "...");
        BoltzLog.i(TAG, "Open requested: " + app.packageName);
        BoltzBackend.openApp(app, (success, message) -> {
            launchingUi = false;
            adapter.setLaunchBlocked(false);
            setStatus(message);
            BoltzLog.i(TAG, "Open result: " + success + " " + message);
            if (success) {
                app.imported = true;
                AddedAppsStore.save(this, apps);
                adapter.notifyDataSetChanged();
            }
        });
    }

    private void removeApp(AppEntry app) {
        AddedAppsStore.remove(this, app);
        MenuHtmlStore.deleteApp(this, app.packageName);
        BoltzSettings.setAppMenuHtmlName(this, app.packageName, null);
        BoltzSettings.removeFloatForPackage(this, app.packageName);
        apps.remove(app);
        adapter.notifyDataSetChanged();
        updateHomeUi();
        setStatus("Removed from My Apps: " + app.label);
        BoltzLog.i(TAG, "Removed from My Apps: " + app.packageName);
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

            String label = displayName;
            boolean split = false;
            if (info.applicationInfo != null) {
                // For very large APKs, avoid loadLabel() resource work; the
                // file name is a safe label and avoids a heavy parse.
                if (copiedSize <= 20L * 1024 * 1024) {
                    CharSequence loaded = info.applicationInfo.loadLabel(packageManager);
                    if (loaded != null && loaded.length() > 0) {
                        label = loaded.toString();
                    }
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
