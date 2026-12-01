package com.astra.redmii2v;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.tensorflow.lite.gpu.CompatibilityList;
import org.tensorflow.lite.gpu.GpuDelegate;

public final class GpuProbeActivity extends Activity {
    private static final String TAG = "ASTRA_GPU_PROBE";
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(28, 36, 28, 28);
        layout.setBackgroundColor(Color.rgb(13, 17, 28));
        TextView output = new TextView(this);
        output.setTextColor(Color.WHITE);
        output.setTextSize(15);
        output.setText("TFLite GPU: проверка в отдельном процессе…");
        layout.addView(output);
        setContentView(layout);

        new Thread(() -> {
            StringBuilder report = new StringBuilder();
            GpuDelegate delegate = null;
            try {
                report.append("=== TFLITE GPU DELEGATE PROBE ===\n");
                report.append("RUNTIME: TensorFlow Lite 2.14.0\n");
                CompatibilityList compatibility = new CompatibilityList();
                boolean supported = compatibility.isDelegateSupportedOnThisDevice();
                report.append("COMPATIBILITY_SUPPORTED: ").append(supported).append("\n");
                if (supported) {
                    GpuDelegate.Options options = compatibility.getBestOptionsForThisDevice();
                    report.append("BEST_OPTIONS: available\n");
                    delegate = new GpuDelegate(options);
                    report.append("GPU_DELEGATE_CREATE: SUCCESS\n");
                    report.append("NOTE: delegate initialized; no model or inference executed yet.\n");
                } else {
                    report.append("GPU_DELEGATE_CREATE: SKIPPED_UNSUPPORTED\n");
                    report.append("NOTE: TFLite compatibility list rejected this device.\n");
                }
            } catch (Throwable error) {
                report.append("GPU_PROBE_ERROR: ").append(error.getClass().getName())
                        .append(": ").append(String.valueOf(error.getMessage())).append("\n");
                report.append("DETAIL: ").append(android.util.Log.getStackTraceString(error));
            } finally {
                if (delegate != null) {
                    try {
                        delegate.close();
                        report.append("GPU_DELEGATE_CLOSE: SUCCESS\n");
                    } catch (Throwable closeError) {
                        report.append("GPU_DELEGATE_CLOSE_ERROR: ").append(closeError).append("\n");
                    }
                }
            }
            final String result = report.toString();
            runOnUiThread(() -> {
                output.setText(result + "\nМожно вернуться назад в ASTRA.");
                setResult(RESULT_OK, getIntent().putExtra("gpu_report", result));
            });
        }, "astra-tflite-gpu-probe").start();
    }
}
