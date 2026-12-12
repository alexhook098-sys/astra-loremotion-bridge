package com.astra.publicapp;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.os.Environment;
import android.webkit.ValueCallback;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Persistent in-chat browser surface. Hiding detaches visibility only; it never destroys the WebView. */
public final class BrowserWorkspacePanel extends LinearLayout {
    public interface Listener { void onMinimize(); void onClose(); }
    private final Activity host;
    private final Listener listener;
    private WebView web;
    private final TextView pageTitle;
    private final TextView status;
    private int normalWebHeightDp = 560;
    private boolean expanded = false;
    private String currentUrl = "";
    public static final int FILE_CHOOSER_REQUEST = 8417;
    private ValueCallback<Uri[]> pendingFileCallback;

    public BrowserWorkspacePanel(Activity host, String url, String title, Listener listener) {
        super(host);
        this.host = host;
        this.listener = listener;
        setOrientation(VERTICAL);
        setPadding(0, 0, 0, 0);
        setBackground(round(Color.rgb(13,17,29), 22));
        setClipToOutline(true);
        setFocusable(true);

        LinearLayout header = new LinearLayout(host);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(10), dp(10), dp(8));
        TextView mark = text("◈", 21, Color.rgb(121,213,255), true);
        header.addView(mark, new LayoutParams(dp(34), dp(38)));
        LinearLayout names = new LinearLayout(host);
        names.setOrientation(VERTICAL);
        pageTitle = text(title == null ? "Браузер ASTRA" : title, 15, Color.WHITE, true);
        status = text("СЕССИЯ АКТИВНА · подключение", 9, Color.rgb(118,220,178), true);
        names.addView(pageTitle);
        names.addView(status);
        header.addView(names, new LayoutParams(0, -2, 1));
        TextView minimize = tool("−");
        minimize.setContentDescription("Свернуть браузер");
        minimize.setOnClickListener(v -> listener.onMinimize());
        header.addView(minimize, new LayoutParams(dp(40), dp(38)));
        TextView close = tool("×");
        close.setTextColor(Color.rgb(255,135,150));
        close.setContentDescription("Закрыть браузер");
        close.setOnClickListener(v -> listener.onClose());
        header.addView(close, new LayoutParams(dp(40), dp(38)));
        addView(header, new LayoutParams(-1, -2));

