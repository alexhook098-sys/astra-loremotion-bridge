package com.astra.loremotionbridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.text.InputType;
import android.content.Intent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatActivity extends Activity {
    private interface MenuAction { void onSelect(int index); }
    private interface PromptAction { void onSubmit(String prompt); }
    private static volatile ChatActivity activeInstance;
    private static int BG = Color.rgb(2, 17, 12);
    private static int PANEL = Color.rgb(4, 30, 20);
    private static int LILAC = Color.rgb(27, 225, 133);
    private static int CYAN = Color.rgb(139, 255, 195);
    private static int WHITE = Color.rgb(231, 255, 242);
    private static final int PICK_WALLPAPER = 18768;
    private static final int PICK_MODEL = 18767;
    private static final int PICK_MOTION_REFERENCE = 18769;
    private static final int PICK_STORY_MOTION_REFERENCE = 18770;
    private static final int PICK_ALICE_IMAGE = 18771;
    private static final int PICK_CINEMATIC_MOTION_REFERENCE = 18772;
    private static final int PICK_CINEMATIC_MOTION_15_REFERENCE = 18773;

    private final ExecutorService modelExecutor = Executors.newSingleThreadExecutor();
    // Story Motion runs independently and cannot block One Click Motion or chat requests.
    private final ExecutorService storyMotionExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService cinematicMotionExecutor = Executors.newSingleThreadExecutor();
    private LinearLayout messages;
    private ScrollView messageScroll;
    private EditText input;
    private TextView modelStatus;
    private TextView flowDownloadStatus;
    private LinearLayout chatPanel;
    // Temporary in-chat workspace surface; existing studio actions remain the execution layer.
    private LinearLayout workspaceCard;
    private FrameLayout workerHost;
    private PerchanceBrowserPanel perchanceBrowserPanel;
    private FlowBrowserPanel flowBrowserPanel;
    private ZSkyBrowserPanel zskyBrowserPanel;
    private AliceBrowserPanel aliceBrowserPanel;
    private FrameLayout overlayHost;
    // One Gallery card and one Android picker per Alice upload task.
    private LinearLayout aliceGalleryCardRow;
    private boolean aliceGalleryPickerOpen = false;
    private Button installButton;
    private JSONArray history;
    private volatile boolean busy = false;
    private boolean chatResumed = false;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        activeInstance = this;
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 18766);
        }
        applySavedTheme();
        if (getWindow() != null) {
            getWindow().setStatusBarColor(BG);
            getWindow().setNavigationBarColor(BG);
            getWindow().getDecorView().setSystemUiVisibility(0);
        }
        history = loadHistory();
        buildScreen();
        renderFlowDownloadProgress(getSharedPreferences("astra_chat", MODE_PRIVATE)
                .getString("flow_download_status", ""));
        if (history.length() == 0) {
            addMessage("Привет. Я ASTRA. Подключи OpenRouter один раз — скачивать модель на телефон не нужно. ✦", false, true);
        } else {
            for (int i = 0; i < history.length(); i++) {
                JSONObject m = history.optJSONObject(i);
                if (m != null) {
                    if ("shedevrum_image".equals(m.optString("type"))) {
                        addShedevrumImageMessage(Uri.parse(m.optString("uri", "")), m.optString("source", ""), false);
                    } else if ("perchance_image".equals(m.optString("type"))) {
                        addPerchanceImageMessage(Uri.parse(m.optString("uri", "")), false);
                    } else if ("flow_video".equals(m.optString("type"))) {
                        addVideoMessage(Uri.parse(m.optString("uri", "")), false);
                    } else if ("story_motion_video".equals(m.optString("type"))) {
                        addStoryMotionVideoMessage(Uri.parse(m.optString("uri", "")), false);
                    } else if ("cinematic_motion_video".equals(m.optString("type"))) {
                        addCinematicMotionVideoMessage(Uri.parse(m.optString("uri", "")), false);
                    } else if ("zsky_video".equals(m.optString("type"))) {
                        addZSkyVideoMessage(Uri.parse(m.optString("uri", "")), false);
                    } else if ("alice_video".equals(m.optString("type"))) {
                        addAliceVideoMessage(Uri.parse(m.optString("uri", "")), false);
                    } else {
                        addMessage(m.optString("text"), m.optBoolean("user"), false);
                    }
                }
            }
        }
        updateProviderStatus();
        consumePendingPerchanceImages();
        consumePendingShedevrumUrls();
        consumePendingShedevrumImages();
        consumePendingShedevrumDownloadError();
        consumePendingFlowVideos();
        consumePendingZSkyVideos();
        consumePendingAliceVideos();
        handleIncomingShedevrumShare(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingShedevrumShare(intent);
    }

    private void handleIncomingShedevrumShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
        AstraAccessibilityService.reportShareReceived(shared != null && !shared.trim().isEmpty());
        if (shared == null) shared = "";
        String postUrl = null;
        int start = shared.indexOf("https://shedevrum.ai/post/");
        if (start < 0) start = shared.indexOf("https://www.shedevrum.ai/post/");
        if (start < 0) start = shared.indexOf("http://shedevrum.ai/post/");
        if (start < 0) start = shared.indexOf("http://www.shedevrum.ai/post/");
        if (start >= 0) {
            int end = start;
            while (end < shared.length() && !Character.isWhitespace(shared.charAt(end))) end++;
            postUrl = shared.substring(start, end).replaceAll("[.,;:!?)\\]]+$", "");
        }
        Uri parsed = postUrl == null ? null : Uri.parse(postUrl);
        String host = parsed == null ? null : parsed.getHost();
        if (parsed == null || host == null
                || !("shedevrum.ai".equalsIgnoreCase(host) || "www.shedevrum.ai".equalsIgnoreCase(host))
                || parsed.getPath() == null || !parsed.getPath().startsWith("/post/")) {
            addMessage("ASTRA получила текст, но не нашла в нём ссылку на публикацию Shedevrum.", false, true);
            setIntent(new Intent(this, ChatActivity.class));
            return;
        }
        markShedevrumUrlHandled(getApplicationContext(), postUrl);
        addMessage(postUrl, true, true);
        addMessage("✦ ASTRA · Ссылка получена. Скачиваю оригинал картины…", false, true);
        ShedevrumResultDownloader.downloadAndDeliver(getApplicationContext(), postUrl);
        setIntent(new Intent(this, ChatActivity.class));
    }

    @Override protected void onResume() {
        super.onResume();
        chatResumed = true;
        consumePendingPerchanceImages();
        consumePendingShedevrumUrls();
        consumePendingShedevrumImages();
        consumePendingShedevrumDownloadError();
        consumeCopiedShedevrumUrl();
        consumePendingFlowVideos();
        consumePendingZSkyVideos();
        consumePendingAliceVideos();
        if (perchanceBrowserPanel != null) perchanceBrowserPanel.onHostResume();
        if (flowBrowserPanel != null) flowBrowserPanel.onHostResume();
        if (zskyBrowserPanel != null) zskyBrowserPanel.onHostResume();
        if (aliceBrowserPanel != null) aliceBrowserPanel.onHostResume();
    }

    @Override protected void onPause() {
        chatResumed = false;
        if (perchanceBrowserPanel != null) perchanceBrowserPanel.onHostPause();
        if (flowBrowserPanel != null) flowBrowserPanel.onHostPause();
        if (zskyBrowserPanel != null) zskyBrowserPanel.onHostPause();
        if (aliceBrowserPanel != null) aliceBrowserPanel.onHostPause();
        super.onPause();
    }

    private void buildScreen() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(16), dp(12), dp(16), dp(8));
        screen.setBackgroundColor(BG);

        // Keep the header fixed and let the conversation occupy all remaining vertical space.
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, dp(8));
        screen.addView(root, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        AstraMarkView mark = new AstraMarkView(this);
        mark.setOnClickListener(v -> showAstraNavigationDrawer());
        mark.setOnClickListener(v -> showAstraNavigationDrawer());
        mark.setContentDescription("Открыть меню ASTRA");
        header.addView(mark, new LinearLayout.LayoutParams(dp(54), dp(54)));
        LinearLayout brandBlock = new LinearLayout(this);
        brandBlock.setOrientation(LinearLayout.VERTICAL);
        brandBlock.setPadding(dp(12), 0, 0, 0);
        TextView brand = label("A S T R A", 17, WHITE, true);
        brand.setLetterSpacing(0.16f);
        brandBlock.addView(brand, new LinearLayout.LayoutParams(-2, -2));
        TextView brandSubtitle = label("творческий ИИ-ассистент", 11, CYAN, false);
        brandSubtitle.setPadding(0, dp(2), 0, 0);
        brandBlock.addView(brandSubtitle, new LinearLayout.LayoutParams(-2, -2));
        header.addView(brandBlock, new LinearLayout.LayoutParams(-2, -2));
        TextView headerSpacer = label("●  Интерфейс готов", 11, CYAN, true);
        headerSpacer.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        header.addView(headerSpacer, new LinearLayout.LayoutParams(0, dp(42), 1));
        root.addView(header);



        modelStatus = label(OpenRouterClient.hasKey()
                ? "● OPENROUTER ПОДКЛЮЧЁН · МОДЕЛЬ: FREE ROUTER"
                : "OpenRouter не подключён", 10, Color.rgb(160, 181, 211), false);
        // Provider status remains available to internal status updates, but is not shown above the chat.
        modelStatus.setVisibility(View.GONE);

        chatPanel = new LinearLayout(this);
        chatPanel.setOrientation(LinearLayout.VERTICAL);
        chatPanel.setPadding(dp(10), dp(9), dp(10), dp(8));
        chatPanel.setBackground(round(Color.argb(105, 3, 29, 19), withAlpha(LILAC, 115), 24));
        LinearLayout chatToolbar = new LinearLayout(this);
        chatToolbar.setGravity(Gravity.CENTER_VERTICAL);
        AstraMarkView chatMark = new AstraMarkView(this);
        chatToolbar.addView(chatMark, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout chatIdentity = new LinearLayout(this);
        chatIdentity.setOrientation(LinearLayout.VERTICAL);
        chatIdentity.setPadding(dp(9), 0, 0, 0);
        TextView chatName = label("ASTRA", 16, WHITE, true);
        chatIdentity.addView(chatName, new LinearLayout.LayoutParams(-2, -2));
        TextView keyHint = label(OpenRouterClient.hasKey() ? "● OpenRouter подключён" : "● подключи ключ OpenRouter", 10, CYAN, false);
        chatIdentity.addView(keyHint, new LinearLayout.LayoutParams(-2, -2));
        chatToolbar.addView(chatIdentity, new LinearLayout.LayoutParams(0, -2, 1));
        Button menuAction = smallButton("☷", LILAC);
        menuAction.setTextSize(19);
        menuAction.setOnClickListener(v -> showAstraNavigationDrawer());
        chatToolbar.addView(menuAction, new LinearLayout.LayoutParams(dp(42), dp(42)));
        Button plusAction = smallButton("+", LILAC);
        plusAction.setTextSize(22);
        plusAction.setOnClickListener(v -> showComposerPlusMenu());
        LinearLayout.LayoutParams plusActionParams = new LinearLayout.LayoutParams(dp(42), dp(42));
        plusActionParams.leftMargin = dp(5);
        chatToolbar.addView(plusAction, plusActionParams);
        Button settingsAction = smallButton("⚙", LILAC);
        settingsAction.setTextSize(18);
        settingsAction.setOnClickListener(v -> showConnectPanel());
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(dp(42), dp(42));
        settingsParams.leftMargin = dp(5);
        chatToolbar.addView(settingsAction, settingsParams);
        Button refreshAction = smallButton("↻", LILAC);
        refreshAction.setTextSize(20);
        refreshAction.setOnClickListener(v -> updateProviderStatus());
        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(dp(42), dp(42));
        refreshParams.leftMargin = dp(5);
        chatToolbar.addView(refreshAction, refreshParams);
        chatPanel.addView(chatToolbar, new LinearLayout.LayoutParams(-1, dp(54)));
        View chatDivider = new View(this);
        chatDivider.setBackgroundColor(withAlpha(CYAN, 65));
        LinearLayout.LayoutParams chatDividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        chatDividerParams.topMargin = dp(8);
        chatDividerParams.bottomMargin = dp(6);
        chatPanel.addView(chatDivider, chatDividerParams);
        flowDownloadStatus = label("", 11, Color.rgb(174, 224, 255), false);
        flowDownloadStatus.setPadding(dp(2), dp(7), dp(2), dp(4));
        flowDownloadStatus.setVisibility(View.GONE);
        chatPanel.addView(flowDownloadStatus, new LinearLayout.LayoutParams(-1, -2));
        // Perchance runs in a private worker layer behind the chat; no provider website is shown to the user.
        messageScroll = new ScrollView(this);
        messageScroll.setFillViewport(true);
        messageScroll.setVerticalScrollBarEnabled(true);
        messageScroll.setSmoothScrollingEnabled(true);
        messageScroll.setNestedScrollingEnabled(true);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messageScroll.addView(messages, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1);
        sp.topMargin = dp(4);
        chatPanel.addView(messageScroll, sp);
        root.addView(chatPanel, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(5), dp(5), dp(6), dp(5));
        composer.setBackground(round(PANEL, withAlpha(LILAC, 165), 25));
        Button plus = composerActionButton("＋", Color.rgb(76, 255, 166), Color.rgb(4, 105, 65));
        plus.setOnClickListener(v -> showComposerPlusMenu());
        LinearLayout.LayoutParams plusParams = new LinearLayout.LayoutParams(dp(46), dp(46));
        plusParams.rightMargin = dp(9);
        composer.addView(plus, plusParams);
        input = new EditText(this);
        input.setSingleLine(false);
        input.setMinLines(1);
        input.setMaxLines(4);
        input.setTextColor(WHITE);
        input.setHintTextColor(Color.rgb(131, 144, 170));
        input.setHint("Напиши ASTRA…");
        input.setTextSize(14);
        input.setBackgroundColor(Color.TRANSPARENT);
        composer.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button send = composerActionButton("➤", Color.rgb(106, 255, 180), Color.rgb(0, 168, 99));
        send.setOnClickListener(v -> sendMessage());
        composer.addView(send, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout.LayoutParams composerParams = new LinearLayout.LayoutParams(-1, -2);
        composerParams.topMargin = dp(8);
        screen.addView(composer, composerParams);

        FrameLayout frame = new FrameLayout(this);
        ImageView wallpaper = new ImageView(this);
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        File wallpaperFile = new File(getFilesDir(), "astra_chat_wallpaper.jpg");
        if (wallpaperFile.exists()) {
            Bitmap bitmap = BitmapFactory.decodeFile(wallpaperFile.getAbsolutePath());
            if (bitmap != null) wallpaper.setImageBitmap(bitmap);
        }
        frame.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));
        workerHost = new FrameLayout(this);
        workerHost.setAlpha(0f);
        workerHost.setClickable(false);
        workerHost.setFocusable(false);
        frame.addView(workerHost, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        overlayHost = frame;
        setContentView(frame);
    }



    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private void showAstraNavigationDrawer() {
        Dialog drawer = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(19), dp(22), dp(16), dp(18));
        panel.setBackground(round(Color.argb(252, 12, 17, 34), withAlpha(LILAC, 210), 0));
        panel.setElevation(dp(20));

        TextView brand = label("✦  ASTRA", 21, WHITE, true);
        brand.setPadding(dp(3), dp(5), 0, dp(4));
        panel.addView(brand, new LinearLayout.LayoutParams(-1, -2));
        TextView subtitle = label("ПРОСТРАНСТВО УПРАВЛЕНИЯ", 10, CYAN, true);
        subtitle.setPadding(dp(4), 0, 0, dp(20));
        panel.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

        View divider = new View(this);
        divider.setBackgroundColor(withAlpha(CYAN, 90));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        dividerParams.bottomMargin = dp(15);
        panel.addView(divider, dividerParams);

        addNavigationDrawerItem(panel, "✦   STUDIO", "Творческие инструменты и рабочее пространство", LILAC,
                () -> { drawer.dismiss(); showStudioPanel(); });
        addNavigationDrawerItem(panel, "✧   ТЕМА", "Оформление и цвета интерфейса", LILAC,
                () -> { drawer.dismiss(); showAppearanceMenu(); });
        addNavigationDrawerItem(panel, "◈   СЕРВИСЫ", "Подключения, аккаунты и Browser Bridge", CYAN,
                () -> { drawer.dismiss(); showConnectPanel(); });

        View spacer = new View(this);
        panel.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));
        TextView close = label("×   ЗАКРЫТЬ", 13, CYAN, true);
        close.setGravity(Gravity.CENTER_VERTICAL);
        close.setPadding(dp(4), dp(14), 0, dp(4));
        panel.addView(close, new LinearLayout.LayoutParams(-1, dp(46)));
        close.setOnClickListener(v -> drawer.dismiss());

        drawer.setContentView(panel);
        drawer.setCancelable(true);
        drawer.show();
        if (drawer.getWindow() != null) {
            android.view.Window window = drawer.getWindow();
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams params = window.getAttributes();
            params.width = dp(286);
            params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            params.gravity = Gravity.LEFT | Gravity.TOP;
            params.dimAmount = 0.58f;
            window.setAttributes(params);
            window.setWindowAnimations(android.R.style.Animation_Dialog);
        }
    }

    private void addNavigationDrawerItem(LinearLayout parent, String title, String description,
                                         int accent, Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(14), dp(12), dp(10), dp(12));
        item.setBackground(round(Color.rgb(25, 34, 60), withAlpha(accent, 190), 15));
        TextView heading = label(title, 15, accent, true);
        item.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView detail = label(description, 11, Color.rgb(177, 191, 218), false);
        detail.setPadding(0, dp(5), 0, 0);
        item.addView(detail, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(-1, -2);
        itemParams.bottomMargin = dp(11);
        parent.addView(item, itemParams);
        item.setOnClickListener(v -> action.run());
        item.setClickable(true);
        item.setFocusable(true);
    }

    private void showAstraMenu(String title, String[] entries, MenuAction action) {
        Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(17), dp(18), dp(14));
        GradientDrawable panel = round(Color.argb(248, 11, 16, 32), withAlpha(CYAN, 190), 18);
        card.setBackground(panel);
        card.setElevation(dp(16));

        TextView heading = label(title, 19, WHITE, true);
        heading.setPadding(dp(3), dp(2), dp(3), dp(13));
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        View rule = new View(this);
        rule.setBackgroundColor(withAlpha(CYAN, 100));
        LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(-1, dp(1));
        ruleParams.bottomMargin = dp(12);
        card.addView(rule, ruleParams);

        ScrollView listScroll = new ScrollView(this);
        listScroll.setFillViewport(false);
        listScroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < entries.length; i++) {
            final int index = i;
            Button item = new Button(this);
            item.setText(entries[i]);
            item.setTextSize(14);
            item.setTextColor(WHITE);
            item.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            item.setAllCaps(false);
            item.setMinHeight(0);
            item.setMinimumHeight(0);
            item.setPadding(dp(15), dp(7), dp(12), dp(7));
            int accent = (i % 2 == 0) ? CYAN : LILAC;
            GradientDrawable face = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.rgb(34, 48, 82), Color.rgb(22, 31, 57)});
            face.setCornerRadius(dp(13));
            face.setStroke(dp(1), withAlpha(accent, 210));
            item.setBackground(face);
            item.setElevation(dp(2));
            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(-1, dp(52));
            itemParams.bottomMargin = dp(8);
            list.addView(item, itemParams);
            item.setOnClickListener(v -> {
                dialog.dismiss();
                if (action != null) action.onSelect(index);
            });
        }
        listScroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        card.addView(listScroll, new LinearLayout.LayoutParams(-1, dp(Math.min(entries.length * 60, 440))));

        TextView close = label("ЗАКРЫТЬ", 13, CYAN, true);
        close.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        close.setPadding(dp(8), dp(10), dp(5), dp(3));
        card.addView(close, new LinearLayout.LayoutParams(-1, dp(38)));
        close.setOnClickListener(v -> dialog.dismiss());

        dialog.setContentView(card);
        dialog.setCancelable(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
            window.width = getResources().getDisplayMetrics().widthPixels - dp(42);
            window.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            window.gravity = Gravity.CENTER;
            window.dimAmount = 0.72f;
            dialog.getWindow().setAttributes(window);
        }
    }



    private void showAstraPromptDialog(String title, String hint, String actionLabel, PromptAction action) {
        Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(19), dp(18), dp(19), dp(15));
        card.setBackground(round(Color.argb(250, 11, 16, 32), withAlpha(LILAC, 205), 19));
        card.setElevation(dp(18));

        TextView heading = label(title, 19, WHITE, true);
        heading.setPadding(dp(2), 0, dp(2), dp(13));
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        EditText prompt = new EditText(this);
        prompt.setTextColor(WHITE);
        prompt.setHintTextColor(Color.rgb(151, 160, 190));
        prompt.setHint(hint);
        prompt.setTextSize(15);
        prompt.setGravity(Gravity.TOP | Gravity.LEFT);
        prompt.setMinLines(3);
        prompt.setMaxLines(5);
        prompt.setPadding(dp(13), dp(12), dp(13), dp(12));
        prompt.setBackground(round(Color.rgb(20, 27, 49), withAlpha(CYAN, 170), 13));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, dp(112));
        inputParams.bottomMargin = dp(14);
        card.addView(prompt, inputParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = new Button(this);
        cancel.setText("ОТМЕНА");
        cancel.setTextColor(Color.rgb(190, 198, 220));
        cancel.setTextSize(12);
        cancel.setAllCaps(false);
        cancel.setBackground(round(Color.rgb(25, 31, 52), withAlpha(LILAC, 100), 12));
        Button submit = new Button(this);
        submit.setText(actionLabel);
        submit.setTextColor(WHITE);
        submit.setTextSize(12);
        submit.setAllCaps(false);
        submit.setBackground(round(Color.rgb(73, 57, 126), withAlpha(LILAC, 230), 12));
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        buttonParams.rightMargin = dp(7);
        actions.addView(cancel, buttonParams);
        LinearLayout.LayoutParams submitParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        submitParams.leftMargin = dp(7);
        actions.addView(submit, submitParams);
        card.addView(actions);

        cancel.setOnClickListener(v -> dialog.dismiss());
        submit.setOnClickListener(v -> {
            String value = prompt.getText().toString().trim();
            if (value.isEmpty()) {
                prompt.setError("Добавь описание");
                return;
            }
            dialog.dismiss();
            if (action != null) action.onSubmit(value);
        });

        dialog.setContentView(card);
        dialog.setCancelable(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
            window.width = getResources().getDisplayMetrics().widthPixels - dp(42);
            window.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            window.gravity = Gravity.CENTER;
            window.dimAmount = 0.76f;
            dialog.getWindow().setAttributes(window);
        }
    }

    private void showConnectPanel() {
        final String[] entries = new String[]{
                "＋  Подключить OpenRouter · API KEY",
                "✦  Perchance · вход и настройки",
                "▶  Google Flow · вход и настройки",
                "✦  ZSky · вход в аккаунт",
                "◉  ASTRA Browser · браузер и Browser Bridge",
                "⌁  Bridge Monitor · состояние локального моста",
                "♫  Soundpark Deep · Radio",
                "✦  Alice Media"
        };
        showAstraMenu("ASTRA CONNECT · СЕРВИСЫ", entries, which -> {
            switch (which) {
                case 0: showOpenRouterSetup(); break;
                case 1: openPerchanceStudio(); break;
                case 2: BrowserSessionManager.openFlow(this); break;
                case 3: ZSkyWebViewActivity.start(this, ZSkyWebViewActivity.ZSKY_URL, false); break;
                case 4: launchBrowser(); break;
                case 5: startActivity(new Intent(this, MainActivity.class)); break;
                case 6: startActivity(new Intent(this, RadioActivity.class)); break;
                case 7: openAliceMediaPanel(); break;
            }
        });
    }


    /**
     * Opens a task-oriented workspace directly inside the conversation.
     * The tiles intentionally reuse the existing, tested ASTRA actions instead
     * of introducing parallel generation or browser pipelines.
     */
    private void showWorkspacePanel() {
        if (messages == null || isFinishing()) return;
        if (workspaceCard != null && workspaceCard.getParent() == messages) {
            messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));
            return;
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(12));
        card.setBackground(round(Color.rgb(17, 23, 43), withAlpha(LILAC, 185), 19));
        card.setElevation(dp(3));

        LinearLayout headingRow = new LinearLayout(this);
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = label("✦  ASTRA WORKSPACE", 17, LILAC, true);
        headingRow.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = smallButton("✕", CYAN);
        close.setMinWidth(dp(38));
        close.setMinimumWidth(dp(38));
        close.setPadding(0, 0, 0, 0);
        headingRow.addView(close, new LinearLayout.LayoutParams(dp(38), dp(34)));
        close.setOnClickListener(v -> removeWorkspacePanel());
        card.addView(headingRow);

        TextView subtitle = label(
                "Выбери задачу — ASTRA откроет нужный инструмент, не теряя контекст разговора.",
                12, Color.rgb(177, 194, 220), false);
        subtitle.setPadding(dp(2), dp(5), dp(2), dp(12));
        card.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

        TextView createLabel = label("СОЗДАНИЕ", 10, CYAN, true);
        createLabel.setPadding(dp(2), dp(2), 0, dp(7));
        card.addView(createLabel);
        addWorkspaceActionRow(card,
                "✦  ИЗОБРАЖЕНИЕ\nPerchance / Alice", () -> showImageProviderMenu(),
                "▶  ВИДЕО\nFlow / ZSky", () -> showVideoProviderMenu());

        TextView motionLabel = label("ДВИЖЕНИЕ И МОНТАЖ", 10, CYAN, true);
        motionLabel.setPadding(dp(2), dp(9), 0, dp(7));
        card.addView(motionLabel);
        addWorkspaceActionRow(card,
                "✧  MOTION\nOne Click / Cinematic", () -> showMotionModeDialog(),
                "▧  STORY MOTION\nRIFE · 4 сцены", () -> chooseStoryMotionReference());
        addWorkspaceActionRow(card,
                "▶  ASTRA VIDEO\nПлеер и галерея", () -> startActivity(new Intent(this, VideoStudioActivity.class)),
                "▦  GIF STUDIO\nСоздание GIF", () -> startActivity(new Intent(this, GifStudioActivity.class)));

        TextView toolsLabel = label("ИНСТРУМЕНТЫ", 10, CYAN, true);
        toolsLabel.setPadding(dp(2), dp(9), 0, dp(7));
        card.addView(toolsLabel);
        addWorkspaceActionRow(card,
                "◉  BROWSER\nЛокальный Browser Bridge", () -> {
                    launchBrowser();
                    addMessage("✦ ASTRA Browser · запускаю локальный Browser Bridge.", false, true);
                },
                "♫  RADIO\nSoundpark Deep", () -> startActivity(new Intent(this, RadioActivity.class)));

        Button services = smallButton("◈  ВСЕ СЕРВИСЫ И ПОДКЛЮЧЕНИЯ", CYAN);
        services.setTextSize(12);
        LinearLayout.LayoutParams servicesParams = new LinearLayout.LayoutParams(-1, dp(44));
        servicesParams.topMargin = dp(11);
        card.addView(services, servicesParams);
        services.setOnClickListener(v -> {
            removeWorkspacePanel();
            showConnectPanel();
        });

        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(2), dp(5), dp(2), dp(8));
        row.addView(card, new LinearLayout.LayoutParams(-1, -2));
        workspaceCard = row;
        messages.addView(row);
        messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void addWorkspaceActionRow(LinearLayout parent,
                                       String firstTitle, Runnable firstAction,
                                       String secondTitle, Runnable secondAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button first = workspaceActionButton(firstTitle, CYAN);
        Button second = workspaceActionButton(secondTitle, LILAC);
        LinearLayout.LayoutParams firstParams = new LinearLayout.LayoutParams(0, dp(62), 1);
        firstParams.rightMargin = dp(6);
        LinearLayout.LayoutParams secondParams = new LinearLayout.LayoutParams(0, dp(62), 1);
        secondParams.leftMargin = dp(6);
        row.addView(first, firstParams);
        row.addView(second, secondParams);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        first.setOnClickListener(v -> {
            removeWorkspacePanel();
            if (firstAction != null) firstAction.run();
        });
        second.setOnClickListener(v -> {
            removeWorkspacePanel();
            if (secondAction != null) secondAction.run();
        });
    }

    private Button workspaceActionButton(String text, int accent) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(11);
        button.setTextColor(WHITE);
        button.setGravity(Gravity.CENTER);
        button.setAllCaps(false);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(5), dp(4), dp(5), dp(4));
        GradientDrawable face = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.rgb(35, 48, 79), Color.rgb(21, 30, 54)});
        face.setCornerRadius(dp(13));
        face.setStroke(dp(1), withAlpha(accent, 190));
        button.setBackground(face);
        return button;
    }

    private void removeWorkspacePanel() {
        if (workspaceCard != null) {
            if (workspaceCard.getParent() instanceof ViewGroup) {
                ((ViewGroup) workspaceCard.getParent()).removeView(workspaceCard);
            }
            workspaceCard = null;
        }
    }

    private void showStudioPanel() {
        showWorkspacePanel();
    }


    private void showAppearanceMenu() {
        showAstraMenu("ТЕМА · ВНЕШНИЙ ВИД", new String[]{
                "▧  Выбрать обои из Галереи",
                "✦  Тема: фиолетовая",
                "✧  Тема: бирюзовая",
                "◈  Тема: синяя",
                "⬟  ASTRA Ember · уголь и янтарь",
                "⬡  ASTRA Emerald · изумруд и стекло"
        }, which -> {
            if (which == 0) {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.setType("image/*");
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(pick, "Выбери обои ASTRA"), PICK_WALLPAPER);
            } else {
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putInt("theme", which).apply();
                recreate();
            }
        });
    }

    private void applySavedTheme() {
        int theme = getSharedPreferences("astra_chat", MODE_PRIVATE).getInt("theme", 5);
        if (theme == 5) {
            // ASTRA Emerald: deep forest glass, luminous emerald and mint.
            BG = Color.rgb(2, 17, 12); PANEL = Color.rgb(4, 30, 20);
            LILAC = Color.rgb(27, 225, 133); CYAN = Color.rgb(139, 255, 195);
            WHITE = Color.rgb(231, 255, 242);
        } else if (theme == 2) {
            BG = Color.rgb(5, 18, 28); PANEL = Color.rgb(10, 31, 45);
            LILAC = Color.rgb(111, 225, 222); CYAN = Color.rgb(88, 197, 255);
            WHITE = Color.rgb(232, 249, 255);
        } else if (theme == 3) {
            BG = Color.rgb(5, 12, 29); PANEL = Color.rgb(15, 25, 49);
            LILAC = Color.rgb(157, 190, 255); CYAN = Color.rgb(91, 160, 255);
            WHITE = Color.rgb(237, 243, 255);
        } else if (theme == 4) {
            // ASTRA Ember: warm charcoal, burnt orange, aged bronze and soft ivory.
            BG = Color.rgb(17, 17, 16); PANEL = Color.rgb(31, 29, 26);
            LILAC = Color.rgb(229, 112, 48); CYAN = Color.rgb(198, 145, 91);
            WHITE = Color.rgb(243, 234, 220);
        } else {
            BG = Color.rgb(8, 11, 24); PANEL = Color.rgb(20, 27, 49);
            LILAC = Color.rgb(229, 199, 255); CYAN = Color.rgb(101, 221, 245);
            WHITE = Color.rgb(234, 241, 255);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_ALICE_IMAGE) {
            aliceGalleryPickerOpen = false;
            if (resultCode != RESULT_OK && aliceGalleryCardRow != null) {
                Button choose = findButtonInGalleryRow(aliceGalleryCardRow);
                if (choose != null) choose.setEnabled(true);
            }
        }
        if (requestCode == AliceBrowserPanel.FILE_CHOOSER_REQUEST && aliceBrowserPanel != null) {
            aliceBrowserPanel.handleActivityResult(requestCode, resultCode, data);
            return;
        }
        if (requestCode == PICK_ALICE_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            if (aliceGalleryCardRow != null) { aliceGalleryCardRow.setVisibility(View.GONE); aliceGalleryCardRow = null; }
            Uri selectedImage = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(
                        selectedImage, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                android.util.Log.i("ASTRA-GALLERY", "Persisted read access to selected image");
            } catch (Exception e) {
                android.util.Log.i("ASTRA-GALLERY", "Using temporary picker grant: " + e.getClass().getSimpleName());
            }
            if (aliceBrowserPanel != null && aliceBrowserPanel.hasActiveAutomation()) {
                addMessage("✦ ASTRA Gallery · фото выбрано. Передаю изображение в Alice…", false, true);
                aliceBrowserPanel.provideQueuedImageToAlice(selectedImage);
            } else if (aliceBrowserPanel != null && aliceBrowserPanel.hasPendingFileChooser()) {
                addMessage("✦ ASTRA Gallery · фото выбрано. Передаю исходное изображение Alice…", false, true);
                aliceBrowserPanel.provideFileToAlice(
                        selectedImage, aliceBrowserPanel.getQueuedAutomationPrompt());
            } else {
                // A standalone gallery selection starts a new image+prompt task.
                addMessage("✦ ASTRA Gallery · фотография выбрана. Готовлю её для Alice…", false, true);
                promptAliceImage(selectedImage);
            }
            return;
        }
        if (requestCode == PICK_MOTION_REFERENCE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            processMotionReference(data.getData());
            return;
        }
        if (requestCode == PICK_STORY_MOTION_REFERENCE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            processStoryMotionReference(data.getData());
            return;
        }
        if (requestCode == PICK_CINEMATIC_MOTION_REFERENCE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            processCinematicMotionReference(data.getData());
            return;
        }
        if (requestCode == PICK_CINEMATIC_MOTION_15_REFERENCE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            processCinematicMotion15Reference(data.getData());
            return;
        }
        if (requestCode == PICK_WALLPAPER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try (InputStream in = getContentResolver().openInputStream(data.getData());
                 FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "astra_chat_wallpaper.jpg"))) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
                recreate();
            } catch (Exception e) {
                new AlertDialog.Builder(this).setMessage("Не удалось установить обои: " + e.getMessage()).setPositiveButton("OK", null).show();
            }
        }
    }


    private void showMotionModeDialog() {
        showAstraMenu("ONE CLICK MOTION", new String[]{
                "✦  One Click Motion · стандартный",
                "✧  Cinematic Motion · 2,3 секунды · 5×4",
                "✧  Cinematic Motion 1.5 · 1,5 секунды · 6×2"
        }, which -> {
            if (which == 0) chooseMotionReference();
            else if (which == 1) chooseCinematicMotionReference();
            else if (which == 2) chooseCinematicMotion15Reference();
        });
    }

    private void chooseCinematicMotionReference() {
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            pick.setType("image/*");
            pick.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 1);
        } else {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
        }
        startActivityForResult(pick, PICK_CINEMATIC_MOTION_REFERENCE);
    }

    private void chooseCinematicMotion15Reference() {
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            pick.setType("image/*");
            pick.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 1);
        } else {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
        }
        startActivityForResult(pick, PICK_CINEMATIC_MOTION_15_REFERENCE);
    }

    private void processCinematicMotion15Reference(Uri uri) {
        addMessage("Референс принят для ASTRA CINEMATIC MOTION 1.5.", true, true);
        addMessage("Разбираю лист 6×2 (12 кадров): плавное движение камеры и 36 кадров видео · 1,5 секунды · 24 FPS…", false, true);
        cinematicMotionExecutor.execute(() -> {
            try {
                Uri video = AstraCinematicMotion15Engine.createVideo(this, uri);
                runOnUiThread(() -> addCinematicMotionVideoMessage(video));
            } catch (Exception e) {
                runOnUiThread(() -> addMessage("Не удалось создать CINEMATIC MOTION 1.5: " +
                        (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                        false, true));
            }
        });
    }

    private void processCinematicMotionReference(Uri uri) {
        addMessage("Референс принят для ASTRA CINEMATIC MOTION.", true, true);
        addMessage("Разбираю лист 5×4 (20 кадров): плавное движение камеры и 55 кадров видео · 2,3 секунды · 24 FPS…", false, true);
        cinematicMotionExecutor.execute(() -> {
            try {
                Uri video = AstraCinematicMotionEngine.createVideo(this, uri);
                runOnUiThread(() -> addCinematicMotionVideoMessage(video));
            } catch (Exception e) {
                runOnUiThread(() -> addMessage("Не удалось создать CINEMATIC MOTION: " +
                        (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                        false, true));
            }
        });
    }

    private void chooseMotionReference() {
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            pick.setType("image/*");
            pick.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 1);
        } else {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
        }
        startActivityForResult(pick, PICK_MOTION_REFERENCE);
    }

    private void chooseStoryMotionReference() {
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            pick.setType("image/*");
            pick.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 1);
        } else {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
        }
        startActivityForResult(pick, PICK_STORY_MOTION_REFERENCE);
    }

    private void processStoryMotionReference(Uri uri) {
        addMessage("Референс принят для ASTRA STORY MOTION.", true, true);
        addMessage("Разделяю четыре сцены и запускаю локальную интерполяцию RIFE…", false, true);
        storyMotionExecutor.execute(() -> {
            try {
                Uri video = AstraStoryMotionEngine.createVideo(this, uri);
                runOnUiThread(() -> addStoryMotionVideoMessage(video));
            } catch (Exception e) {
                runOnUiThread(() -> addMessage("Не удалось создать STORY MOTION: " +
                        (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                        false, true));
            }
        });
    }


    private void processMotionReference(Uri uri) {
        addMessage("Референс принят для ASTRA One Click Motion.", true, true);
        addMessage("Разбираю лист 5×4 и создаю плавное видео…", false, true);
        modelExecutor.execute(() -> {
            try {
                Uri video = AstraMotionEngine.createVideo(this, uri);
                runOnUiThread(() -> addVideoMessage(video));
            } catch (Exception e) {
                runOnUiThread(() -> addMessage("Не удалось создать видео: " +
                        (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                        false, true));
            }
        });
    }

    private void addCinematicMotionVideoMessage(Uri video) {
        addCinematicMotionVideoMessage(video, true);
    }

    private void addCinematicMotionVideoMessage(Uri video, boolean save) {
        if (video == null || video.toString().isEmpty() || messages == null) return;
        String message = "✧ ASTRA CINEMATIC MOTION: видео создано · Movies/ASTRA/CinematicMotion\\nНажми здесь, чтобы открыть MP4.";
        addMessage(message, false, false);
        int last = messages.getChildCount() - 1;
        if (last >= 0) {
            View row = messages.getChildAt(last);
            if (row instanceof ViewGroup && ((ViewGroup) row).getChildCount() > 0) {
                View bubble = ((ViewGroup) row).getChildAt(0);
                bubble.setOnClickListener(v -> {
                    Intent open = new Intent(Intent.ACTION_VIEW);
                    open.setDataAndType(video, "video/mp4");
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(open); }
                    catch (Exception e) { addMessage("Не найдено приложение для просмотра MP4.", false, true); }
                });
            }
        }
        if (save) {
            try {
                history.put(new JSONObject()
                        .put("type", "cinematic_motion_video")
                        .put("text", message)
                        .put("uri", video.toString())
                        .put("user", false));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("messages", history.toString()).apply();
            } catch (Exception e) {
                android.util.Log.e("ASTRA-CINEMATIC-MOTION-CHAT", "Could not persist Cinematic Motion video", e);
            }
        }
    }

    private void addStoryMotionVideoMessage(Uri video) {
        addStoryMotionVideoMessage(video, true);
    }

    private void addStoryMotionVideoMessage(Uri video, boolean save) {
        if (video == null || video.toString().isEmpty() || messages == null) return;
        String message = "✧ ASTRA STORY MOTION: видео создано · Movies/ASTRA/StoryMotion\\nНажми здесь, чтобы открыть MP4.";
        addMessage(message, false, false);
        int last = messages.getChildCount() - 1;
        if (last >= 0) {
            View row = messages.getChildAt(last);
            if (row instanceof ViewGroup && ((ViewGroup) row).getChildCount() > 0) {
                View bubble = ((ViewGroup) row).getChildAt(0);
                bubble.setOnClickListener(v -> {
                    Intent open = new Intent(Intent.ACTION_VIEW);
                    open.setDataAndType(video, "video/mp4");
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(open); }
                    catch (Exception e) { addMessage("Не найдено приложение для просмотра MP4.", false, true); }
                });
            }
        }
        if (save) {
            try {
                history.put(new JSONObject()
                        .put("type", "story_motion_video")
                        .put("text", message)
                        .put("uri", video.toString())
                        .put("user", false));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("messages", history.toString()).apply();
            } catch (Exception e) {
                android.util.Log.e("ASTRA-STORY-MOTION-CHAT", "Could not persist Story Motion video", e);
            }
        }
    }


    private void addVideoMessage(Uri video) {
        addVideoMessage(video, true);
    }

    private void addVideoMessage(Uri video, boolean save) {
        if (video == null || video.toString().isEmpty() || messages == null) return;
        String message = "✦ ASTRA FLOW: видео сохранено · Movies/ASTRA/Flow\\nНажми здесь, чтобы открыть MP4.";
        addMessage(message, false, false);
        int last = messages.getChildCount() - 1;
        if (last >= 0) {
            View row = messages.getChildAt(last);
            if (row instanceof ViewGroup && ((ViewGroup) row).getChildCount() > 0) {
                View bubble = ((ViewGroup) row).getChildAt(0);
                bubble.setOnClickListener(v -> {
                    Intent open = new Intent(Intent.ACTION_VIEW);
                    open.setDataAndType(video, "video/mp4");
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(open); }
                    catch (Exception e) {
                        addMessage("Не найдено приложение для просмотра MP4.", false, true);
                    }
                });
            }
        }
        if (save) {
            try {
                history.put(new JSONObject()
                        .put("type", "flow_video")
                        .put("text", message)
                        .put("uri", video.toString())
                        .put("user", false));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("messages", history.toString()).apply();
            } catch (Exception e) {
                android.util.Log.e("ASTRA-FLOW-CHAT", "Could not persist video message", e);
            }
        }
    }

    public static void onZSkyVideoReady(Context context, Uri video) {
        if (context == null || video == null) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("zsky_pending_videos", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        try {
            pending.put(new JSONObject().put("uri", video.toString()));
            prefs.edit().putString("zsky_pending_videos", pending.toString()).apply();
        } catch (Exception ignored) {}
        ChatActivity activity = activeInstance;
        if (activity != null && activity.chatResumed) activity.runOnUiThread(activity::consumePendingZSkyVideos);
    }

    private void consumePendingZSkyVideos() {
        if (isFinishing() || messages == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("zsky_pending_videos", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        if (pending.length() == 0) return;
        prefs.edit().remove("zsky_pending_videos").apply();
        boolean receivedVideo = false;
        for (int i = 0; i < pending.length(); i++) {
            JSONObject item = pending.optJSONObject(i);
            if (item == null) continue;
            String value = item.optString("uri", "");
            if (!value.isEmpty()) {
                addZSkyVideoMessage(Uri.parse(value), true);
                receivedVideo = true;
            }
        }
        // Recreate only the hidden ZSky WebView, not ChatActivity. This gives the
        // next request a clean /create page while preserving the visible chat,
        // its history, and the authenticated WebView cookies.
        if (receivedVideo) resetZSkyWorkerForNextGeneration();
    }

    private void resetZSkyWorkerForNextGeneration() {
        if (zskyBrowserPanel == null) return;
        try {
            if (workerHost != null) workerHost.removeView(zskyBrowserPanel);
            zskyBrowserPanel.dispose();
        } catch (Exception e) {
            android.util.Log.w("ASTRA-ZSKY-CHAT", "Could not recycle completed ZSky worker", e);
        } finally {
            zskyBrowserPanel = null;
        }
        android.util.Log.i("ASTRA-ZSKY-CHAT",
                "Completed ZSky worker recycled; next prompt will open a fresh create session");
    }

    private void addZSkyVideoMessage(Uri video, boolean save) {
        if (video == null || video.toString().isEmpty() || messages == null) return;
        String message = "✦ ASTRA ZSKY: видео сохранено · Movies/ASTRA/ZSky\\nНажми здесь, чтобы открыть MP4.";
        addMessage(message, false, false);
        int last = messages.getChildCount() - 1;
        if (last >= 0) {
            View row = messages.getChildAt(last);
            if (row instanceof ViewGroup && ((ViewGroup) row).getChildCount() > 0) {
                View bubble = ((ViewGroup) row).getChildAt(0);
                bubble.setOnClickListener(v -> {
                    Intent open = new Intent(Intent.ACTION_VIEW);
                    open.setDataAndType(video, "video/mp4");
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(open); }
                    catch (Exception e) { addMessage("Не найдено приложение для просмотра MP4.", false, true); }
                });
            }
        }
        if (save) {
            try {
                history.put(new JSONObject().put("type", "zsky_video").put("text", message)
                        .put("uri", video.toString()).put("user", false));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("messages", history.toString()).apply();
            } catch (Exception e) { android.util.Log.e("ASTRA-ZSKY-CHAT", "Could not persist video message", e); }
        }
    }

    public static void onAliceVideoReady(Context context, Uri video) {
        if (context == null || video == null) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("alice_pending_videos", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        try {
            pending.put(new JSONObject().put("uri", video.toString()));
            prefs.edit().putString("alice_pending_videos", pending.toString()).apply();
        } catch (Exception ignored) {}
        ChatActivity activity = activeInstance;
        if (activity != null && activity.chatResumed) {
            activity.runOnUiThread(() -> {
                if (activity.chatResumed) activity.consumePendingAliceVideos();
            });
        }
    }

    private void consumePendingAliceVideos() {
        if (isFinishing() || messages == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("alice_pending_videos", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        if (pending.length() == 0) return;
        prefs.edit().remove("alice_pending_videos").apply();
        for (int i=0;i<pending.length();i++) {
            JSONObject item = pending.optJSONObject(i);
            if (item == null) continue;
            String value = item.optString("uri", "");
            if (!value.isEmpty()) addAliceVideoMessage(Uri.parse(value), true);
        }
    }

    private void addAliceVideoMessage(Uri video, boolean save) {
        if (video == null || video.toString().isEmpty() || messages == null) return;
        String message = "✦ ALICE: видео сохранено · Movies/ASTRA/Alice\\nНажми здесь, чтобы открыть MP4.";
        addMessage(message, false, false);
        int last = messages.getChildCount() - 1;
        if (last >= 0) {
            View row = messages.getChildAt(last);
            if (row instanceof ViewGroup && ((ViewGroup) row).getChildCount() > 0) {
                View bubble = ((ViewGroup) row).getChildAt(0);
                bubble.setOnClickListener(v -> {
                    Intent open = new Intent(Intent.ACTION_VIEW);
                    open.setDataAndType(video, "video/mp4");
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(open); }
                    catch (Exception e) { addMessage("Не найдено приложение для просмотра MP4.", false, true); }
                });
            }
        }
        if (save) {
            try {
                history.put(new JSONObject().put("type", "alice_video").put("text", message)
                        .put("uri", video.toString()).put("user", false));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("messages", history.toString()).apply();
            } catch (Exception e) {
                android.util.Log.e("ASTRA-ALICE-CHAT", "Could not persist Alice video message", e);
            }
        }
    }

    /** Queue the copied Shedevrum URL as a user message in ASTRA's own chat. */
    public static void onShedevrumUrlCopied(Context context, String sourceUrl) {
        if (context == null || sourceUrl == null || sourceUrl.trim().isEmpty()) return;
        markShedevrumUrlHandled(context, sourceUrl.trim());
        ChatActivity activity = activeInstance;
        if (activity != null && activity.chatResumed) {
            activity.runOnUiThread(() -> {
                if (activity.chatResumed) activity.addMessage(sourceUrl, true, true);
                else queueShedevrumUrl(context, sourceUrl);
            });
        } else {
            queueShedevrumUrl(context, sourceUrl);
        }
    }

    private static void queueShedevrumUrl(Context context, String sourceUrl) {
        android.content.SharedPreferences prefs = context.getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("shedevrum_pending_urls", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        try {
            pending.put(sourceUrl);
            prefs.edit().putString("shedevrum_pending_urls", pending.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void consumePendingShedevrumUrls() {
        if (isFinishing() || messages == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("shedevrum_pending_urls", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        if (pending.length() == 0) return;
        prefs.edit().remove("shedevrum_pending_urls").apply();
        for (int i = 0; i < pending.length(); i++) {
            String url = pending.optString(i, "");
            if (!url.isEmpty()) {
                markShedevrumUrlHandled(getApplicationContext(), url);
                addMessage(url, true, true);
            }
        }
    }

    // Backward-compatible entry point used by the existing Browser bridge.
    public static void onShedevrumImageReady(Context context, Uri image, String sourceUrl) {
        if (context == null || image == null) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("shedevrum_pending_images", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        try {
            pending.put(new JSONObject().put("uri", image.toString()).put("source", sourceUrl == null ? "" : sourceUrl));
            prefs.edit().putString("shedevrum_pending_images", pending.toString()).apply();
        } catch (Exception ignored) {}
        ChatActivity activity = activeInstance;
        if (activity != null && activity.chatResumed) {
            activity.runOnUiThread(() -> {
                if (activity.chatResumed) activity.consumePendingShedevrumImages();
            });
        }
    }

    public static void onShedevrumImageFailed(Context context, String sourceUrl, String error) {
        if (context == null) return;
        String message = "Не удалось скачать картину из Шедеврума: " + String.valueOf(error)
                + "\nСсылка: " + String.valueOf(sourceUrl);
        ChatActivity activity = activeInstance;
        if (activity != null && activity.chatResumed) {
            activity.runOnUiThread(() -> {
                if (activity.chatResumed) activity.addMessage("✦ ASTRA · " + message, false, true);
                else context.getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("shedevrum_download_error", message).apply();
            });
        } else {
            context.getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                    .putString("shedevrum_download_error", message).apply();
        }
    }

    private static void markShedevrumUrlHandled(Context context, String url) {
        if (context == null || url == null || url.trim().isEmpty()) return;
        context.getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                .putString("shedevrum_last_processed_url", url.trim()).apply();
    }

    private static String extractShedevrumPostUrl(String text) {
        if (text == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("https?://(?:www\\.)?shedevrum\\.ai/post/[^\\s<>\\\"']+",
                        java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text);
        if (!matcher.find()) return null;
        return matcher.group().replaceAll("[.,;:!?)\\]]+$", "");
    }

    /** Clipboard is only a fallback inside the active Shedevrum automation task. */
    private void consumeCopiedShedevrumUrl() {
        if (isFinishing() || !chatResumed) return;
        try {
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (clipboard == null || !clipboard.hasPrimaryClip()) return;
            android.content.ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence value = clip.getItemAt(0).coerceToText(this);
            String url = extractShedevrumPostUrl(value == null ? "" : value.toString().trim());
            if (url == null) return;
            android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
            String last = prefs.getString("shedevrum_last_processed_url", "");
            if (url.equals(last)) return;
            // Persist before starting asynchronous work so repeated onResume calls cannot duplicate it.
            markShedevrumUrlHandled(getApplicationContext(), url);
            addMessage(url, true, true);
            addMessage("✦ ASTRA · Ссылка найдена в буфере обмена. Скачиваю оригинал картины…", false, true);
            ShedevrumResultDownloader.downloadAndDeliver(getApplicationContext(), url);
        } catch (Exception e) {
            android.util.Log.w("ASTRA-SHEDEVRUM", "Clipboard check failed", e);
        }
    }

    private void consumePendingShedevrumDownloadError() {
        if (isFinishing() || messages == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
        String error = prefs.getString("shedevrum_download_error", "");
        if (error == null || error.isEmpty()) return;
        prefs.edit().remove("shedevrum_download_error").apply();
        addMessage("✦ ASTRA · " + error, false, true);
    }

    private void consumePendingShedevrumImages() {
        if (isFinishing() || messages == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("shedevrum_pending_images", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        if (pending.length() == 0) return;
        prefs.edit().remove("shedevrum_pending_images").apply();
        for (int i = 0; i < pending.length(); i++) {
            JSONObject item = pending.optJSONObject(i);
            if (item == null) continue;
            Uri image = Uri.parse(item.optString("uri", ""));
            if (!image.toString().isEmpty())
                addShedevrumImageMessage(image, item.optString("source", ""), true);
        }
    }

    private void addShedevrumImageMessage(Uri image, String sourceUrl, boolean save) {
        if (image == null || image.toString().isEmpty()) return;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(9), dp(10), dp(10));
        card.setBackground(round(Color.rgb(30, 42, 65), Color.rgb(57, 91, 119), 17));

        TextView caption = label("✦ ASTRA · ПОЛУЧЕНО ИЗ ШЕДЕВРУМА · ИЗОБРАЖЕНИЕ ОТПРАВЛЕНО В ЧАТ", 12, WHITE, true);
        caption.setPadding(dp(3), dp(2), dp(3), dp(8));
        card.addView(caption, new LinearLayout.LayoutParams(-1, -2));

        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setAdjustViewBounds(true);
        preview.setMaxHeight(dp(320));
        preview.setBackground(round(Color.rgb(16, 22, 38), Color.rgb(57, 91, 119), 12));
        try { preview.setImageURI(image); } catch (Exception ignored) {}
        card.addView(preview, new LinearLayout.LayoutParams(-1, dp(300)));

        Button open = smallButton("▧  ОТКРЫТЬ ИЗОБРАЖЕНИЕ", CYAN);
        open.setOnClickListener(v -> {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(image, "image/*");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try { startActivity(view); }
            catch (Exception e) { addMessage("Не удалось открыть скачанное изображение.", false, true); }
        });
        card.addView(open, new LinearLayout.LayoutParams(-1, dp(44)));

        if (sourceUrl != null && !sourceUrl.isEmpty()) {
            TextView source = label("Открыть публикацию в Шедевруме ↗", 11, CYAN, false);
            source.setPadding(dp(3), dp(8), dp(3), dp(2));
            source.setOnClickListener(v -> {
                try {
                    Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl));
                    startActivity(browser);
                } catch (Exception ignored) {}
            });
            card.addView(source, new LinearLayout.LayoutParams(-1, -2));
        }

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.setMargins(dp(2), dp(5), dp(2), dp(7));
        row.addView(card, cardParams);
        messages.addView(row);
        messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));

        if (save) {
            try {
                history.put(new JSONObject().put("type", "shedevrum_image")
                        .put("text", "SHEDEVRUM · оригинал скачан")
                        .put("uri", image.toString()).put("source", sourceUrl == null ? "" : sourceUrl)
                        .put("text", "Посмотри это изображение из Шедеврума.")
                        .put("user", true));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("messages", history.toString()).apply();
            } catch (Exception ignored) {}
        }
    }

    public static void onPerchanceImageReady(Uri image) {
        ChatActivity activity = activeInstance;
        if (activity != null) onPerchanceImageReady(activity, image);
    }

    public static void onPerchanceImageReady(Context context, Uri image) {
        if (context == null || image == null) return;
        // Persist delivery before notifying the chat. The chat may have been destroyed in background.
        android.content.SharedPreferences prefs = context.getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try {
            String raw = prefs.getString("perchance_pending", "[]");
            pending = new JSONArray(raw);
        } catch (Exception e) { pending = new JSONArray(); }
        try {
            pending.put(new JSONObject().put("uri", image.toString()));
            prefs.edit().putString("perchance_pending", pending.toString()).apply();
        } catch (Exception ignored) {}
        ChatActivity activity = activeInstance;
        if (activity != null) activity.runOnUiThread(activity::consumePendingPerchanceImages);
    }


    public static void onFlowDownloadProgress(Context context, String message) {
        if (context == null || message == null) return;
        context.getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                .putString("flow_download_status", message).apply();
        ChatActivity activity = activeInstance;
        if (activity != null) {
            activity.runOnUiThread(() -> activity.renderFlowDownloadProgress(message));
        }
    }

    private void renderFlowDownloadProgress(String message) {
        if (flowDownloadStatus == null) return;
        if (message == null || message.trim().isEmpty()) {
            flowDownloadStatus.setVisibility(View.GONE);
            return;
        }
        flowDownloadStatus.setText("⬇  FLOW · " + message);
        flowDownloadStatus.setVisibility(View.VISIBLE);
    }

    // Persist Flow video delivery while the chat screen is in the background.
    public static void onFlowVideoReady(Context context, Uri video) {
        if (context == null || video == null) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("flow_pending_videos", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        try {
            pending.put(new JSONObject().put("uri", video.toString()));
            prefs.edit().putString("flow_pending_videos", pending.toString()).apply();
        } catch (Exception ignored) {}
        ChatActivity activity = activeInstance;
        if (activity != null && activity.chatResumed) {
            activity.runOnUiThread(() -> {
                if (activity.chatResumed) activity.consumePendingFlowVideos();
            });
        }
    }

    private void consumePendingFlowVideos() {
        if (isFinishing() || messages == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("flow_pending_videos", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        if (pending.length() == 0) return;
        prefs.edit().remove("flow_pending_videos").apply();
        for (int i = 0; i < pending.length(); i++) {
            JSONObject item = pending.optJSONObject(i);
            if (item == null) continue;
            String value = item.optString("uri", "");
            if (!value.isEmpty()) addVideoMessage(Uri.parse(value), true);
        }
    }

    private void consumePendingPerchanceImages() {
        if (isFinishing() || messages == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("astra_chat", MODE_PRIVATE);
        JSONArray pending;
        try { pending = new JSONArray(prefs.getString("perchance_pending", "[]")); }
        catch (Exception e) { pending = new JSONArray(); }
        if (pending.length() == 0) return;
        prefs.edit().remove("perchance_pending").apply();
        for (int i = 0; i < pending.length(); i++) {
            JSONObject item = pending.optJSONObject(i);
            if (item == null) continue;
            Uri image = Uri.parse(item.optString("uri", ""));
            if (image.toString().isEmpty()) continue;
            addPerchanceImageMessage(image, true);
        }
    }

    private void addPerchanceImageMessage(Uri image, boolean save) {
        if (image == null || image.toString().isEmpty()) return;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(9), dp(10), dp(10));
        card.setBackground(round(Color.rgb(30, 42, 65), Color.rgb(57, 91, 119), 17));

        TextView caption = label("✦ PERCHANCE · изображение сохранено в Pictures/ASTRA/Perchance", 13, WHITE, false);
        caption.setPadding(dp(3), dp(2), dp(3), dp(8));
        card.addView(caption, new LinearLayout.LayoutParams(-1, -2));

        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setAdjustViewBounds(true);
        preview.setMaxHeight(dp(280));
        preview.setBackground(round(Color.rgb(16, 22, 38), Color.rgb(57, 91, 119), 12));
        try {
            preview.setImageURI(image);
        } catch (Exception e) {
            preview.setImageDrawable(null);
        }
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(-1, dp(280));
        card.addView(preview, imageParams);
        card.setOnClickListener(v -> {
            Intent open = new Intent(Intent.ACTION_VIEW);
            open.setDataAndType(image, "image/*");
            open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try { startActivity(open); }
            catch (Exception e) {
                addMessage("Не удалось открыть изображение из Галереи.", false, true);
            }
        });

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.LEFT);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.setMargins(dp(2), dp(5), dp(2), dp(7));
        row.addView(card, cardParams);
        messages.addView(row);
        messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));

        if (save) {
            try {
                history.put(new JSONObject()
                        .put("type", "perchance_image")
                        .put("text", "PERCHANCE · изображение сохранено")
                        .put("uri", image.toString())
                        .put("user", false));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit()
                        .putString("messages", history.toString()).apply();
            } catch (Exception ignored) {}
        }
    }

    private void updateProviderStatus() {
        boolean ready = OpenRouterClient.hasKey();
        modelStatus.setText(ready ? "● OPENROUTER ПОДКЛЮЧЁН · МОДЕЛЬ: FREE ROUTER"
                : "Вставь API-ключ OpenRouter один раз для подключения");
        // OpenRouter management is available from the Services panel.
    }

    private void showOpenRouterSetup() {
        Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(19), dp(18), dp(19), dp(15));
        card.setBackground(round(Color.argb(250, 11, 16, 32), withAlpha(CYAN, 205), 19));
        card.setElevation(dp(18));

        TextView heading = label("ASTRA CONNECT · OPENROUTER", 18, WHITE, true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView description = label("Вставь API-ключ. Он будет сохранён на этом устройстве. По умолчанию используется маршрутизатор openrouter/free.", 13, Color.rgb(177, 188, 214), false);
        description.setPadding(dp(2), dp(9), dp(2), dp(13));
        card.addView(description, new LinearLayout.LayoutParams(-1, -2));

        EditText keyInput = new EditText(this);
        keyInput.setSingleLine(true);
        keyInput.setHint("sk-or-v1-…");
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyInput.setTextColor(WHITE);
        keyInput.setHintTextColor(Color.GRAY);
        keyInput.setPadding(dp(13), dp(8), dp(13), dp(8));
        keyInput.setBackground(round(Color.rgb(20, 27, 49), withAlpha(CYAN, 170), 13));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, dp(54));
        inputParams.bottomMargin = dp(14);
        card.addView(keyInput, inputParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        Button save = new Button(this);
        save.setText("СОХРАНИТЬ КЛЮЧ");
        save.setTextColor(WHITE);
        save.setAllCaps(false);
        save.setBackground(round(Color.rgb(54, 68, 116), withAlpha(CYAN, 220), 13));
        Button clear = new Button(this);
        clear.setText("УДАЛИТЬ СОХРАНЁННЫЙ КЛЮЧ");
        clear.setTextColor(Color.rgb(211, 177, 255));
        clear.setAllCaps(false);
        clear.setBackground(round(Color.rgb(25, 31, 52), withAlpha(LILAC, 170), 13));
        TextView cancel = label("ОТМЕНА", 13, CYAN, true);
        cancel.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        cancel.setPadding(dp(8), dp(12), dp(4), dp(2));
        actions.addView(save, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(-1, dp(46));
        clearParams.topMargin = dp(8);
        actions.addView(clear, clearParams);
        actions.addView(cancel, new LinearLayout.LayoutParams(-1, dp(36)));
        card.addView(actions);

        save.setOnClickListener(v -> {
            try {
                OpenRouterClient.saveKey(keyInput.getText().toString());
                updateProviderStatus();
                dialog.dismiss();
                addMessage("OpenRouter подключён. Теперь можно общаться без загрузки GGUF-модели. ✦", false, true);
            } catch (Exception e) {
                keyInput.setError("Не удалось сохранить ключ");
                modelStatus.setText("Ключ не сохранён: " + e.getMessage());
            }
        });
        clear.setOnClickListener(v -> {
            OpenRouterClient.clearKey();
            updateProviderStatus();
            dialog.dismiss();
            addMessage("Сохранённый ключ OpenRouter удалён.", false, true);
        });
        cancel.setOnClickListener(v -> dialog.dismiss());

        dialog.setContentView(card);
        dialog.setCancelable(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
            window.width = getResources().getDisplayMetrics().widthPixels - dp(42);
            window.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            window.gravity = Gravity.CENTER;
            window.dimAmount = 0.76f;
            dialog.getWindow().setAttributes(window);
        }
    }

    private void launchBrowser() {
        Intent service = new Intent(this, BrowserBridgeService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service);
        else startService(service);
        WebViewBrowserController.ensureHost(this);
    }

    private void sendMessage() {
        String value = input.getText().toString().trim();
        if (value.isEmpty() || busy) return;
        String zskyPrompt = extractZSkyPrompt(value);
        if (isZSkyRequest(value) && (zskyPrompt == null || zskyPrompt.isEmpty())) {
            addMessage(value, true, true);
            input.setText("");
            addMessage("Напиши описание видео после ZSky, например: «Астра сделай видео ZSky: волшебница идёт по городу под дождём».", false, true);
            return;
        }
        if (zskyPrompt != null && !zskyPrompt.isEmpty()) {
            addMessage(value, true, true);
            input.setText("");
            addMessage("✦ ASTRA · запускаю ZSky внутри фонового слоя чата…", false, true);
            startZSkyGeneration(zskyPrompt);
            modelStatus.setText("● ASTRA · ZSKY РАБОТАЕТ В ЧАТЕ");
            return;
        }
        String flowPrompt = extractFlowPrompt(value);
        if (flowPrompt != null && !flowPrompt.isEmpty()) {
            addMessage(value, true, true);
            input.setText("");
            addMessage("✦ ASTRA · создаю видео через Google Flow: " + flowPrompt, false, true);
            startFlowGeneration(flowPrompt);
            modelStatus.setText("● ASTRA · GOOGLE FLOW РАБОТАЕТ В ФОНЕ");
            return;
        }
        String perchancePrompt = extractPerchancePrompt(value);
        if (perchancePrompt != null && !perchancePrompt.isEmpty()) {
            addMessage(value, true, true);
            input.setText("");
            startPerchanceGeneration(perchancePrompt);
            modelStatus.setText("● ASTRA · СОЗДАЮ ИЗОБРАЖЕНИЕ");
            return;
        }
        if (!OpenRouterClient.hasKey()) {
            addMessage("Сначала открой «СЕРВИСЫ» → «Подключить OpenRouter · API KEY» и вставь ключ.", false, true);
            return;
        }
        addMessage(value, true, true);
        input.setText("");
        String localAnswer = AstraCore.handleLocal(value);
        if (localAnswer != null) {
            addMessage(localAnswer, false, true);
            modelStatus.setText("● ASTRA · ЛОКАЛЬНЫЙ ОТВЕТ");
            return;
        }
        busy = true;
        modelStatus.setText("ASTRA ОБРАЩАЕТСЯ К OPENROUTER…");
        modelExecutor.execute(() -> {
            String answer = OpenRouterClient.chat(value, history, "openrouter/free");
            runOnUiThread(() -> {
                addMessage(answer.isEmpty() ? "Модель не вернула ответ." : answer, false, true);
                busy = false;
                updateProviderStatus();
            });
        });
    }

    private void startZSkyGeneration(String prompt) {
        if (prompt == null || prompt.trim().isEmpty() || isFinishing()) return;
        if (zskyBrowserPanel == null) {
            zskyBrowserPanel = new ZSkyBrowserPanel(this, prompt.trim());
            if (workerHost != null) workerHost.addView(zskyBrowserPanel,
                    new FrameLayout.LayoutParams(-1, -1));
        } else {
            zskyBrowserPanel.submitPrompt(prompt.trim());
        }
        zskyBrowserPanel.onHostResume();
        modelStatus.setText("● ASTRA · ZSKY РАБОТАЕТ В ЧАТЕ");
    }

    private void startFlowGeneration(String prompt) {
        if (prompt == null || prompt.trim().isEmpty() || isFinishing()) return;
        if (flowBrowserPanel == null) {
            flowBrowserPanel = new FlowBrowserPanel(this, prompt.trim());
            if (workerHost != null) workerHost.addView(flowBrowserPanel,
                    new FrameLayout.LayoutParams(-1, -1));
        } else {
            flowBrowserPanel.submitPrompt(prompt.trim());
        }
        flowBrowserPanel.onHostResume();
        modelStatus.setText("● ASTRA · GOOGLE FLOW РАБОТАЕТ В ЧАТЕ");
    }


    private void showComposerPlusMenu() {
        showAstraMenu("СОЗДАНИЕ · ASTRA", new String[]{
                "✦  Сгенерировать картину",
                "▶  Сгенерировать видео",
                "▧  Сгенерировать GIF",
                "✦  Оживить фото через Alice · автоматически"
        }, which -> {
            if (which == 0) showImageProviderMenu();
            else if (which == 1) showVideoProviderMenu();
            else if (which == 2) startActivity(new Intent(this, GifStudioActivity.class));
            else if (which == 3) chooseAliceImage();
        });
    }

    private void showVideoProviderMenu() {
        showAstraMenu("ASTRA VIDEO · ГЕНЕРАТОРЫ", new String[]{
                "▶  GOOGLE FLOW · видео",
                "✦  ZSKY · видео"
        }, which -> {
            if (which == 0) showFlowPromptDialog();
            else if (which == 1) showZSkyPromptDialog();
        });
    }

    private void showFlowPromptDialog() {
        showAstraPromptDialog("GOOGLE FLOW · НОВОЕ ВИДЕО",
                "Опиши сцену, движение и стиль видео…", "ЗАПУСТИТЬ", prompt -> {
                    addMessage("✦ ASTRA · создаю видео через Google Flow: " + prompt, false, true);
                    startFlowGeneration(prompt);
                    modelStatus.setText("● ASTRA · GOOGLE FLOW РАБОТАЕТ В ФОНЕ");
                });
    }

    private void showZSkyPromptDialog() {
        showAstraPromptDialog("ZSKY · НОВОЕ ВИДЕО",
                "Опиши видео, которое нужно создать…", "ЗАПУСТИТЬ", prompt -> {
                    addMessage("✦ ASTRA · создаю видео через ZSky: " + prompt, false, true);
                    startZSkyGeneration(prompt);
                    modelStatus.setText("● ASTRA · ZSKY РАБОТАЕТ В ЧАТЕ");
                });
    }

    private void showImageProviderMenu() {
        showAstraMenu("ASTRA IMAGE · ГЕНЕРАТОРЫ", new String[]{
                "✦  PERCHANCE · изображение",
                "◉  ALICE MEDIA · оживить фото"
        }, which -> {
            if (which == 0) showPerchancePromptDialog();
            else if (which == 1) chooseAliceImage();
        });
    }

    private void chooseAliceImage() {
        showAstraPromptDialog("ALICE MEDIA · ОЖИВИТЬ ФОТО",
                "Опиши движение для Alice…", "ПРОДОЛЖИТЬ", prompt -> {
                    addMessage("✦ ASTRA · открываю Alice и подготавливаю промпт…", false, true);
                    ensureAliceWorker();
                    if (aliceBrowserPanel != null) aliceBrowserPanel.startAutomaticAnimation(prompt);
                    else addMessage("Не удалось открыть Alice Media.", false, true);
                });
    }

    private void chooseAliceGalleryPhotoForPendingChooser() {
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            pick.setType("image/*");
            pick.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 1);
        } else {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
        }
        try {
            startActivityForResult(pick, PICK_ALICE_IMAGE);
        } catch (Exception e) {
            aliceGalleryPickerOpen = false;
            if (aliceGalleryCardRow != null) {
                Button choose = findButtonInGalleryRow(aliceGalleryCardRow);
                if (choose != null) choose.setEnabled(true);
            }
            addMessage("Не удалось открыть выбор фото: " + e.getMessage(), false, true);
        }
    }

    private Button findButtonInGalleryRow(LinearLayout row) {
        if (row == null || row.getChildCount() == 0) return null;
        View card = row.getChildAt(0);
        if (!(card instanceof LinearLayout)) return null;
        LinearLayout box = (LinearLayout) card;
        for (int i = 0; i < box.getChildCount(); i++) {
            View child = box.getChildAt(i);
            if (child instanceof Button) return (Button) child;
        }
        return null;
    }

    private void promptAliceImage(Uri image) {
        showAliceImagePrompt(image, false);
    }

    private void promptAliceImageForPendingChooser(Uri image) {
        showAliceImagePrompt(image, true);
    }

    private void showAliceImagePrompt(Uri image, boolean pendingChooser) {
        Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(17), dp(18), dp(14));
        card.setBackground(round(Color.argb(250, 11, 16, 32), withAlpha(LILAC, 205), 19));
        card.setElevation(dp(18));

        TextView heading = label("ALICE MEDIA · ОЖИВИТЬ ФОТО", 18, WHITE, true);
        heading.setPadding(dp(2), dp(1), dp(2), dp(11));
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        ImageView preview = new ImageView(this);
        preview.setImageURI(image);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.setBackground(round(Color.rgb(29, 34, 58), LILAC, 14));
        preview.setClipToOutline(true);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-1, dp(154));
        previewParams.bottomMargin = dp(10);
        card.addView(preview, previewParams);

        TextView selectedLabel = label("✦  ФОТО ВЫБРАНО · ASTRA GALLERY", 11, CYAN, true);
        selectedLabel.setPadding(dp(2), 0, dp(2), dp(8));
        card.addView(selectedLabel, new LinearLayout.LayoutParams(-1, -2));

        EditText promptInput = new EditText(this);
        promptInput.setHint("Опиши движение для Alice…");
        promptInput.setTextColor(WHITE);
        promptInput.setHintTextColor(Color.GRAY);
        promptInput.setGravity(Gravity.TOP | Gravity.LEFT);
        promptInput.setMinLines(2);
        promptInput.setMaxLines(4);
        promptInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        promptInput.setBackground(round(Color.rgb(20, 27, 49), withAlpha(CYAN, 160), 12));
        LinearLayout.LayoutParams promptParams = new LinearLayout.LayoutParams(-1, dp(88));
        promptParams.bottomMargin = dp(12);
        card.addView(promptInput, promptParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = new Button(this);
        cancel.setText("ОТМЕНА");
        cancel.setTextColor(Color.rgb(190, 198, 220));
        cancel.setAllCaps(false);
        cancel.setBackground(round(Color.rgb(25, 31, 52), withAlpha(LILAC, 100), 12));
        Button launch = new Button(this);
        launch.setText("ЗАПУСТИТЬ");
        launch.setTextColor(WHITE);
        launch.setAllCaps(false);
        launch.setBackground(round(Color.rgb(73, 57, 126), withAlpha(LILAC, 230), 12));
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, dp(47), 1f);
        left.rightMargin = dp(6);
        actions.addView(cancel, left);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, dp(47), 1f);
        right.leftMargin = dp(6);
        actions.addView(launch, right);
        card.addView(actions);

        Runnable cancelPending = () -> {
            if (pendingChooser && aliceBrowserPanel != null) aliceBrowserPanel.cancelPendingFileChooser();
        };
        cancel.setOnClickListener(v -> { dialog.dismiss(); cancelPending.run(); });
        launch.setOnClickListener(v -> {
            String prompt = promptInput.getText().toString().trim();
            if (prompt.isEmpty()) {
                promptInput.setError("Напиши описание движения");
                return;
            }
            dialog.dismiss();
            addMessage("✦ ASTRA · передаю картину и промпт в Alice…", false, true);
            if (pendingChooser) {
                if (aliceBrowserPanel != null) aliceBrowserPanel.provideFileToAlice(image, prompt);
                else addMessage("Alice больше не подключена. Открой её заново и повтори выбор.", false, true);
            } else {
                ensureAliceWorker();
                if (aliceBrowserPanel != null) aliceBrowserPanel.submitImageAndPrompt(image, prompt);
            }
        });

        dialog.setOnCancelListener(d -> cancelPending.run());
        dialog.setContentView(card);
        dialog.setCancelable(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
            window.width = getResources().getDisplayMetrics().widthPixels - dp(42);
            window.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            window.gravity = Gravity.CENTER;
            window.dimAmount = 0.76f;
            dialog.getWindow().setAttributes(window);
        }
    }

    public void requestAliceGalleryForPendingChooser() {
        runOnUiThread(() -> {
            // Repeated WebView callbacks must not append duplicate Gallery cards.
            if (aliceGalleryCardRow != null && aliceGalleryCardRow.getParent() != null) return;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            card.setBackground(round(Color.rgb(25, 31, 57), LILAC, 18));
            TextView heading = label("✦  ASTRA GALLERY", 14, LILAC, true);
            card.addView(heading, new LinearLayout.LayoutParams(-1, -2));
            TextView hint = label("Alice ждёт фотографию. Выбери её здесь — системное меню Alice больше не понадобится.", 13, WHITE, false);
            hint.setPadding(0, dp(6), 0, dp(10));
            card.addView(hint, new LinearLayout.LayoutParams(-1, -2));
            Button choose = smallButton("▧  ВЫБРАТЬ ФОТО", CYAN);
            choose.setTextSize(13);
            choose.setOnClickListener(v -> {
                if (aliceGalleryPickerOpen) return;
                aliceGalleryPickerOpen = true;
                choose.setEnabled(false);
                chooseAliceGalleryPhotoForPendingChooser();
            });
            card.addView(choose, new LinearLayout.LayoutParams(-1, dp(48)));
            LinearLayout row = new LinearLayout(this);
            row.setPadding(dp(2), dp(5), dp(2), dp(5));
            row.addView(card, new LinearLayout.LayoutParams(-1, -2));
            aliceGalleryCardRow = row;
            messages.addView(row);
            messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void ensureAliceWorker() {
        if (overlayHost == null || isFinishing()) return;
        if (aliceBrowserPanel == null) {
            aliceBrowserPanel = new AliceBrowserPanel(this, message ->
                    runOnUiThread(() -> addMessage("✦ Alice · " + message, false, true)));
            overlayHost.addView(aliceBrowserPanel, new FrameLayout.LayoutParams(-1, -1));
        }
        // Automation must never cover the chat. The attached WebView stays alive while GONE.
        aliceBrowserPanel.setVisibility(View.GONE);
        aliceBrowserPanel.onHostResume();
        android.util.Log.i("ASTRA-ALICE", "Hidden Alice worker ready; chat remains foreground");
    }

    private void openAliceMediaPanel() {
        if (overlayHost == null || isFinishing()) return;
        if (aliceBrowserPanel == null) {
            aliceBrowserPanel = new AliceBrowserPanel(this, message ->
                    runOnUiThread(() -> addMessage("✦ Alice · " + message, false, true)));
            overlayHost.addView(aliceBrowserPanel, new FrameLayout.LayoutParams(-1, -1));
        }
        aliceBrowserPanel.setVisibility(View.VISIBLE);
        aliceBrowserPanel.bringToFront();
        aliceBrowserPanel.onHostResume();
        android.util.Log.i("ASTRA-ALICE", "Manual Alice panel shown; WebView retained in ChatActivity");
    }

    private void openPerchanceStudio() {
        // Open the full provider page for manual login, model/settings changes and account maintenance.
        startActivity(new Intent(this, PerchanceBrowserActivity.class));
    }

    private void showPerchancePromptDialog() {
        showAstraPromptDialog("PERCHANCE · НОВОЕ ИЗОБРАЖЕНИЕ",
                "Например: волшебный город под фиолетовой луной…", "СОЗДАТЬ",
                this::startPerchanceGeneration);
    }

    private void startPerchanceGeneration(String prompt) {
        if (prompt == null || prompt.trim().isEmpty() || isFinishing()) return;
        addMessage("✦ ASTRA · создаю изображение: " + prompt.trim(), false, true);
        if (perchanceBrowserPanel == null) {
            perchanceBrowserPanel = new PerchanceBrowserPanel(this, true, prompt.trim());
            if (workerHost != null) workerHost.addView(perchanceBrowserPanel,
                    new FrameLayout.LayoutParams(-1, -1));
        } else {
            perchanceBrowserPanel.submitPrompt(prompt.trim());
        }
        perchanceBrowserPanel.onHostResume();
        modelStatus.setText("● ASTRA · ГЕНЕРАЦИЯ ИЗОБРАЖЕНИЯ");
    }

    private boolean isZSkyRequest(String text) {
        if (text == null) return false;
        String v = text.trim().toLowerCase(java.util.Locale.ROOT);
        return v.startsWith("zsky:") || v.matches("(?iu)^\\s*(?:астра[,!]?\\s*)?(?:сделай|создай|сгенерируй)\\s+(?:мне\\s+)?видео\\s+zsky\\b.*")
                || v.matches("(?iu)^\\s*(?:астра[,!]?\\s*)?zsky\\s+(?:сделай|создай|сгенерируй)\\s+(?:мне\\s+)?видео\\b.*");
    }

    private String extractZSkyPrompt(String text) {
        if (text == null) return null;
        String value = text.trim();
        // Explicit provider routing must run before the generic video/Flow parser.
        Pattern p = Pattern.compile("(?iu)^\\s*(?:астра[,!]?\\s*)?(?:(?:сделай|создай|сгенерируй)\\s+(?:мне\\s+)?видео\\s+zsky|zsky\\s*:)\\s*[:—-]?\\s*(.*)$");
        Matcher m = p.matcher(value);
        if (m.matches()) return m.group(1).trim();
        Pattern reverse = Pattern.compile("(?iu)^\\s*(?:астра[,!]?\\s*)?zsky\\s+(?:сделай|создай|сгенерируй)\\s+(?:мне\\s+)?видео\\s*[:—-]?\\s*(.*)$");
        Matcher r = reverse.matcher(value);
        return r.matches() ? r.group(1).trim() : null;
    }

    private String extractFlowPrompt(String text) {
        if (text == null) return null;
        String value = text.trim();
        String[] prefixes = {"flow:", "google flow:", "флоу:", "создай видео", "сгенерируй видео",
                "сделай видео", "анимируй", "generate video:", "create video:", "make a video:"};
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        for (String prefix : prefixes) {
            if (lower.startsWith(prefix)) {
                String prompt = value.substring(prefix.length()).replaceFirst("^[\\s:—-]+", "").trim();
                if (!prompt.isEmpty()) return prompt;
            }
        }
        Pattern ru = Pattern.compile("(?iu)^\\s*(?:пожалуйста[,!]?\\s*)?(?:создай|сгенерируй|сделай)\\s+(?:мне\\s+)?видео\\s*[:—-]?\\s*(.+)$");
        Matcher rm = ru.matcher(value);
        if (rm.matches()) return rm.group(1).trim();
        Pattern en = Pattern.compile("(?i)^\\s*(?:please\\s+)?(?:generate|create|make)\\s+(?:a\\s+)?video\\s*[:—-]?\\s*(.+)$");
        Matcher em = en.matcher(value);
        return em.matches() ? em.group(1).trim() : null;
    }

    private String extractPerchancePrompt(String text) {
        if (text == null) return null;
        String value = text.trim();
        String[] prefixes = {
                "perchance:", "перчанс:",
                "создай изображение", "сгенерируй изображение",
                "создай картинку", "сгенерируй картинку",
                "создай картину", "сгенерируй картину",
                "создай иллюстрацию", "сгенерируй иллюстрацию",
                "нарисуй", "сделай картинку", "сделай изображение",
                "generate image:", "create image:", "make an image:"
        };
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        for (String prefix : prefixes) {
            if (lower.startsWith(prefix)) {
                String prompt = value.substring(prefix.length()).replaceFirst("^[\\s:—-]+", "").trim();
                if (!prompt.isEmpty()) return prompt;
            }
        }
        Pattern ru = Pattern.compile("(?iu)^\\s*(?:пожалуйста[,!]?\\s*)?(?:создай|сгенерируй|сделай)\\s+(?:мне\\s+)?(?:изображение|картинку|картину|иллюстрацию|арт)\\s*[:—-]?\\s*(.+)$");
        Matcher rm = ru.matcher(value);
        if (rm.matches()) return rm.group(1).trim();
        Pattern en = Pattern.compile("(?i)^\\s*(?:please\\s+)?(?:generate|create|make)\\s+(?:an?\\s+)?(?:image|picture|illustration)\\s*[:—-]?\\s*(.+)$");
        Matcher em = en.matcher(value);
        if (em.matches()) return em.group(1).trim();
        return null;
    }

    private JSONObject parse(String raw) {
        try { return new JSONObject(raw); }
        catch (Exception e) { return new JSONObject(); }
    }

    private void addMessage(String text, boolean user, boolean save) {
        TextView bubble = label(text, 15, user ? Color.rgb(205, 255, 226) : WHITE, false);
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        bubble.setBackground(round(user ? Color.rgb(5, 55, 34) : Color.rgb(3, 34, 22),
                withAlpha(user ? LILAC : CYAN, 90), 17));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(user ? Gravity.RIGHT : Gravity.LEFT);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.setMargins(dp(5), dp(8), dp(5), dp(8));
        bubble.setMaxWidth(getResources().getDisplayMetrics().widthPixels - dp(100));
        row.addView(bubble, bp);
        messages.addView(row);
        messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));
        if (save) {
            try {
                history.put(new JSONObject().put("text", text).put("user", user));
                getSharedPreferences("astra_chat", MODE_PRIVATE).edit().putString("messages", history.toString()).apply();
            } catch (Exception ignored) {}
        }
    }

    private JSONArray loadHistory() {
        try {
            String raw = getSharedPreferences("astra_chat", MODE_PRIVATE).getString("messages", null);
            return raw == null ? new JSONArray() : new JSONArray(raw);
        } catch (Exception e) { return new JSONArray(); }
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private Button smallButton(String text, int accent) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(10);
        b.setTextColor(accent);
        b.setAllCaps(false);
        b.setBackground(round(Color.rgb(4, 36, 24), withAlpha(accent, 150), 15));
        return b;
    }

    private Button composerActionButton(String text, int accent, int base) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(text.equals("➤") ? 21 : 25);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(0, 0, 0, dp(2));
        GradientDrawable fill = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{accent, base});
        fill.setCornerRadius(dp(16));
        b.setBackground(fill);
        b.setElevation(dp(5));
        return b;
    }

    private GradientDrawable round(int color, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), stroke);
        return d;
    }


    /** Lightweight native ASTRA emblem: A mark, orbital ribbon and audio waveform. */
    private class AstraMarkView extends android.view.View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        AstraMarkView(Context context) { super(context); setLayerType(View.LAYER_TYPE_SOFTWARE, null); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            float unit = Math.min(w, h), pad = unit * 0.045f;
            RectF box = new RectF(pad, pad, w-pad, h-pad);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new android.graphics.LinearGradient(0, 0, w, h,
                    new int[]{Color.rgb(3, 40, 25), Color.rgb(1, 14, 10)},
                    null, android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRoundRect(box, unit*.27f, unit*.27f, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.2f, unit*.018f));
            paint.setColor(Color.argb(210, 36, 255, 153));
            paint.setShadowLayer(unit*.11f, 0, 0, Color.argb(170, 0, 255, 130));
            canvas.drawRoundRect(box, unit*.27f, unit*.27f, paint);
            paint.clearShadowLayer();
            RectF orbit = new RectF(unit*.17f, unit*.15f, unit*.83f, unit*.83f);
            paint.setStrokeWidth(unit*.018f);
            paint.setColor(Color.argb(175, 28, 230, 132));
            canvas.drawArc(orbit, 205, 285, false, paint);
            Path a = new Path();
            a.moveTo(unit*.25f, unit*.73f);
            a.lineTo(unit*.50f, unit*.20f);
            a.lineTo(unit*.77f, unit*.73f);
            paint.setStrokeWidth(unit*.065f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.rgb(146, 255, 203));
            paint.setShadowLayer(unit*.08f, 0, 0, Color.argb(210, 0, 255, 150));
            canvas.drawPath(a, paint);
            paint.clearShadowLayer();
            Path ribbon = new Path();
            ribbon.moveTo(unit*.25f, unit*.68f);
            ribbon.cubicTo(unit*.40f, unit*.49f, unit*.66f, unit*.55f, unit*.75f, unit*.34f);
            paint.setStrokeWidth(unit*.047f);
            paint.setColor(Color.rgb(65, 255, 176));
            paint.setShadowLayer(unit*.06f, 0, 0, Color.argb(190, 0, 255, 150));
            canvas.drawPath(ribbon, paint);
            paint.clearShadowLayer();
            paint.setStrokeWidth(unit*.026f);
            paint.setColor(Color.rgb(170, 255, 218));
            float[] heights = {.07f,.12f,.19f,.27f,.19f,.12f,.07f};
            for (int i=0;i<heights.length;i++) {
                float x=unit*(.34f+i*.053f);
                canvas.drawLine(x, unit*.78f-heights[i]*unit, x, unit*.78f+heights[i]*unit, paint);
            }
        }
    }

    private int dp(int n) {
        return (int)(n * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override protected void onDestroy() {
        if (activeInstance == this) activeInstance = null;
        if (perchanceBrowserPanel != null) { perchanceBrowserPanel.dispose(); perchanceBrowserPanel = null; }
        if (flowBrowserPanel != null) { flowBrowserPanel.dispose(); flowBrowserPanel = null; }
        if (zskyBrowserPanel != null) { zskyBrowserPanel.dispose(); zskyBrowserPanel = null; }
        if (aliceBrowserPanel != null) { aliceBrowserPanel.dispose(); aliceBrowserPanel = null; }
        // Keep the native model alive for the process; do not unload on screen close.
        super.onDestroy();
    }
}
