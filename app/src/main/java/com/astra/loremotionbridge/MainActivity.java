package com.astra.loremotionbridge;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.EditText;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.io.ByteArrayOutputStream;

public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView statusText;
    private EditText packageInput;
    private TextView appResult;

    private static final int BG = Color.rgb(7, 11, 26);
    private static final int PANEL = Color.rgb(18, 25, 49);
    private static final int CYAN = Color.rgb(53, 217, 255);
    private static final int PURPLE = Color.rgb(139, 92, 255);
    private static final int PINK = Color.rgb(255, 79, 216);
    private static final int WHITE = Color.rgb(231, 241, 255);
    private static final int MUTED = Color.rgb(145, 164, 197);

    private final Runnable statusPoll = new Runnable() {
        @Override public void run() {
            if (statusText == null) return;
            String bridgeError = LocalBridgeServer.getLastError();
            statusText.setText(
                    "LOREMOTION BRIDGE  /  LOCAL SERVICE\n\n"
                    + "HTTP ENDPOINT     : 18765\n"
                    + "СОСТОЯНИЕ          : "
                    + (LocalBridgeServer.isRunning() ? "РАБОТАЕТ"
                    : LocalBridgeServer.isStarting() ? "ЗАПУСКАЕТСЯ"
                    : "НЕ ЗАПУЩЕН")
                    + "\n\nОШИБКА СЕРВЕРА\n"
                    + (bridgeError == null ? "Пока нет данных" : bridgeError)
                    + "\n\nWEB ENGINE         : Android WebView\n"
                    + "Для запуска браузера используй кнопку ниже."
            );
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    18765
            );
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(22), dp(28), dp(22), dp(24));
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        scroll.addView(layout, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView eyebrow = new TextView(this);
        eyebrow.setText("✦   SYSTEM ONLINE   /   01");
        eyebrow.setTextSize(11);
        eyebrow.setTextColor(CYAN);
        eyebrow.setLetterSpacing(0.12f);
        eyebrow.setGravity(Gravity.CENTER);
        layout.addView(eyebrow, matchWrap());

        TextView title = new TextView(this);
        title.setText("A S T R A");
        title.setTextSize(36);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(WHITE);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(0.16f);
        title.setShadowLayer(dp(18), 0, 0, CYAN);
        LinearLayout.LayoutParams titleParams = matchWrap();
        titleParams.topMargin = dp(10);
        layout.addView(title, titleParams);

        TextView subtitle = new TextView(this);
        subtitle.setText("N E U R A L   I N T E R F A C E");
        subtitle.setTextSize(10);
        subtitle.setTextColor(PURPLE);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setLetterSpacing(0.10f);
        LinearLayout.LayoutParams subParams = matchWrap();
        subParams.topMargin = dp(5);
        subParams.bottomMargin = dp(26);
        layout.addView(subtitle, subParams);

        TextView section = new TextView(this);
        section.setText("01   /   СИСТЕМА И СОСТОЯНИЕ");
        section.setTextSize(11);
        section.setTextColor(CYAN);
        section.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams sectionParams = matchWrap();
        sectionParams.bottomMargin = dp(10);
        layout.addView(section, sectionParams);

        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setPadding(dp(18), dp(17), dp(18), dp(17));
        GradientDrawable panel = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(21, 32, 62), Color.rgb(13, 18, 39)});
        panel.setCornerRadius(dp(20));
        panel.setStroke(dp(1), Color.rgb(48, 133, 190));
        statusCard.setBackground(panel);
        statusCard.setElevation(dp(4));

        TextView statusHeading = new TextView(this);
        statusHeading.setText("◉   BRIDGE MONITOR");
        statusHeading.setTextSize(13);
        statusHeading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        statusHeading.setTextColor(CYAN);
        statusHeading.setLetterSpacing(0.05f);
        statusCard.addView(statusHeading, matchWrap());

        statusText = new TextView(this);
        statusText.setTextSize(13);
        statusText.setTextColor(WHITE);
        statusText.setLineSpacing(dp(4), 1.0f);
        statusText.setPadding(0, dp(16), 0, dp(3));
        statusCard.addView(statusText, matchWrap());

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(25);
        layout.addView(statusCard, cardParams);

        TextView controlsTitle = new TextView(this);
        controlsTitle.setText("02   /   УПРАВЛЕНИЕ");
        controlsTitle.setTextSize(11);
        controlsTitle.setTextColor(PINK);
        controlsTitle.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams controlsParams = matchWrap();
        controlsParams.bottomMargin = dp(10);
        layout.addView(controlsTitle, controlsParams);

        Button start = new Button(this);
        start.setText("▶   ЗАПУСТИТЬ ASTRA BROWSER");
        start.setOnClickListener(v -> {
            statusText.setText("Запускаю ASTRA Browser и фоновый мост…");
            Intent service = new Intent(this, BrowserBridgeService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(service);
            } else {
                startService(service);
            }
            WebViewBrowserController.ensureHost(this);
            handler.removeCallbacks(statusPoll);
            handler.post(statusPoll);
        });
        styleButton(start, CYAN, true);
        layout.addView(start);


        Button shedevrumWorkspaceButton = new Button(this);
        shedevrumWorkspaceButton.setText("✦   ШЕДЕВРУМ");
        styleButton(shedevrumWorkspaceButton, CYAN, true);
        LinearLayout.LayoutParams workspaceButtonParams = matchWrap();
        workspaceButtonParams.topMargin = dp(22);
        layout.addView(shedevrumWorkspaceButton, workspaceButtonParams);

        LinearLayout enginePanel = new LinearLayout(this);
        enginePanel.setOrientation(LinearLayout.VERTICAL);
        enginePanel.setPadding(dp(12), dp(12), dp(12), dp(12));
        enginePanel.setBackground(panelBackground());
        enginePanel.setVisibility(android.view.View.GONE);

        TextView engineTitle = new TextView(this);
        engineTitle.setText("03   /   UNIVERSAL APP ENGINE");
        engineTitle.setTextSize(11);
        engineTitle.setTextColor(CYAN);
        engineTitle.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams engineTitleParams = matchWrap();
        engineTitleParams.topMargin = dp(22);
        engineTitleParams.bottomMargin = dp(10);
        enginePanel.addView(engineTitle, engineTitleParams);

        TextView engineHint = new TextView(this);
        engineHint.setText("Проверка интерфейса Android-приложений через Accessibility");
        engineHint.setTextSize(12);
        engineHint.setTextColor(MUTED);
        enginePanel.addView(engineHint, matchWrap());

        packageInput = new EditText(this);
        packageInput.setSingleLine(true);
        packageInput.setText("com.yandex.shedevrus");
        packageInput.setTextColor(WHITE);
        packageInput.setHintTextColor(MUTED);
        packageInput.setHint("package.name");
        packageInput.setTextSize(13);
        packageInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        packageInput.setBackground(panelBackground());
        LinearLayout.LayoutParams inputParams = matchWrap();
        inputParams.topMargin = dp(10);
        inputParams.bottomMargin = dp(10);
        enginePanel.addView(packageInput, inputParams);

        Button windowsButton = new Button(this);
        windowsButton.setText("ПРОВЕРИТЬ ДОСТУПНЫЕ ОКНА");
        windowsButton.setOnClickListener(v -> requestAppEndpoint("/app/windows", "Окна Android"));
        styleButton(windowsButton, CYAN, false);
        enginePanel.addView(windowsButton);

        Button dumpButton = new Button(this);
        dumpButton.setText("ПОЛУЧИТЬ ДЕРЕВО ПРИЛОЖЕНИЯ");
        dumpButton.setOnClickListener(v -> {
            String pkg = packageInput.getText().toString().trim();
            if (pkg.isEmpty()) {
                appResult.setText("Укажи package приложения.");
                return;
            }
            try {
                requestAppEndpoint("/app/dump?package=" + URLEncoder.encode(pkg, "UTF-8"),
                        "Дерево: " + pkg);
            } catch (Exception e) {
                appResult.setText("Ошибка подготовки запроса: " + e);
            }
        });
        styleButton(dumpButton, PURPLE, false);
        enginePanel.addView(dumpButton);

        EditText testPromptInput = new EditText(this);
        testPromptInput.setText("Старинный зимний город, мягкий снег, кинематографический свет");
        testPromptInput.setTextColor(WHITE);
        testPromptInput.setHintTextColor(MUTED);
        testPromptInput.setHint("Тестовый промпт");
        testPromptInput.setTextSize(13);
        testPromptInput.setMinLines(2);
        testPromptInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        testPromptInput.setBackground(panelBackground());
        LinearLayout.LayoutParams promptParams = matchWrap();
        promptParams.topMargin = dp(12);
        promptParams.bottomMargin = dp(8);
        enginePanel.addView(testPromptInput, promptParams);

        Button queueTypeButton = new Button(this);
        queueTypeButton.setText("ЗАПУСТИТЬ И СОЗДАТЬ ИЗОБРАЖЕНИЕ");
        queueTypeButton.setOnClickListener(v -> {
            String pkg = packageInput.getText().toString().trim();
            String prompt = testPromptInput.getText().toString();
            if (pkg.isEmpty() || prompt.trim().isEmpty()) {
                appResult.setText("Укажи package и тестовый промпт.");
                return;
            }
            try {
                String path = "/app/launch-and-type?package=" + URLEncoder.encode(pkg, "UTF-8")
                        + "&field=" + URLEncoder.encode("напишите запрос для изображения", "UTF-8")
                        + "&value=" + URLEncoder.encode(prompt, "UTF-8");
                requestAppEndpoint(path, "Очередь ввода: " + pkg);
            } catch (Exception e) {
                appResult.setText("Ошибка подготовки команды: " + e);
            }
        });
        styleButton(queueTypeButton, PURPLE, false);
        enginePanel.addView(queueTypeButton);

        Button backgroundHandoffButton = new Button(this);
        backgroundHandoffButton.setText("ТЕСТ: СОЗДАТЬ В SHEDEVRUM И ВЕРНУТЬСЯ В ASTRA");
        backgroundHandoffButton.setOnClickListener(v -> {
            String pkg = packageInput.getText().toString().trim();
            String prompt = testPromptInput.getText().toString();
            if (!"com.yandex.shedevrus".equals(pkg)) {
                appResult.setText("Фоновый тест разрешён только для установленного Shedevrum.");
                return;
            }
            if (prompt.trim().isEmpty()) {
                appResult.setText("Введи тестовый промпт.");
                return;
            }
            try {
                String path = "/app/launch-and-type?package=" + URLEncoder.encode(pkg, "UTF-8")
                        + "&field=" + URLEncoder.encode("напишите запрос для изображения", "UTF-8")
                        + "&value=" + URLEncoder.encode(prompt, "UTF-8")
                        + "&background=true";
                requestAppEndpoint(path, "Фоновый тест Shedevrum: " + pkg);
            } catch (Exception e) {
                appResult.setText("Ошибка подготовки фоновой команды: " + e);
            }
        });
        styleButton(backgroundHandoffButton, CYAN, false);
        enginePanel.addView(backgroundHandoffButton);

        Button actionStatusButton = new Button(this);
        actionStatusButton.setText("ПРОВЕРИТЬ СТАТУС СОЗДАНИЯ");
        actionStatusButton.setOnClickListener(v ->
                requestAppEndpoint("/app/action-status", "Результат очереди ввода"));
        styleButton(actionStatusButton, CYAN, false);
        enginePanel.addView(actionStatusButton);

        Button captureStatusButton = new Button(this);
        captureStatusButton.setText("ПРОВЕРИТЬ ЗАХВАТ ИЗОБРАЖЕНИЯ");
        captureStatusButton.setOnClickListener(v ->
                requestAppEndpoint("/app/result-image-status", "Статус захвата изображения"));
        styleButton(captureStatusButton, CYAN, false);
        enginePanel.addView(captureStatusButton);

        Button downloadResultButton = new Button(this);
        downloadResultButton.setText("СКАЧАТЬ ПОЛУЧЕННОЕ ИЗОБРАЖЕНИЕ PNG");
        downloadResultButton.setOnClickListener(v -> downloadAppResultImage());
        styleButton(downloadResultButton, PURPLE, false);
        enginePanel.addView(downloadResultButton);

        appResult = new TextView(this);
        appResult.setText("Ожидаю запрос. Сначала запусти мост кнопкой выше.\n"
                + "Важно: дерево доступно, когда целевое приложение отображается Android.");
        appResult.setTextSize(11);
        appResult.setTextColor(WHITE);
        appResult.setTextIsSelectable(true);
        appResult.setPadding(dp(12), dp(12), dp(12), dp(12));
        appResult.setBackground(panelBackground());
        LinearLayout.LayoutParams resultParams = matchWrap();
        resultParams.topMargin = dp(5);
        resultParams.bottomMargin = dp(12);
        enginePanel.addView(appResult, resultParams);

        LinearLayout.LayoutParams enginePanelParams = matchWrap();
        enginePanelParams.topMargin = dp(8);
        layout.addView(enginePanel, enginePanelParams);
        Button motionLabButton = new Button(this);
        motionLabButton.setText("✦   ASTRA MOTION LAB");
        styleButton(motionLabButton, PURPLE, true);
        LinearLayout.LayoutParams motionLabParams = matchWrap();
        motionLabParams.topMargin = dp(10);
        layout.addView(motionLabButton, motionLabParams);
        motionLabButton.setOnClickListener(v ->
                startActivity(new Intent(this, AstraMotionLabActivity.class)));

        shedevrumWorkspaceButton.setOnClickListener(v -> {
            boolean show = enginePanel.getVisibility() != android.view.View.VISIBLE;
            enginePanel.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
            shedevrumWorkspaceButton.setText(show ? "✦   СКРЫТЬ ИНСТРУМЕНТЫ ШЕДЕВРУМА"
                    : "✦   ШЕДЕВРУМ");
        });

        TextView footer = new TextView(this);
        footer.setText("ASTRA  •  LOCAL CONTROL NODE");
        footer.setTextSize(10);
        footer.setTextColor(MUTED);
        footer.setGravity(Gravity.CENTER);
        footer.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams footerParams = matchWrap();
        footerParams.topMargin = dp(15);
        layout.addView(footer, footerParams);

        setContentView(scroll);
        statusPoll.run();
    }


    private GradientDrawable panelBackground() {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(21, 32, 62), Color.rgb(13, 18, 39)});
        d.setCornerRadius(dp(12));
        d.setStroke(dp(1), Color.rgb(48, 90, 145));
        return d;
    }


    private void downloadAppResultImage() {
        if (appResult != null) appResult.setText("Получаю PNG из Universal App Engine…");
        new Thread(() -> {
            HttpURLConnection connection = null;
            String message;
            try {
                connection = (HttpURLConnection) new URL(
                        "http://127.0.0.1:18765/app/result-image.png").openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(3000);
                connection.setReadTimeout(15000);
                int code = connection.getResponseCode();
                String type = connection.getContentType();
                if (code != 200 || type == null || !type.toLowerCase().contains("image/png")) {
                    java.io.InputStream errorStream = code >= 400
                            ? connection.getErrorStream() : connection.getInputStream();
                    ByteArrayOutputStream errorOut = new ByteArrayOutputStream();
                    byte[] errorBuffer = new byte[2048];
                    int count;
                    while (errorStream != null && (count = errorStream.read(errorBuffer)) != -1)
                        errorOut.write(errorBuffer, 0, count);
                    if (errorStream != null) errorStream.close();
                    throw new IllegalStateException("PNG пока недоступен: HTTP " + code
                            + " / " + errorOut.toString("UTF-8"));
                }

                android.content.ContentValues values = new android.content.ContentValues();
                values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                        "ASTRA_Shedevrum_" + System.currentTimeMillis() + ".png");
                values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                            android.os.Environment.DIRECTORY_PICTURES + "/ASTRA");
                    values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1);
                }
                android.net.Uri uri = getContentResolver().insert(
                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new IllegalStateException("Не удалось создать файл в галерее");
                try {
                    java.io.OutputStream output = getContentResolver().openOutputStream(uri);
                    if (output == null) throw new IllegalStateException("Не удалось открыть файл");
                    java.io.InputStream input = connection.getInputStream();
                    byte[] buffer = new byte[8192];
                    int n;
                    long total = 0;
                    while ((n = input.read(buffer)) != -1) {
                        output.write(buffer, 0, n);
                        total += n;
                    }
                    output.flush();
                    output.close();
                    input.close();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        android.content.ContentValues ready = new android.content.ContentValues();
                        ready.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0);
                        getContentResolver().update(uri, ready, null, null);
                    }
                    message = "PNG сохранён в Галерею → Pictures/ASTRA"
                            + "\\nРазмер: " + total + " байт";
                } catch (Exception writeError) {
                    getContentResolver().delete(uri, null, null);
                    throw writeError;
                }
            } catch (Exception e) {
                message = "Не удалось скачать PNG: " + e.getClass().getSimpleName()
                        + " — " + String.valueOf(e.getMessage());
            } finally {
                if (connection != null) connection.disconnect();
            }
            final String result = message;
            runOnUiThread(() -> {
                if (appResult != null) appResult.setText("Получение результата ASTRA\\n" + result);
            });
        }, "ASTRA-Result-Download").start();
    }

    private void requestAppEndpoint(String path, String label) {
        if (appResult != null) appResult.setText(label + "\nЗапрашиваю локальный мост…");
        new Thread(() -> {
            HttpURLConnection connection = null;
            String response;
            try {
                connection = (HttpURLConnection) new URL("http://127.0.0.1:18765" + path).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(2500);
                connection.setReadTimeout(10000);
                int code = connection.getResponseCode();
                java.io.InputStream stream = code >= 400
                        ? connection.getErrorStream() : connection.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int n;
                while (stream != null && (n = stream.read(buffer)) != -1) out.write(buffer, 0, n);
                if (stream != null) stream.close();
                response = "HTTP " + code + "\n" + out.toString("UTF-8");
            } catch (Exception e) {
                response = "Не удалось обратиться к мосту: " + e.getClass().getSimpleName()
                        + " — " + String.valueOf(e.getMessage())
                        + "\nПроверь, что нажата кнопка запуска ASTRA Browser.";
            } finally {
                if (connection != null) connection.disconnect();
            }
            final String result = response;
            runOnUiThread(() -> {
                if (appResult != null) appResult.setText(label + "\n" + result);
            });
        }, "ASTRA-App-Inspector").start();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void styleButton(Button button, int accent, boolean primary) {
        button.setTextColor(primary ? BG : WHITE);
        button.setTextSize(12);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setAllCaps(false);
        button.setLetterSpacing(0.015f);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(14), dp(12), dp(14), dp(12));

        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                primary
                        ? new int[]{CYAN, Color.rgb(100, 190, 255)}
                        : new int[]{PANEL, Color.rgb(24, 28, 57)});
        shape.setCornerRadius(dp(15));
        shape.setStroke(dp(1), accent);
        button.setBackground(shape);
        button.setElevation(dp(2));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(11);
        button.setLayoutParams(params);
    }

    @Override protected void onResume() {
        super.onResume();
        if (statusText != null) {
            handler.removeCallbacks(statusPoll);
            handler.post(statusPoll);
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(statusPoll);
        statusText = null;
        super.onDestroy();
    }
}
