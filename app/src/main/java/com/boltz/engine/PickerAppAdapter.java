package com.boltz.engine;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.TextView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class PickerAppAdapter extends ArrayAdapter<AppEntry> {
    public interface Listener {
        void onAdd(AppEntry app);
    }

    private final LayoutInflater inflater;
    private final Listener listener;
    private final Set<String> addedKeys = new HashSet<>();

    public PickerAppAdapter(Context context, List<AppEntry> apps, Listener listener) {
        super(context, 0, apps);
        inflater = LayoutInflater.from(context);
        this.listener = listener;
    }

    public void setAddedKeys(Set<String> keys) {
        addedKeys.clear();
        if (keys != null) {
            addedKeys.addAll(keys);
        }
        notifyDataSetChanged();
    }

    public void markAdded(AppEntry app) {
        addedKeys.add(AddedAppsStore.keyFor(app));
        notifyDataSetChanged();
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_picker, parent, false);
        }

        AppEntry app = getItem(position);
        TextView label = convertView.findViewById(R.id.app_label);
        TextView packageName = convertView.findViewById(R.id.app_package);
        TextView meta = convertView.findViewById(R.id.app_meta);
        Button add = convertView.findViewById(R.id.btn_add_picker);

        label.setText(app == null ? "" : app.label);
        packageName.setText(app == null || app.packageName == null ? "" : app.packageName);
        meta.setText(app == null ? "" : (app.abiUnsupported
                ? "32-BIT ONLY — NOT SUPPORTED"
                : (app.split ? "SPLIT" : "")));

        if (app != null) {
            boolean alreadyAdded = addedKeys.contains(AddedAppsStore.keyFor(app));
            add.setEnabled(!alreadyAdded);
            add.setText(alreadyAdded ? "ADDED" : "ADD");
            add.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onAdd(app);
                }
            });
        }
        return convertView;
    }
}
