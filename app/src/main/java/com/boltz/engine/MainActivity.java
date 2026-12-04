package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import top.niunaijun.blackbox.core.GmsCore;

public class MainActivity extends Activity {
    private static final String TAG = "APPS";

    private final List<AppEntry> apps = new ArrayList<>();
    private AppListAdapter adapter;
    private TextView status;
    private volatile boolean loading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        status = findViewById(R.id.status_text);
        adapter = new AppListAdapter(this, apps);

        ListView list = findViewById(R.id.app_list);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> openApp(apps.get(position)));

        findViewById(R.id.btn_refresh).setOnClickListener(view -> loadApps());
        findViewById(R.id.btn_logs).setOnClickListener(view ->
                startActivity(new Intent(this, LogsActivity.class)));

        loadApps();
    }

    private void loadApps() {
        if (loading) {
            return;
        }
        loading = true;
        status.setText("Loading installed apps...");

        new Thread(() -> {
            List<AppEntry> loaded = queryLaunchableApps();
            BoltzLog.i(TAG, "Found " + loaded.size() + " launchable apps");
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(loaded);
                adapter.notifyDataSetChanged();
                if (loaded.isEmpty()) {
                    status.setText("No launchable apps found. Tap REFRESH.");
                } else {
                    status.setText(loaded.size() + " apps. Tap one to import + open.");
                }
                loading = false;
            });
        }, "boltz-app-list").start();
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

            CharSequence loadedLabel = resolveInfo.loadLabel(packageManager);
            String label = loadedLabel == null ? packageName : loadedLabel.toString();

            if (GmsCore.isGoogleAppOrService(packageName)) {
                BoltzLog.i(TAG, "Skipping Google app package=" + packageName);
                continue;
            }

            ApplicationInfo installedInfo = installedMap.get(packageName);
            boolean split = installedInfo != null && installedInfo.splitSourceDirs != null
                    && installedInfo.splitSourceDirs.length > 0;

            result.add(new AppEntry(label, packageName, split));
        }

        result.sort((left, right) ->
                left.label.toLowerCase(Locale.US).compareTo(right.label.toLowerCase(Locale.US)));
        return result;
    }

    private void openApp(AppEntry app) {
        status.setText("Opening " + app.label + "...");
        BoltzLog.i(TAG, "Open requested: " + app.packageName);
        BoltzBackend.openInstalledApp(app, (success, message) -> {
            status.setText(message);
            BoltzLog.i(TAG, "Open result: " + success + " " + message);
        });
    }
}
