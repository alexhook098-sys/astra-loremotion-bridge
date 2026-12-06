package com.astra.loremotionbridge;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;

public class AstraAccessibilityService extends AccessibilityService {
    private static volatile AstraAccessibilityService instance;
    private static final java.util.concurrent.ConcurrentHashMap<String, String> EVENT_SNAPSHOTS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> SNAPSHOT_TIMES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Integer> TARGET_EVENT_TYPES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> TARGET_EVENT_RECEIVED_AT =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> TARGET_EVENT_TIMES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Integer> TARGET_EVENT_COUNTS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, String> TARGET_EVENT_CLASSES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile String lastObservedEventPackage = "";
    private static volatile int lastObservedEventType = 0;
    private static volatile long lastObservedEventReceivedAt = 0L;
    private static final int SNAPSHOT_MAX_NODES = 1200;
    private static final int SNAPSHOT_MAX_DEPTH = 24;
    private static volatile PendingType pendingType;
    private static volatile String lastQueuedActionResult = "{\"ok\":false,\"status\":\"idle\"}";
    private static volatile byte[] lastAppResultPng;
    private static volatile String appResultCaptureStatus = "{\"ok\":false,\"status\":\"no_result_captured\"}";
    private static volatile long lastAppCaptureAttempt;

    private static final class PendingType {
        final String packageName, field, value;
        volatile int stage = 0;
        volatile long nextActionAt = 0L;
        volatile boolean resumeScheduled = false;
        PendingType(String p, String f, String v) { packageName=p; field=f; value=v; }
    }

