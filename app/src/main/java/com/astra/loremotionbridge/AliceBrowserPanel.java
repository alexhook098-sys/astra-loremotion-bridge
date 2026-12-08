package com.astra.loremotionbridge;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.InputDevice;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Alice is embedded in ChatActivity like the existing Flow and Perchance worker panels. Hiding
 * the panel only changes its visibility; its WebView remains attached and alive.
 */
public final class AliceBrowserPanel extends LinearLayout {
    // Persistent in-chat browser: minimized means GONE, never detached or destroyed.
    private static final String TAG = "ASTRA-ALICE";
    private static final String HOME = "https://alice.yandex.ru/media";
    public static final int FILE_CHOOSER_REQUEST = 4817;
    private static final long MAX_UPLOAD_BYTES = 20L * 1024L * 1024L;

    public interface ProgressListener { void onProgress(String message); }
    private final Activity host;
    private final ProgressListener progressListener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Set<String> baselineIds = new HashSet<>();
    private final Set<String> downloadedIds = new HashSet<>();
    private WebView webView;
    private TextView status;
    private ValueCallback<Uri[]> pendingFileCallback;
    private boolean pageLoaded;
    // onPageFinished only means navigation ended; Alice's interactive composer may still be mounting.
    private boolean aliceReady;
    private boolean readinessCheckInFlight;
    private int readinessAttempts;
    private static final int MAX_READINESS_ATTEMPTS = 120;
    private static final long READINESS_POLL_MS = 500L;
    private final Runnable readinessPoll = () -> checkAliceReadiness();
    private boolean monitorStarted;
    private boolean destroyed;
    private Uri queuedAutomationImage;
    private String queuedAutomationPrompt;
    private boolean automationUploadStarted;
    private enum AliceTaskState {
        IDLE, WAITING_FOR_PAGE, REQUESTING_UPLOAD, WAITING_FOR_FILE,
        VERIFYING_IMAGE, ENTERING_PROMPT, SUBMITTING, GENERATING
    }
    private AliceTaskState taskState = AliceTaskState.IDLE;
    private long taskSequence = 0L;
    private boolean revealedForPhotoTap;
    // Serialize upload startup and prompt continuation across asynchronous picker callbacks.
    private boolean uploadControlRequested;
    private boolean photoMenuTapStarted;
    private boolean promptContinuationStarted;
    private boolean generationSubmitted;
    private int imageVerificationAttempts;
    private boolean imageVerificationInFlight;
    private int generationVerificationAttempts;
    private final Runnable setupTimeout = () -> {
        if (automationUploadStarted && !generationSubmitted) {
            failAutomation("Подготовка Alice превысила лимит ожидания. Задание сброшено — можно попробовать снова.");
        }
    };
    private final Runnable generationTimeout = () -> {
        if (generationSubmitted) {
            generationSubmitted = false;
            resetAutomationState();
            progress("Не удалось обнаружить результат за 15 минут. Блокировка снята — можно запустить новую попытку.");
        }
    };

    private final Runnable monitor = new Runnable() {
        @Override public void run() {
            if (destroyed || webView == null || host.isFinishing() || host.isDestroyed()) return;
            final WebView target = webView;
            String js = "(function(){var u=[];document.querySelectorAll('video,video source,a[href]').forEach(e=>{var x=e.currentSrc||e.src||e.href||'';if(x)u.push(x)});"
                    + "performance.getEntriesByType('resource').forEach(e=>{if(/webalice|yaart-images|video/i.test(e.name))u.push(e.name)});"
                    + "var ids=new Set();u.forEach(x=>{var m=String(x).match(/(?:[?&]video=|\\/webalice\\/)([0-9a-f]{32})/i);if(m)ids.add(m[1].toLowerCase())});"
                    + "var m=location.href.match(/[?&]video=([0-9a-f]{32})/i);if(m)ids.add(m[1].toLowerCase());"
                    + "return JSON.stringify({ids:[...ids],visibility:document.visibilityState,ready:document.readyState,url:location.href})})()";
            try {
                target.evaluateJavascript(js, raw -> {
                    if (destroyed) return;
                    try {
                        Object value = new org.json.JSONTokener(raw).nextValue();
                        JSONObject evidence = value instanceof String
                                ? new JSONObject((String) value) : new JSONObject();
                        JSONArray ids = evidence.optJSONArray("ids");
                        if (ids != null) for (int i = 0; i < ids.length(); i++) {
                            String id = ids.optString(i).toLowerCase(Locale.US);
                            if (id.matches("[0-9a-f]{32}") && !baselineIds.contains(id)
                                    && downloadedIds.add(id)) {
                                Log.i(TAG, "New video ID detected by background observer: " + id);
                                io.execute(() -> downloadAndDeliver(id));
                            }
                        }
                        Log.i(TAG, "observer page=" + evidence.optString("ready")
                                + " visibility=" + evidence.optString("visibility")
                                + " ids=" + (ids == null ? 0 : ids.length())
                                + " baseline=" + baselineIds.size());
                    } catch (Exception e) {
                        Log.w(TAG, "Alice observer parse failed: " + raw, e);
                    }
                    if (!destroyed && webView != null && !host.isDestroyed()) main.postDelayed(this, 5000L);
                });
            } catch (Exception e) {
                Log.w(TAG, "Alice observer evaluation failed", e);
                if (!destroyed && webView != null) main.postDelayed(this, 5000L);
            }
        }
    };

    public AliceBrowserPanel(Activity host) { this(host, null); }

    public AliceBrowserPanel(Activity host, ProgressListener listener) {
        super(host);
        this.host = host;
        this.progressListener = listener;
        destroyed = false;
        setOrientation(LinearLayout.VERTICAL);
        setBackgroundColor(android.graphics.Color.rgb(8, 11, 24));

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(8));
        TextView title = new TextView(host);
        title.setText("✦  ASTRA · ALICE MEDIA");
        title.setTextColor(android.graphics.Color.rgb(229, 199, 255));
        title.setTextSize(18);
        root.addView(title, new LinearLayout.LayoutParams(-1, dp(42)));
        TextView hint = new TextView(host);
        hint.setText("Вернуться в чат можно кнопкой «Назад». Страница и генерация сохраняются.");
        hint.setTextColor(Color.rgb(145, 160, 188));
        hint.setTextSize(11);
        root.addView(hint, new LinearLayout.LayoutParams(-1, dp(34)));

        status = new TextView(host);
        status.setText("Alice: подключаю страницу…");
        status.setTextColor(android.graphics.Color.rgb(145, 210, 220));
        status.setTextSize(11);
        root.addView(status, new LinearLayout.LayoutParams(-1, dp(24)));

