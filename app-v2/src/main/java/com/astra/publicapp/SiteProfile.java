package com.astra.publicapp;

public final class SiteProfile {
    public final String id;
    public final String displayName;
    public final String startUrl;
    public final boolean thirdPartyCookies;
    public final boolean multipleWindows;
    public final boolean mediaPlaybackRequiresGesture;
    public final int mixedContentMode;

    public SiteProfile(String id, String displayName, String startUrl,
                       boolean thirdPartyCookies, boolean multipleWindows,
                       boolean mediaPlaybackRequiresGesture, int mixedContentMode) {
        if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("site id is required");
        if (startUrl == null || !startUrl.startsWith("https://"))
            throw new IllegalArgumentException("site start URL must use HTTPS");
        this.id = id;
        this.displayName = displayName == null ? id : displayName;
        this.startUrl = startUrl;
        this.thirdPartyCookies = thirdPartyCookies;
        this.multipleWindows = multipleWindows;
        this.mediaPlaybackRequiresGesture = mediaPlaybackRequiresGesture;
        this.mixedContentMode = mixedContentMode;
    }

    public static SiteProfile perchance() {
        return new SiteProfile("perchance", "Perchance", "https://perchance.org/aigen-rus-edit",
                true, false, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }
    public static SiteProfile flow() {
        return new SiteProfile("google_flow", "Google Flow",
                "https://flow.google.com/u/1/project/c311a6f3-e3de-4490-b97c-54ddd8610af1",
                true, false, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }
    public static SiteProfile zsky() {
        return new SiteProfile("zsky", "ZSky", "https://zsky.ai/create",
                true, true, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }
    public static SiteProfile loreMotion() {
        return new SiteProfile("loremotion", "LoreMotion", "https://loremotion.com/generate/",
                true, true, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }
    public static SiteProfile leonardo() {
        return new SiteProfile("leonardo", "Leonardo AI",
                "https://app.leonardo.ai/generate?model=auto-preset-video&aspectRatio=9:16&duration=5&quantity=1&seedEnabled=false&negativePromptEnabled=false",
                true, true, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }
}