    @Override public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent event) {
        if (event == null || instance == null) return;
        CharSequence packageName = event.getPackageName();
        if (packageName == null) return;
        String eventPackage = packageName.toString();
        if (eventPackage.isEmpty() || eventPackage.equals(getPackageName())) return;
        long receivedAt = System.currentTimeMillis();
        int eventType = event.getEventType();
        lastObservedEventPackage = eventPackage;
        lastObservedEventType = eventType;
        lastObservedEventReceivedAt = receivedAt;
        if ("com.yandex.shedevrus".equals(eventPackage)) {
            TARGET_EVENT_TYPES.put(eventPackage, eventType);
            TARGET_EVENT_TIMES.put(eventPackage, event.getEventTime());
            TARGET_EVENT_RECEIVED_AT.put(eventPackage, receivedAt);
            TARGET_EVENT_COUNTS.merge(eventPackage, 1, Integer::sum);
            TARGET_EVENT_CLASSES.put(eventPackage, String.valueOf(event.getClassName()));
        }
        try {
            boolean scanningShareSheet = pendingType != null && pendingType.stage == 6;
            java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows = getWindows();
            for (android.view.accessibility.AccessibilityWindowInfo window : windows) {
                AccessibilityNodeInfo root = window.getRoot();
                if (root != null) {
                    String rootPackage = String.valueOf(root.getPackageName());
                    if (scanningShareSheet || eventPackage.equals(rootPackage)) {
                        StringBuilder tree = new StringBuilder();
                        int[] count = new int[]{0};
                        appendSnapshot(root, tree, 0, count);
                        if (tree.length() > 0) {
                            EVENT_SNAPSHOTS.put(rootPackage, tree.toString());
                            SNAPSHOT_TIMES.put(rootPackage, receivedAt);
                        }
                        if ("com.yandex.shedevrus".equals(rootPackage)) maybeCaptureResultImage(root);
                        processPendingAction(root, rootPackage);
                    }
                    root.recycle();
                }
                window.recycle();
                if (pendingType == null && scanningShareSheet) break;
            }
        } catch (Exception ignored) {
            // Ignore transient window races; never interrupt the service.
        }
    }

    @Override public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    private static boolean appendSnapshot(AccessibilityNodeInfo n, StringBuilder out,
                                          int depth, int[] count) {
        if (n == null || depth > SNAPSHOT_MAX_DEPTH || count[0] >= SNAPSHOT_MAX_NODES
                || !n.isVisibleToUser()) return false;
        count[0]++;
        Rect bounds = new Rect();
        n.getBoundsInScreen(bounds);
        boolean boundsValid = !bounds.isEmpty()
                && bounds.right > bounds.left && bounds.bottom > bounds.top;
        indent(out, depth);
        out.append("{\"class\":\"").append(esc(n.getClassName()))
           .append("\",\"text\":\"").append(esc(n.getText()))
           .append("\",\"desc\":\"").append(esc(n.getContentDescription()))
           .append("\",\"hint\":\"").append(esc(n.getHintText()))
           .append("\",\"id\":\"").append(esc(n.getViewIdResourceName()))
           .append("\",\"editable\":").append(n.isEditable())
           .append(",\"clickable\":").append(n.isClickable())
           .append(",\"visible\":true,\"boundsValid\":").append(boundsValid)
           .append(",\"bounds\":\"").append(esc(bounds.toShortString()))
           .append("\",\"children\":[");
        boolean first = true;
        int childCount = n.getChildCount();
        for (int i = 0; i < childCount && count[0] < SNAPSHOT_MAX_NODES; i++) {
            AccessibilityNodeInfo child = n.getChild(i);
            if (child != null) {
                StringBuilder childOut = new StringBuilder();
                boolean added = appendSnapshot(child, childOut, depth + 1, count);
                child.recycle();
                if (added) {
                    if (!first) out.append(",");
                    out.append(childOut);
                    first = false;
                }
            }
        }
        out.append("]}");
        return true;
    }
    @Override public void onInterrupt() {
        // Temporary interruption does not mean that the service is disconnected.
    }

    public static AccessibilityNodeInfo root() {
        if (instance == null) return null;
        java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows = instance.getWindows();
        AccessibilityNodeInfo fallback = null;
        for (android.view.accessibility.AccessibilityWindowInfo w : windows) {
            AccessibilityNodeInfo r = w.getRoot();
            if (r == null) { w.recycle(); continue; }
            String pkg = String.valueOf(r.getPackageName());
            if ("com.vivaldi.browser".equals(pkg)) {
                w.recycle();
                if (fallback != null) fallback.recycle();
                return r;
            }
            if (w.isActive() && fallback == null) fallback = r;
            else r.recycle();
            w.recycle();
        }
        return fallback;
    }

    // Strict package-scoped root lookup for Universal App Engine.
    // The legacy root() above is intentionally preserved for existing browser routes.
    public static AccessibilityNodeInfo rootForPackage(String packageName) {
        if (instance == null || packageName == null || packageName.trim().isEmpty()) return null;
        java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows = instance.getWindows();
        AccessibilityNodeInfo match = null;
        for (android.view.accessibility.AccessibilityWindowInfo w : windows) {
            AccessibilityNodeInfo r = w.getRoot();
            if (r == null) { w.recycle(); continue; }
            String pkg = String.valueOf(r.getPackageName());
            if (packageName.equals(pkg) && (w.isActive() || w.isFocused())) {
                if (match != null) match.recycle();
                match = r;
                w.recycle();
                break;
            }
            if (packageName.equals(pkg) && match == null) match = r;
            else r.recycle();
            w.recycle();
        }
        return match;
    }

    // Queue a text action, then launch the target app. The action runs only when a live
    // accessibility event from that package supplies a real editable node.
    public static String launchAndType(String packageName, String field, String value) {
        if (instance == null) return "{\"ok\":false,\"error\":\"accessibility service is not connected\"}";
        if (packageName == null || packageName.trim().isEmpty()) return "{\"ok\":false,\"error\":\"package is required\"}";
        pendingType = new PendingType(packageName.trim(), field == null ? "" : field, value == null ? "" : value);
        // Cold-start guard: let Shedevrum finish restoring its feed before the first UI action.
        pendingType.nextActionAt = System.currentTimeMillis() + 1600L;
        lastQueuedActionResult = "{\"ok\":true,\"status\":\"queued_full_image_flow\",\"package\":\"" + esc(packageName.trim()) + "\"}";
        try {
            android.content.Intent launch = instance.getPackageManager().getLaunchIntentForPackage(packageName.trim());
            if (launch == null) {
                launch = new android.content.Intent(android.content.Intent.ACTION_MAIN);
                launch.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
                launch.setPackage(packageName.trim());
            }
            launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            instance.startActivity(launch);
            return lastQueuedActionResult;
        } catch (Exception e) {
            pendingType = null;
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static AccessibilityNodeInfo findBottomCenterAction(AccessibilityNodeInfo node, int screenW, int screenH) {
        if (node == null) return null;
        AccessibilityNodeInfo best = null;
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (node.isClickable() && bounds.width() > 40 && bounds.height() > 30
                && bounds.centerX() > screenW * 0.40f && bounds.centerX() < screenW * 0.60f
                && bounds.centerY() > screenH * 0.85f && bounds.centerY() < screenH * 0.97f) {
            best = AccessibilityNodeInfo.obtain(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            AccessibilityNodeInfo candidate = child == null ? null : findBottomCenterAction(child, screenW, screenH);
            if (child != null) child.recycle();
            if (candidate != null) {
                if (best == null) best = candidate;
                else {
                    Rect current = new Rect(); best.getBoundsInScreen(current);
                    Rect next = new Rect(); candidate.getBoundsInScreen(next);
                    if (Math.abs(next.centerX() - screenW * 0.5f) < Math.abs(current.centerX() - screenW * 0.5f)) {
                        best.recycle(); best = candidate;
                    } else candidate.recycle();
                }
            }
        }
        return best;
    }

    private boolean tapFeedCreateButton(AccessibilityNodeInfo root) {
        Rect rootBounds = new Rect();
        root.getBoundsInScreen(rootBounds);
        int screenW = rootBounds.width();
        int screenH = rootBounds.height();
        if (screenW <= 0 || screenH <= 0) return false;
        AccessibilityNodeInfo button = findBottomCenterAction(root, screenW, screenH);
        if (button == null) return false;
        boolean clicked = clickNode(button);
        button.recycle();
        return clicked;
    }


    // Capture the actual generated image from a live result screen. Android 11+ provides
    // AccessibilityService.takeScreenshot without starting a separate MediaProjection flow.
    private void maybeCaptureResultImage(AccessibilityNodeInfo root) {
        long now = System.currentTimeMillis();
        if (now - lastAppCaptureAttempt < 2500) return;
        if (!containsClass(root, "android.widget.GridView")
                || !containsClass(root, "android.widget.EditText")) return;
        Rect imageBounds = findLargestViewPagerBounds(root);
        if (imageBounds == null || imageBounds.width() < 120 || imageBounds.height() < 120) return;
        lastAppCaptureAttempt = now;
        appResultCaptureStatus = "{\"ok\":true,\"status\":\"capturing_result_image\"}";
        final Rect target = new Rect(imageBounds);
        new android.os.Handler(getMainLooper()).postDelayed(() -> {
            if (android.os.Build.VERSION.SDK_INT < 30) {
                appResultCaptureStatus = "{\"ok\":false,\"status\":\"accessibility_screenshot_requires_android_11\"}";
                return;
            }
            try {
                takeScreenshot(android.view.Display.DEFAULT_DISPLAY, getMainExecutor(),
                        new AccessibilityService.TakeScreenshotCallback() {
                    @Override public void onSuccess(AccessibilityService.ScreenshotResult result) {
                        android.hardware.HardwareBuffer hardwareBuffer = null;
                        android.graphics.Bitmap full = null;
                        android.graphics.Bitmap software = null;
                        android.graphics.Bitmap crop = null;
                        try {
                            hardwareBuffer = result.getHardwareBuffer();
                            full = android.graphics.Bitmap.wrapHardwareBuffer(hardwareBuffer, result.getColorSpace());
                            if (full == null) throw new IllegalStateException("screenshot bitmap unavailable");
                            software = full.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                            int left = Math.max(0, Math.min(target.left, software.getWidth() - 1));
                            int top = Math.max(0, Math.min(target.top, software.getHeight() - 1));
                            int right = Math.max(left + 1, Math.min(target.right, software.getWidth()));
                            int bottom = Math.max(top + 1, Math.min(target.bottom, software.getHeight()));
                            crop = android.graphics.Bitmap.createBitmap(software, left, top, right-left, bottom-top);
                            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                            if (!crop.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out))
                                throw new IllegalStateException("PNG compression failed");
                            lastAppResultPng = out.toByteArray();
                            appResultCaptureStatus = "{\"ok\":true,\"status\":\"image_captured\",\"width\":" +
                                    crop.getWidth() + ",\"height\":" + crop.getHeight() +
                                    ",\"bytes\":" + lastAppResultPng.length + "}";
                        } catch (Exception e) {
                            appResultCaptureStatus = "{\"ok\":false,\"status\":\"capture_error\",\"error\":\"" + esc(e.getMessage()) + "\"}";
                        } finally {
                            if (crop != null && !crop.isRecycled()) crop.recycle();
                            if (software != null && !software.isRecycled()) software.recycle();
                            if (full != null && !full.isRecycled()) full.recycle();
                            if (hardwareBuffer != null) hardwareBuffer.close();
                        }
                    }
                    @Override public void onFailure(int errorCode) {
                        appResultCaptureStatus = "{\"ok\":false,\"status\":\"screenshot_failed\",\"errorCode\":" + errorCode + "}";
                    }
                });
            } catch (Exception e) {
                appResultCaptureStatus = "{\"ok\":false,\"status\":\"screenshot_error\",\"error\":\"" + esc(e.getMessage()) + "\"}";
            }
        }, 450);
    }

    private static boolean containsClass(AccessibilityNodeInfo node, String className) {
        if (node == null) return false;
        if (className.contentEquals(node.getClassName())) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            boolean found = child != null && containsClass(child, className);
            if (child != null) child.recycle();
            if (found) return true;
        }
        return false;
    }

    private static Rect findLargestViewPagerBounds(AccessibilityNodeInfo node) {
        if (node == null) return null;
        Rect best = null;
        CharSequence cls = node.getClassName();
        if (cls != null && cls.toString().toLowerCase().contains("viewpager")) {
            Rect b = new Rect();
            node.getBoundsInScreen(b);
            if (b.width() > 120 && b.height() > 120) best = b;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            Rect candidate = child == null ? null : findLargestViewPagerBounds(child);
            if (child != null) child.recycle();
            if (candidate != null && (best == null || candidate.width() * candidate.height() > best.width() * best.height()))
                best = candidate;
        }
        return best;
    }

    public static String appResultImageStatus() { return appResultCaptureStatus; }
    public static byte[] appResultImagePng() {
        byte[] data = lastAppResultPng;
        return data == null ? null : data.clone();
    }

    private AccessibilityNodeInfo findPostShareAction(AccessibilityNodeInfo root) {
        if (root == null) return null;
        Rect rb = new Rect();
        root.getBoundsInScreen(rb);
        int w = rb.width(), h = rb.height();
        if (w <= 0 || h <= 0) return null;
        AccessibilityNodeInfo best = null;
        double bestScore = Double.MAX_VALUE;
        java.util.ArrayDeque<AccessibilityNodeInfo> stack = new java.util.ArrayDeque<>();
        stack.push(AccessibilityNodeInfo.obtain(root));
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.pop();
            Rect b = new Rect();
            node.getBoundsInScreen(b);
            float cx = (b.centerX() - rb.left) / (float) w;
            float cy = (b.centerY() - rb.top) / (float) h;
            if (node.isClickable() && b.width() >= 35 && b.width() <= 150
                    && b.height() >= 35 && b.height() <= 150
                    && cx >= 0.035f && cx <= 0.24f && cy >= 0.63f && cy <= 0.78f) {
                double score = Math.abs(cx - 0.12) + Math.abs(cy - 0.70);
                if (score < bestScore) {
                    if (best != null) best.recycle();
                    best = AccessibilityNodeInfo.obtain(node);
                    bestScore = score;
                }
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.push(child);
            }
            node.recycle();
        }
        return best;
    }

    private boolean tapLargestFeedImage(AccessibilityNodeInfo root) {
        if (root == null) return false;
        Rect rootBounds = new Rect();
        root.getBoundsInScreen(rootBounds);
        int screenW = rootBounds.width();
        int screenH = rootBounds.height();
        if (screenW <= 0 || screenH <= 0) return false;
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        java.util.ArrayDeque<AccessibilityNodeInfo> stack = new java.util.ArrayDeque<>();
        stack.push(AccessibilityNodeInfo.obtain(root));
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.pop();
            Rect b = new Rect();
            node.getBoundsInScreen(b);
            CharSequence cls = node.getClassName();
            boolean imageView = cls != null && "android.widget.ImageView".contentEquals(cls);
            long area = (long) b.width() * (long) b.height();
            float cx = (b.centerX() - rootBounds.left) / (float) screenW;
            float cy = (b.centerY() - rootBounds.top) / (float) screenH;
            if (imageView && area > 200000L && b.width() > screenW * 0.70f
                    && b.height() > screenH * 0.35f && cx > 0.35f && cx < 0.65f
                    && cy > 0.20f && cy < 0.80f && area > bestArea) {
                bestArea = area;
                if (best != null) best.recycle();
                best = AccessibilityNodeInfo.obtain(node);
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.push(child);
            }
            node.recycle();
        }
        if (best == null) return false;
        Rect image = new Rect();
        best.getBoundsInScreen(image);
        best.recycle();
        float x = image.centerX();
        float y = image.centerY();
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 70))
                .build();
        return dispatchGesture(gesture, null, null);
    }

    private boolean clickAstraShareTarget(AccessibilityNodeInfo root) {
        if (root == null) return false;
        java.util.ArrayDeque<AccessibilityNodeInfo> stack = new java.util.ArrayDeque<>();
        stack.push(AccessibilityNodeInfo.obtain(root));
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.pop();
            CharSequence text = node.getText();
            CharSequence desc = node.getContentDescription();
            String t = text == null ? "" : text.toString().trim();
            String d = desc == null ? "" : desc.toString().trim();
            boolean match = "ASTRA".equalsIgnoreCase(t) || "ASTRA".equalsIgnoreCase(d)
                    || t.matches("(?i)^ASTRA(?:\\s*[·•|].*)?$")
                    || d.matches("(?i)^ASTRA(?:\\s*[·•|].*)?$");
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            if (match && node.isVisibleToUser() && !bounds.isEmpty()
                    && bounds.width() > 12 && bounds.height() > 12) {
                AccessibilityNodeInfo target = AccessibilityNodeInfo.obtain(node);
                for (int depth = 0; depth < 8 && target != null && !target.isClickable(); depth++) {
                    AccessibilityNodeInfo parent = target.getParent();
                    target.recycle();
                    target = parent;
                }
                boolean clicked = target != null && target.isClickable()
                        && target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                if (target != null) target.recycle();
                if (!clicked) {
                    Path path = new Path();
                    path.moveTo(bounds.centerX(), bounds.centerY());
                    GestureDescription gesture = new GestureDescription.Builder()
                            .addStroke(new GestureDescription.StrokeDescription(path, 0, 90))
                            .build();
                    clicked = dispatchGesture(gesture, null, null);
                }
                while (!stack.isEmpty()) stack.pop().recycle();
                node.recycle();
                return clicked;
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.push(child);
            }
            node.recycle();
        }
        return false;
    }

    // Match the actual visible button label; never bubble a tap to a nearby parent/container.
    private static AccessibilityNodeInfo findExactClickableText(AccessibilityNodeInfo root, String label) {
        if (root == null || label == null) return null;
        java.util.ArrayDeque<AccessibilityNodeInfo> stack = new java.util.ArrayDeque<>();
        stack.push(AccessibilityNodeInfo.obtain(root));
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.pop();
            CharSequence value = node.getText();
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            CharSequence description = node.getContentDescription();
            boolean labelMatch = (value != null && label.contentEquals(value.toString().trim()))
                    || (description != null && label.contentEquals(description.toString().trim()));
            if (node.isVisibleToUser() && labelMatch
                    && !bounds.isEmpty() && bounds.width() > 20 && bounds.height() > 20) {
                AccessibilityNodeInfo target = AccessibilityNodeInfo.obtain(node);
                for (int depth = 0; depth < 4 && target != null && !target.isClickable(); depth++) {
                    AccessibilityNodeInfo parent = target.getParent();
                    target.recycle();
                    target = parent;
                }
                if (target != null && target.isClickable()) {
                    while (!stack.isEmpty()) stack.pop().recycle();
                    node.recycle();
                    return target;
                }
                if (target != null) target.recycle();
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.push(child);
            }
            node.recycle();
        }
        return null;
    }

    private void processPendingAction(AccessibilityNodeInfo root, String pkg) {
        PendingType pending = pendingType;
        if (pending == null) return;
        long waitMs = pending.nextActionAt - System.currentTimeMillis();
        if (waitMs > 0L) {
            if (!pending.resumeScheduled) {
                pending.resumeScheduled = true;
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    pending.resumeScheduled = false;
                    if (pendingType != pending || instance == null) return;
                    if (pending.stage == 6) {
                        java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows = instance.getWindows();
                        for (android.view.accessibility.AccessibilityWindowInfo window : windows) {
                            AccessibilityNodeInfo current = window.getRoot();
                            if (current != null) {
                                instance.processPendingAction(current, String.valueOf(current.getPackageName()));
                                current.recycle();
                            }
                            window.recycle();
                            if (pendingType == null) break;
                        }
                    } else {
                        AccessibilityNodeInfo current = instance.getRootInActiveWindow();
                        if (current != null) {
                            instance.processPendingAction(current, String.valueOf(current.getPackageName()));
                            current.recycle();
                        }
                    }
                }, waitMs);
            }
            return;
        }
        try {
            // Android's share sheet belongs to the system package, not Shedevrum.
            // Handle it before enforcing the target-app package scope.
            if (pending.stage == 6) {
                // Prefer the explicit ASTRA receiver in Android's share sheet.
                // Match only the exact app label; never tap an arbitrary suggested target.
                if (clickAstraShareTarget(root)) {
                    pending.stage = 7;
                    pendingType = null;
                    lastQueuedActionResult = "{\"ok\":true,\"status\":\"astra_share_target_selected\"}";
                    return;
                }
                String chooserPackage = String.valueOf(root.getPackageName());
                boolean knownSystemChooser = chooserPackage.contains("intentresolver")
                        || chooserPackage.contains("permissioncontroller");
                if (knownSystemChooser) {
                    AccessibilityNodeInfo more = findExactClickableText(root, "Ещё");
                    if (more == null) more = findExactClickableText(root, "More");
                    if (more != null) {
                        boolean expanded = clickNode(more);
                        more.recycle();
                        if (expanded) {
                            pending.nextActionAt = System.currentTimeMillis() + 900L;
                            lastQueuedActionResult = "{\"ok\":true,\"status\":\"share_targets_expanded_rescanning_astra\"}";
                            return;
                        }
                    }
                }
                // Safe fallback: copy the post URL, then validate it before downloading.
                AccessibilityNodeInfo copy = findInPackage(root, "Копировать URL", false);
                if (copy == null) copy = findInPackage(root, "Копировать ссылку", false);
                if (copy != null) {
                    boolean clicked = clickNode(copy);
                    copy.recycle();
                    if (clicked) {
                        pending.stage = 7;
                        lastQueuedActionResult = "{\"ok\":true,\"status\":\"copy_clicked_waiting_clipboard\"}";
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                                () -> readCopiedShedevrumUrl(pending, 0), 700);
                    }
                } else {
                    lastQueuedActionResult = "{\"ok\":true,\"status\":\"waiting_for_astra_share_target_or_copy_url\"}";
                }
                return;
            }
            if (pending.stage == 7) return;
            if (!pending.packageName.equals(pkg)) return;
            if (pending.stage == 0) {
                boolean clicked = tapFeedCreateButton(root);
                if (clicked) {
                    pending.stage = 1;
                        pending.nextActionAt = System.currentTimeMillis() + 2300L;
                    lastQueuedActionResult = "{\"ok\":true,\"status\":\"opening_create_menu\"}";
                } else {
                    lastQueuedActionResult = "{\"ok\":false,\"status\":\"plus_button_not_found\"}";
                }
                return;
            }
            if (pending.stage == 1) {
                AccessibilityNodeInfo mode = findInPackage(root, "Изображение", false);
                if (mode != null) {
                    boolean clicked = clickNode(mode);
                    mode.recycle();
                    if (clicked) {
                        pending.stage = 2;
                        pending.nextActionAt = System.currentTimeMillis() + 2300L;
                        lastQueuedActionResult = "{\"ok\":true,\"status\":\"selecting_image_mode\"}";
                    }
                }
                return;
            }
            if (pending.stage == 2) {
                AccessibilityNodeInfo edit = findInPackage(root, pending.field, true);
                if (edit != null) {
                    Bundle args = new Bundle();
                    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pending.value);
                    boolean typed = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                    String actual = String.valueOf(edit.getText());
                    edit.recycle();
                    if (typed) {
                        pending.stage = 3;
                        pending.nextActionAt = System.currentTimeMillis() + 2300L;
                        lastQueuedActionResult = "{\"ok\":true,\"status\":\"prompt_entered_waiting_submit\",\"text\":\"" + esc(actual) + "\"}";
                    }
                }
                return;
            }
            if (pending.stage == 3) {
                AccessibilityNodeInfo submit = findInPackage(root, "Создать", false);
                if (submit != null) {
                    boolean clicked = clickNode(submit);
                    submit.recycle();
                    if (clicked) {
                        pending.stage = 4;
                        pending.nextActionAt = System.currentTimeMillis() + 2300L;
                        lastQueuedActionResult = "{\"ok\":true,\"status\":\"generation_submitted_waiting_done\",\"package\":\"" + esc(pkg) + "\"}";
                    }
                }
                return;
            }
            if (pending.stage == 4) {
                AccessibilityNodeInfo done = findExactClickableText(root, "Готово");
                if (done != null) {
                    boolean clicked = done.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    done.recycle();
                    if (clicked) {
                        pending.stage = 5;
                        pending.nextActionAt = System.currentTimeMillis() + 2300L;
                        lastQueuedActionResult = "{\"ok\":true,\"status\":\"result_done_opening_share\",\"package\":\"" + esc(pkg) + "\"}";
                    } else {
                        lastQueuedActionResult = "{\"ok\":false,\"status\":\"done_button_click_failed\"}";
                    }
                }
                return;
            }
            if (pending.stage == 5) {
                if (!"com.yandex.shedevrus".equals(pkg)) return;
                AccessibilityNodeInfo share = findPostShareAction(root);
                if (share != null) {
                    boolean clicked = clickNode(share);
                    share.recycle();
                    if (clicked) {
                        pending.stage = 6;
                        pending.nextActionAt = System.currentTimeMillis() + 2300L;
                        lastQueuedActionResult = "{\"ok\":true,\"status\":\"share_sheet_opening_copy_url_next\"}";
                    } else {
                        lastQueuedActionResult = "{\"ok\":false,\"status\":\"share_button_click_failed\"}";
                    }
                } else {
                    lastQueuedActionResult = "{\"ok\":false,\"status\":\"post_share_button_not_found_waiting\"}";
                }
            }
        } catch (Exception e) {
            lastQueuedActionResult = "{\"ok\":false,\"status\":\"action_error\",\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private void readCopiedShedevrumUrl(PendingType pending, int attempt) {
        if (pendingType != pending) return;
        try {
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            String copied = "";
            if (clipboard != null && clipboard.hasPrimaryClip()) {
                android.content.ClipData clip = clipboard.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence value = clip.getItemAt(0).coerceToText(this);
                    if (value != null) copied = value.toString().trim();
                }
            }
            android.net.Uri uri = android.net.Uri.parse(copied);
            String host = uri.getHost();
            if (copied.startsWith("https://") && host != null
                    && ("shedevrum.ai".equalsIgnoreCase(host) || "www.shedevrum.ai".equalsIgnoreCase(host))
                    && uri.getPath() != null && uri.getPath().startsWith("/post/")) {
                // Queue into the existing chat handoff before requesting foreground return.
                ChatActivity.onShedevrumUrlCopied(getApplicationContext(), copied);
                ShedevrumResultDownloader.downloadAndDeliver(getApplicationContext(), copied);
                android.content.Intent chatIntent = new android.content.Intent(
                        AstraAccessibilityService.this, ChatActivity.class);
                chatIntent.setAction(android.content.Intent.ACTION_MAIN);
                chatIntent.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
                chatIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
                try {
                    startActivity(chatIntent);
                    lastQueuedActionResult = "{\"ok\":true,\"status\":\"url_queued_download_started_chat_return_requested\",\"url\":\"" + esc(copied) + "\"}";
                } catch (Exception launchError) {
                    lastQueuedActionResult = "{\"ok\":false,\"status\":\"url_queued_chat_return_blocked\",\"error\":\"" + esc(launchError.getMessage()) + "\"}";
                }
                pendingType = null;
                return;
            }
            if (attempt < 11) {
                lastQueuedActionResult = "{\"ok\":true,\"status\":\"waiting_for_clipboard_url\",\"attempt\":" + (attempt + 1) + "}";
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        () -> readCopiedShedevrumUrl(pending, attempt + 1), 650);
            } else {
                lastQueuedActionResult = "{\"ok\":false,\"status\":\"clipboard_url_not_found\",\"hint\":\"Не удалось получить ссылку Shedevrum из буфера обмена\"}";
                pendingType = null;
            }
        } catch (Exception e) {
            lastQueuedActionResult = "{\"ok\":false,\"status\":\"clipboard_read_error\",\"error\":\"" + esc(e.getMessage()) + "\"}";
            pendingType = null;
        }
    }

    public static void reportShareReceived(boolean hasText) {
        lastQueuedActionResult = "{\"ok\":true,\"status\":\"action_send_received_by_chat\",\"has_text\":" + hasText + "}";
    }

    public static String queuedActionStatus() { return lastQueuedActionResult; }

    public static String dumpForPackage(String packageName) {
        if (packageName == null || packageName.trim().isEmpty())
            return "{\"ok\":false,\"error\":\"package is required\"}";
        AccessibilityNodeInfo r = rootForPackage(packageName);
        if (r != null) {
            StringBuilder out = new StringBuilder();
            append(r, out, 0);
            r.recycle();
            return "{\"ok\":true,\"source\":\"live_window\",\"package\":\"" +
                    esc(packageName) + "\",\"tree\":" + out + "}";
        }
        String cached = EVENT_SNAPSHOTS.get(packageName);
        if (cached != null) {
            Long capturedAt = SNAPSHOT_TIMES.get(packageName);
            return "{\"ok\":true,\"source\":\"event_snapshot\",\"cached\":true,\"capturedAt\":" +
                    (capturedAt == null ? 0 : capturedAt) + ",\"package\":\"" +
                    esc(packageName) + "\",\"tree\":" + cached + "}";
        }
        return "{\"ok\":false,\"error\":\"no live window or event snapshot for requested package\",\"package\":\"" +
                esc(packageName) + "\",\"hint\":\"Open the target app, wait for its UI to load, then return to ASTRA and retry.\"}";
    }

    // Generic package-scoped actions. Cached snapshots are intentionally read-only.
    private static AccessibilityNodeInfo findInPackage(AccessibilityNodeInfo n, String q, boolean editableOnly) {
        if (n == null) return null;
        String query = q == null ? "" : q.trim().toLowerCase();
        String text = n.getText() == null ? "" : n.getText().toString().toLowerCase();
        String desc = n.getContentDescription() == null ? "" : n.getContentDescription().toString().toLowerCase();
        String hint = n.getHintText() == null ? "" : n.getHintText().toString().toLowerCase();
        String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName().toLowerCase();
        boolean matches = query.isEmpty() || text.contains(query) || desc.contains(query) || hint.contains(query) || id.contains(query);
        if (matches && (!editableOnly || n.isEditable())) return AccessibilityNodeInfo.obtain(n);
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo child = n.getChild(i);
            AccessibilityNodeInfo hit = child == null ? null : findInPackage(child, query, editableOnly);
            if (child != null) child.recycle();
            if (hit != null) return hit;
        }
        return null;
    }

    public static String findInfoForPackage(String packageName, String query) {
        AccessibilityNodeInfo root = rootForPackage(packageName);
        if (root == null) return "{\"ok\":false,\"error\":\"target app has no live window\",\"readOnlySnapshotAvailable\":"
                + (EVENT_SNAPSHOTS.containsKey(packageName) ? "true" : "false") + "}";
        AccessibilityNodeInfo node = findInPackage(root, query, false);
        root.recycle();
        if (node == null) return "{\"ok\":true,\"found\":false}";
        Rect b = new Rect(); node.getBoundsInScreen(b);
        String result = "{\"ok\":true,\"found\":true,\"text\":\"" + esc(node.getText())
                + "\",\"description\":\"" + esc(node.getContentDescription())
                + "\",\"hint\":\"" + esc(node.getHintText())
                + "\",\"id\":\"" + esc(node.getViewIdResourceName())
                + "\",\"class\":\"" + esc(node.getClassName())
                + "\",\"editable\":" + node.isEditable() + ",\"clickable\":" + node.isClickable()
                + ",\"bounds\":\"" + esc(b.toShortString()) + "\"}";
        node.recycle();
        return result;
    }

    public static String typeInfoForPackage(String packageName, String field, String value) {
        AccessibilityNodeInfo root = rootForPackage(packageName);
        if (root == null) return "{\"ok\":false,\"error\":\"target app has no live window\"}";
        AccessibilityNodeInfo node = findInPackage(root, field, true);
        root.recycle();
        if (node == null) return "{\"ok\":true,\"found\":false,\"typed\":false}";
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value == null ? "" : value);
        boolean typed = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        String result = "{\"ok\":true,\"found\":true,\"typed\":" + typed
                + ",\"class\":\"" + esc(node.getClassName()) + "\",\"text\":\"" + esc(node.getText()) + "\"}";
        node.recycle();
        return result;
    }

    public static String clickInfoForPackage(String packageName, String query) {
        AccessibilityNodeInfo root = rootForPackage(packageName);
        if (root == null) return "{\"ok\":false,\"error\":\"target app has no live window\"}";
        AccessibilityNodeInfo node = findInPackage(root, query, false);
        root.recycle();
        if (node == null) return "{\"ok\":true,\"found\":false,\"clicked\":false}";
        boolean clicked = clickNode(node);
        String result = "{\"ok\":true,\"found\":true,\"clicked\":" + clicked
                + ",\"text\":\"" + esc(node.getText()) + "\",\"class\":\"" + esc(node.getClassName()) + "\"}";
        node.recycle();
        return result;
    }

    public static String dump() {
        AccessibilityNodeInfo r = root();
        if (r == null) return "{\"error\":\"accessibility service is not connected or no active window\"}";
        StringBuilder out = new StringBuilder();
        append(r, out, 0);
        r.recycle();
        return out.toString();
    }

    private static void append(AccessibilityNodeInfo n, StringBuilder out, int depth) {
        if (n == null) return;
        indent(out, depth);
        out.append("{\"class\":\"").append(esc(n.getClassName())).append("\",\"text\":\"")
           .append(esc(n.getText())).append("\",\"desc\":\"").append(esc(n.getContentDescription()))
           .append("\",\"hint\":\"").append(esc(n.getHintText())).append("\",\"id\":\"")
           .append(esc(n.getViewIdResourceName())).append("\",\"editable\":").append(n.isEditable())
           .append(",\"clickable\":").append(n.isClickable()).append(",\"bounds\":\"");
        Rect b = new Rect(); n.getBoundsInScreen(b);
        out.append(esc(b.toShortString())).append("\",\"children\":[\n");
        for (int i = 0; i < n.getChildCount(); i++) {
            if (i > 0) out.append(",\n");
            AccessibilityNodeInfo c = n.getChild(i);
            append(c, out, depth + 1);
            if (c != null) c.recycle();
        }
        out.append("]}");
    }

    private static void indent(StringBuilder s, int n) { for (int i=0;i<n;i++) s.append("  "); }

    private static String esc(Object o) {
        if (o == null) return "";
        String value = String.valueOf(o);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == 92) out.append((char)92).append((char)92);
            else if (ch == 34) out.append((char)92).append((char)34);
            else if (ch == 10) out.append((char)92).append('n');
            else if (ch == 13) out.append((char)92).append('r');
            else out.append(ch);
        }
        return out.toString();
    }

    public static String findInfo(String query) {
        AccessibilityNodeInfo r = root();
        if (r == null) return "{\"ok\":false,\"error\":\"accessibility service is not connected\"}";
        AccessibilityNodeInfo n = find(r, query == null ? "" : query.toLowerCase());
        if (n == null) {
            r.recycle();
            return "{\"ok\":false,\"found\":false}";
        }
        Rect b = new Rect(); n.getBoundsInScreen(b);
        String result = "{\"ok\":true,\"found\":true"
                + ",\"text\":\"" + esc(n.getText()) + "\""
                + ",\"description\":\"" + esc(n.getContentDescription()) + "\""
                + ",\"hint\":\"" + esc(n.getHintText()) + "\""
                + ",\"id\":\"" + esc(n.getViewIdResourceName()) + "\""
                + ",\"class\":\"" + esc(n.getClassName()) + "\""
                + ",\"editable\":" + n.isEditable()
                + ",\"clickable\":" + n.isClickable()
                + ",\"bounds\":\"" + esc(b.toShortString()) + "\"}";
        n.recycle(); r.recycle(); return result;
    }

    public static String clickInfo(String query) {
        AccessibilityNodeInfo r = root();
        if (r == null) return "{\"ok\":false,\"error\":\"accessibility service is not connected\"}";
        AccessibilityNodeInfo n = find(r, query == null ? "" : query.toLowerCase());
        if (n == null) {
            r.recycle(); return "{\"ok\":false,\"found\":false,\"clicked\":false}";
        }
        boolean clicked = clickNode(n);
        String result = "{\"ok\":true,\"found\":true,\"clicked\":" + clicked
                + ",\"text\":\"" + esc(n.getText()) + "\""
                + ",\"description\":\"" + esc(n.getContentDescription()) + "\""
                + ",\"class\":\"" + esc(n.getClassName()) + "\"}";
        n.recycle(); r.recycle(); return result;
    }

    private static boolean clickNode(AccessibilityNodeInfo n) {
        if (n == null) return false;
        if (n.isClickable() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        AccessibilityNodeInfo p = n.getParent();
        if (p != null) {
            boolean ok = clickNode(p);
            p.recycle();
            if (ok) return true;
        }
        return n.performAction(AccessibilityNodeInfo.ACTION_FOCUS) &&
               n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    public static String typeInfo(String field, String value) {
        AccessibilityNodeInfo r = root();
        if (r == null) return "{\"ok\":false,\"error\":\"accessibility service is not connected\"}";
        AccessibilityNodeInfo n = findEditable(r, field == null ? "" : field.toLowerCase());
        if (n == null) {
            r.recycle(); return "{\"ok\":false,\"found\":false,\"typed\":false}";
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value == null ? "" : value);
        boolean typed = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        String result = "{\"ok\":true,\"found\":true,\"typed\":" + typed
                + ",\"text\":\"" + esc(n.getText()) + "\",\"hint\":\"" + esc(n.getHintText())
                + "\",\"class\":\"" + esc(n.getClassName()) + "\"}";
        n.recycle(); r.recycle(); return result;
    }

    public static boolean type(String field, String value) {
        AccessibilityNodeInfo r = root();
        if (r == null) return false;
        AccessibilityNodeInfo n = findEditable(r, field == null ? "" : field.toLowerCase());
        boolean ok = false;
        if (n != null) {
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value == null ? "" : value);
            ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            n.recycle();
        }
        r.recycle(); return ok;
    }

    public static boolean tap(float x, float y) {
        if (instance == null) return false;
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build();
        return instance.dispatchGesture(gesture, null, null);
    }

    public static boolean swipe(float x1, float y1, float x2, float y2, long duration) {
        if (instance == null) return false;
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, Math.max(80, duration)))
                .build();
        return instance.dispatchGesture(gesture, null, null);
    }

    public static String scroll(String direction) {
        AccessibilityNodeInfo r = root();
        if (r == null) return "{\"ok\":false,\"error\":\"accessibility service is not connected\"}";
        int action;
        String d = direction == null ? "down" : direction.toLowerCase();
        if ("up".equals(d)) action = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        else action = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        boolean ok = r.performAction(action);
        r.recycle();
        return "{\"ok\":true,\"scrolled\":" + ok + ",\"direction\":\"" + esc(d) + "\"}";
    }

    public static boolean globalBack() {
        return instance != null && instance.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
    }

    public static boolean globalHome() {
        return instance != null && instance.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
    }

    public static String focusInfo(String query) {
        AccessibilityNodeInfo r = root();
        if (r == null) {
            return "{\"ok\":false,\"error\":\"accessibility service is not connected\"}";
        }

        AccessibilityNodeInfo n = findFocusable(
                r,
                query == null ? "" : query.toLowerCase()
        );

        if (n == null) {
            r.recycle();
            return "{\"ok\":false,\"found\":false,\"focused\":false}";
        }

        boolean focused =
                n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);

        Rect b = new Rect();
        n.getBoundsInScreen(b);

        String result =
                "{\"ok\":true,\"found\":true,\"focused\":" + focused
                + ",\"text\":\"" + esc(n.getText())
                + "\",\"hint\":\"" + esc(n.getHintText())
                + "\",\"description\":\"" + esc(n.getContentDescription())
                + "\",\"editable\":" + n.isEditable()
                + ",\"bounds\":\"" + esc(b.toShortString()) + "\"}";

        n.recycle();
        r.recycle();
        return result;
    }

    private static AccessibilityNodeInfo findFocusable(
            AccessibilityNodeInfo n, String q) {

        if (n == null) return null;

        String query = q == null ? "" : q.toLowerCase();

        String text = n.getText() == null
                ? "" : n.getText().toString().toLowerCase();

        String desc = n.getContentDescription() == null
                ? "" : n.getContentDescription().toString().toLowerCase();

        String hint = n.getHintText() == null
                ? "" : n.getHintText().toString().toLowerCase();

        String id = n.getViewIdResourceName() == null
                ? "" : n.getViewIdResourceName().toLowerCase();

        boolean matches =
                query.isEmpty()
                || text.contains(query)
                || desc.contains(query)
                || hint.contains(query)
                || id.contains(query);

        // For browser input, prefer the actual editable field.
        if (matches && n.isEditable()) {
            return n;
        }

        // Search children first so a clickable parent does not hide
        // the actual editable field inside it.
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);

            AccessibilityNodeInfo hit =
                    c == null ? null : findFocusable(c, query);

            if (hit != null) {
                if (c != hit && c != null) c.recycle();
                return hit;
            }

            if (c != null) c.recycle();
        }

        // Only after editable descendants were checked, accept
        // a normal focusable/clickable matching node.
        if (matches && (n.isFocusable() || n.isClickable())) {
            return n;
        }

        return null;
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo n, String q) {
        if (n == null) return null;
        String query = q == null ? "" : q.toLowerCase();
        String text = n.getText() == null ? "" : n.getText().toString().toLowerCase();
        String desc = n.getContentDescription() == null ? "" : n.getContentDescription().toString().toLowerCase();
        String hint = n.getHintText() == null ? "" : n.getHintText().toString().toLowerCase();
        String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName().toLowerCase();
        if (text.equals(query) || desc.equals(query) || hint.equals(query) || id.equals(query)) return n;

        AccessibilityNodeInfo clickableMatch = null;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            AccessibilityNodeInfo hit = c == null ? null : find(c, query);
            if (hit != null) {
                if (hit.isClickable() || hit.isFocusable()) {
                    if (clickableMatch != null && clickableMatch != hit) clickableMatch.recycle();
                    clickableMatch = hit;
                    if (c != hit) c.recycle();
                    continue;
                }
                if (clickableMatch == null) clickableMatch = hit;
                else if (c != hit) hit.recycle();
                if (c != hit) c.recycle();
                continue;
            }
            if (c != null) c.recycle();
        }
        return clickableMatch;
    }

    private static AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, String q) {
        if (n.isEditable() && (q.isEmpty() || has(n.getText(),q) || has(n.getHintText(),q) ||
                has(n.getContentDescription(),q) || has(n.getViewIdResourceName(),q))) return n;
        for (int i=0;i<n.getChildCount();i++) {
            AccessibilityNodeInfo c=n.getChild(i);
            AccessibilityNodeInfo hit=c==null?null:findEditable(c,q);
            if(hit!=null){ if(c!=hit)c.recycle(); return hit; }
            if(c!=null)c.recycle();
        }
        return null;
    }

    public static String serviceInfo() {
        if (instance == null) return "{\"error\":\"accessibility service is not connected\"}";
        android.accessibilityservice.AccessibilityServiceInfo info = instance.getServiceInfo();
        if (info == null) return "{\"error\":\"service info is null\"}";
        return "{\"flags\":" + info.flags + ",\"eventTypes\":" + info.eventTypes +
                ",\"feedbackType\":" + info.feedbackType + ",\"notificationTimeout\":" + info.notificationTimeout + "}";
    }

    public static String eventDiagnostics(String packageName) {
        String target = packageName == null || packageName.trim().isEmpty()
                ? "com.yandex.shedevrus" : packageName.trim();
        if (instance == null) return "{\"ok\":false,\"serviceConnected\":false,\"error\":\"accessibility service is not connected\"}";
        long now = System.currentTimeMillis();
        String foregroundPackage = "";
        StringBuilder windowsJson = new StringBuilder("[");
        java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows = instance.getWindows();
        for (int i = 0; i < windows.size(); i++) {
            android.view.accessibility.AccessibilityWindowInfo w = windows.get(i);
            AccessibilityNodeInfo root = w.getRoot();
            String pkg = "";
            String cls = "";
            if (root != null) {
                pkg = String.valueOf(root.getPackageName());
                cls = String.valueOf(root.getClassName());
                root.recycle();
            }
            if ((w.isActive() || w.isFocused()) && !pkg.isEmpty()) foregroundPackage = pkg;
            if (i > 0) windowsJson.append(",");
            windowsJson.append("{\"id\":").append(w.getId())
                    .append(",\"type\":").append(w.getType())
                    .append(",\"active\":").append(w.isActive())
                    .append(",\"focused\":").append(w.isFocused())
                    .append(",\"package\":\"").append(esc(pkg))
                    .append("\",\"class\":\"").append(esc(cls)).append("\"}");
            w.recycle();
        }
        windowsJson.append("]");
        Long capturedAt = SNAPSHOT_TIMES.get(target);
        boolean snapshotAvailable = EVENT_SNAPSHOTS.containsKey(target);
        long ageMs = capturedAt == null ? -1L : Math.max(0L, now - capturedAt);
        Integer targetType = TARGET_EVENT_TYPES.get(target);
        Long targetEventTime = TARGET_EVENT_TIMES.get(target);
        Long targetReceivedAt = TARGET_EVENT_RECEIVED_AT.get(target);
        Integer targetCount = TARGET_EVENT_COUNTS.get(target);
        String targetClass = TARGET_EVENT_CLASSES.get(target);
        StringBuilder out = new StringBuilder("{");
        out.append("\"ok\":true,\"serviceConnected\":true")
                .append(",\"targetPackage\":\"").append(esc(target)).append("\"")
                .append(",\"foregroundPackage\":\"").append(esc(foregroundPackage)).append("\"")
                .append(",\"lastObservedEvent\":{\"package\":\"").append(esc(lastObservedEventPackage))
                .append("\",\"type\":").append(lastObservedEventType)
                .append(",\"receivedAt\":").append(lastObservedEventReceivedAt).append("}")
                .append(",\"targetEvent\":{\"seen\":").append(targetType != null)
                .append(",\"type\":").append(targetType == null ? 0 : targetType)
                .append(",\"typeName\":\"").append(esc(accessibilityEventTypeName(targetType == null ? 0 : targetType)))
                .append("\",\"eventTime\":").append(targetEventTime == null ? 0L : targetEventTime)
                .append(",\"receivedAt\":").append(targetReceivedAt == null ? 0L : targetReceivedAt)
                .append(",\"count\":").append(targetCount == null ? 0 : targetCount)
                .append(",\"class\":\"").append(esc(targetClass)).append("\"}")
                .append(",\"snapshot\":{\"available\":").append(snapshotAvailable)
                .append(",\"source\":\"event_snapshot\"")
                .append(",\"capturedAt\":").append(capturedAt == null ? 0L : capturedAt)
                .append(",\"ageMs\":").append(ageMs)
                .append(",\"isLive\":false}")
                .append(",\"windows\":").append(windowsJson).append("}");
        return out.toString();
    }

    private static String accessibilityEventTypeName(int type) {
        switch (type) {
            case android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED: return "TYPE_VIEW_CLICKED";
            case android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED: return "TYPE_VIEW_FOCUSED";
            case android.view.accessibility.AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED: return "TYPE_VIEW_TEXT_CHANGED";
            case android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED: return "TYPE_WINDOW_STATE_CHANGED";
            case android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED: return "TYPE_WINDOW_CONTENT_CHANGED";
            case android.view.accessibility.AccessibilityEvent.TYPE_WINDOWS_CHANGED: return "TYPE_WINDOWS_CHANGED";
            case android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED: return "TYPE_VIEW_SCROLLED";
            case android.view.accessibility.AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED: return "TYPE_NOTIFICATION_STATE_CHANGED";
            default: return "TYPE_" + type;
        }
    }

    public static String windows() {
        if (instance == null) return "{\"error\":\"accessibility service is not connected\"}";
        StringBuilder out = new StringBuilder();
        out.append("{\"windows\":[");
        java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows = instance.getWindows();
        for (int i = 0; i < windows.size(); i++) {
            if (i > 0) out.append(",");
            android.view.accessibility.AccessibilityWindowInfo w = windows.get(i);
            out.append("{\"id\":").append(w.getId()).append(",\"type\":").append(w.getType())
               .append(",\"active\":").append(w.isActive()).append(",\"focused\":").append(w.isFocused()).append(",");
            AccessibilityNodeInfo root = w.getRoot();
            if (root != null) {
                out.append("\"package\":\"").append(esc(root.getPackageName())).append("\",\"class\":\"")
                   .append(esc(root.getClassName())).append("\"");
                root.recycle();
            } else out.append("\"package\":\"\",\"class\":\"\"");
            out.append("}");
            w.recycle();
        }
        out.append("]}");
        return out.toString();
    }

    private static boolean has(CharSequence s, String q) {
        return s != null && s.toString().toLowerCase().contains(q);
    }
}
