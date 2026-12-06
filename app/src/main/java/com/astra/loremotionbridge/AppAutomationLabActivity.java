package com.astra.loremotionbridge;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.Surface;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

public class AppAutomationLabActivity extends Activity {
    private static final String TARGET_PACKAGE = "com.yandex.shedevrus";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TextView report = new TextView(this);
        report.setTextSize(15);
        report.setTextIsSelectable(true);
        report.setPadding(32, 32, 32, 32);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(report, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        StringBuilder out = new StringBuilder();
        out.append("ASTRA LAB — NATIVE APP DISPLAY PROBE\n");
        out.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        out.append("Device: ").append(Build.MANUFACTURER).append(" ")
                .append(Build.MODEL).append("\n\n");

        boolean feature = getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS);
        out.append("FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS: ")
                .append(feature ? "YES" : "NO").append("\n");

        Intent targetIntent = getPackageManager().getLaunchIntentForPackage(TARGET_PACKAGE);
        out.append("Shedevrum package: ").append(TARGET_PACKAGE).append("\n");
        out.append("Installed/launch intent: ").append(targetIntent != null ? "FOUND" : "NOT FOUND").append("\n\n");

        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        Display[] displays = dm.getDisplays();
        out.append("SYSTEM DISPLAYS: ").append(displays.length).append("\n");
        for (Display display : displays) {
            appendDisplay(out, display, targetIntent);
        }

        out.append("\nPRIVATE VIRTUAL DISPLAY TEST\n");
        SurfaceTexture texture = null;
        Surface surface = null;
        VirtualDisplay virtualDisplay = null;
        try {
            texture = new SurfaceTexture(0);
            texture.setDefaultBufferSize(1, 1);
            surface = new Surface(texture);
            virtualDisplay = dm.createVirtualDisplay(
                    "ASTRA_LAB_PRIVATE_PROBE",
                    1, 1, getResources().getDisplayMetrics().densityDpi,
                    surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            if (virtualDisplay == null) {
                out.append("Creation: FAILED (createVirtualDisplay returned null)\n");
            } else {
                Display vd = virtualDisplay.getDisplay();
                out.append("Creation: OK, displayId=").append(vd.getDisplayId()).append("\n");
                if (Build.VERSION.SDK_INT >= 29 && targetIntent != null) {
                    boolean allowed = ((ActivityManager) getSystemService(Context.ACTIVITY_SERVICE)).isActivityStartAllowedOnDisplay(
                            this, vd.getDisplayId(), targetIntent);
                    out.append("Shedevrum launch allowed: ").append(allowed ? "YES" : "NO").append("\n");
                } else {
                    out.append("Launch permission check: unavailable (API < 29 or app missing)\n");
                }
            }
        } catch (Throwable t) {
            out.append("Creation/check error: ").append(t.getClass().getSimpleName())
                    .append(": ").append(t.getMessage()).append("\n");
        } finally {
            if (virtualDisplay != null) virtualDisplay.release();
            if (surface != null) surface.release();
            if (texture != null) texture.release();
        }

        out.append("\nIMPORTANT: No third-party app was launched. This screen only queried Android policy.");
        report.setText(out.toString());
    }

    private void appendDisplay(StringBuilder out, Display display, Intent targetIntent) {
        out.append("\nDisplay id=").append(display.getDisplayId())
                .append(", name=").append(display.getName())
                .append(", flags=0x").append(Integer.toHexString(display.getFlags()))
                .append(", state=").append(display.getState()).append("\n");
        if (Build.VERSION.SDK_INT >= 29 && targetIntent != null) {
            try {
                boolean allowed = ((ActivityManager) getSystemService(Context.ACTIVITY_SERVICE)).isActivityStartAllowedOnDisplay(
                        this, display.getDisplayId(), targetIntent);
                out.append("  Shedevrum launch allowed: ").append(allowed ? "YES" : "NO").append("\n");
            } catch (Throwable t) {
                out.append("  Permission check error: ")
                        .append(t.getClass().getSimpleName()).append("\n");
            }
        }
    }
}
