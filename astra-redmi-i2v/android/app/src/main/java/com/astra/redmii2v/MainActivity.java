package com.astra.redmii2v;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final int PICK_IMAGE = 4101;
    private TextView imageLabel;
    private TextView runtimeStatus;
    private TextView diagnosticOutput;
    private EditText promptInput;
    private Uri selectedImage;

    static { System.loadLibrary("astra_probe"); }
    private native String nativeProbe();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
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

        Button diagnostic = new Button(this);
        diagnostic.setText("ПРОВЕРИТЬ УСТРОЙСТВО");
        diagnostic.setOnClickListener(v -> runDiagnostic());
        content.addView(diagnostic, matchWrap());

        Button share = new Button(this);
        share.setText("ОТПРАВИТЬ ОТЧЁТ");
        share.setOnClickListener(v -> shareReport());
        content.addView(share, matchWrap());

        diagnosticOutput = text("Диагностика ещё не запускалась.", 12, Color.WHITE);
        diagnosticOutput.setTextIsSelectable(true);
        content.addView(diagnosticOutput, matchWrap());

        TextView note = text("Диагностика читает характеристики Android, память и доступность "
                + "графических/нейросетевых API. Она не меняет систему и не требует root. "
                + "Обнаружение API ещё не доказывает ускорение модели.", 13, Color.LTGRAY);
        content.addView(note, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);
    }

    private void runDiagnostic() {
        diagnosticOutput.setText("Собираю отчёт...");
        new Thread(() -> {
            String report = DeviceReport.collect(this) + "\n--- NATIVE BACKENDS ---\n" + nativeProbe();
            runOnUiThread(() -> diagnosticOutput.setText(report));
        }).start();
    }

    private void shareReport() {
        String report = diagnosticOutput.getText().toString();
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "ASTRA Redmi I2V device diagnostic");
        send.putExtra(Intent.EXTRA_TEXT, report);
        startActivity(Intent.createChooser(send, "Отправить отчёт"));
    }

    private void openImagePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent, PICK_IMAGE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && data != null) {
            selectedImage = data.getData();
            if (selectedImage != null) {
                getContentResolver().takePersistableUriPermission(selectedImage,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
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
