package com.astra.publicapp;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * Google Flow VEO — second Flow account and project.
 * Runs in :flowveo and owns an independent WebView data directory.
 */
public final class GoogleFlowVeoActivity extends Activity {
    public static final String EXTRA_OPEN_BROWSER = "astra_flow_veo_open_browser";
    public static final String EXTRA_SECTION = "astra_flow_veo_section";
    public static final String EXTRA_PROMPT = "astra_flow_veo_prompt";
    public static final String EXTRA_AUTOMATE = "astra_flow_veo_automate";
    private static final int BG = Color.rgb(8, 10, 19);
    private static final int PANEL = Color.rgb(22, 25, 41);
    private static final int PANEL_ALT = Color.rgb(30, 34, 53);
    private static final int PURPLE = Color.rgb(173, 111, 255);
    private static final int CYAN = Color.rgb(110, 205, 245);
    private static final int WHITE = Color.rgb(244, 246, 255);
    private static final int MUTED = Color.rgb(157, 165, 187);

    private GoogleFlowVeoPanel panel;
    private boolean profileReady;
    private FrameLayout root;
    private ScrollView controlScroll;
    private LinearLayout content;
    private EditText promptInput;
    private TextView statusView;
    private String section = "prompt";
    private String savedPrompt = "";
    private String statusText = "Второй аккаунт Google Flow готов к подключению.";
    private final ArrayList<Uri> videos = new ArrayList<>();
    private android.content.SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle state) {
        // This Activity runs in :flowveo. Set the suffix before creating any WebView.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix("google_flow_veo");
                profileReady = true;
            } catch (IllegalStateException e) {
                android.util.Log.e("ASTRA-FLOW-VEO", "Could not initialize isolated WebView profile", e);
                profileReady = false;
            }
        }
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        prefs = getSharedPreferences("google_flow_veo_ui", MODE_PRIVATE);
        savedPrompt = getIntent().getStringExtra(EXTRA_PROMPT);
        if (savedPrompt == null) savedPrompt = prefs.getString("prompt", "");
        if (getIntent().getBooleanExtra(EXTRA_AUTOMATE, false)) section = "generation";
        String requestedSection = getIntent().getStringExtra(EXTRA_SECTION);
        if (requestedSection != null && (requestedSection.equals("prompt") || requestedSection.equals("generation") || requestedSection.equals("videos"))) section = requestedSection;
        if (!savedPrompt.isEmpty()) prefs.edit().putString("prompt", savedPrompt).apply();
        loadSavedVideos();

        if (!profileReady) {
            TextView unsupported = text("Для отдельной сессии Google Flow VEO требуется Android 9 или новее. Первый Google Flow не изменён.", 16, WHITE, false);
            unsupported.setPadding(dp(24), dp(24), dp(24), dp(24));
            setContentView(unsupported);
            return;
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);

        String automationPrompt = getIntent().getBooleanExtra(EXTRA_AUTOMATE, false) ? savedPrompt : null;
        panel = new GoogleFlowVeoPanel(this, automationPrompt, new GeneratorResultListener() {
            @Override public void onFlowProgress(String message) {
                runOnUiThread(() -> setStatus(message));
            }
            @Override public void onFlowVideoReady(Uri uri) {
                runOnUiThread(() -> {
                    if (uri != null && !videos.contains(uri)) {
                        videos.add(0, uri);
                        saveVideos();
                    }
                    setStatus("Видео VEO сохранено. Оно появилось во вкладке «Мои видео».");
                    if ("videos".equals(section)) renderControls();
                });
            }
            @Override public void onPerchanceImageReady(Uri uri) { }
        });
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        panel.setVisibility(View.INVISIBLE);

        buildControls();
        renderControls();
        if (getIntent().getBooleanExtra(EXTRA_OPEN_BROWSER, false)) {
            root.post(this::showBrowser);
        }
    }

    private void buildControls() {
        controlScroll = new ScrollView(this);
        controlScroll.setFillViewport(true);
        controlScroll.setClipToPadding(false);
        controlScroll.setBackgroundColor(BG);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(16), dp(18), dp(26));
        controlScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(controlScroll, new FrameLayout.LayoutParams(-1, -1));
        controlScroll.bringToFront();
    }

    private void renderControls() {
        if (content == null) return;
        content.removeAllViews();

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = text("✧", 30, PURPLE, true);
        header.addView(mark, new LinearLayout.LayoutParams(dp(44), dp(48)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text("GOOGLE FLOW VEO", 20, WHITE, true));
        titles.addView(text("ВТОРОЙ АККАУНТ · ОТДЕЛЬНЫЙ ПРОЕКТ", 9, MUTED, true));
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView back = button("НАЗАД", false);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(82), dp(40)));
        content.addView(header);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER);
        addTab(tabs, "prompt", "Промпт");
        addTab(tabs, "generation", "Генерация");
        addTab(tabs, "videos", "Мои видео");
        content.addView(tabs, params(-1, dp(46), 0, 0, 0, 0, 0));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(17), dp(16), dp(17));
        card.setBackground(shape(PANEL, 21, Color.rgb(55, 62, 87)));
        LinearLayout.LayoutParams cardParams = params(-1, -2, 0, dp(14), 0, 0, 0);
        content.addView(card, cardParams);

        if ("prompt".equals(section)) renderPrompt(card);
        else if ("generation".equals(section)) renderGeneration(card);
        else renderVideos(card);

        statusView = text(statusText, 12, MUTED, false);
        statusView.setPadding(dp(5), dp(12), dp(5), dp(5));
        content.addView(statusView);
    }

    private void addTab(LinearLayout tabs, String key, String title) {
        TextView tab = button(title, section.equals(key));
        tab.setTextSize(12f);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1f);
        p.rightMargin = dp(5);
        tabs.addView(tab, p);
        tab.setOnClickListener(v -> {
            if (promptInput != null && "prompt".equals(section)) {
                savedPrompt = promptInput.getText().toString();
                prefs.edit().putString("prompt", savedPrompt).apply();
            }
            section = key;
            renderControls();
        });
    }

    private void renderPrompt(LinearLayout card) {
        card.addView(text("Соберём сильный запрос", 20, WHITE, true));
        card.addView(text("Это отдельная сессия Google Flow. Первый аккаунт и его проект остаются нетронутыми.", 13, MUTED, false),
                params(-1, -2, 0, dp(7), 0, 0, 0));
        TextView login = button("ОТКРЫТЬ GOOGLE FLOW VEO", false);
        login.setOnClickListener(v -> showBrowser());
        card.addView(login, params(-1, dp(48), 0, dp(13), 0, 0, 0));

        EditText input = new EditText(this);
        input.setText(savedPrompt);
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setHint("Опиши сцену, движение камеры, стиль и атмосферу…");
        input.setTextSize(14f);
        input.setGravity(Gravity.TOP);
        input.setMinLines(4);
        input.setMaxLines(8);
        input.setPadding(dp(13), dp(13), dp(13), dp(13));
        input.setBackground(shape(PANEL_ALT, 14, Color.rgb(54, 62, 86)));
        promptInput = input;
        card.addView(input, params(-1, -2, 0, dp(12), 0, 0, 0));

        TextView save = button("СОХРАНИТЬ ПРОМПТ", true);
        save.setOnClickListener(v -> {
            savedPrompt = input.getText().toString().trim();
            prefs.edit().putString("prompt", savedPrompt).apply();
            section = "generation";
            renderControls();
        });
        card.addView(save, params(-1, dp(48), 0, dp(10), 0, 0, 0));
    }

    private void renderGeneration(LinearLayout card) {
        card.addView(text("Генерация видео", 20, WHITE, true));
        card.addView(text(savedPrompt.isEmpty() ? "Сначала подготовь промпт." : savedPrompt, 13, MUTED, false),
                params(-1, -2, 0, dp(10), 0, 0, 0));

        TextView edit = button("ИЗМЕНИТЬ ПРОМПТ", false);
        edit.setOnClickListener(v -> { section = "prompt"; renderControls(); });
        card.addView(edit, params(-1, dp(42), 0, dp(12), 0, 0, 0));

        TextView login = button("ОТКРЫТЬ ПРОЕКТ VEO", false);
        login.setOnClickListener(v -> showBrowser());
        card.addView(login, params(-1, dp(44), 0, dp(8), 0, 0, 0));

        TextView create = button("СОЗДАТЬ ВИДЕО  →", true);
        create.setOnClickListener(v -> {
            if (promptInput != null) savedPrompt = promptInput.getText().toString().trim();
            savedPrompt = prefs.getString("prompt", savedPrompt);
            if (savedPrompt.trim().isEmpty()) {
                Toast.makeText(this, "Сначала введи промпт.", Toast.LENGTH_SHORT).show();
                section = "prompt";
                renderControls();
                return;
            }
            prefs.edit().putString("prompt", savedPrompt).apply();
            if (panel == null) {
                setStatus("Браузер VEO ещё не готов. Открой проект и войди во второй аккаунт.");
                return;
            }
            panel.submitPrompt(savedPrompt);
            setStatus("Запрос передан Google Flow VEO. Отслеживаю генерацию и загрузку MP4…");
            Toast.makeText(this, "Передаю запрос во второй Google Flow…", Toast.LENGTH_SHORT).show();
        });
        card.addView(create, params(-1, dp(50), 0, dp(10), 0, 0, 0));
        card.addView(text("После входа во второй аккаунт можно возвращаться сюда кнопкой «В меню» и запускать новые запросы.", 12, MUTED, false),
                params(-1, -2, 0, dp(11), 0, 0, 0));
    }

    private void renderVideos(LinearLayout card) {
        card.addView(text("Мои видео VEO", 20, WHITE, true));
        card.addView(text("Готовые MP4 из второго Google Flow сохраняются отдельно от первого аккаунта.", 13, MUTED, false),
                params(-1, -2, 0, dp(7), 0, 0, 0));
        if (videos.isEmpty()) {
            card.addView(text("▣  Пока видео нет", 14, MUTED, true),
                    params(-1, -2, 0, dp(18), 0, 0, 0));
            return;
        }
        for (int i = 0; i < videos.size(); i++) {
            final Uri uri = videos.get(i);
            TextView open = button("▶  ВИДЕО " + (i + 1) + "  ·  ОТКРЫТЬ", false);
            open.setOnClickListener(v -> {
                try {
                    Intent view = new Intent(Intent.ACTION_VIEW);
                    view.setDataAndType(uri, "video/mp4");
                    view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(view);
                } catch (Exception e) {
                    setStatus("Не удалось открыть сохранённое видео: " + e.getMessage());
                }
            });
            card.addView(open, params(-1, dp(46), 0, dp(8), 0, 0, 0));
        }
    }

    private void setStatus(String value) {
        statusText = value == null ? "" : value;
        runOnUiThread(() -> {
            if (statusView != null) statusView.setText(statusText);
        });
    }

    private void showBrowser() {
        if (panel == null || root == null) return;
        controlScroll.setVisibility(View.INVISIBLE);
        panel.setVisibility(View.VISIBLE);
        panel.bringToFront();
        panel.onHostResume();
    }

    /** Called by the browser panel's back-to-menu control without destroying its session. */
    public void showControlMenu() {
        if (panel != null) panel.setVisibility(View.INVISIBLE);
        if (controlScroll != null) {
            controlScroll.setVisibility(View.VISIBLE);
            controlScroll.bringToFront();
        }
        if (statusView != null) statusView.setText(statusText);
    }

    private void loadSavedVideos() {
        String raw = prefs.getString("videos", "[]");
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                String value = array.optString(i, "");
                if (!value.isEmpty()) videos.add(Uri.parse(value));
            }
        } catch (Exception ignored) { }
    }

    private void saveVideos() {
        JSONArray array = new JSONArray();
        for (Uri uri : videos) array.put(uri.toString());
        prefs.edit().putString("videos", array.toString()).apply();
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private TextView button(String value, boolean primary) {
        TextView view = text(value, 13, WHITE, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(9), dp(9), dp(9), dp(9));
        view.setBackground(shape(primary ? Color.rgb(90, 74, 161) : PANEL_ALT, 15,
                primary ? PURPLE : Color.rgb(62, 69, 96)));
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private GradientDrawable shape(int color, int radiusDp, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private LinearLayout.LayoutParams params(int width, int height, int left, int top, int right, int bottom, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height, weight);
        p.setMargins(left, top, right, bottom);
        return p;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onResume() {
        super.onResume();
        if (panel != null) panel.onHostResume();
    }

    @Override protected void onPause() {
        if (panel != null) {
            panel.persistVeoSession("activity-onPause");
            panel.onHostPause();
        }
        super.onPause();
    }

    @Override protected void onStop() {
        if (panel != null) panel.persistVeoSession("activity-onStop");
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (panel != null) {
            panel.persistVeoSession("activity-onDestroy");
            panel.dispose();
            panel = null;
        }
        super.onDestroy();
    }
}
