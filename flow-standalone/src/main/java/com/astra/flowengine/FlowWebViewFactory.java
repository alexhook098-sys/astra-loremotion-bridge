package com.astra.flowengine;

import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

/** Minimal WebView configuration required by Google Flow. */
public final class FlowWebViewFactory {
    private FlowWebViewFactory() { }
    public static void configure(WebView webView, FlowProfile profile) {
        if (webView == null || profile == null) throw new IllegalArgumentException("WebView and profile are required");
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(profile.multipleWindows);
        s.setLoadsImagesAutomatically(true);
        s.setMediaPlaybackRequiresUserGesture(profile.mediaPlaybackRequiresGesture);
        s.setMixedContentMode(profile.mixedContentMode);
        CookieManager c = CookieManager.getInstance();
        c.setAcceptCookie(true);
        c.setAcceptThirdPartyCookies(webView, profile.thirdPartyCookies);
        try { if (android.os.Build.VERSION.SDK_INT >= 26) webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false); } catch (Throwable ignored) { }
    }
    public static void flushSession() { try { CookieManager.getInstance().flush(); } catch (Exception ignored) { } }
}
