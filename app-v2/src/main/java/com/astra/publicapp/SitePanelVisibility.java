package com.astra.publicapp;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

/** Shared visibility contract for panels hosted in MainActivity.workerHost. */
public final class SitePanelVisibility {
    private SitePanelVisibility() { }

    public static void showForLogin(Activity host, View panel) {
        if (panel == null) return;
        panel.setVisibility(View.VISIBLE);
        View layer = panel.getParent() instanceof View ? (View) panel.getParent() : null;
        if (layer != null) {
            layer.setAlpha(1f);
            layer.setVisibility(View.VISIBLE);
            layer.setClickable(true);
            layer.setFocusable(true);
            layer.bringToFront();
        }
    }

    public static void hideForChat(Activity host, View panel) {
        hideForChatInternal(host, panel, false);
    }

    /**
     * Google Music automation inspects DOM visibility before typing.
     * Android INVISIBLE propagates CSS-like visibility to WebView descendants,
     * making every Producer field look hidden to JavaScript. Keep the WebView
     * VISIBLE and laid out, but fade its parent layer to alpha 0 and disable input.
     */
    public static void hideForBackgroundAutomation(Activity host, View panel) {
        hideForChatInternal(host, panel, true);
    }

    private static void hideForChatInternal(Activity host, View panel, boolean keepDomVisible) {
        if (panel == null) return;
        View layer = panel.getParent() instanceof View ? (View) panel.getParent() : null;
        panel.setVisibility(keepDomVisible ? View.VISIBLE : View.INVISIBLE);
        if (layer != null) {
            layer.setAlpha(0f);
            layer.setClickable(false);
            layer.setFocusable(false);
            if (layer.getParent() instanceof ViewGroup && host instanceof MainActivity) {
                View ui = ((MainActivity) host).visibleRootView();
                if (ui != null) ((ViewGroup) layer.getParent()).bringChildToFront(ui);
            }
        }
    }
}
