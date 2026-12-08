package com.astra.publicapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public final class BrowserEngineActivity extends Activity {
    private static final int MAX_TABS = 4;
    private static final int FILE_CHOOSER_REQUEST = 4207;
    private static final int BG = Color.rgb(14, 17, 24);
    private static final int PANEL = Color.rgb(27, 32, 44);
    private static final int ACCENT = Color.rgb(133, 151, 255);
    private static final int FG = Color.rgb(239, 242, 250);
    private static final int MUTED = Color.rgb(160, 169, 190);

    private final List<BrowserTab> tabs = new ArrayList<>();
    private LinearLayout tabStrip;
    private FrameLayout webContainer;
    private EditText address;
    private Button backButton;
    private Button forwardButton;
    private Button reloadButton;
    private String sharedPrompt = "";
    private ValueCallback<Uri[]> pendingFileCallback;
    private BrowserTab activeTab;
    private int nextTabId = 1;

    private static final class BrowserTab {
        final int id;
        final WebView webView;
        String title;
        String url;
        int restoreScrollY = -1;
        TextView tabLabel;
        TextView closeLabel;

        BrowserTab(int id, WebView webView, String title, String url) {
            this.id = id;
            this.webView = webView;
            this.title = title;
            this.url = url;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout navigation = new LinearLayout(this);
        navigation.setGravity(Gravity.CENTER_VERTICAL);
        navigation.setPadding(dp(7), dp(5), dp(7), dp(5));
        backButton = toolButton("‹");
        forwardButton = toolButton("›");
        reloadButton = toolButton("↻");
        Button promptButton = toolButton("Промпт");
        navigation.addView(backButton);
        navigation.addView(forwardButton);
        navigation.addView(reloadButton);
        navigation.addView(promptButton);
        root.addView(navigation);

        LinearLayout addressRow = new LinearLayout(this);
        addressRow.setGravity(Gravity.CENTER_VERTICAL);
        addressRow.setPadding(dp(9), dp(4), dp(9), dp(8));
        address = new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(14);
        address.setTextColor(FG);
        address.setHintTextColor(MUTED);
        address.setHint("Введи адрес сайта");
        address.setPadding(dp(12), dp(8), dp(12), dp(8));
        address.setBackground(round(PANEL, 12));
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressRow.addView(address, new LinearLayout.LayoutParams(0, dp(44), 1f));
        root.addView(addressRow);

        HorizontalScrollView tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabStrip = new LinearLayout(this);
        tabStrip.setOrientation(LinearLayout.HORIZONTAL);
        tabStrip.setPadding(dp(8), dp(2), dp(8), dp(8));
        tabsScroll.addView(tabStrip);
        root.addView(tabsScroll);

        webContainer = new FrameLayout(this);
        root.addView(webContainer, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        sharedPrompt = getIntent().getStringExtra("prompt");
        if (sharedPrompt == null) sharedPrompt = "";
        promptButton.setOnClickListener(v -> showPrompt());

        backButton.setOnClickListener(v -> {
            if (activeTab != null && activeTab.webView.canGoBack()) activeTab.webView.goBack();
            updateNavigationButtons();
        });
        forwardButton.setOnClickListener(v -> {
            if (activeTab != null && activeTab.webView.canGoForward()) activeTab.webView.goForward();
            updateNavigationButtons();
        });
        reloadButton.setOnClickListener(v -> {
            if (activeTab != null) activeTab.webView.reload();
        });
        address.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                navigateFromAddress();
                return true;
            }
            return false;
        });

        Button addTab = toolButton("+");
        addTab.setContentDescription("Новая вкладка");
        addTab.setOnClickListener(v -> createTab("about:blank", "Новая вкладка"));
        tabStrip.addView(addTab);

        String initialUrl = getIntent().getStringExtra("url");
        String initialTitle = getIntent().getStringExtra("title");
        if (initialUrl == null || initialUrl.isEmpty()) initialUrl = "about:blank";
        if (initialTitle == null || initialTitle.isEmpty()) initialTitle = "Новая вкладка";
        createTab(initialUrl, initialTitle);
    }

    private void showPrompt() {
        if (sharedPrompt.trim().isEmpty()) {
            Toast.makeText(this, "Сначала подготовь промпт в чате ASTRA", Toast.LENGTH_SHORT).show();
            return;
        }
        TextView preview = new TextView(this);
        preview.setText(sharedPrompt);
        preview.setTextIsSelectable(true);
        preview.setTextColor(FG);
        preview.setPadding(dp(18), dp(14), dp(18), dp(14));
        new AlertDialog.Builder(this)
                .setTitle("Промпт из чата ASTRA")
                .setView(preview)
                .setNegativeButton("Закрыть", null)
                .setPositiveButton("Скопировать", (dialog, which) -> {
                    ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(ClipData.newPlainText("ASTRA prompt", sharedPrompt));
                    Toast.makeText(this, "Промпт скопирован — вставь его на сайте", Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void createTab(String url, String title) {
        if (tabs.size() >= MAX_TABS) {
            Toast.makeText(this, "Для стабильной работы на телефоне доступно до " + MAX_TABS + " вкладок", Toast.LENGTH_SHORT).show();
            return;
        }
        WebView web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        configureWebView(web);
        BrowserTab tab = new BrowserTab(nextTabId++, web, title, url);
        tabs.add(tab);
        webContainer.addView(web, new FrameLayout.LayoutParams(-1, -1));
        addTabChip(tab);
        selectTab(tab);
        if (!"about:blank".equals(url)) web.loadUrl(url);
    }

    private void configureWebView(WebView web) {
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);

        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pendingFileCallback != null) pendingFileCallback.onReceiveValue(null);
                pendingFileCallback = callback;
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("*/*");
                try {
                    startActivityForResult(pick, FILE_CHOOSER_REQUEST);
                } catch (Exception e) {
                    pendingFileCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(BrowserEngineActivity.this, "Не удалось открыть выбор файла", Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override public void onReceivedTitle(WebView view, String title) {
                BrowserTab tab = findTab(view);
                if (tab != null) {
                    tab.title = title == null || title.trim().isEmpty() ? "Сайт" : title.trim();
                    updateTabChip(tab);
                }
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                BrowserTab tab = findTab(view);
                if (tab != null) {
                    tab.url = url;
                    if (tab == activeTab) address.setText(url);
                }
                updateNavigationButtons();
            }
            @Override public void onPageFinished(WebView view, String url) {
                BrowserTab tab = findTab(view);
                if (tab != null) {
                    tab.url = url;
                    String pageTitle = view.getTitle();
                    if (pageTitle != null && !pageTitle.trim().isEmpty()) tab.title = pageTitle.trim();
                    updateTabChip(tab);
                    if (tab == activeTab) address.setText(url);
                    if (tab.restoreScrollY >= 0) {
                        final int restoreY = tab.restoreScrollY;
                        view.post(() -> {
                            view.scrollTo(0, restoreY);
                            tab.restoreScrollY = -1;
                        });
                    }
                }
                updateNavigationButtons();
            }
        });

        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                request.setTitle("ASTRA — загрузка файла");
                request.setDescription("Загрузка из открытого сервиса");
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setAllowedOverMetered(true);
                request.setAllowedOverRoaming(true);
                if (mimeType != null) request.setMimeType(mimeType);
                if (userAgent != null) request.addRequestHeader("User-Agent", userAgent);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) request.addRequestHeader("Cookie", cookie);
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                        "ASTRA-" + System.currentTimeMillis());
                DownloadManager manager = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                if (manager != null) {
                    manager.enqueue(request);
                    Toast.makeText(BrowserEngineActivity.this, "Загрузка началась", Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(BrowserEngineActivity.this, "Ошибка загрузки: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private BrowserTab findTab(WebView web) {
        for (BrowserTab tab : tabs) if (tab.webView == web) return tab;
        return null;
    }

    private void addTabChip(BrowserTab tab) {
        LinearLayout chip = new LinearLayout(this);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(11), dp(7), dp(9), dp(7));
        chip.setBackground(round(PANEL, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(38));
        lp.rightMargin = dp(7);
        tabStrip.addView(chip, tabStrip.getChildCount() - 1, lp);

        tab.tabLabel = new TextView(this);
        tab.tabLabel.setText(tab.title);
        tab.tabLabel.setTextSize(12);
        tab.tabLabel.setTextColor(FG);
        tab.tabLabel.setMaxWidth(dp(125));
        tab.tabLabel.setSingleLine(true);
        chip.addView(tab.tabLabel);
        tab.closeLabel = new TextView(this);
        tab.closeLabel.setText("  ×");
        tab.closeLabel.setTextSize(14);
        tab.closeLabel.setTextColor(MUTED);
        chip.addView(tab.closeLabel);
        tab.tabLabel.setOnClickListener(v -> selectTab(tab));
        tab.closeLabel.setOnClickListener(v -> closeTab(tab));
        updateTabChip(tab);
    }

    private void updateTabChip(BrowserTab tab) {
        if (tab.tabLabel == null) return;
        String label = tab.title == null ? "Сайт" : tab.title;
        tab.tabLabel.setText(label);
        tab.tabLabel.setTextColor(tab == activeTab ? ACCENT : FG);
    }

    private void selectTab(BrowserTab tab) {
        activeTab = tab;
        for (BrowserTab item : tabs) {
            item.webView.setVisibility(item == tab ? View.VISIBLE : View.GONE);
            updateTabChip(item);
        }
        address.setText(tab.url == null || "about:blank".equals(tab.url) ? "" : tab.url);
        updateNavigationButtons();
    }

    private void closeTab(BrowserTab tab) {
        int index = tabs.indexOf(tab);
        if (index < 0) return;
        boolean wasActive = activeTab == tab;
        tabs.remove(tab);
        webContainer.removeView(tab.webView);
        tab.webView.stopLoading();
        tab.webView.destroy();
        View chip = (View) tab.tabLabel.getParent();
        tabStrip.removeView(chip);
        if (tabs.isEmpty()) {
            createTab("about:blank", "Новая вкладка");
        } else if (wasActive) {
            selectTab(tabs.get(Math.max(0, index - 1)));
        }
    }

    private void navigateFromAddress() {
        String raw = address.getText().toString().trim();
        if (raw.isEmpty() || activeTab == null) return;
        String url = raw;
        if (!url.matches("(?i)^https?://.*")) url = "https://" + url;
        Uri uri = Uri.parse(url);
        if (uri.getHost() == null) {
            Toast.makeText(this, "Проверь адрес сайта", Toast.LENGTH_SHORT).show();
            return;
        }
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(address.getWindowToken(), 0);
        activeTab.webView.loadUrl(url);
    }

    private void updateNavigationButtons() {
        if (activeTab == null) return;
        backButton.setEnabled(activeTab.webView.canGoBack());
        forwardButton.setEnabled(activeTab.webView.canGoForward());
        backButton.setAlpha(backButton.isEnabled() ? 1f : 0.4f);
        forwardButton.setAlpha(forwardButton.isEnabled() ? 1f : 0.4f);
    }

    private Button toolButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(FG);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setMinWidth(dp(42));
        b.setMinimumWidth(dp(42));
        b.setPadding(dp(7), 0, dp(7), 0);
        b.setBackground(round(PANEL, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(42));
        lp.rightMargin = dp(5);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_CHOOSER_REQUEST || pendingFileCallback == null) return;
        Uri[] result = resultCode == RESULT_OK && data != null && data.getData() != null
                ? new Uri[]{data.getData()} : null;
        pendingFileCallback.onReceiveValue(result);
        pendingFileCallback = null;
    }

    @Override protected void onPause() {
        if (activeTab != null) activeTab.restoreScrollY = activeTab.webView.getScrollY();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (activeTab != null && activeTab.webView.canGoBack()) {
            activeTab.webView.goBack();
        } else if (tabs.size() > 1 && activeTab != null) {
            closeTab(activeTab);
        } else {
            // Keep this Activity and its WebViews alive underneath the chat.
            // Returning to MainActivity must not finish the browser session.
            Intent chat = new Intent(this, MainActivity.class);
            chat.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(chat);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String prompt = intent.getStringExtra("prompt");
        if (prompt != null) sharedPrompt = prompt;
        String requestedUrl = intent.getStringExtra("url");
        if (requestedUrl != null && !requestedUrl.isEmpty() && activeTab != null
                && !requestedUrl.equals(activeTab.url)) {
            activeTab.url = requestedUrl;
            activeTab.webView.loadUrl(requestedUrl);
        }
    }

    @Override protected void onDestroy() {
        if (pendingFileCallback != null) {
            pendingFileCallback.onReceiveValue(null);
            pendingFileCallback = null;
        }
        for (BrowserTab tab : new ArrayList<>(tabs)) {
            tab.webView.stopLoading();
            tab.webView.destroy();
        }
        tabs.clear();
        try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
