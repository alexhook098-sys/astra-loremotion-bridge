package com.astra.redmii2v;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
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
    private static final int WARMUPS = 5;
    private static final int REPEATS = 15;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(28, 36, 28, 28);
        layout.setBackgroundColor(Color.rgb(13, 17, 28));
        TextView output = new TextView(this);
        output.setTextColor(Color.WHITE);
        output.setTextSize(15);
        output.setText("TFLite GPU: запускаю MobileNet benchmark…");
        layout.addView(output);
        setContentView(layout);
        new Thread(() -> {
            String report = runInferenceProbe();
            runOnUiThread(() -> {
                output.setText(report + "\nМожно вернуться назад в ASTRA.");
                setResult(RESULT_OK, getIntent().putExtra("gpu_report", report));
            });
        }, "astra-tflite-mobilenet-benchmark").start();
    }

    private String runInferenceProbe() {
        StringBuilder out = new StringBuilder();
        GpuDelegate delegate = null;
        Interpreter cpu = null, gpu = null;
        try {
            out.append("=== TFLITE GPU MOBILENET BENCHMARK ===\n");
            out.append("RUNTIME: TensorFlow Lite 2.14.0\n");
            byte[] model = readModel();
            out.append("MODEL: MobileNet V1 1.0 224 quantized\n");
            out.append("MODEL_BYTES: ").append(model.length).append("\n");
            ByteBuffer modelBuffer = ByteBuffer.allocateDirect(model.length).order(ByteOrder.nativeOrder());
            modelBuffer.put(model).rewind();

            cpu = new Interpreter(modelBuffer.asReadOnlyBuffer(),
                    new Interpreter.Options().setNumThreads(2));
            int inputBytes = cpu.getInputTensor(0).numBytes();
            int outputBytes = cpu.getOutputTensor(0).numBytes();
            out.append("INPUT_SHAPE: ").append(shape(cpu.getInputTensor(0).shape())).append("\n");
            out.append("INPUT_TYPE: ").append(cpu.getInputTensor(0).dataType()).append("\n");
            out.append("OUTPUT_SHAPE: ").append(shape(cpu.getOutputTensor(0).shape())).append("\n");
            out.append("OUTPUT_TYPE: ").append(cpu.getOutputTensor(0).dataType()).append("\n");
            out.append("INPUT_BYTES: ").append(inputBytes).append("\n");
            out.append("OUTPUT_BYTES: ").append(outputBytes).append("\n");

            ByteBuffer input = makeInput(inputBytes);
            ByteBuffer cpuOutput = ByteBuffer.allocateDirect(outputBytes).order(ByteOrder.nativeOrder());
            cpu.run(input.duplicate().order(ByteOrder.nativeOrder()), cpuOutput);
            byte[] cpuValues = readBytes(cpuOutput);
            out.append("CPU_INFERENCE: SUCCESS\n");
            out.append("CPU_OUTPUT_SAMPLE: ").append(values(cpuValues)).append("\n");

            CompatibilityList compatibility = new CompatibilityList();
            boolean supported = compatibility.isDelegateSupportedOnThisDevice();
            out.append("GPU_COMPATIBILITY: ").append(supported).append("\n");
            if (!supported) {
                out.append("GPU_INFERENCE: SKIPPED_UNSUPPORTED\n");
                return out.toString();
            }

            delegate = new GpuDelegate(compatibility.getBestOptionsForThisDevice());
            gpu = new Interpreter(modelBuffer.asReadOnlyBuffer(),
                    new Interpreter.Options().addDelegate(delegate).setNumThreads(2));
            out.append("GPU_INTERPRETER_CREATE: SUCCESS\n");
            ByteBuffer gpuOutput = ByteBuffer.allocateDirect(outputBytes).order(ByteOrder.nativeOrder());
            gpu.run(input.duplicate().order(ByteOrder.nativeOrder()), gpuOutput);
            byte[] gpuValues = readBytes(gpuOutput);
            out.append("GPU_FIRST_INFERENCE: SUCCESS\n");
            out.append("GPU_OUTPUT_SAMPLE: ").append(values(gpuValues)).append("\n");
            int maxDiff = maxDiff(cpuValues, gpuValues);
            out.append("CPU_GPU_MAX_ABS_DIFF_UINT8: ").append(maxDiff).append("\n");

            for (int i = 0; i < WARMUPS; i++) {
                cpuOutput.clear();
                cpu.run(input.duplicate().order(ByteOrder.nativeOrder()), cpuOutput);
            }
            long cpuStart = System.nanoTime();
            for (int i = 0; i < REPEATS; i++) {
                cpuOutput.clear();
                cpu.run(input.duplicate().order(ByteOrder.nativeOrder()), cpuOutput);
            }
            long cpuNs = (System.nanoTime() - cpuStart) / REPEATS;

            for (int i = 0; i < WARMUPS; i++) {
                gpuOutput.clear();
                gpu.run(input.duplicate().order(ByteOrder.nativeOrder()), gpuOutput);
            }
            long gpuStart = System.nanoTime();
            for (int i = 0; i < REPEATS; i++) {
                gpuOutput.clear();
                gpu.run(input.duplicate().order(ByteOrder.nativeOrder()), gpuOutput);
            }
            long gpuNs = (System.nanoTime() - gpuStart) / REPEATS;

            byte[] cpuFinal = readBytes(cpuOutput);
            byte[] gpuFinal = readBytes(gpuOutput);
            appendAccuracy(out, cpuFinal, gpuFinal);
            out.append("CPU_AVG_MS: ").append(String.format(Locale.US, "%.3f", cpuNs / 1e6)).append("\n");
            out.append("GPU_AVG_MS: ").append(String.format(Locale.US, "%.3f", gpuNs / 1e6)).append("\n");
            out.append("GPU_SPEEDUP_X: ").append(String.format(Locale.US, "%.2f", (double) cpuNs / Math.max(1L, gpuNs))).append("\n");
            out.append("WARMUPS: ").append(WARMUPS).append("\nREPEATS: ").append(REPEATS).append("\n");
            out.append("GPU_EXECUTION_STATUS: GPU_DELEGATE_ATTACHED_AND_INFERENCE_RETURNED\n");
            out.append("GPU_OPERATOR_COVERAGE: NOT_EXPOSED_BY_THIS_JAVA_PROBE\n");
            out.append("COVERAGE_NOTE: Need native TFLite delegate profiling/logcat or benchmark_model to count delegated and CPU ops.\n");
            out.append("NOTE: TFLite may partition unsupported ops to CPU; timing alone does not prove full graph GPU coverage.\n");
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

    private void appendAccuracy(StringBuilder out, byte[] cpu, byte[] gpu) {
        if (cpu.length != gpu.length || cpu.length == 0) {
            out.append("FULL_OUTPUT_COMPARE: INVALID_LENGTH\n");
            return;
        }
        long sumAbs = 0;
        int max = 0, changed = 0;
        for (int i = 0; i < cpu.length; i++) {
            int d = Math.abs((cpu[i] & 0xff) - (gpu[i] & 0xff));
            sumAbs += d;
            if (d > max) max = d;
            if (d != 0) changed++;
        }
        out.append("FULL_OUTPUT_ELEMENTS: ").append(cpu.length).append("\n");
        out.append("FULL_OUTPUT_MAX_ABS_DIFF: ").append(max).append("\n");
        out.append("FULL_OUTPUT_MEAN_ABS_DIFF: ").append(String.format(Locale.US, "%.5f", (double) sumAbs / cpu.length)).append("\n");
        out.append("FULL_OUTPUT_CHANGED_ELEMENTS: ").append(changed).append("\n");
        out.append("CPU_TOP5_INDICES: ").append(topIndices(cpu, 5)).append("\n");
        out.append("GPU_TOP5_INDICES: ").append(topIndices(gpu, 5)).append("\n");
    }

    private String topIndices(byte[] values, int count) {
        int[] best = new int[count];
        java.util.Arrays.fill(best, -1);
        for (int i = 0; i < values.length; i++) {
            int v = values[i] & 0xff;
            for (int k = 0; k < count; k++) {
                if (best[k] < 0 || v > (values[best[k]] & 0xff)) {
                    for (int j = count - 1; j > k; j--) best[j] = best[j - 1];
                    best[k] = i;
                    break;
                }
            }
        }
        return java.util.Arrays.toString(best);
    }

    private byte[] readModel() throws Exception {
        InputStream stream = getAssets().open("mobilenet_v1_1.0_224_quant.tflite");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = stream.read(chunk)) > 0) bytes.write(chunk, 0, n);
        stream.close();
        return bytes.toByteArray();
    }

    private ByteBuffer makeInput(int bytes) {
        ByteBuffer input = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        for (int i = 0; i < bytes; i++) input.put((byte)((i * 31 + 17) & 0xff));
        input.rewind();
        return input;
    }

    private byte[] readBytes(ByteBuffer source) {
        ByteBuffer b = source.duplicate();
        b.rewind();
        byte[] values = new byte[b.remaining()];
        b.get(values);
        return values;
    }

    private String shape(int[] dims) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < dims.length; i++) { if (i > 0) b.append(","); b.append(dims[i]); }
        return b.append("]").toString();
    }

    private String values(byte[] data) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < Math.min(data.length, 8); i++) {
            if (i > 0) b.append(", ");
            b.append(data[i] & 0xff);
        }
        return b.append("]").toString();
    }

    private int maxDiff(byte[] a, byte[] b) {
        if (a.length != b.length) return Integer.MAX_VALUE;
        int max = 0;
        for (int i = 0; i < a.length; i++) {
            max = Math.max(max, Math.abs((a[i] & 0xff) - (b[i] & 0xff)));
        }
        return max;
    }
}
