package com.astra.publicapp;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private final int bg = Color.rgb(14, 17, 24);
    private final int panel = Color.rgb(27, 32, 44);
    private final int accent = Color.rgb(133, 151, 255);
    private final int primary = Color.rgb(239, 242, 250);
    private final int muted = Color.rgb(160, 169, 190);
    private EditText prompt;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(20));
        scroll.addView(root);
        setContentView(scroll);

        TextView brand = text("A S T R A   /   V2", 12, accent, true);
        root.addView(brand);
        TextView title = text("Творческое пространство", 27, primary, true);
        LinearLayout.LayoutParams titleLp = params();
        titleLp.topMargin = dp(8);
        root.addView(title, titleLp);
        TextView subtitle = text("Чат, сервисы и браузер — в одном месте.", 14, muted, false);
        LinearLayout.LayoutParams subLp = params();
        subLp.topMargin = dp(5);
        root.addView(subtitle, subLp);

        TextView chatLabel = section("ЧАТ ASTRA");
        root.addView(chatLabel);
        TextView chatHint = text("Подготовь идею или промпт. Ты сам управляешь работой внешнего сервиса.", 14, muted, false);
        root.addView(chatHint);

        prompt = new EditText(this);
        prompt.setTextColor(primary);
        prompt.setHintTextColor(muted);
        prompt.setHint("Опиши, что хочешь создать…");
        prompt.setTextSize(15);
        prompt.setGravity(Gravity.TOP | Gravity.START);
        prompt.setMinLines(4);
        prompt.setPadding(dp(14), dp(13), dp(14), dp(13));
        prompt.setBackground(round(panel, 14));
        LinearLayout.LayoutParams promptLp = params();
        promptLp.topMargin = dp(12);
        root.addView(prompt, promptLp);

        Button copy = button("Скопировать промпт");
        LinearLayout.LayoutParams copyLp = params();
        copyLp.topMargin = dp(9);
        root.addView(copy, copyLp);
        copy.setOnClickListener(v -> {
            String value = prompt.getText().toString().trim();
            if (value.isEmpty()) {
                Toast.makeText(this, "Сначала напиши промпт", Toast.LENGTH_SHORT).show();
                return;
            }
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("ASTRA prompt", value));
            Toast.makeText(this, "Промпт скопирован", Toast.LENGTH_SHORT).show();
        });

        root.addView(section("ТВОИ СЕРВИСЫ"));
        addService(root, "Google Flow", "Видео и сцены", "https://flow.google.com/");
        addService(root, "PixVerse", "Видео и анимация", "https://pixverse.ai/");
        addService(root, "Perchance", "Творческие генераторы", "https://perchance.org/");
        addService(root, "LoreMotion", "Анимация", "https://loremotion.com/generate/");

        TextView note = text("V2 — ранний прототип. Сервисы открываются в отдельной браузерной рабочей области. Вход, создание и скачивание выполняет пользователь.", 12, muted, false);
        LinearLayout.LayoutParams noteLp = params();
        noteLp.topMargin = dp(22);
        root.addView(note, noteLp);
    }

    private void addService(LinearLayout root, String name, String description, String url, String serviceId) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(13), dp(15), dp(13));
        card.setBackground(round(panel, 14));
        LinearLayout.LayoutParams lp = params();
        lp.topMargin = dp(9);
        root.addView(card, lp);
        card.addView(text(name, 17, primary, true));
        TextView desc = text(description, 12, muted, false);
        LinearLayout.LayoutParams descLp = params();
        descLp.topMargin = dp(3);
        card.addView(desc, descLp);
        Button open = button("Открыть сервис");
        LinearLayout.LayoutParams btnLp = params();
        btnLp.topMargin = dp(10);
        card.addView(open, btnLp);
        open.setOnClickListener(v -> {
            Intent i = new Intent(this, BrowserEngineActivity.class);
            i.putExtra("url", url);
            i.putExtra("service_id", serviceId);
            i.putExtra("title", name);
            i.putExtra("prompt", prompt.getText().toString().trim());
            startActivity(i);
        });
    }

    private TextView section(String value) {
        TextView v = text(value, 11, accent, true);
        LinearLayout.LayoutParams lp = params();
        lp.topMargin = dp(25);
        lp.bottomMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value); v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }
    private Button button(String value) {
        Button b = new Button(this);
        b.setText(value); b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackground(round(Color.rgb(69, 86, 160), 12));
        return b;
    }
    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private LinearLayout.LayoutParams params() {
        return new LinearLayout.LayoutParams(-1, -2);
    }
    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
