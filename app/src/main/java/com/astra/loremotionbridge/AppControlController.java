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

    public static String find(String packageName, String query) {
        if (packageName == null || packageName.trim().isEmpty())
            return "{\"ok\":false,\"error\":\"package is required\"}";
        return AstraAccessibilityService.findInfoForPackage(packageName.trim(), query);
    }

    public static String type(String packageName, String field, String value) {
        if (packageName == null || packageName.trim().isEmpty())
            return "{\"ok\":false,\"error\":\"package is required\"}";
        return AstraAccessibilityService.typeInfoForPackage(packageName.trim(), field, value);
    }

    public static String click(String packageName, String query) {
        if (packageName == null || packageName.trim().isEmpty())
            return "{\"ok\":false,\"error\":\"package is required\"}";
        return AstraAccessibilityService.clickInfoForPackage(packageName.trim(), query);
    }

    public static String launchAndType(String packageName, String field, String value) {
        return AstraAccessibilityService.launchAndType(packageName, field, value);
    }

    public static String launchAndType(String packageName, String field, String value, boolean backgroundHandoff) {
        return AstraAccessibilityService.launchAndType(packageName, field, value, backgroundHandoff);
    }

    public static String actionStatus() {
        return AstraAccessibilityService.queuedActionStatus();
    }

    public static String windows() {
        return AstraAccessibilityService.windows();
    }
}
