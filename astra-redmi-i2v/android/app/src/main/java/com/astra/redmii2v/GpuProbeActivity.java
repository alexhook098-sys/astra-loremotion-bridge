package com.astra.redmii2v;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.util.Base64;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.gpu.CompatibilityList;
import org.tensorflow.lite.gpu.GpuDelegate;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

public final class GpuProbeActivity extends Activity {
    private static final int REPEATS = 12;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(28, 36, 28, 28);
        layout.setBackgroundColor(Color.rgb(13, 17, 28));
        TextView output = new TextView(this);
        output.setTextColor(Color.WHITE);
        output.setTextSize(15);
        output.setText("TFLite GPU: выполняю тестовую модель в отдельном процессе…");
        layout.addView(output);
        setContentView(layout);

        new Thread(() -> {
            String report = runInferenceProbe();
            runOnUiThread(() -> {
                output.setText(report + "\nМожно вернуться назад в ASTRA.");
                setResult(RESULT_OK, getIntent().putExtra("gpu_report", report));
            });
        }, "astra-tflite-gpu-inference").start();
    }

    private String runInferenceProbe() {
        StringBuilder out = new StringBuilder();
        GpuDelegate delegate = null;
        Interpreter cpu = null;
        Interpreter gpu = null;
        try {
            out.append("=== TFLITE GPU REAL INFERENCE PROBE ===\n");
            out.append("RUNTIME: TensorFlow Lite 2.14.0\n");
            byte[] model = readModel();
            out.append("MODEL: official TFLite Micro hello_world_float\n");
            out.append("MODEL_BYTES: ").append(model.length).append("\n");

            ByteBuffer modelBuffer = ByteBuffer.allocateDirect(model.length);
            modelBuffer.order(ByteOrder.nativeOrder());
            modelBuffer.put(model);
            modelBuffer.rewind();

            Interpreter.Options cpuOptions = new Interpreter.Options().setNumThreads(2);
            cpu = new Interpreter(modelBuffer.asReadOnlyBuffer(), cpuOptions);
            int[] inputShape = cpu.getInputTensor(0).shape();
            int inputBytes = cpu.getInputTensor(0).numBytes();
            int outputBytes = cpu.getOutputTensor(0).numBytes();
            out.append("INPUT_SHAPE: ").append(shape(inputShape)).append("\n");
            out.append("INPUT_TYPE: ").append(cpu.getInputTensor(0).dataType()).append("\n");
            out.append("OUTPUT_BYTES: ").append(outputBytes).append("\n");

            ByteBuffer input = makeInput(inputBytes);
            ByteBuffer cpuOutput = ByteBuffer.allocateDirect(outputBytes).order(ByteOrder.nativeOrder());
            cpu.run(input.duplicate().order(ByteOrder.nativeOrder()), cpuOutput);
            float[] cpuValues = readFloats(cpuOutput);
            out.append("CPU_INFERENCE: SUCCESS\n");
            out.append("CPU_OUTPUT: ").append(values(cpuValues)).append("\n");

            CompatibilityList compatibility = new CompatibilityList();
            boolean supported = compatibility.isDelegateSupportedOnThisDevice();
            out.append("GPU_COMPATIBILITY: ").append(supported).append("\n");
            if (!supported) {
                out.append("GPU_INFERENCE: SKIPPED_UNSUPPORTED\n");
                return out.toString();
            }

            delegate = new GpuDelegate(compatibility.getBestOptionsForThisDevice());
            Interpreter.Options gpuOptions = new Interpreter.Options().addDelegate(delegate).setNumThreads(2);
            gpu = new Interpreter(modelBuffer.asReadOnlyBuffer(), gpuOptions);
            out.append("GPU_INTERPRETER_CREATE: SUCCESS\n");

            ByteBuffer gpuOutput = ByteBuffer.allocateDirect(outputBytes).order(ByteOrder.nativeOrder());
            gpu.run(input.duplicate().order(ByteOrder.nativeOrder()), gpuOutput);
            float[] gpuValues = readFloats(gpuOutput);
            out.append("GPU_FIRST_INFERENCE: SUCCESS\n");
            out.append("GPU_OUTPUT: ").append(values(gpuValues)).append("\n");

            double maxDiff = maxDiff(cpuValues, gpuValues);
            out.append("CPU_GPU_MAX_ABS_DIFF: ").append(String.format(Locale.US, "%.8f", maxDiff)).append("\n");

            for (int i = 0; i < 3; i++) {
                cpuOutput.clear();
                cpu.run(input.duplicate().order(ByteOrder.nativeOrder()), cpuOutput);
            }
            long cpuStart = System.nanoTime();
            for (int i = 0; i < REPEATS; i++) {
                cpuOutput.clear();
                cpu.run(input.duplicate().order(ByteOrder.nativeOrder()), cpuOutput);
            }
            long cpuNs = (System.nanoTime() - cpuStart) / REPEATS;

            for (int i = 0; i < 3; i++) {
                gpuOutput.clear();
                gpu.run(input.duplicate().order(ByteOrder.nativeOrder()), gpuOutput);
            }
            long gpuStart = System.nanoTime();
            for (int i = 0; i < REPEATS; i++) {
                gpuOutput.clear();
                gpu.run(input.duplicate().order(ByteOrder.nativeOrder()), gpuOutput);
            }
            long gpuNs = (System.nanoTime() - gpuStart) / REPEATS;

            out.append("CPU_AVG_MS: ").append(String.format(Locale.US, "%.4f", cpuNs / 1e6)).append("\n");
            out.append("GPU_AVG_MS: ").append(String.format(Locale.US, "%.4f", gpuNs / 1e6)).append("\n");
            out.append("REPEATS: ").append(REPEATS).append(" after 3 warmups\n");
            out.append("GPU_EXECUTION_STATUS: INTERPRETER_ACCEPTED_GPU_DELEGATE\n");
            out.append("NOTE: compare outputs and timings; this tiny model may be too small for GPU speedup.\n");
        } catch (Throwable error) {
            out.append("GPU_INFERENCE_ERROR: ").append(error.getClass().getName())
                    .append(": ").append(String.valueOf(error.getMessage())).append("\n");
            out.append(android.util.Log.getStackTraceString(error));
        } finally {
            if (gpu != null) try { gpu.close(); } catch (Throwable ignored) {}
            if (cpu != null) try { cpu.close(); } catch (Throwable ignored) {}
            if (delegate != null) try { delegate.close(); } catch (Throwable ignored) {}
        }
        return out.toString();
    }

    private byte[] readModel() throws Exception {
        InputStream stream = getAssets().open("hello_world_float.tflite.b64");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] chunk = new byte[2048];
        int n;
        while ((n = stream.read(chunk)) > 0) bytes.write(chunk, 0, n);
        stream.close();
        return Base64.decode(bytes.toByteArray(), Base64.DEFAULT);
    }

    private ByteBuffer makeInput(int bytes) {
        ByteBuffer input = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        int count = bytes / 4;
        for (int i = 0; i < count; i++) input.putFloat((float)Math.sin((i + 1) * 0.25));
        input.rewind();
        return input;
    }

    private float[] readFloats(ByteBuffer source) {
        ByteBuffer b = source.duplicate().order(ByteOrder.nativeOrder());
        b.rewind();
        float[] values = new float[b.remaining() / 4];
        for (int i = 0; i < values.length; i++) values[i] = b.getFloat();
        return values;
    }

    private String shape(int[] dims) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < dims.length; i++) { if (i > 0) b.append(","); b.append(dims[i]); }
        return b.append("]").toString();
    }

    private String values(float[] values) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < Math.min(values.length, 8); i++) {
            if (i > 0) b.append(", ");
            b.append(String.format(Locale.US, "%.6f", values[i]));
        }
        return b.append("]").toString();
    }

    private double maxDiff(float[] a, float[] b) {
        if (a.length != b.length) return Double.POSITIVE_INFINITY;
        double max = 0;
        for (int i = 0; i < a.length; i++) {
            if (Float.isNaN(a[i]) || Float.isNaN(b[i])) return Double.POSITIVE_INFINITY;
            max = Math.max(max, Math.abs((double)a[i] - b[i]));
        }
        return max;
    }
}
