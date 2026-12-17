package com.astra.publicapp;

import android.app.Activity;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Central plug-in registry: adding a site requires one adapter factory registration. */
public final class SiteAdapterRegistry {
    public interface Factory {
        SiteAdapter create(Activity host, String initialPrompt, GeneratorResultListener listener);
    }

    private static final Map<String, Factory> FACTORIES = new LinkedHashMap<>();
    static {
        register("google_flow", (host, prompt, listener) -> new FlowBrowserPanel(host, prompt, listener));
        register("google_music", (host, prompt, listener) -> new GoogleMusicBrowserPanel(host, prompt, listener));
        register("google_2", (host, prompt, listener) -> new Google2BrowserPanel(host, prompt, listener));
        register("google_3", (host, prompt, listener) -> new Google3BrowserPanel(host, prompt, listener));
        register("perchance", (host, prompt, listener) -> new PerchanceBrowserPanel(host, true, prompt, listener));
        register("bing", (host, prompt, listener) -> new BingBrowserPanel(host, prompt, listener));
        register("alice", (host, prompt, listener) -> new AliceBrowserPanel(host, prompt, listener));
    }

    private SiteAdapterRegistry() { }

    public static synchronized void register(String siteId, Factory factory) {
        if (siteId == null || !siteId.matches("[A-Za-z0-9_.-]{1,64}") || factory == null)
            throw new IllegalArgumentException("valid site ID and factory are required");
        FACTORIES.put(siteId, factory);
    }

    public static synchronized SiteAdapter create(String siteId, Activity host,
                                                   String prompt, GeneratorResultListener listener) {
        Factory factory = FACTORIES.get(siteId);
        if (factory == null) throw new IllegalArgumentException("Unknown site adapter: " + siteId);
        return factory.create(host, prompt == null ? "" : prompt, listener);
    }

    public static synchronized Map<String, Factory> factories() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(FACTORIES));
    }
}
