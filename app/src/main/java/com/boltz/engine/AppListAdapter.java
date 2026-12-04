package com.boltz.engine;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.util.List;

public final class AppListAdapter extends ArrayAdapter<AppEntry> {
    private final LayoutInflater inflater;

    public AppListAdapter(Context context, List<AppEntry> apps) {
        super(context, 0, apps);
        inflater = LayoutInflater.from(context);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_app, parent, false);
        }

        AppEntry app = getItem(position);
        TextView label = convertView.findViewById(R.id.app_label);
        TextView packageName = convertView.findViewById(R.id.app_package);

        label.setText(app == null ? "" : app.label);
        packageName.setText(app == null || app.packageName == null
                ? ""
                : app.packageName + (app.split ? " SPLIT" : ""));
        return convertView;
    }
}
