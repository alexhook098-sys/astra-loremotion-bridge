package com.astra.loremotionbridge;

/**
 * Package-scoped UI inspection entry point for ASTRA UNIVERSAL APP ENGINE.
 * This is additive: existing BrowserController routes keep their legacy behavior.
 */
public final class AppControlController {
    private AppControlController() {}

    public static String dump(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return "{\"ok\":false,\"error\":\"package is required\"}";
        }
        String tree = AstraAccessibilityService.dumpForPackage(packageName.trim());
        if (tree.startsWith("{\"ok\":false")) return tree;
        return "{\"ok\":true,\"package\":\"" + packageName.replace("\\", "\\\\").replace("\"", "\\\"")
                + "\",\"tree\":" + tree + "}";
    }

    public static String windows() {
        return AstraAccessibilityService.windows();
    }
}
