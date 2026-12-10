package com.astra.publicapp;

import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

/** Shared WebView configuration used by every embedded site adapter. */
public final class SiteWebViewFactory {
    private SiteWebViewFactory() { }

    public static void configure(WebView webView, SiteProfile profile) {
        if (webView == null || profile == null) throw new IllegalArgumentException("WebView and profile are required");
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(profile.multipleWindows);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(profile.mediaPlaybackRequiresGesture);
        settings.setMixedContentMode(profile.mixedContentMode);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, profile.thirdPartyCookies);

        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
            }
        } catch (Throwable ignored) { }
    }

    /** Configure a site popup with the same browser capabilities and session. */
    public static void configurePopup(WebView popup, SiteProfile profile, String userAgent) {
        configure(popup, profile);
        if (userAgent != null && !userAgent.isEmpty()) popup.getSettings().setUserAgentString(userAgent);
    }

    public static void flushSession() {
        try { CookieManager.getInstance().flush(); } catch (Exception ignored) { }
    }
}
