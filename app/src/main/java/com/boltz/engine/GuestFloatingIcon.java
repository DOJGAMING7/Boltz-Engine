package com.boltz.engine;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Draggable floating icon drawn INSIDE the VM-hosted guest window.
 *
 * It is attached with {@link Activity#addContentView(View, ViewGroup.LayoutParams)},
 * so it never needs the "Display over other apps" (SYSTEM_ALERT_WINDOW) permission.
 *
 * - Drag to move.
 * - Tap to show/hide a small menu.
 */
public final class GuestFloatingIcon {
    private static final String TAG = "FLOAT";

    private final Activity activity;
    private final Context hostContext;
    private final FrameLayout container;
    private final TextView icon;
    private final LinearLayout menu;

    private FrameLayout.LayoutParams iconParams;
    private boolean menuVisible;

    private float downX;
    private float downY;
    private float startX;
    private float startY;
    private boolean dragging;

    public GuestFloatingIcon(Activity activity) {
        this(activity, null);
    }

    public GuestFloatingIcon(Activity activity, Context hostContext) {
        this.activity = activity;
        this.hostContext = hostContext;

        container = new FrameLayout(activity);
        container.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        container.setClickable(false);
        container.setFocusable(false);

        icon = new TextView(activity);
        icon.setText("B");
        icon.setTextColor(Color.WHITE);
        icon.setGravity(Gravity.CENTER);
        icon.setBackgroundColor(0xCC000000); // semi-transparent black
        int size = dp(46);
        icon.setLayoutParams(new FrameLayout.LayoutParams(size, size));
        icon.setElevation(dp(4));

        iconParams = new FrameLayout.LayoutParams(size, size);
        iconParams.gravity = Gravity.TOP | Gravity.START;
        iconParams.leftMargin = dp(16);
        iconParams.topMargin = dp(80);
        container.addView(icon, iconParams);

        menu = buildMenu();
        menu.setVisibility(View.GONE);
        FrameLayout.LayoutParams menuParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        menuParams.gravity = Gravity.TOP | Gravity.START;
        menuParams.leftMargin = dp(16);
        menuParams.topMargin = dp(80) + size + dp(6);
        container.addView(menu, menuParams);

        icon.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return handleIconTouch(event);
            }
        });

        // Make the container non-interactive except for its children.
        container.setOnTouchListener(null);

        activity.addContentView(container, container.getLayoutParams());
        BoltzLog.i(TAG, "floating icon added act=" + activity.getClass().getName());
    }

    private LinearLayout buildMenu() {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xF0000000); // near-opaque black
        int pad = dp(6);
        panel.setPadding(pad, pad, pad, pad);
        panel.setElevation(dp(6));

        panel.addView(menuButton("SNAPSHOT", v -> {
            BoltzLog.i(TAG, "menu: snapshot");
            BoltzBackend.captureGuestMemoryAndSend(hostContext != null ? hostContext : activity);
            setMenuVisible(false);
        }));
        panel.addView(menuButton("LOGS", v -> {
            BoltzLog.i(TAG, "menu: logs");
            BoltzBackend.captureGuestMemory();
            setMenuVisible(false);
        }));
        panel.addView(menuButton("HIDE", v -> {
            BoltzLog.i(TAG, "menu: hide");
            remove();
        }));
        return panel;
    }

    private TextView menuButton(String text, View.OnClickListener listener) {
        TextView button = new TextView(activity);
        button.setText(text);
        button.setTextColor(Color.WHITE);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setPadding(dp(10), dp(8), dp(10), dp(8));
        button.setTextSize(13);
        button.setOnClickListener(listener);
        return button;
    }

    private boolean handleIconTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                startX = iconParams.leftMargin;
                startY = iconParams.topMargin;
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                    dragging = true;
                }
                if (dragging) {
                    iconParams.leftMargin = clamp((int) (startX + dx), 0, maxX());
                    iconParams.topMargin = clamp((int) (startY + dy), 0, maxY());
                    container.updateViewLayout(icon, iconParams);
                    updateMenuAnchor();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    setMenuVisible(!menuVisible);
                }
                return true;
            default:
                return false;
        }
    }

    private void updateMenuAnchor() {
        FrameLayout.LayoutParams menuParams =
                (FrameLayout.LayoutParams) menu.getLayoutParams();
        menuParams.leftMargin = iconParams.leftMargin;
        menuParams.topMargin = iconParams.topMargin + icon.getHeight() + dp(6);
        container.updateViewLayout(menu, menuParams);
    }

    private void setMenuVisible(boolean visible) {
        menuVisible = visible;
        menu.setVisibility(visible ? View.VISIBLE : View.GONE);
        updateMenuAnchor();
    }

    private int maxX() {
        int width = container.getWidth() > 0 ? container.getWidth() : activity.getResources().getDisplayMetrics().widthPixels;
        return Math.max(0, width - icon.getWidth() - dp(4));
    }

    private int maxY() {
        int height = container.getHeight() > 0 ? container.getHeight() : activity.getResources().getDisplayMetrics().heightPixels;
        return Math.max(0, height - icon.getHeight() - dp(4));
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    public void remove() {
        try {
            ViewGroup parent = (ViewGroup) container.getParent();
            if (parent != null) {
                parent.removeView(container);
            }
            BoltzLog.i(TAG, "floating icon removed");
        } catch (Throwable error) {
            BoltzLog.w(TAG, "remove failed: " + error.getMessage());
        }
    }
}