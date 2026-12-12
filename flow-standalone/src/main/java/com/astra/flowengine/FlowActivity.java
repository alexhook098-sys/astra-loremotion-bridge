package com.astra.flowengine;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Minimal host Activity demonstrating a standalone Flow session. */
public final class FlowActivity extends Activity implements FlowHost {
    public static final String EXTRA_PROMPT = "flow_prompt";
    public static final String EXTRA_PROJECT_URL = "flow_project_url";
    private FrameLayout root;
    private FlowBrowserPanel panel;
    private TextView home;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        root = new FrameLayout(this);
        home = new TextView(this);
        home.setText("Google Flow session is retained. Tap to return to Flow.");
        home.setGravity(Gravity.CENTER);
        home.setTextSize(16);
        home.setPadding(28, 28, 28, 28);
        home.setOnClickListener(v -> onFlowLoginRequested(panel));
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        String projectUrl = getIntent().getStringExtra(EXTRA_PROJECT_URL);
        if (projectUrl != null && projectUrl.startsWith("https://")) FlowBrowserPanel.FLOW_PROJECT_URL = projectUrl;
        String prompt = getIntent().getStringExtra(EXTRA_PROMPT);
        panel = new FlowBrowserPanel(this, prompt, new FlowListener() {
            @Override public void onFlowProgress(String message) {
                runOnUiThread(() -> Toast.makeText(FlowActivity.this, message, Toast.LENGTH_SHORT).show());
            }
            @Override public void onFlowVideoReady(Uri uri) {
                runOnUiThread(() -> Toast.makeText(FlowActivity.this, "MP4 saved: " + uri, Toast.LENGTH_LONG).show());
            }
        });
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        home.setVisibility(View.GONE);
    }

    @Override public void onFlowLoginRequested(View view) {
        if (view != null) { view.setVisibility(View.VISIBLE); view.bringToFront(); }
        if (home != null) home.setVisibility(View.GONE);
    }

    @Override public void onFlowReturnRequested(View view) {
        if (view != null) view.setVisibility(View.GONE);
        if (home != null) home.setVisibility(View.VISIBLE);
        if (home != null) home.bringToFront();
    }

    @Override protected void onPause() {
        if (panel != null) panel.onHostPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (panel != null) panel.onHostResume();
    }

    @Override protected void onDestroy() {
        if (panel != null) { panel.dispose(); panel = null; }
        FlowWebViewFactory.flushSession();
        super.onDestroy();
    }
}