        webView = new WebView(host);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
            Log.i(TAG, "Renderer priority IMPORTANT; waivedWhenNotVisible=false");
        }
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                    FileChooserParams params) {
                if (pendingFileCallback != null) {
                    try { pendingFileCallback.onReceiveValue(null); } catch (Exception ignored) {}
                }
                if (queuedAutomationImage != null && automationUploadStarted
                        && queuedAutomationPrompt != null) {
                    setTaskState(AliceTaskState.VERIFYING_IMAGE, "native file chooser received queued image");
                    Uri image = queuedAutomationImage;
                    try {
                        callback.onReceiveValue(new Uri[]{image});
                        queuedAutomationImage = null;
                        Log.i(TAG, "ASTRA Gallery content URI delivered through Alice's native WebView file chooser");
                        progress("Alice вызвала штатный файловый запрос и получила выбранный URI. Проверяю предпросмотр…");
                        main.postDelayed(() -> verifyImageAndContinue(), 1800L);
                        // Keep Alice visible until the prompt is entered and the composer arrow is tapped.
                    } catch (Exception e) {
                        Log.e(TAG, "Alice file chooser rejected selected content URI", e);
                        failAutomation("Alice не запросила файл за 30 секунд. Задание остановлено; повторный запуск доступен.");
                        try { callback.onReceiveValue(null); } catch (Exception ignored) {}
                        progress("Не удалось передать фото в штатный загрузчик Alice: " + e.getClass().getSimpleName());
                    }
                    return true;
                }
                if (automationUploadStarted && queuedAutomationPrompt != null
                        && host instanceof ChatActivity) {
                    setTaskState(AliceTaskState.WAITING_FOR_FILE, "waiting for ASTRA Gallery selection");
                    pendingFileCallback = callback;
                    Log.i(TAG, "Routing prompt-first Alice upload to ASTRA Gallery");
                    ((ChatActivity) host).requestAliceGalleryForPendingChooser();
                    progress("Alice ждёт фотографию. Открой карточку ASTRA Gallery в чате.");
                    return true;
                }
                // Manual Alice Media mode keeps its native picker; only automated tasks
                // use the in-chat Gallery handoff above.
                pendingFileCallback = callback;
                android.content.Intent pick = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT);
                pick.setType("image/*");
                pick.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                try {
                    host.startActivityForResult(android.content.Intent.createChooser(pick, "Выбрать фото для Alice"),
                            FILE_CHOOSER_REQUEST);
                    Log.i(TAG, "Alice HTML file chooser opened");
                    return true;
                } catch (Exception e) {
                    Log.e(TAG, "Could not open image picker", e);
                    pendingFileCallback = null;
                    try { callback.onReceiveValue(null); } catch (Exception ignored) {}
                    if (automationUploadStarted) failAutomation("Не удалось открыть выбор фотографии: " + e.getClass().getSimpleName() + ". Повторный запуск доступен.");
                    return false;
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageLoaded = false;
                aliceReady = false;
                readinessCheckInFlight = false;
                readinessAttempts = 0;
                main.removeCallbacks(readinessPoll);
                Log.i(TAG, "Navigation started: " + safeUrl(url));
                super.onPageStarted(view, url, favicon);
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame()) {
                    Log.e(TAG, "Main-frame error url=" + safeUrl(String.valueOf(request.getUrl()))
                            + " code=" + (error == null ? -1 : error.getErrorCode())
                            + " description=" + (error == null ? "unknown" : error.getDescription()));
                }
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                super.onReceivedHttpError(view, request, response);
                if (request != null && request.isForMainFrame()) {
                    Log.e(TAG, "Main-frame HTTP error url=" + safeUrl(String.valueOf(request.getUrl()))
                            + " status=" + (response == null ? -1 : response.getStatusCode()));
                }
            }
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                CookieManager.getInstance().flush();
                pageLoaded = true;
                if (status != null) status.setText("Alice: проверяю готовность интерфейса…");
                Log.i(TAG, "Page finished: " + safeUrl(url) + "; starting DOM readiness handshake");
                if (!monitorStarted) captureBaselineAndStartMonitor(view);
                readinessAttempts = 0;
                checkAliceReadiness();
            }
        });

        Button back = new Button(host);
        back.setText("‹ ASTRA · В ЧАТ");
        back.setOnClickListener(v -> minimizeAlice());
        root.addView(back, new LinearLayout.LayoutParams(-1, dp(44)));
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1f));
        addView(root, new LinearLayout.LayoutParams(-1, -1));
        webView.loadUrl(HOME);
    }

    /**
     * Wait for Alice's real interactive DOM, not merely WebView.onPageFinished().
     * The same handshake is used after cold start and after an in-page navigation.
     */
    private void checkAliceReadiness() {
        if (destroyed || webView == null || !pageLoaded || aliceReady || readinessCheckInFlight) return;
        readinessCheckInFlight = true;
        final WebView target = webView;
        final String js = "(function(){"
                + "var vis=e=>{if(!e||!e.getClientRects().length)return false;var s=getComputedStyle(e),r=e.getBoundingClientRect();"
                + "return s.visibility!=='hidden'&&s.display!=='none'&&r.width>0&&r.height>0};"
                + "var upload=[...document.querySelectorAll('button,[role=button],input[type=file]')].some(e=>vis(e)&&"
                + "((e.matches('input[type=file]')&&(!e.accept||/image|\\*/i.test(e.accept)))||"
                + "/загрузить\\s+фото|upload\\s+photo/i.test((e.innerText||e.getAttribute('aria-label')||'').trim())));"
                + "var composer=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].some(vis);"
                + "return JSON.stringify({ready:document.readyState==='complete'&&upload&&composer,doc:document.readyState,upload:upload,composer:composer,url:location.href});"
                + "})()";
        try {
            target.evaluateJavascript(js, raw -> {
                readinessCheckInFlight = false;
                if (destroyed || webView != target) return;
                boolean ready = false;
                String evidence = String.valueOf(raw);
                try {
                    Object parsed = new org.json.JSONTokener(raw).nextValue();
                    JSONObject state = parsed instanceof String
                            ? new JSONObject((String) parsed)
                            : parsed instanceof JSONObject ? (JSONObject) parsed : null;
                    ready = state != null && state.optBoolean("ready", false);
                    Log.i(TAG, "Alice readiness handshake: " + (state == null ? evidence : state.toString()));
                } catch (Exception e) {
                    Log.w(TAG, "Alice readiness response parse failed: " + evidence, e);
                }
                if (ready) {
                    aliceReady = true;
                    readinessAttempts = 0;
                    if (status != null) status.setText("Alice: интерфейс готов · наблюдатель активен");
                    Log.i(TAG, "ALICE_READY: upload control and prompt composer confirmed");
                    if (automationUploadStarted && queuedAutomationPrompt != null && !uploadControlRequested) {
                        setTaskState(AliceTaskState.REQUESTING_UPLOAD, "Alice DOM ready");
                        main.post(() -> clickUploadControl());
                    }
                    return;
                }
                readinessAttempts++;
                if (automationUploadStarted && readinessAttempts >= MAX_READINESS_ATTEMPTS) {
                    failAutomation("Интерфейс Alice не подтвердил готовность за 60 секунд. Задание остановлено без случайных нажатий; можно повторить.");
                    return;
                }
                if (readinessAttempts == 1 || readinessAttempts % 10 == 0) {
                    Log.i(TAG, "Alice DOM not ready yet; attempt=" + readinessAttempts);
                }
                main.postDelayed(readinessPoll, READINESS_POLL_MS);
            });
        } catch (Exception e) {
            readinessCheckInFlight = false;
            Log.w(TAG, "Alice readiness evaluation failed", e);
            if (automationUploadStarted && ++readinessAttempts >= MAX_READINESS_ATTEMPTS) {
                failAutomation("Не удалось проверить готовность Alice. Задание остановлено; можно повторить.");
            } else {
                main.postDelayed(readinessPoll, READINESS_POLL_MS);
            }
        }
    }

    private void setTaskState(AliceTaskState next, String reason) {
        if (taskState == next) return;
        AliceTaskState previous = taskState;
        taskState = next;
        Log.i(TAG, "ALICE_TASK_STATE task=" + taskSequence + " " + previous + " -> " + next
                + " reason=" + reason);
    }

    private boolean isTaskActive() {
        return taskState != AliceTaskState.IDLE && taskState != AliceTaskState.GENERATING;
    }

    private void captureBaselineAndStartMonitor(WebView view) {
        String js = "(function(){var u=[];document.querySelectorAll('video,video source,a[href]').forEach(e=>{var x=e.currentSrc||e.src||e.href||'';if(x)u.push(x)});"
                + "performance.getEntriesByType('resource').forEach(e=>{if(/webalice|yaart-images|video/i.test(e.name))u.push(e.name)});"
                + "var ids=new Set();u.forEach(x=>{var p=String(x).split('webalice/')[1]||'';var m=p.match(/^([0-9a-f]{32})/i)||String(x).match(/[?&]video=([0-9a-f]{32})/i);if(m)ids.add(m[1].toLowerCase())});"
                + "var m=location.href.match(/[?&]video=([0-9a-f]{32})/i);if(m)ids.add(m[1].toLowerCase());return JSON.stringify([...ids])})()";
        view.evaluateJavascript(js, raw -> {
            try {
                Object parsed = new org.json.JSONTokener(raw).nextValue();
                JSONArray ids = parsed instanceof String ? new JSONArray((String) parsed) : new JSONArray();
                for (int i = 0; i < ids.length(); i++) baselineIds.add(ids.optString(i).toLowerCase(Locale.US));
            } catch (Exception e) { Log.w(TAG, "Alice baseline scan failed", e); }
            monitorStarted = true;
            main.removeCallbacks(monitor);
            main.post(monitor);
            Log.i(TAG, "Baseline captured; Flow-style background observer started");
        });
    }

    public void startAutomaticAnimation(String prompt) {
        if (destroyed || prompt == null || prompt.trim().isEmpty() || automationUploadStarted || generationSubmitted) {
            progress("Не удалось начать: промпт отсутствует или задание уже выполняется."); return;
        }
        taskSequence++;
        setTaskState(pageLoaded && aliceReady ? AliceTaskState.REQUESTING_UPLOAD : AliceTaskState.WAITING_FOR_PAGE, "startAutomaticAnimation");
        queuedAutomationImage = null;
        queuedAutomationPrompt = prompt.trim();
        automationUploadStarted = true;
        uploadControlRequested = false;
        photoMenuTapStarted = false;
        promptContinuationStarted = false;
        generationSubmitted = false;
        armSetupTimeout();
        progress("Готовлю Alice: сначала загружаю фотографию…");
        if (!pageLoaded || !aliceReady || webView == null) {
            progress("Жду полной готовности интерфейса Alice…");
            checkAliceReadiness();
            return;
        }
        clickUploadControl();
    }

    private void enterPromptBeforeImage() {
        if (destroyed || webView == null || queuedAutomationPrompt == null) return;
        String q = JSONObject.quote(queuedAutomationPrompt);
        String js = "(function(){var v=e=>e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden';"
          + "var a=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].filter(v);"
          + "var f=a.find(e=>/например|что сделать|описание/i.test((e.placeholder||e.getAttribute('aria-label')||'')))||a.find(e=>e.matches('[contenteditable=true],[role=textbox]'))||a.find(e=>e.tagName==='TEXTAREA')||a[0];"
          + "if(!f)return 'prompt-field-not-found';f.focus();if(f.isContentEditable||f.getAttribute('role')==='textbox')f.textContent=" + q + ";else{var p=f.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;var d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(f," + q + ");else f.value=" + q + ";}"
          + "f.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:" + q + "}));f.dispatchEvent(new Event('change',{bubbles:true}));return 'prompt-entered';})()";
        webView.evaluateJavascript(js, raw -> {
            if (raw != null && raw.contains("prompt-entered")) { progress("Промпт введён. Нажимаю загрузку фото…"); clickUploadControl(); }
            else { failAutomation("Не нашла поле промпта Alice. Задание остановлено; повторный запуск доступен."); }
        });
    }
    public void submitImageAndPrompt(Uri image, String prompt) {
        if (destroyed || image == null || prompt == null || prompt.trim().isEmpty()) {
            progress("Не удалось начать: нет изображения или промпта");
            return;
        }
        if (automationUploadStarted || generationSubmitted) {
            progress("Предыдущее задание Alice ещё выполняется; повторный запуск не отправлен.");
            return;
        }
        taskSequence++;
        setTaskState(pageLoaded && aliceReady ? AliceTaskState.REQUESTING_UPLOAD : AliceTaskState.WAITING_FOR_PAGE, "submitImageAndPrompt");
        queuedAutomationImage = image;
        queuedAutomationPrompt = prompt.trim();
        automationUploadStarted = true;
        uploadControlRequested = false;
        photoMenuTapStarted = false;
        promptContinuationStarted = false;
        generationSubmitted = false;
        armSetupTimeout();
        progress("Подготавливаю загрузку изображения…");
        if (!pageLoaded || !aliceReady || webView == null) {
            progress("Жду полной готовности интерфейса Alice…");
            checkAliceReadiness();
            return;
        }
        clickUploadControl();
    }

    private void clickUploadControl() {
        if (destroyed || webView == null || queuedAutomationPrompt == null || !automationUploadStarted
                || uploadControlRequested || taskState != AliceTaskState.REQUESTING_UPLOAD) return;
        if (!aliceReady) {
            progress("Интерфейс Alice ещё готовится. Ожидаю подтверждения элементов…");
            checkAliceReadiness();
            return;
        }
        uploadControlRequested = true;
        setTaskState(AliceTaskState.REQUESTING_UPLOAD, "request upload control");
        progress("Нажимаю загрузку фотографии Alice…");
        // Bypass Alice's Camera / Photo / Files sheet. Trigger the page's file input
        // directly so WebChromeClient.onShowFileChooser can supply ASTRA's existing URI.
        String js = "(function(){"
                + "var inputs=[...document.querySelectorAll('input[type=file]')].filter(e=>!e.disabled);"
                + "if(inputs.length){var f=inputs.find(e=>!e.accept||/image|\\*/i.test(e.accept))||inputs[0];"
                + "try{f.click();return 'file-input-clicked:'+f.accept;}catch(e){return 'file-input-error:'+String(e)}}"
                + "var b=[...document.querySelectorAll('button,[role=button]')].find(e=>e.getClientRects().length&&/загрузить\\s+фото/i.test((e.innerText||e.getAttribute('aria-label')||'').trim()));"
                + "if(b){b.click();return 'upload-button-only'}return 'no-upload-control'})()";
        webView.evaluateJavascript(js, raw -> {
            Log.i(TAG, "Alice direct file input trigger: " + raw);
            if (raw != null && raw.contains("file-input-clicked")) {
                progress("Alice запросила фотографию. Выбери её в системном окне Android…");
                // The single task watchdog owns timeout and cleanup for this upload.
            } else if (raw != null && raw.contains("upload-button-only")) {
                // Alice's visible upload tile may open its own Photo/Files sheet before
                // the actual HTML file input is requested. Keep the selected URI alive:
                // onShowFileChooser below will consume it without opening Android's picker.
                if (queuedAutomationImage != null) {
                    progress("Фото уже выбрано в ASTRA. Продолжаю через меню Alice без второго выбора…");
                    clickPhotoMenuOption();
                } else {
                    progress("Alice открыла меню загрузки. Показываю выбор фото в чате…");
                    // Keep the selected URI queued until Alice's real Photo item requests it.
                    if (host instanceof ChatActivity) {
                        ((ChatActivity) host).requestAliceGalleryForPendingChooser();
                    }
                }
                // The single task watchdog owns timeout and cleanup for this upload.
            } else {
                failAutomation("Не найден элемент загрузки Alice. Фото сохранено в ASTRA; повторный запуск доступен.");
            }
        });
    }

    /**
     * Reveal the persistent Alice WebView and dispatch an Android touchscreen gesture
     * at the actual Photo menu item. A JavaScript HTMLElement.click() is synthetic and
     * may not grant the browser user activation required for file selection.
     */
    private void clickPhotoMenuOption() {
        if (destroyed || webView == null || !automationUploadStarted || queuedAutomationImage == null
                || photoMenuTapStarted) return;
        photoMenuTapStarted = true;
        setTaskState(AliceTaskState.WAITING_FOR_FILE, "select Photo menu item");
        if (getVisibility() != View.VISIBLE) {
            revealedForPhotoTap = true;
            setVisibility(View.VISIBLE);
            bringToFront();
        }
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus();
        main.postDelayed(() -> {
            if (destroyed || webView == null || !automationUploadStarted || queuedAutomationImage == null) return;
            String js = "(function(){var roots=[document],seen=new Set(),hits=[];"
                    + "while(roots.length){var root=roots.shift();if(!root||seen.has(root))continue;seen.add(root);"
                    + "var all=root.querySelectorAll('*');for(var i=0;i<all.length;i++){var e=all[i];if(e.shadowRoot)roots.push(e.shadowRoot);"
                    + "var label=(e.innerText||e.getAttribute('aria-label')||e.textContent||'').replace(/\\s+/g,' ').trim().toLowerCase();"
                    + "if(label!=='фото'&&label!=='photo')continue;var t=e,score=0;"
                    + "for(var k=0;k<6&&t;k++,t=t.parentElement){var role=(t.getAttribute('role')||'').toLowerCase();"
                    + "var w=t.ownerDocument.defaultView,st=w?w.getComputedStyle(t):null;"
                    + "if(t.tagName==='BUTTON'||role==='button'||role==='menuitem'||t.hasAttribute('onclick')||t.hasAttribute('tabindex')||(st&&st.cursor==='pointer')){score=100-k;break;}}"
                    + "t=t||e;var r=t.getBoundingClientRect();if(r.width<=0||r.height<=0||r.bottom<=0||r.right<=0||r.top>=innerHeight||r.left>=innerWidth)continue;"
                    + "hits.push({score:score,area:r.width*r.height,x:r.left+r.width/2,y:r.top+r.height/2,tag:t.tagName,role:t.getAttribute('role'),text:(t.innerText||t.textContent||'').trim().slice(0,80)});}}"
                    + "if(!hits.length)return JSON.stringify({ok:false,reason:'photo_dom_target_not_found',roots:seen.size,w:innerWidth,h:innerHeight});"
                    + "hits.sort((a,b)=>b.score-a.score||a.area-b.area);var h=hits[0];"
                    + "return JSON.stringify({ok:true,x:h.x,y:h.y,vw:innerWidth,vh:innerHeight,tag:h.tag,role:h.role,text:h.text,score:h.score,hits:hits.length});})()";
            webView.evaluateJavascript(js, raw -> {
                JSONObject found = null;
                try {
                    Object parsed = new org.json.JSONTokener(raw).nextValue();
                    found = parsed instanceof String ? new JSONObject((String) parsed)
                            : parsed instanceof JSONObject ? (JSONObject) parsed : null;
                } catch (Exception e) { Log.w(TAG, "Alice Photo target parse failed: " + raw, e); }
                if (found == null || !found.optBoolean("ok", false)) {
                    Log.w(TAG, "Alice Photo DOM target not found; checking whether the photo is already attached: " + raw);
                    progress("Пункт меню Alice не найден. Проверяю, не прикрепилось ли фото уже…");
                    main.postDelayed(() -> continueIfPhotoAlreadyAttached(), 900L);
                    return;
                }
                int width=webView.getWidth(), height=webView.getHeight();
                double vw=found.optDouble("vw",0), vh=found.optDouble("vh",0);
                if(width<=0||height<=0||vw<=0||vh<=0){
                    progress("WebView Alice не получил размеры для касания. Передача не подтверждена.");
                    Log.w(TAG,"Invalid Alice WebView geometry: "+found+" view="+width+"x"+height);
                    return;
                }
                float x=(float)(found.optDouble("x")*width/vw);
                float y=(float)(found.optDouble("y")*height/vh);
                x=Math.max(1f,Math.min(x,width-1f)); y=Math.max(1f,Math.min(y,height-1f));
                Log.i(TAG,"Alice Photo target="+found+" view="+width+"x"+height+" touch="+x+","+y);
                progress("Найден пункт «Фото». Отправляю касание Android в WebView…");
                long downTime=SystemClock.uptimeMillis();
                MotionEvent down=MotionEvent.obtain(downTime,downTime,MotionEvent.ACTION_DOWN,x,y,0);
                down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                boolean downHandled;
                try { downHandled=webView.dispatchTouchEvent(down); } finally { down.recycle(); }
                final float tx=x, ty=y;
                main.postDelayed(() -> {
                    if(destroyed||webView==null)return;
                    MotionEvent up=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,tx,ty,0);
                    up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                    boolean upHandled;
                    try { upHandled=webView.dispatchTouchEvent(up); } finally { up.recycle(); }
                    Log.i(TAG,"Alice Photo touch sent: down="+downHandled+" up="+upHandled);
                    progress("Касание отправлено. Жду настоящий вызов файлового окна Alice…");
                    // The single task watchdog handles a missing native chooser callback.
                },75L);
            });
        },180L);
    }

    /**
     * Alice may open Android's native Photo Picker from its own sheet. In that flow
     * the Photo item is outside the WebView DOM, but the selected image can already
     * appear in Alice's composer when control returns to ASTRA. Confirm that state
     * before continuing; never infer success from the picker closing alone.
     */
    private void continueIfPhotoAlreadyAttached() {
        if (destroyed || webView == null || queuedAutomationPrompt == null || !automationUploadStarted) return;
        String js = "(function(){"
                + "var vis=e=>!!(e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none');"
                + "var fields=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].filter(vis);"
                + "for(var f of fields){var p=f;for(var i=0;i<9&&p;i++,p=p.parentElement){"
                + "var imgs=[...p.querySelectorAll('img,video,canvas')].filter(e=>{var r=e.getBoundingClientRect();return vis(e)&&r.width>36&&r.height>36&&(e.currentSrc||e.src||e.tagName==='CANVAS'||e.tagName==='VIDEO')});"
                + "if(imgs.length)return JSON.stringify({ok:true,images:imgs.length,field:f.tagName,placeholder:f.getAttribute('placeholder')||''});}}"
                + "return JSON.stringify({ok:false,fields:fields.length});})()";
        webView.evaluateJavascript(js, raw -> {
            Log.i(TAG, "Alice attached-photo probe: " + raw);
            boolean attached = raw != null && raw.contains("\\\"ok\\\":true");
            if (attached) {
                setTaskState(AliceTaskState.VERIFYING_IMAGE, "existing attached image preview confirmed");
                progress("Фото уже прикреплено в Alice. Продолжаю с промптом…");
                main.postDelayed(() -> verifyImageAndContinue(), 350L);
            } else {
                progress("Фото пока не подтверждено в поле Alice. Оставила задание активным — ничего не отправляю вслепую.");
                Log.w(TAG, "No composer image preview confirmed; automation remains pending");
            }
        });
    }

    private void verifyImageAndContinue() {
        if (destroyed || webView == null || queuedAutomationPrompt == null || !automationUploadStarted
                || taskState != AliceTaskState.VERIFYING_IMAGE
                || promptContinuationStarted || imageVerificationInFlight) return;
        imageVerificationInFlight = true;
        String js = "(function(){"
                + "var vis=e=>!!(e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none');"
                + "var fields=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].filter(vis);"
                + "var field=fields.find(e=>/например|что сделать|описание/i.test((e.getAttribute('placeholder')||'')+' '+(e.getAttribute('aria-label')||'')))"
                + "||fields.find(e=>e.matches('[contenteditable=true],[role=textbox]'))||fields.find(e=>e.tagName==='TEXTAREA');"
                + "var panel=null,node=field;"
                + "for(var i=0;i<12&&node;i++,node=node.parentElement){var t=(node.innerText||'').toLowerCase(),r=node.getBoundingClientRect();"
                + "if(t.includes('что сделать')&&r.width>220&&r.height>120){panel=node;break;}}"
                + "var files=[...document.querySelectorAll('input[type=file]')].reduce((n,e)=>n+(e.files?e.files.length:0),0);"
                + "var previews=panel?[...panel.querySelectorAll('img,video,canvas')].filter(e=>{var r=e.getBoundingClientRect();"
                + "return vis(e)&&r.width>64&&r.height>64&&(e.tagName==='CANVAS'||e.tagName==='VIDEO'||!!(e.currentSrc||e.src));}):[];"
                + "return JSON.stringify({ok:previews.length>0,files:files,previews:previews.length,panel:!!panel,fields:fields.length});})()";
        webView.evaluateJavascript(js, raw -> {
            imageVerificationInFlight = false;
            JSONObject state = null;
            try {
                Object parsed = new org.json.JSONTokener(raw).nextValue();
                state = parsed instanceof String ? new JSONObject((String) parsed)
                        : parsed instanceof JSONObject ? (JSONObject) parsed : null;
            } catch (Exception e) { Log.w(TAG, "Alice image preview probe parse failed: " + raw, e); }
            Log.i(TAG, "Alice image preview verification attempt=" + imageVerificationAttempts + " state=" + state);
            if (state != null && state.optBoolean("ok")) {
                promptContinuationStarted = true;
                setTaskState(AliceTaskState.ENTERING_PROMPT, "image preview confirmed");
                imageVerificationAttempts = 0;
                progress("Фото появилось в редакторе Alice. Проверяю промпт…");
                main.postDelayed(() -> enterPromptAndStart(), 350L);
            } else if (++imageVerificationAttempts < 10) {
                main.postDelayed(() -> verifyImageAndContinue(), 900L);
            } else {
                imageVerificationAttempts = 0;
                failAutomation("Alice получила файл, но предпросмотр фотографии в редакторе не появился. Генерацию не запускаю; попробуй снова.");
            }
        });
    }

    private void enterPromptAndStart() {
        if (destroyed || webView == null || queuedAutomationPrompt == null || !automationUploadStarted
                || taskState != AliceTaskState.ENTERING_PROMPT) return;
        final String prompt = queuedAutomationPrompt;
        final String quoted = JSONObject.quote(prompt);
        setTaskState(AliceTaskState.ENTERING_PROMPT, "enter prompt");
        progress("Ищу поле промпта Alice…");
        String js = "(function(){"
                + "var vis=e=>!!(e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none');"
                + "var fields=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].filter(vis);"
                + "var field=fields.find(e=>/например|что сделать|описание/i.test((e.getAttribute('placeholder')||'')+' '+(e.getAttribute('aria-label')||'')))"
                + "||fields.find(e=>e.matches('[contenteditable=true],[role=textbox]'))||fields.find(e=>e.tagName==='TEXTAREA')||fields[0];"
                + "if(!field)return JSON.stringify({ok:false,stage:'prompt-field-not-found',fields:fields.length});"
                + "field.focus();"
                + "if(field.isContentEditable||field.getAttribute('role')==='textbox'){field.textContent=" + quoted + ";}"
                + "else{var proto=field.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;"
                + "var setter=Object.getOwnPropertyDescriptor(proto,'value');if(setter&&setter.set)setter.set.call(field," + quoted + ");else field.value=" + quoted + ";}"
                + "field.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:" + quoted + "}));"
                + "field.dispatchEvent(new Event('change',{bubbles:true}));"
                + "var actual=(field.value||field.textContent||'').trim();if(actual!=="+quoted+" .trim())return JSON.stringify({ok:false,stage:'prompt-value-mismatch',length:actual.length});"
                + "var panel=null,node=field;"
                + "for(var i=0;i<12&&node;i++,node=node.parentElement){var t=(node.innerText||'').toLowerCase(),r=node.getBoundingClientRect();"
                + "if(t.includes('что сделать')&&r.width>260&&r.height>180){panel=node;break;}}"
                + "if(!panel)return JSON.stringify({ok:false,stage:'composer-panel-not-found'});"
                + "var pr=panel.getBoundingClientRect();"
                + "var buttons=[...panel.querySelectorAll('button,[role=button]')].filter(e=>{"
                + "if(!vis(e)||e.disabled||e.getAttribute('aria-disabled')==='true')return false;"
                + "var r=e.getBoundingClientRect();if(r.width<32||r.height<32||r.width>110||r.height>110)return false;"
                + "var cx=r.left+r.width/2,cy=r.top+r.height/2;"
                + "return cx>pr.left+pr.width*.78&&cy>pr.top+pr.height*.72"
                + "&&r.right>pr.right-pr.width*.16&&r.bottom>pr.bottom-pr.height*.16;});"
                + "if(!buttons.length)return JSON.stringify({ok:false,stage:'bottom-right-send-arrow-not-found',panel:{w:pr.width,h:pr.height}});"
                + "buttons.sort((a,b)=>{var x=a.getBoundingClientRect(),y=b.getBoundingClientRect();return (y.right-x.right)+(y.bottom-x.bottom);});"
                + "var button=buttons[0],br=button.getBoundingClientRect();"
                + "return JSON.stringify({ok:true,stage:'bottom-right-send-arrow-found',button:button.outerHTML.slice(0,350),"
                + "x:br.left+br.width/2,y:br.top+br.height/2,vw:innerWidth,vh:innerHeight,fieldLength:(field.value||field.textContent||'').length});"
                + "})()";
        webView.evaluateJavascript(js, raw -> {
            Log.i(TAG, "Alice exact bottom-right send arrow: " + raw);
            JSONObject target = null;
            try {
                Object parsed = new org.json.JSONTokener(raw).nextValue();
                target = parsed instanceof String ? new JSONObject((String) parsed)
                        : parsed instanceof JSONObject ? (JSONObject) parsed : null;
            } catch (Exception e) { Log.w(TAG, "Alice send arrow parse failed", e); }
            if (target == null || !target.optBoolean("ok", false)) {
                Log.w(TAG, "Exact Alice send arrow not found; no other control clicked: " + raw);
                failAutomation("Не нашла нижнюю правую стрелку. Ничего не отправляла; повторный запуск доступен.");
                return;
            }
            int width=webView.getWidth(), height=webView.getHeight();
            double vw=target.optDouble("vw",0), vh=target.optDouble("vh",0);
            if(width<=0||height<=0||vw<=0||vh<=0) {
                failAutomation("Координаты стрелки не подтверждены. Ничего не нажимала; повторный запуск доступен.");
                return;
            }
            float x=(float)(target.optDouble("x")*width/vw);
            float y=(float)(target.optDouble("y")*height/vh);
            x=Math.max(1f,Math.min(x,width-1f)); y=Math.max(1f,Math.min(y,height-1f));
            progress("Нашла именно стрелку справа внизу. Нажимаю её…");
            long downTime=SystemClock.uptimeMillis();
            MotionEvent down=MotionEvent.obtain(downTime,downTime,MotionEvent.ACTION_DOWN,x,y,0);
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try { webView.dispatchTouchEvent(down); } finally { down.recycle(); }
            final float tx=x,ty=y;
            main.postDelayed(() -> {
                if(destroyed||webView==null)return;
                MotionEvent up=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,tx,ty,0);
                up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                try { webView.dispatchTouchEvent(up); } finally { up.recycle(); }
                Log.i(TAG,"Alice bottom-right send arrow native touch delivered");
                setTaskState(AliceTaskState.SUBMITTING, "send arrow touched; verify generation");
                progress("Нажала нижнюю правую стрелку. Проверяю запуск генерации…");
                main.postDelayed(() -> verifyAliceGenerationStarted(), 1400L);
            },75L);
        });
    }

    private void verifyAliceGenerationStarted() {
        if (destroyed || webView == null || !automationUploadStarted
                || taskState != AliceTaskState.SUBMITTING) return;
        String js = "(function(){"
                + "var busy=[...document.querySelectorAll('[aria-busy=true],[role=progressbar],button,[role=status],[aria-live]')].some(e=>{"
                + "var r=e.getBoundingClientRect(),t=(e.innerText||e.getAttribute('aria-label')||'').trim().toLowerCase();"
                + "return r.width>0&&r.height>0&&(e.getAttribute('aria-busy')==='true'||e.getAttribute('role')==='progressbar'||"
                + "/^(остановить|отменить генерацию|генерируется|создаётся видео|в очереди|подготовка видео|обработка видео)[.!… ]*$/.test(t));});"
                + "return JSON.stringify({busy:busy});"
                + "})()";
        webView.evaluateJavascript(js, raw -> {
            Log.i(TAG, "Alice generation verification: " + raw);
            JSONObject state = null;
            try {
                Object parsed = new org.json.JSONTokener(raw).nextValue();
                state = parsed instanceof String ? new JSONObject((String) parsed)
                        : parsed instanceof JSONObject ? (JSONObject) parsed : null;
            } catch (Exception e) { Log.w(TAG, "Alice generation verification parse failed", e); }
            boolean started = state != null && state.optBoolean("busy");
            if (started) {
                progress("Alice подтвердила отправку. Ожидаю готовое видео…");
                queuedAutomationPrompt = null;
                queuedAutomationImage = null;
                automationUploadStarted = false;
                generationSubmitted = true;
                setTaskState(AliceTaskState.GENERATING, "Alice generation activity confirmed");
                generationVerificationAttempts = 0;
                main.removeCallbacks(setupTimeout);
                main.removeCallbacks(generationTimeout);
                main.postDelayed(generationTimeout, 15 * 60 * 1000L);
                if (revealedForPhotoTap) {
                    revealedForPhotoTap = false;
                    minimizeAlice();
                }
            } else if (++generationVerificationAttempts < 8) {
                Log.i(TAG, "Alice generation not yet confirmed; polling again");
                main.postDelayed(() -> verifyAliceGenerationStarted(), 1200L);
            } else {
                generationVerificationAttempts = 0;
                Log.w(TAG, "Alice generation not confirmed after polling; releasing task for retry");
                failAutomation("Alice не подтвердила начало генерации. Поле промпта само по себе не считается запуском. Блокировка снята — можно попробовать снова.");
            }
        });
    }

    public boolean hasPendingFileChooser() {
        return pendingFileCallback != null;
    }

    public boolean hasActiveAutomation() {
        return automationUploadStarted;
    }

    private void armSetupTimeout() {
        main.removeCallbacks(setupTimeout);
        main.postDelayed(setupTimeout, 120000L);
    }

    private void resetAutomationState() {
        main.removeCallbacks(setupTimeout);
        main.removeCallbacks(generationTimeout);
        if (pendingFileCallback != null) {
            try { pendingFileCallback.onReceiveValue(null); } catch (Exception ignored) {}
            pendingFileCallback = null;
        }
        queuedAutomationImage = null;
        queuedAutomationPrompt = null;
        automationUploadStarted = false;
        setTaskState(AliceTaskState.IDLE, "task reset");
        imageVerificationAttempts = 0;
        imageVerificationInFlight = false;
        generationVerificationAttempts = 0;
        generationSubmitted = false;
        uploadControlRequested = false;
        photoMenuTapStarted = false;
        promptContinuationStarted = false;
    }

    private void failAutomation(String message) {
        progress(message);
        resetAutomationState();
        if (revealedForPhotoTap) {
            revealedForPhotoTap = false;
            minimizeAlice();
        }
    }

    private void completeGeneration(String message) {
        if (!generationSubmitted) return;
        resetAutomationState();
        progress(message);
    }

    public String getQueuedAutomationPrompt() {
        return queuedAutomationPrompt;
    }

    public void replaceQueuedAutomationImage(Uri image) {
        if (destroyed || image == null || !automationUploadStarted
                || taskState == AliceTaskState.GENERATING || taskState == AliceTaskState.IDLE) return;
        queuedAutomationImage = image;
        setTaskState(AliceTaskState.WAITING_FOR_FILE, "ASTRA Gallery image selected");
        progress("Фото выбрано в ASTRA Gallery. Жду запрос файла от Alice для передачи…");
        Log.i(TAG, "Queued automation image replaced from in-chat ASTRA Gallery");
    }

    public void provideQueuedImageToAlice(Uri image) {
        if (destroyed || image == null || !automationUploadStarted || queuedAutomationPrompt == null) {
            progress("Не удалось принять фото из ASTRA Gallery: задание Alice уже остановлено.");
            return;
        }
        queuedAutomationImage = image;
        setTaskState(AliceTaskState.WAITING_FOR_FILE, "ASTRA Gallery URI queued");
        Log.i(TAG, "ASTRA Gallery URI queued for Alice: mime="
                + host.getContentResolver().getType(image));
        main.post(() -> {
            if (destroyed || webView == null || !automationUploadStarted
                    || queuedAutomationImage == null) return;

            // Case 1: Alice already called WebChromeClient.onShowFileChooser before
            // the Gallery card appeared. Complete that exact pending callback.
            if (pendingFileCallback != null) {
                ValueCallback<Uri[]> callback = pendingFileCallback;
                pendingFileCallback = null;
                try {
                    callback.onReceiveValue(new Uri[]{queuedAutomationImage});
                    setTaskState(AliceTaskState.VERIFYING_IMAGE, "ASTRA Gallery URI delivered");
                    queuedAutomationImage = null;
                    Log.i(TAG, "Selected ASTRA Gallery URI delivered to Alice's pending file chooser");
                    progress("Alice получила фото через штатный запрос файла. Проверяю предпросмотр…");
                    main.postDelayed(() -> verifyImageAndContinue(), 1800L);
                } catch (Exception e) {
                    Log.e(TAG, "Pending Alice file chooser rejected ASTRA Gallery URI", e);
                    failAutomation("Alice не смогла принять выбранное фото: " + e.getClass().getSimpleName() + ". Повторный запуск доступен.");
                }
                return;
            }

            // Case 2: Alice displayed its own Camera / Photo / Files sheet first.
            // Click its Photo item, then let WebChromeClient receive the real file request.
            progress("Фото выбрано. Нажимаю пункт «Фото» в меню Alice…");
            clickPhotoMenuOption();
        });
    }

    public void provideFileToAlice(Uri image, String prompt) {
        if (pendingFileCallback == null || image == null) {
            progress("Запрос Alice уже закрыт. Повтори выбор фотографии.");
            return;
        }
        if (prompt == null || prompt.trim().isEmpty()) {
            progress("Промпт не задан. Загрузка Alice отменена.");
            cancelPendingFileChooser();
            return;
        }
        if ((automationUploadStarted || generationSubmitted) && pendingFileCallback == null) {
            progress("Предыдущее задание Alice ещё выполняется; повторная отправка не запущена.");
            return;
        }
        // Preserve the prompt already entered into Alice. Manual Gallery flows may
        // supply it here when no prompt-first automation is active.
        if (queuedAutomationPrompt == null || queuedAutomationPrompt.trim().isEmpty()) {
            queuedAutomationPrompt = prompt.trim();
        }
        if (taskState == AliceTaskState.IDLE) taskSequence++;
        automationUploadStarted = true;
        setTaskState(AliceTaskState.VERIFYING_IMAGE, "manual Gallery chooser supplied");
        ValueCallback<Uri[]> callback = pendingFileCallback;
        pendingFileCallback = null;
        try {
            callback.onReceiveValue(new Uri[]{image});
            setTaskState(AliceTaskState.VERIFYING_IMAGE, "Gallery image supplied to chooser");
            Log.i(TAG, "ASTRA Gallery image and prompt supplied to pending Alice chooser");
            progress("Фото и промпт переданы в Alice. Проверяю миниатюру…");
            main.postDelayed(() -> verifyImageAndContinue(), 1800L);
        } catch (Exception e) {
            Log.e(TAG, "Could not deliver Gallery URI to Alice", e);
            failAutomation("Alice не приняла выбранное фото: " + e.getClass().getSimpleName() + ". Повторный запуск доступен.");
        }
    }

    public void cancelPendingFileChooser() {
        if (pendingFileCallback != null) {
            try { pendingFileCallback.onReceiveValue(null); } catch (Exception ignored) {}
            pendingFileCallback = null;
        }
        resetAutomationState();
        progress("Выбор фотографии для Alice отменён.");
    }

    public void handleActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        if (requestCode != FILE_CHOOSER_REQUEST) return;
        final ValueCallback<Uri[]> callback = pendingFileCallback;
        pendingFileCallback = null;
        if (callback == null) return;
        Uri selected = resultCode == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (selected == null) {
            callback.onReceiveValue(null);
            Log.i(TAG, "Alice image selection cancelled");
            if (automationUploadStarted) failAutomation("Выбор фотографии отменён. Можно запустить Alice снова.");
            return;
        }
        io.execute(() -> {
            Uri shareUri = null;
            try {
                File dir = new File(host.getCacheDir(), "uploads");
                if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("cache_dir_failed");
                String mime = host.getContentResolver().getType(selected);
                String ext = mime != null && mime.toLowerCase(Locale.US).contains("png") ? ".png"
                        : mime != null && mime.toLowerCase(Locale.US).contains("webp") ? ".webp" : ".jpg";
                File copy = new File(dir, "alice-upload-" + System.currentTimeMillis() + ext);
                long total = 0L;
                try (InputStream in = host.getContentResolver().openInputStream(selected);
                     FileOutputStream out = new FileOutputStream(copy)) {
                    if (in == null) throw new java.io.IOException("source_stream_unavailable");
                    byte[] buffer = new byte[16384];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        total += count;
                        if (total > MAX_UPLOAD_BYTES) throw new java.io.IOException("image_too_large");
                        out.write(buffer, 0, count);
                    }
                    out.flush();
                }
                shareUri = FileProvider.getUriForFile(host, host.getPackageName() + ".fileprovider", copy);
                Log.i(TAG, "Selected image copied to app cache: bytes=" + total + " mime=" + mime);
            } catch (Exception e) {
                Log.e(TAG, "Alice image copy failed", e);
            }
            final Uri result = shareUri;
            main.post(() -> {
                if (destroyed) { callback.onReceiveValue(null); return; }
                if (result != null) {
                    callback.onReceiveValue(new Uri[]{result});
                    if (automationUploadStarted && queuedAutomationPrompt != null) {
                        setTaskState(AliceTaskState.VERIFYING_IMAGE, "Android picker result delivered");
                        progress("Фото передано Alice. Проверяю загрузку…");
                        main.postDelayed(() -> verifyImageAndContinue(), 1800L);
                    }
                } else {
                    callback.onReceiveValue(null);
                    if (automationUploadStarted) failAutomation("Фото не выбрано. Задание отменено; повторный запуск доступен.");
                }
            });
        });
    }

    private void downloadAndDeliver(String id) {
        try {
            JSONObject result = new JSONObject(AliceMediaAgent.download(MainApplication.context(), id));
            if (result.optBoolean("ok")) {
                Uri video = Uri.parse(result.getString("uri"));
                ChatActivity.onAliceVideoReady(MainApplication.context(), video);
                Log.i(TAG, "MP4 downloaded and delivered: " + id);
                main.post(() -> completeGeneration("Видео Alice скачано. Можно начинать новую задачу."));
            } else {
                downloadedIds.remove(id);
                Log.w(TAG, "MP4 download failed id=" + id + " error=" + result.optString("error"));
                main.post(() -> completeGeneration("Не удалось скачать результат Alice. Блокировка снята — можно повторить."));
            }
        } catch (Exception e) {
            downloadedIds.remove(id);
            Log.e(TAG, "MP4 download/delivery failed", e);
            main.post(() -> completeGeneration("Ошибка скачивания Alice. Блокировка снята — можно повторить."));
        }
    }

    private static String safeUrl(String raw) {
        if (raw == null) return "";
        try {
            Uri u = Uri.parse(raw);
            return u.getScheme() + "://" + u.getHost() + (u.getPath() == null ? "" : u.getPath());
        } catch (Exception ignored) { return "[invalid_url]"; }
    }

    private int dp(int value) {
        return (int) (value * host.getResources().getDisplayMetrics().density + 0.5f);
    }

    private void progress(String message) {
        Log.i(TAG, "STAGE: " + message);
        if (status != null) status.setText("Alice: " + message);
        if (progressListener != null && isTerminalProgress(message)) {
            main.post(() -> progressListener.onProgress(message));
        }
    }

    private boolean isTerminalProgress(String message) {
        String value = message == null ? "" : message.toLowerCase(Locale.US);
        return value.contains("повторный запуск доступен") || value.contains("видео скачано")
                || value.contains("подтвердила отправку") || value.contains("задание отменено")
                || value.contains("не удалось") || value.contains("ошибка")
                || value.contains("не нашла") || value.contains("не найден")
                || value.contains("превысила лимит");
    }

    public void minimizeAlice() {
        setVisibility(View.GONE);
        Log.i(TAG, "Alice panel hidden in ChatActivity; WebView instance retained");
    }

    public void onHostPause() {
        if (webView != null) webView.onPause();
    }

    public void onHostResume() {
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
        }
    }

    public void dispose() {
        destroyed = true;
        resetAutomationState();
        main.removeCallbacks(monitor);
        main.removeCallbacks(readinessPoll);
        readinessCheckInFlight = false;
        if (pendingFileCallback != null) {
            try { pendingFileCallback.onReceiveValue(null); } catch (Exception ignored) {}
            pendingFileCallback = null;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        io.shutdown();
    }

}
