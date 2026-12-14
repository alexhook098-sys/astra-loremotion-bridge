package com.astra.publicapp;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebView;
import android.widget.FrameLayout;

/** Dedicated second Google Flow instance with its own WebView profile. */
public final class GoogleFlowVeoActivity extends Activity {
    private GoogleFlowVeoPanel panel;
    private boolean profileReady;

    @Override
    protected void onCreate(Bundle state) {
        // This runs in :flowveo. Set the profile suffix before creating any WebView.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix("google_flow_veo");
                profileReady = true;
            } catch (IllegalStateException e) {
                Log.e("ASTRA-FLOW-VEO", "Could not initialize the isolated WebView profile", e);
                profileReady = false;
            }
        }
        super.onCreate(state);
        getWindow().setStatusBarColor(android.graphics.Color.rgb(8, 11, 24));
        getWindow().setNavigationBarColor(android.graphics.Color.rgb(8, 11, 24));

        if (!profileReady) {
            android.widget.TextView unsupported = new android.widget.TextView(this);
            unsupported.setText("Для отдельной сессии Google Flow VEO требуется Android 9 или новее. Первый Google Flow не изменён.");
            unsupported.setTextColor(android.graphics.Color.WHITE);
            unsupported.setTextSize(16f);
            unsupported.setPadding(32, 32, 32, 32);
            setContentView(unsupported);
            return;
        }

        panel = new GoogleFlowVeoPanel(this, null, null);
        setContentView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override protected void onResume() {
        super.onResume();
        if (panel != null) panel.onHostResume();
    }

    @Override protected void onPause() {
        if (panel != null) panel.onHostPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (panel != null) {
            panel.dispose();
            panel = null;
        }
        super.onDestroy();
    }
}
