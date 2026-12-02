package com.astra.redmii2v;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.PrintWriter;
import java.io.StringWriter;

public final class MainActivity extends Activity {
    private static final int PICK_IMAGE = 4101;
    private static final int RUN_NNAPI_PROBE = 4102;
    private static final int RUN_GPU_PROBE = 4103;
    private static final int RUN_NEON_PROBE = 4104;
    private static final String PREFS = "astra_diagnostic";
    private static final String LAST_REPORT = "last_report";
    private TextView imageLabel;
    private TextView runtimeStatus;
    private TextView diagnosticOutput;
    private Button diagnosticButton;
    private EditText promptInput;
    private Uri selectedImage;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(LAST_REPORT, null);
        if (saved != null) diagnosticOutput.setText(saved);
    }

    private void buildUi() {
        int pad = dp(20);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, pad, pad, pad);
        content.setBackgroundColor(Color.rgb(13, 17, 28));

        TextView title = text("ASTRA REDMI I2V", 25, Color.WHITE);
        title.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(title, matchWrap());
        content.addView(text("Локальная нейросетевая генерация видео", 14, Color.LTGRAY), matchWrap());

        Button pick = new Button(this);
        pick.setText("ВЫБРАТЬ ИЗОБРАЖЕНИЕ");
        pick.setOnClickListener(v -> openImagePicker());
        content.addView(pick, matchWrap());

        imageLabel = text("Изображение не выбрано", 14, Color.LTGRAY);
        content.addView(imageLabel, matchWrap());

        promptInput = new EditText(this);
        promptInput.setTextColor(Color.WHITE);
        promptInput.setHintTextColor(Color.GRAY);
        promptInput.setHint("Опиши движение и желаемое изменение сцены...");
        promptInput.setMinLines(3);
        promptInput.setGravity(Gravity.TOP);
        content.addView(promptInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120)));

        runtimeStatus = text("Модель не установлена. Генерация пока недоступна.", 14,
                Color.rgb(255, 196, 90));
        content.addView(runtimeStatus, matchWrap());

        Button generate = new Button(this);
        generate.setText("СГЕНЕРИРОВАТЬ MP4");
        generate.setEnabled(false);
        content.addView(generate, matchWrap());

        diagnosticButton = new Button(this);
        diagnosticButton.setText("ПРОВЕРИТЬ УСТРОЙСТВО");
        diagnosticButton.setOnClickListener(v -> runDiagnostic());
        content.addView(diagnosticButton, matchWrap());

        Button neon = new Button(this);
        neon.setText("ПРОВЕРИТЬ NEON INT8 (ВНУТРИ ANDROID)");
        neon.setOnClickListener(v -> {
            try {
                startActivityForResult(new Intent(this, NeonProbeActivity.class), RUN_NEON_PROBE);
            } catch (Throwable error) {
                diagnosticOutput.setText("Не удалось запустить NEON probe: " + error);
            }
        });
        content.addView(neon, matchWrap());

        Button nnapi = new Button(this);
        nnapi.setText("ПРОВЕРИТЬ NNAPI (ОТДЕЛЬНЫЙ ПРОЦЕСС)");
        nnapi.setOnClickListener(v -> {
            try {
                startActivityForResult(new Intent(this, NnapiProbeActivity.class), RUN_NNAPI_PROBE);
            } catch (Throwable error) {
                diagnosticOutput.setText("Не удалось запустить NNAPI probe: " + error);
            }
        });

        content.addView(nnapi, matchWrap());

        Button gpu = new Button(this);
        gpu.setText("ПРОВЕРИТЬ TFLITE GPU (ОТДЕЛЬНЫЙ ПРОЦЕСС)");
        gpu.setOnClickListener(v -> {
            try {
                startActivityForResult(new Intent(this, GpuProbeActivity.class), RUN_GPU_PROBE);
            } catch (Throwable error) {
                diagnosticOutput.setText("Не удалось запустить GPU probe: " + error);
            }
        });
        content.addView(gpu, matchWrap());

        Button share = new Button(this);
        share.setText("ОТПРАВИТЬ ОТЧЁТ");
        share.setOnClickListener(v -> shareReport());
        content.addView(share, matchWrap());

        diagnosticOutput = text("Безопасная диагностика v2 ещё не запускалась.", 12, Color.WHITE);
        diagnosticOutput.setTextIsSelectable(true);
        content.addView(diagnosticOutput, matchWrap());

        TextView note = text("Режим проверяет безопасные сведения Android и памяти; NNAPI запускается отдельно. "
                + "Графические тесты пока отключены, "
                + "чтобы приложение не закрывалось из-за сбоя системного драйвера.", 13, Color.LTGRAY);
        content.addView(note, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);
    }

    private void runDiagnostic() {
        diagnosticButton.setEnabled(false);
        diagnosticOutput.setText("Собираю безопасный отчёт Android...");
        new Thread(() -> {
            String report;
            try {
                report = "ASTRA REDMI I2V — SAFE DIAGNOSTIC v2\n"
                        + "NATIVE_PROBES: DISABLED_FOR_STABILITY\n\n"
                        + DeviceReport.collect(getApplicationContext());
            } catch (Throwable error) {
                StringWriter sw = new StringWriter();
                error.printStackTrace(new PrintWriter(sw));
                report = "ASTRA REDMI I2V — DIAGNOSTIC ERROR v2\n"
                        + "JAVA_DIAGNOSTIC_FAILED\n" + sw;
            }
            final String result = report;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(LAST_REPORT, result).apply();
            runOnUiThread(() -> {
                diagnosticOutput.setText(result);
                diagnosticButton.setEnabled(true);
                diagnosticButton.setText("ПРОВЕРИТЬ ЕЩЁ РАЗ");
            });
        }, "astra-safe-diagnostic").start();
    }

    private void shareReport() {
        String report = diagnosticOutput.getText().toString();
        if (report == null || report.trim().isEmpty()) report = "Отчёт ещё не создан.";
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "ASTRA Redmi I2V safe device diagnostic");
        send.putExtra(Intent.EXTRA_TEXT, report);
        try {
            startActivity(Intent.createChooser(send, "Отправить отчёт"));
        } catch (Throwable error) {
            diagnosticOutput.setText(report + "\n\nSHARE_ERROR: " + error);
        }
    }

    private void openImagePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, PICK_IMAGE);
        } catch (Throwable error) {
            diagnosticOutput.setText("Не удалось открыть выбор изображения: " + error);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RUN_NEON_PROBE && data != null) {
            String neon = data.getStringExtra("neon_report");
            if (neon != null) {
                String combined = diagnosticOutput.getText() + "\\n\\n" + neon;
                diagnosticOutput.setText(combined);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(LAST_REPORT, combined).apply();
            }
            return;
        }
        if (requestCode == RUN_GPU_PROBE && data != null) {
            String gpu = data.getStringExtra("gpu_report");
            if (gpu != null) {
                String combined = diagnosticOutput.getText() + "\n\n" + gpu;
                diagnosticOutput.setText(combined);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(LAST_REPORT, combined).apply();
            }
            return;
        }
        if (requestCode == RUN_NNAPI_PROBE && data != null) {
            String nnapi = data.getStringExtra("nnapi_report");
            if (nnapi != null) {
                String combined = diagnosticOutput.getText() + "\n\n" + nnapi;
                diagnosticOutput.setText(combined);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(LAST_REPORT, combined).apply();
            }
            return;
        }
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && data != null) {
            selectedImage = data.getData();
            if (selectedImage != null) {
                try {
                    getContentResolver().takePersistableUriPermission(selectedImage,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException ignored) { }
                imageLabel.setText("Выбрано: " + selectedImage.getLastPathSegment());
            }
        }
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(0, dp(10), 0, dp(10));
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
