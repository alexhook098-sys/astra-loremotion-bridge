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
        settings.setMediaPlaybackRequiresUserGesture(profile.mediaPlaybackRequiresUserGesture);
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

    /** Configure Google 2 with a persistent WebKit profile isolated from the default Flow session. */
    public static void configureIsolated(WebView webView, SiteProfile profile, String profileName) {
        if (webView == null || profile == null || profileName == null || profileName.trim().isEmpty())
            throw new IllegalArgumentException("WebView, profile and profile name are required");
        if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE))
            throw new UnsupportedOperationException("Android System WebView does not support isolated profiles");
        androidx.webkit.WebViewCompat.setProfile(webView, profileName);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(profile.multipleWindows);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(profile.mediaPlaybackRequiresUserGesture);
        settings.setMixedContentMode(profile.mixedContentMode);
        CookieManager cookies = androidx.webkit.WebViewCompat.getProfile(webView).getCookieManager();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, profile.thirdPartyCookies);
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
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