        LinearLayout controls = new LinearLayout(host);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(12), dp(2), dp(12), dp(10));
        TextView back = tool("‹");
        back.setOnClickListener(v -> { if (web.canGoBack()) web.goBack(); });
        TextView forward = tool("›");
        forward.setOnClickListener(v -> { if (web.canGoForward()) web.goForward(); });
        TextView reload = tool("↻");
        reload.setOnClickListener(v -> web.reload());
        TextView expand = tool("⛶");
        expand.setTextColor(Color.rgb(121,213,255));
        expand.setOnClickListener(v -> toggleExpanded(expand));
        TextView more = tool("···");
        more.setOnClickListener(v -> showBrowserMenu());
        controls.addView(back);
        controls.addView(forward);
        controls.addView(reload);
        controls.addView(expand);
        controls.addView(more);
        TextView hint = text("Рабочая область ASTRA", 10, Color.rgb(155,163,187), false);
        LayoutParams hp = new LayoutParams(0, -2, 1);
        hp.gravity = Gravity.CENTER_VERTICAL;
        controls.addView(hint, hp);
        addView(controls, new LayoutParams(-1, -2));

        web = new WebView(host) {
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                int action = event.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN ||
                    action == android.view.MotionEvent.ACTION_MOVE) {
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                boolean handled = super.onTouchEvent(event);
                if (action == android.view.MotionEvent.ACTION_UP ||
                    action == android.view.MotionEvent.ACTION_CANCEL) {
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                }
                return handled;
            }
        };
        web.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        web.setVerticalScrollBarEnabled(true);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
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
                try { host.startActivityForResult(pick, FILE_CHOOSER_REQUEST); }
                catch (Exception e) { pendingFileCallback = null; callback.onReceiveValue(null); }
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String pageUrl, android.graphics.Bitmap icon) {
                currentUrl = pageUrl;
                status.setText("СЕССИЯ АКТИВНА · загружаю страницу");
            }
            @Override public void onPageFinished(WebView view, String pageUrl) {
                currentUrl = pageUrl;
                String page = view.getTitle();
                if (page != null && !page.trim().isEmpty()) pageTitle.setText(page.trim());
                status.setText("СЕССИЯ АКТИВНА · страница готова");
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return false; }
        });
        web.setDownloadListener((downloadUrl, ua, disposition, mime, length) -> {
            try {
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(downloadUrl));
                request.setTitle("ASTRA — загрузка файла");
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                if (mime != null) request.setMimeType(mime);
                if (ua != null) request.addRequestHeader("User-Agent", ua);
                String cookie = CookieManager.getInstance().getCookie(downloadUrl);
                if (cookie != null) request.addRequestHeader("Cookie", cookie);
                String fileName = android.webkit.URLUtil.guessFileName(downloadUrl, disposition, mime);
                if (fileName == null || fileName.trim().isEmpty()) fileName = "ASTRA-" + System.currentTimeMillis();
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager manager = (DownloadManager) host.getSystemService(Context.DOWNLOAD_SERVICE);
                if (manager != null) manager.enqueue(request);
                Toast.makeText(host, "Загрузка началась", Toast.LENGTH_SHORT).show();
            } catch (Exception e) { Toast.makeText(host, "Не удалось начать загрузку: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
        });
        addView(web, new LayoutParams(-1, 0, 1f));
        navigate(url);
    }

    private void toggleExpanded(TextView button) {
        expanded = !expanded;
        button.setText(expanded ? "⛶" : "⛶");
        // The WebView already fills the available workspace; expansion is a
        // presentation state and must not replace its weighted full-height layout.
        status.setText(expanded ? "РАСШИРЕННАЯ РАБОЧАЯ ОБЛАСТЬ" : "СЕССИЯ АКТИВНА · страница готова");
    }

    private void showBrowserMenu() {
        String[] actions = {"Перейти на другой сайт", "Скопировать адрес страницы"};
        new android.app.AlertDialog.Builder(host)
            .setTitle("Браузер ASTRA")
            .setItems(actions, (dialog, which) -> {
                if (which == 0) {
                    android.widget.EditText input = new android.widget.EditText(host);
                    input.setSingleLine(true);
                    input.setText(currentUrl);
                    input.setTextColor(Color.WHITE);
                    new android.app.AlertDialog.Builder(host)
                        .setTitle("Открыть сайт")
                        .setView(input)
                        .setPositiveButton("Открыть", (d, w) -> navigate(input.getText().toString()))
                        .setNegativeButton("Отмена", null)
                        .show();
                } else {
                    android.content.ClipboardManager clipboard = (android.content.ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText("URL", currentUrl));
                    Toast.makeText(host, "Адрес скопирован", Toast.LENGTH_SHORT).show();
                }
            }).show();
    }

    public void navigate(String raw) {
        if (raw == null) return;
        String value = raw.trim(); if (value.isEmpty()) return;
        if (!value.matches("(?i)^https?://.*")) value = "https://" + value;
        Uri uri = Uri.parse(value);
        if (uri.getHost() == null) { Toast.makeText(host, "Проверь адрес сайта", Toast.LENGTH_SHORT).show(); return; }
        currentUrl = value; web.loadUrl(value);
        try { ((InputMethodManager)host.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(web.getWindowToken(),0); } catch (Exception ignored) {}
    }
    public void setPage(String url, String title) {
        if (title != null) pageTitle.setText(title);
        if (url != null && !url.equals(currentUrl)) navigate(url);
    }
    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != FILE_CHOOSER_REQUEST || pendingFileCallback == null) return;
        Uri[] result = resultCode == Activity.RESULT_OK && data != null && data.getData() != null
                ? new Uri[]{data.getData()} : null;
        pendingFileCallback.onReceiveValue(result);
        pendingFileCallback = null;
    }
    public void dispose() {
        if (pendingFileCallback != null) { pendingFileCallback.onReceiveValue(null); pendingFileCallback = null; }
        web.stopLoading(); web.setWebChromeClient(null); web.setWebViewClient(null);
        if (web.getParent() instanceof ViewGroup) ((ViewGroup)web.getParent()).removeView(web);
        web.destroy();
    }
    private TextView tool(String value) {
        TextView v = text(value, 17, Color.rgb(225,231,248), true);
        v.setGravity(Gravity.CENTER); v.setBackground(round(Color.rgb(29,35,53), 12));
        LayoutParams p = new LayoutParams(dp(38), dp(36)); p.rightMargin = dp(6); v.setLayoutParams(p); return v;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView v = new TextView(host); v.setText(value); v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return v;
    }
    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }
}
