package com.astra.redmii2v;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class NnapiProbeActivity extends Activity {
    private static final String LIBRARY = "astra_probe";
    private static native String nativeNnapiProbe();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(28, 36, 28, 28);
        layout.setBackgroundColor(Color.rgb(13, 17, 28));
        TextView output = new TextView(this);
        output.setTextColor(Color.WHITE);
        output.setTextSize(15);
        output.setText("NNAPI: запускаю отдельный диагностический процесс…");
        layout.addView(output);
        setContentView(layout);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            String result;
            try {
                System.loadLibrary(LIBRARY);
                result = nativeNnapiProbe();
            } catch (Throwable error) {
                result = "NNAPI_PROBE_ERROR: " + error.getClass().getName()
                        + ": " + String.valueOf(error.getMessage());
            }
            final String report = result;
            runOnUiThread(() -> {
                output.setText(report + "\\n\\nМожно вернуться назад в ASTRA.");
                setResult(RESULT_OK, getIntent().putExtra("nnapi_report", report));
            });
            executor.shutdown();
        });
    }
}
