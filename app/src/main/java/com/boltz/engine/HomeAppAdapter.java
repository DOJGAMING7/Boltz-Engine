package com.boltz.engine;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.TextView;

import java.util.List;

public final class HomeAppAdapter extends ArrayAdapter<AppEntry> {
    public interface Listener {
        void onInstall(AppEntry app);

        void onOpen(AppEntry app);

        void onRemove(AppEntry app);

        void onEdit(AppEntry app);

        void onPrepare(AppEntry app);

        void onStop(AppEntry app);
    }

    private final LayoutInflater inflater;
    private final Listener listener;
    private boolean launchBlocked;

    public HomeAppAdapter(Context context, List<AppEntry> apps, Listener listener) {
        super(context, 0, apps);
        inflater = LayoutInflater.from(context);
        this.listener = listener;
    }

    public void setLaunchBlocked(boolean blocked) {
        launchBlocked = blocked;
        notifyDataSetChanged();
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_app, parent, false);
        }

        AppEntry app = getItem(position);
        TextView label = convertView.findViewById(R.id.app_label);
        TextView packageName = convertView.findViewById(R.id.app_package);
        TextView meta = convertView.findViewById(R.id.app_meta);
        Button install = convertView.findViewById(R.id.btn_install_app);
        Button open = convertView.findViewById(R.id.btn_open_app);
        Button remove = convertView.findViewById(R.id.btn_remove_app);
        Button edit = convertView.findViewById(R.id.btn_edit_app);
        Button prepare = convertView.findViewById(R.id.btn_prepare_app);
        Button stop = convertView.findViewById(R.id.btn_stop_app);

        label.setText(app == null ? "" : app.label);
        packageName.setText(app == null || app.packageName == null ? "" : app.packageName);
        meta.setText(buildMeta(app));

        if (app != null) {
            install.setEnabled(!launchBlocked && !app.imported && !app.abiUnsupported);
            install.setText(app.abiUnsupported && !app.imported
                    ? "NO 32-BIT"
                    : (app.imported ? "INSTALLED" : "INSTALL"));
            open.setEnabled(!launchBlocked);
            remove.setEnabled(!launchBlocked);
            if (edit != null) {
                edit.setEnabled(!launchBlocked);
            }
            if (prepare != null) {
                prepare.setEnabled(!launchBlocked && app.imported && !app.prepared);
                prepare.setText(app.prepared ? "PREPARED" : "PREPARE");
            }
            if (stop != null) {
                stop.setEnabled(!launchBlocked && app.imported);
            }
            install.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onInstall(app);
                }
            });
            open.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onOpen(app);
                }
            });
            remove.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onRemove(app);
                }
            });
            if (edit != null) {
                edit.setOnClickListener(v -> {
                    if (listener != null) {
                        listener.onEdit(app);
                    }
                });
            }
            if (prepare != null) {
                prepare.setOnClickListener(v -> {
                    if (listener != null) {
                        listener.onPrepare(app);
                    }
                });
            }
            if (stop != null) {
                stop.setOnClickListener(v -> {
                    if (listener != null) {
                        listener.onStop(app);
                    }
                });
            }
        }
        return convertView;
    }

    private static String buildMeta(AppEntry app) {
        if (app == null) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        result.append(app.isFileSource() ? "FILE" : "PHONE");
        if (app.split) {
            result.append("  •  SPLIT");
        }
        if (app.abiUnsupported) {
            result.append("  •  32-BIT ONLY — NOT SUPPORTED");
        }
        result.append(app.imported ? "  •  IMPORTED" : "  •  NOT IMPORTED");
        if (app.imported) {
            result.append(app.prepared ? "  •  PREPARED" : "  •  NOT PREPARED");
        }
        if (app.imported && app.vmSizeBytes > 0) {
            result.append("  •  BOLTZ COPY ").append(formatBytes(app.vmSizeBytes));
        }
        return result.toString();
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        long kb = bytes / 1024L;
        if (kb < 1024L) {
            return kb + " KB";
        }
        long mb = bytes / (1024L * 1024L);
        if (mb < 1024L) {
            return mb + " MB";
        }
        long gbTenths = (bytes * 10L) / (1024L * 1024L * 1024L);
        return (gbTenths / 10) + "." + (gbTenths % 10) + " GB";
    }
}
