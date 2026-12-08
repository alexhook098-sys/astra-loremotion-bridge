package com.astra.loremotionbridge;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.astra.loremotionbridge.motion.AstraMotionRenderer;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AstraMotionLabActivity extends Activity {
    private static final int PICK_IMAGE = 7412;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Uri sourceImage;
    private TextView imageStatus;
    private TextView resultStatus;
    private Button renderButton;
    private EditText promptInput;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(7, 11, 26));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(24));
        scroll.addView(root);

        TextView title = text("ASTRA MOTION LAB", 25, Color.rgb(83, 224, 255), true);
        root.addView(title);
        root.addView(text("Локальный эксперимент движения • без Flow и облачной генерации", 13, Color.LTGRAY, false));

        Button choose = new Button(this);
        choose.setText("1  /  ВЫБРАТЬ ИЗОБРАЖЕНИЕ");
        root.addView(choose);
        imageStatus = text("Изображение ещё не выбрано", 13, Color.WHITE, false);
        root.addView(imageStatus);
        choose.setOnClickListener(v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("image/*");
            startActivityForResult(pick, PICK_IMAGE);
        });

        root.addView(text("2  /  ОПИШИ ДВИЖЕНИЕ", 14, Color.rgb(83, 224, 255), true));
        promptInput = new EditText(this);
        promptInput.setTextColor(Color.WHITE);
        promptInput.setHintTextColor(Color.GRAY);
        promptInput.setHint("Например: девушка медленно идёт по ночному лесу, камера приближается");
        promptInput.setMinLines(3);
        promptInput.setGravity(Gravity.TOP);
        root.addView(promptInput, new LinearLayout.LayoutParams(-1, dp(120)));

        renderButton = new Button(this);
        renderButton.setText("3  /  СОЗДАТЬ MP4 НА ТЕЛЕФОНЕ");
        root.addView(renderButton);
        resultStatus = text("Результат появится в Movies/ASTRA", 13, Color.WHITE, false);
        root.addView(resultStatus);
        renderButton.setOnClickListener(v -> render());

        Button back = new Button(this);
        back.setText("НАЗАД");
        root.addView(back);
        back.setOnClickListener(v -> finish());
        setContentView(scroll);
    }

    private void render() {
        if (sourceImage == null) {
            imageStatus.setText("Сначала выбери изображение.");
            return;
        }
        String prompt = promptInput.getText().toString().trim();
        if (prompt.isEmpty()) {
            resultStatus.setText("Добавь короткое описание движения.");
            return;
        }
        renderButton.setEnabled(false);
        resultStatus.setText("Создаю кадры и собираю MP4. Не закрывай лабораторию…");
        worker.execute(() -> {
            try {
                Uri video = AstraMotionRenderer.render(this, sourceImage, prompt, 4.0f, 24);
                runOnUiThread(() -> {
                    renderButton.setEnabled(true);
                    resultStatus.setText("ГОТОВО. Видео сохранено: " + video);
                    Intent view = new Intent(Intent.ACTION_VIEW);
                    view.setDataAndType(video, "video/mp4");
                    view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(view); } catch (Exception ignored) {}
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    renderButton.setEnabled(true);
                    resultStatus.setText("ОШИБКА: " + e.getClass().getSimpleName() + "\n" + e.getMessage());
                });
            }
        });
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && data != null) {
            sourceImage = data.getData();
            if (sourceImage != null) {
                try { getContentResolver().takePersistableUriPermission(sourceImage,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
                imageStatus.setText("Выбрано: " + sourceImage.getLastPathSegment());
            }
        }
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        view.setPadding(0, dp(10), 0, dp(10));
        return view;
    }

    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }
}
