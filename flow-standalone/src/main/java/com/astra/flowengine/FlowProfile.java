package com.astra.flowengine;

import android.webkit.WebSettings;

/** Google Flow WebView capability profile. */
public final class FlowProfile {
    public final String startUrl;
    public final boolean thirdPartyCookies = true;
    public final boolean multipleWindows = false;
    public final boolean mediaPlaybackRequiresGesture = false;
    public final int mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW;

    private FlowProfile(String startUrl) { this.startUrl = startUrl; }
    public static FlowProfile create() { return new FlowProfile(FlowBrowserPanel.FLOW_PROJECT_URL); }
}
