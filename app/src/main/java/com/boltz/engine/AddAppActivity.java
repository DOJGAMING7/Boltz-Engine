package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.utils.AbiUtils;

/**
 * Picker for adding already-installed phone apps to the Boltz Home list.
 * This is the ONLY place that enumerates all phone apps; Home itself
 * shows only user-added apps.
 */
public class AddAppActivity extends Activity {
    private static final String TAG = "APPS";

    private final List<AppEntry> phoneApps = new ArrayList<>();
    private PickerAppAdapter adapter;
    private TextView status;
    private TextView title;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (BoltzSettings.needsUnlock(this)) {
            startActivity(new Intent(this, PinLockActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_add_app);

        status = findViewById(R.id.picker_status);
        title = findViewById(R.id.picker_title);
        adapter = new PickerAppAdapter(this, phoneApps, this::addApp);

        ListView list = findViewById(R.id.picker_list);
        list.setAdapter(adapter);
        // Fallback: tapping the row also adds the app, in case a row button tap is missed.
        list.setOnItemClickListener((parent, view, position, id) -> addApp(phoneApps.get(position)));

        findViewById(R.id.btn_picker_back).setOnClickListener(view -> finish());

        loadPhoneApps();
    }

    private void addApp(AppEntry app) {
        if (app == null) {
            return;
        }
        boolean added = AddedAppsStore.add(this, app);
        if (added) {
            adapter.markAdded(app);
            status.setText("Added: " + app.label);
            BoltzLog.i(TAG, "Added from phone: " + app.packageName);
            Toast.makeText(this, "Added " + app.label, Toast.LENGTH_SHORT).show();
        } else {
            status.setText("Already added: " + app.label);
        }
    }

    private void loadPhoneApps() {
        status.setText("Loading phone apps...");
        new Thread(() -> {
            List<AppEntry> loaded = queryLaunchableApps();
            Set<String> addedKeys = new HashSet<>();
            for (AppEntry entry : AddedAppsStore.load(this)) {
                addedKeys.add(AddedAppsStore.keyFor(entry));
            }
            BoltzLog.i(TAG, "Picker found " + loaded.size() + " launchable phone apps");
            runOnUiThread(() -> {
                phoneApps.clear();
                phoneApps.addAll(loaded);
                adapter.setAddedKeys(addedKeys);
                title.setText("PHONE APPS (" + loaded.size() + ")");
                status.setText(loaded.isEmpty()
                        ? "No launchable apps found."
                        : loaded.size() + " apps. Tap ADD to put one on Boltz Home.");
            });
        }, "boltz-picker").start();
    }

    private List<AppEntry> queryLaunchableApps() {
        PackageManager packageManager = getPackageManager();
        Intent launcherIntent = new Intent(Intent.ACTION_MAIN);
        launcherIntent.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> resolved = packageManager.queryIntentActivities(launcherIntent, 0);
        List<AppEntry> result = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        Map<String, ApplicationInfo> installedMap = new HashMap<>();

        try {
            for (ApplicationInfo installedInfo : packageManager.getInstalledApplications(0)) {
                installedMap.put(installedInfo.packageName, installedInfo);
            }
        } catch (Throwable ignored) {
            // Fall back to no split info if the installed-apps query fails.
        }

        for (ResolveInfo resolveInfo : resolved) {
            if (resolveInfo.activityInfo == null || resolveInfo.activityInfo.applicationInfo == null) {
                continue;
            }

            ApplicationInfo applicationInfo = resolveInfo.activityInfo.applicationInfo;
            String packageName = applicationInfo.packageName;
            if (packageName == null
                    || packageName.equals(getPackageName())
                    || !seen.add(packageName)) {
                continue;
            }

            if (GmsCore.isGoogleAppOrService(packageName)) {
                continue;
            }

            CharSequence loadedLabel = resolveInfo.loadLabel(packageManager);
            String label = loadedLabel == null ? packageName : loadedLabel.toString();

            ApplicationInfo installedInfo = installedMap.get(packageName);
            boolean split = installedInfo != null && installedInfo.splitSourceDirs != null
                    && installedInfo.splitSourceDirs.length > 0;

            boolean abiUnsupported = false;
            try {
                if (installedInfo != null && installedInfo.sourceDir != null) {
                    abiUnsupported = !AbiUtils.isSupport(new java.io.File(installedInfo.sourceDir));
                }
            } catch (Throwable ignored) {
                abiUnsupported = false;
            }

            result.add(new AppEntry(label, packageName, split,
                    AppEntry.SOURCE_PHONE, null, null, abiUnsupported));
        }

        result.sort((left, right) ->
                left.label.toLowerCase(Locale.US).compareTo(right.label.toLowerCase(Locale.US)));
        return result;
    }
}
