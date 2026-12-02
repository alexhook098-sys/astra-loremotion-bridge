package com.astra.redmii2v;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class NeonProbeActivity extends Activity {
    private static native String nativeNeonProbe();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(28, 36, 28, 28);
        layout.setBackgroundColor(Color.rgb(13, 17, 28));
        TextView output = new TextView(this);
        output.setTextColor(Color.WHITE);
        output.setTextSize(15);
        output.setText("NEON INT8: проверяю ядро внутри Android...");
        layout.addView(output);
        setContentView(layout);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            String report;
            try {
                System.loadLibrary("astra_probe");
                report = nativeNeonProbe();
            } catch (Throwable error) {
                report = "NEON_PROBE_ERROR: " + error.getClass().getName()
                        + ": " + String.valueOf(error.getMessage());
            }
            final String result = report;
            runOnUiThread(() -> {
                output.setText(result + "\nМожно вернуться назад в ASTRA.");
                setResult(RESULT_OK, getIntent().putExtra("neon_report", result));
            });
            executor.shutdown();
        });
    }
}
