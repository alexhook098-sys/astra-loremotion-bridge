package com.astra.publicapp;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.util.Log;

/**
 * LoreMotion's existing website embedded in ASTRA V2.
 * The WebView is retained when the user returns to chat, preserving cookies and page state.
 * This first integration deliberately does not alter LoreMotion's generation workflow.
 */
public final class LoreMotionBrowserPanel extends LinearLayout {
    public static final String LOREMOTION_URL = "https://loremotion.com/generate/";
    private final Activity host;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private WebView webView;
    private WebView popup;
    private TextView status;
    private boolean disposed;
    private int pageLoads;

    public LoreMotionBrowserPanel(Activity host) {
        super(host);
        this.host = host;
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF080B18);

        LinearLayout toolbar = new LinearLayout(host);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(8), dp(6), dp(8), dp(6));
        Button back = new Button(host);
        back.setText("←  НАЗАД В ЧАТ");
        back.setAllCaps(false);
        back.setTextSize(12);
        back.setTextColor(0xFFFFFFFF);
        back.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF6F55D9));
        back.setOnClickListener(v -> hideForChat());
        toolbar.addView(back, new LinearLayout.LayoutParams(-2, dp(44)));

        status = new TextView(host);
        status.setText("LoreMotion: подключение…");
        status.setTextColor(0xFFE5C7FF);
        status.setTextSize(11);
        status.setPadding(dp(10), 0, 0, 0);
        toolbar.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
        addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        webView = new WebView(host);
        webView.setBackgroundColor(0xFF080B18);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture,
                                                     android.os.Message resultMsg) {
                destroyPopup();
                popup = new WebView(host);
                WebSettings ps = popup.getSettings();
                ps.setJavaScriptEnabled(true);
                ps.setDomStorageEnabled(true);
                ps.setJavaScriptCanOpenWindowsAutomatically(true);
                ps.setUserAgentString(webView.getSettings().getUserAgentString());
                popup.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                        return false;
                    }
                });
                popup.setWebChromeClient(new WebChromeClient());
                ((WebView.WebViewTransport) resultMsg.obj).setWebView(popup);
                resultMsg.sendToTarget();
                status.setText("LoreMotion: открыто дополнительное окно");
                return true;
            }
            @Override public void onCloseWindow(WebView window) {
                if (window == popup) destroyPopup();
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
                status.setText("LoreMotion: загрузка страницы…");
                Log.i("ASTRA-LOREMOTION", "page_started url=" + safeUrl(url));
            }
            @Override public void onPageFinished(WebView view, String url) {
                pageLoads++;
                status.setText("LoreMotion: сайт открыт · загрузок " + pageLoads);
                CookieManager.getInstance().flush();
                Log.i("ASTRA-LOREMOTION", "page_ready url=" + safeUrl(url) + " loads=" + pageLoads);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }
        });
        addView(webView, new LinearLayout.LayoutParams(-1, 0, 1f));
        setVisibility(View.GONE);
        webView.loadUrl(LOREMOTION_URL);
        Log.i("ASTRA-LOREMOTION", "embedded panel created");
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String safeUrl(String value) {
        if (value == null) return "";
        try {
            android.net.Uri u = android.net.Uri.parse(value);
            return u.getScheme() + "://" + u.getHost() + u.getPath();
        } catch (Exception e) { return "url_unavailable"; }
    }

    public void showForLogin() {
        if (disposed) return;
        setVisibility(View.VISIBLE);
        View layer = getParent() instanceof View ? (View) getParent() : null;
        if (layer != null) {
            layer.setAlpha(1f);
            layer.setVisibility(View.VISIBLE);
            layer.setClickable(true);
            layer.setFocusable(true);
            layer.bringToFront();
            if (host instanceof MainActivity) {
                View ui = ((MainActivity) host).visibleRootView();
                if (ui != null && layer.getParent() instanceof android.view.ViewGroup)
                    ((android.view.ViewGroup) layer.getParent()).bringChildToFront(ui);
                layer.bringToFront();
            }
        }
        onHostResume();
        if (webView != null && webView.getUrl() == null) webView.loadUrl(LOREMOTION_URL);
    }

    /** Hide only the panel; keep the WebView, cookies, login and current page alive. */
    public void hideForChat() {
        View layer = getParent() instanceof View ? (View) getParent() : null;
        if (layer != null) {
            layer.setAlpha(0f);
            layer.setClickable(false);
            layer.setFocusable(false);
            if (layer.getParent() instanceof android.view.ViewGroup && host instanceof MainActivity) {
                View ui = ((MainActivity) host).visibleRootView();
                if (ui != null) ((android.view.ViewGroup) layer.getParent()).bringChildToFront(ui);
            }
        }
        setVisibility(View.GONE);
        onHostPause();
        Log.i("ASTRA-LOREMOTION", "returned to chat; WebView retained");
    }

    public void onHostResume() {
        if (webView != null) { webView.onResume(); webView.resumeTimers(); }
        if (popup != null) popup.onResume();
    }

    public void onHostPause() {
        if (webView != null) webView.onPause();
        if (popup != null) popup.onPause();
    }

    private void destroyPopup() {
        if (popup != null) {
            try { popup.stopLoading(); popup.destroy(); } catch (Exception ignored) { }
            popup = null;
        }
    }

    public void dispose() {
        if (disposed) return;
        disposed = true;
        destroyPopup();
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.destroy();
            webView = null;
        }
        setVisibility(View.GONE);
    }
}
