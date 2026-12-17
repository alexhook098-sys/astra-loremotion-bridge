package com.astra.publicapp;

/** Declarative browser capabilities for one website adapter. */
public final class SiteProfile {
    public final String id;
    public final String displayName;
    public final String startUrl;
    public final boolean thirdPartyCookies;
    public final boolean multipleWindows;
    public final boolean mediaPlaybackRequiresUserGesture;
    public final int mixedContentMode;

    public SiteProfile(String id, String displayName, String startUrl,
                       boolean thirdPartyCookies, boolean multipleWindows,
                       boolean mediaPlaybackRequiresUserGesture, int mixedContentMode) {
        if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("site id is required");
        if (startUrl == null || !startUrl.startsWith("https://"))
            throw new IllegalArgumentException("site start URL must use HTTPS");
        this.id = id;
        this.displayName = displayName == null ? id : displayName;
        this.startUrl = startUrl;
        this.thirdPartyCookies = thirdPartyCookies;
        this.multipleWindows = multipleWindows;
        this.mediaPlaybackRequiresUserGesture = mediaPlaybackRequiresUserGesture;
        this.mixedContentMode = mixedContentMode;
    }

    public static SiteProfile perchance() {
        return new SiteProfile("perchance", "Perchance",
                "https://perchance.org/aigen-rus-edit",
                true, false, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }

    public static SiteProfile flow() {
        return new SiteProfile("google_flow", "Google Flow",
                "https://flow.google.com/u/1/project/c311a6f3-e3de-4490-b97c-54ddd8610af1",
                true, false, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }

    /** Dedicated isolated browser profile for Flow Music; never shares Google Flow cookies. */
    public static SiteProfile googleMusic() {
        return new SiteProfile("google_music", "Google Music",
                "https://www.flowmusic.app/",
                true, true, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }

    public static SiteProfile google2() {
        return new SiteProfile("google_2", "Google 2",
                "https://flow.google.com/u/3/project/b4537b54-19b4-4342-b9d3-546b4fa2a823?hl=ru",
                true, false, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }

    /** Third independent Google Flow profile; keeps its cookies and storage separate from Google 1 and Google 2. */
    public static SiteProfile google3() {
        return new SiteProfile("google_3", "Google 3",
                "https://flow.google.com/u/3/project/b4537b54-19b4-4342-b9d3-546b4fa2a823",
                true, false, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }

    public static SiteProfile bing() {
        return new SiteProfile("bing", "Bing Image Creator",
                "https://www.bing.com/images/create",
                true, false, false, android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }

    public static SiteProfile alice() {
        return new SiteProfile("alice", "Alice", "https://alice.yandex.ru/media",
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
}
