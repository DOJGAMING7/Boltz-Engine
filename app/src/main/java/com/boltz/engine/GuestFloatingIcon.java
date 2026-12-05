package com.boltz.engine;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Draggable floating icon drawn INSIDE the VM-hosted guest window.
 *
 * Attached with {@link Activity#addContentView(View, ViewGroup.LayoutParams)},
 * so it never needs the "Display over other apps" (SYSTEM_ALERT_WINDOW) permission.
 *
 * Two modes:
 *  - Native (default): draggable "B" icon, tap shows SNAPSHOT/LOGS/HIDE menu.
 *  - MENU HTML (Step 8D): a WebView rendering the user-uploaded HTML file
 *    (per-app file first, then the ALL APPS global file). JavaScript is OFF.
 *    Links like <a href="boltz://snapshot"> trigger Boltz actions.
 *    Any failure falls back to the native mode.
 */
public final class GuestFloatingIcon {
    private static final String TAG = "FLOAT";

    private final Activity activity;
    private final Context hostContext;
    private final int settingsVersion;
    private final FrameLayout container;

    private TextView icon;
    private LinearLayout menu;
    private View htmlView;
    private boolean removed;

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
        this.settingsVersion = hostContext == null
                ? 0
                : BoltzSettings.getFloatSettingsVersion(hostContext);

        container = new FrameLayout(activity);
        container.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        container.setClickable(false);
        container.setFocusable(false);

        if (!buildHtmlWidget()) {
            buildNativeWidget();
        }

        activity.addContentView(container, container.getLayoutParams());
        try {
            ViewGroup parent = (ViewGroup) container.getParent();
            if (parent != null) {
                parent.bringChildToFront(container);
            }
        } catch (Throwable ignored) {
            // Decor hierarchy differs per guest; bring-to-front is best effort.
        }
        container.post(() -> {
            View view = draggableView();
            BoltzLog.i(TAG, "layout mode=" + (htmlView != null ? "html" : "native")
                    + " act=" + activity.getClass().getSimpleName()
                    + " container=" + container.getWidth() + "x" + container.getHeight()
                    + " view=" + (view == null ? "null" : view.getWidth() + "x" + view.getHeight())
                    + " vis=" + (view == null ? "null" : String.valueOf(view.getVisibility())));
        });
        BoltzLog.i(TAG, "floating icon added act=" + activity.getClass().getName()
                + " mode=" + (htmlView != null ? "html" : "native"));
    }

    public boolean matchesSettingsVersion(int version) {
        return settingsVersion == version;
    }

    private boolean buildHtmlWidget() {
        try {
            if (hostContext == null) {
                return false;
            }
            String guestPackage = activity.getPackageName();
            if (!BoltzSettings.isMenuHtmlWebViewEnabled(hostContext)) {
                BoltzLog.i(TAG, "Menu HTML WebView disabled in Settings, using native icon");
                return false;
            }
            String html = MenuHtmlStore.readBestHtml(hostContext, guestPackage);
            if (html == null || html.trim().isEmpty()) {
                return false;
            }
            if (html.length() > 500_000) {
                BoltzLog.w(TAG, "Menu HTML too large to render safely chars=" + html.length()
                        + ", using native icon");
                return false;
            }

            WebView webView = new WebView(activity);
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(false);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setDomStorageEnabled(false);
            settings.setDatabaseEnabled(false);
            settings.setJavaScriptCanOpenWindowsAutomatically(false);
            settings.setSupportZoom(false);
            settings.setBuiltInZoomControls(false);
            settings.setDisplayZoomControls(false);
            settings.setLoadWithOverviewMode(true);
            settings.setUseWideViewPort(true);
            try {
                settings.setBlockNetworkLoads(true);
            } catch (Throwable ignored) {
                // Older/alternate WebView builds may not expose this.
            }
            webView.setBackgroundColor(Color.TRANSPARENT);
            webView.setFocusable(false);
            webView.setFocusableInTouchMode(false);
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, String url) {
                    handleBoltzUrl(url);
                    return true;
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    if (request == null || request.getUrl() == null) {
                        return true;
                    }
                    handleBoltzUrl(request.getUrl().toString());
                    return true;
                }
            });

            int width = dp(260);
            int height = dp(360);
            iconParams = new FrameLayout.LayoutParams(width, height);
            iconParams.gravity = Gravity.TOP | Gravity.START;
            iconParams.leftMargin = dp(16);
            iconParams.topMargin = dp(96);
            webView.setLayoutParams(iconParams);
            webView.setOnTouchListener((v, event) -> handleHtmlTouch(event, webView));
            htmlView = webView;
            container.addView(webView, iconParams);

            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
            BoltzLog.i(TAG, "Menu HTML shown pkg=" + guestPackage
                    + " source=" + MenuHtmlStore.sourceForPackage(hostContext, guestPackage));
            return true;
        } catch (Throwable error) {
            BoltzLog.e(TAG, "Menu HTML failed, falling back to native icon", error);
            htmlView = null;
            return false;
        }
    }

    private void handleBoltzUrl(String url) {
        try {
            Uri uri = Uri.parse(url);
            if (uri == null || !"boltz".equalsIgnoreCase(uri.getScheme())) {
                return;
            }
            String action = uri.getHost();
            BoltzLog.i(TAG, "html action=" + action);
            if ("snapshot".equalsIgnoreCase(action)) {
                BoltzBackend.captureGuestMemoryAndSend(hostContext != null ? hostContext : activity);
            } else if ("logs".equalsIgnoreCase(action)) {
                BoltzBackend.captureGuestMemory();
            } else if ("hide".equalsIgnoreCase(action) || "close".equalsIgnoreCase(action)) {
                remove();
            }
        } catch (Throwable error) {
            BoltzLog.w(TAG, "html action failed: " + error.getMessage());
        }
    }

    private boolean handleHtmlTouch(MotionEvent event, View view) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                startX = iconParams.leftMargin;
                startY = iconParams.topMargin;
                dragging = false;
                return false;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                    dragging = true;
                }
                if (dragging) {
                    iconParams.leftMargin = clamp((int) (startX + dx), 0, maxX());
                    iconParams.topMargin = clamp((int) (startY + dy), 0, maxY());
                    container.updateViewLayout(view, iconParams);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean wasDragging = dragging;
                dragging = false;
                return wasDragging;
            default:
                return false;
        }
    }

    private void buildNativeWidget() {
        icon = new TextView(activity);
        icon.setText("B");
        icon.setTextColor(Color.WHITE);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable iconBackground = new GradientDrawable();
        iconBackground.setShape(GradientDrawable.OVAL);
        iconBackground.setColor(0xCC000000);
        iconBackground.setStroke(dp(2), Color.WHITE);
        icon.setBackground(iconBackground);
        int size = dp(52);
        icon.setElevation(dp(8));

        iconParams = new FrameLayout.LayoutParams(size, size);
        iconParams.gravity = Gravity.TOP | Gravity.START;
        iconParams.leftMargin = dp(16);
        iconParams.topMargin = dp(96);
        container.addView(icon, iconParams);

        menu = buildMenu();
        menu.setVisibility(View.GONE);
        FrameLayout.LayoutParams menuParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        menuParams.gravity = Gravity.TOP | Gravity.START;
        menuParams.leftMargin = dp(16);
        menuParams.topMargin = dp(96) + size + dp(6);
        container.addView(menu, menuParams);

        icon.setOnTouchListener((v, event) -> handleIconTouch(event));
    }

    private LinearLayout buildMenu() {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xF0000000);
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
                    BoltzLog.i(TAG, "tap icon");
                    setMenuVisible(!menuVisible);
                }
                dragging = false;
                return true;
            default:
                return false;
        }
    }

    private void updateMenuAnchor() {
        if (menu == null || icon == null) {
            return;
        }
        FrameLayout.LayoutParams menuParams =
                (FrameLayout.LayoutParams) menu.getLayoutParams();
        menuParams.leftMargin = iconParams.leftMargin;
        menuParams.topMargin = iconParams.topMargin + icon.getHeight() + dp(6);
        container.updateViewLayout(menu, menuParams);
    }

    private void setMenuVisible(boolean visible) {
        if (menu == null) {
            return;
        }
        menuVisible = visible;
        menu.setVisibility(visible ? View.VISIBLE : View.GONE);
        updateMenuAnchor();
    }

    private View draggableView() {
        return htmlView != null ? htmlView : icon;
    }

    private int maxX() {
        int width = container.getWidth() > 0
                ? container.getWidth()
                : activity.getResources().getDisplayMetrics().widthPixels;
        View view = draggableView();
        int viewWidth = view == null ? 0 : view.getWidth();
        return Math.max(0, width - viewWidth - dp(4));
    }

    private int maxY() {
        int height = container.getHeight() > 0
                ? container.getHeight()
                : activity.getResources().getDisplayMetrics().heightPixels;
        View view = draggableView();
        int viewHeight = view == null ? 0 : view.getHeight();
        return Math.max(0, height - viewHeight - dp(4));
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
        if (removed) {
            return;
        }
        removed = true;
        try {
            if (htmlView != null) {
                // Detach first. Never call WebView.destroy() while it is still
                // attached, and never twice: that can crash the guest process.
                container.removeView(htmlView);
                if (htmlView instanceof WebView) {
                    ((WebView) htmlView).stopLoading();
                }
                htmlView = null;
            }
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
