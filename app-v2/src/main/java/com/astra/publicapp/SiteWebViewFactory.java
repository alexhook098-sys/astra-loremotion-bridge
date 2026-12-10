package com.astra.publicapp;

import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

/** Shared WebView configuration used by every embedded site adapter. */
public final class SiteWebViewFactory {
    private SiteWebViewFactory() { }

    public static void configure(WebView webView, SiteProfile profile) {
        if (webView == null || profile == null) throw new IllegalArgumentException("WebView and profile are required");
        CookieManager cookies;
        if (profile.webViewProfileName != null) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                throw new UnsupportedOperationException("WebView MULTI_PROFILE is unavailable");
            Profile isolated = ProfileStore.getInstance().getOrCreateProfile(profile.webViewProfileName);
            WebViewCompat.setProfile(webView, profile.webViewProfileName);
            cookies = isolated.getCookieManager();
        } else {
            cookies = CookieManager.getInstance();
        }

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(profile.multipleWindows);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(profile.mediaPlaybackRequiresGesture);
        settings.setMixedContentMode(profile.mixedContentMode);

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

    public static CookieManager cookieManager(WebView webView, SiteProfile profile) {
        if (profile == null || profile.webViewProfileName == null) return CookieManager.getInstance();
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
            throw new UnsupportedOperationException("WebView MULTI_PROFILE is unavailable");
        Profile isolated = ProfileStore.getInstance().getOrCreateProfile(profile.webViewProfileName);
        return isolated.getCookieManager();
    }

    /** Flush cookies for a profile even when its WebView is being detached or destroyed. */
    public static void flushSession(SiteProfile profile) {
        if (profile == null) return;
        try {
            if (profile.webViewProfileName != null) {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return;
                Profile isolated = ProfileStore.getInstance().getOrCreateProfile(profile.webViewProfileName);
                isolated.getCookieManager().flush();
            } else {
                CookieManager.getInstance().flush();
            }
        } catch (Exception ignored) { }
    }

    public static void flushSession(WebView webView, SiteProfile profile) {
        try {
            if (webView != null) cookieManager(webView, profile).flush();
            else flushSession(profile);
        } catch (Exception ignored) { flushSession(profile); }
    }
}
