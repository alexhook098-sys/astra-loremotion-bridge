package com.astra.publicapp;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.graphics.Rect;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.List;

/** Read-only Android Accessibility inspector. It never clicks, types or navigates. */
public final class UniversalAccessibilityInspector extends AccessibilityService {
    private static volatile UniversalAccessibilityInspector instance;
    @Override public void onServiceConnected() { super.onServiceConnected(); instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public void onDestroy() { if (instance == this) instance = null; super.onDestroy(); }

    public static boolean isConnected() { return instance != null; }

    public static JSONObject capture(String packageFilter) {
        UniversalAccessibilityInspector service = instance;
        if (service == null) return error("Accessibility service is not enabled");
        JSONObject result = new JSONObject();
        JSONArray windowsJson = new JSONArray();
        try {
            List<AccessibilityWindowInfo> windows = service.getWindows();
            for (AccessibilityWindowInfo window : windows) {
                if (window == null) continue;
                JSONObject item = new JSONObject();
                item.put("id", window.getId());
                item.put("type", window.getType());
                item.put("active", window.isActive());
                item.put("focused", window.isFocused());
                AccessibilityNodeInfo root = window.getRoot();
                if (root != null) {
                    String pkg = String.valueOf(root.getPackageName());
                    item.put("package", pkg);
                    item.put("class", String.valueOf(root.getClassName()));
                    if (packageFilter == null || packageFilter.isEmpty() || packageFilter.equals(pkg)) {
                        item.put("tree", nodeToJson(root, 0, new int[]{0}));
                    }
                    root.recycle();
                }
                windowsJson.put(item);
                window.recycle();
            }
            result.put("ok", true);
            result.put("capturedAt", System.currentTimeMillis());
            result.put("windows", windowsJson);
            result.put("windowCount", windowsJson.length());
        } catch (Exception e) {
            return error(e.toString());
        }
        return result;
    }

    private static JSONObject nodeToJson(AccessibilityNodeInfo node, int depth, int[] count) throws Exception {
        JSONObject out = new JSONObject();
        if (node == null || depth > 24 || count[0]++ > 700) {
            out.put("truncated", true);
            return out;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        out.put("class", safe(node.getClassName()));
        out.put("text", safe(node.getText()));
        out.put("description", safe(node.getContentDescription()));
        out.put("hint", safe(node.getHintText()));
        out.put("viewId", safe(node.getViewIdResourceName()));
        out.put("clickable", node.isClickable());
        out.put("editable", node.isEditable());
        out.put("focusable", node.isFocusable());
        out.put("enabled", node.isEnabled());
        out.put("bounds", bounds.toShortString());
        JSONArray children = new JSONArray();
        for (int i = 0; i < node.getChildCount() && count[0] <= 700; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                children.put(nodeToJson(child, depth + 1, count));
                child.recycle();
            }
        }
        out.put("children", children);
        return out;
    }

    private static String safe(Object value) { return value == null ? "" : String.valueOf(value); }
    private static JSONObject error(String message) {
        JSONObject out = new JSONObject();
        try { out.put("ok", false); out.put("error", message); } catch (Exception ignored) { }
        return out;
    }
}
