package com.astra.publicapp;

import android.app.Activity;
import android.content.ContentValues;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bing Image Creator worker hosted inside ChatActivity's invisible workerHost.
 * It never starts WebViewBrowserActivity or another Android task.
 */
public final class BingBrowserPanel extends LinearLayout implements SiteAdapter {
    private static final String TAG = "ASTRA-BING-WORKER";
    private static final String HOME = "https://www.bing.com/images/create";
    private static final long MAX_IMAGE_BYTES = 25L * 1024L * 1024L;
    private static final long RESULT_QUIET_MS = 12_000L;
    private static final long GENERATION_TIMEOUT_MS = 180_000L;
    private final Activity host;
    private final GeneratorResultListener resultListener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService downloads = Executors.newSingleThreadExecutor();
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    private final Set<String> seenContent = ConcurrentHashMap.newKeySet();
    private WebView webView;
    private TextView status;
    private String pendingPrompt;
    private boolean pageLoaded;
    private long warmupUntilMs;
    private int warmupChecks;
    private boolean warmupFinished;
    // Bing's landing composer is only an entry point. It must be clicked to open
    // the dedicated Create editor before the prompt is entered.
    private boolean editorOpened;
    private boolean ratioMenuOpened;
    private boolean ratioConfigured;
    private volatile long lastResultSeenAt;
    private long generationStartedAt;
    private volatile int savedResultCount;
    private volatile int pendingDownloads;
    private boolean promptInjected;
    private boolean disposed;
    private int attempts;
    private int baselineImages;
    private boolean generationActive;
    private boolean loginRequired;
    // A page becoming ready is not a generation request. Only an explicit prompt may start automation.
    private boolean promptSubmitted;

    private final Runnable observer = new Runnable() {
        @Override public void run() {
            if (disposed || webView == null || host.isFinishing() || host.isDestroyed()) return;
            scanResults();
            main.postDelayed(this, 2500L);
        }
    };

    public BingBrowserPanel(Activity host, String prompt, GeneratorResultListener resultListener) {
        super(host);
        this.host = host;
        this.resultListener = resultListener;
        pendingPrompt = prompt == null || prompt.trim().isEmpty() ? null : prompt.trim();
        promptSubmitted = pendingPrompt != null;
        setOrientation(VERTICAL);
        setBackgroundColor(Color.rgb(8, 11, 24));
        LinearLayout header = new LinearLayout(host);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(12, 6, 12, 6);
        TextView back = new TextView(host);
        back.setText("‹ ASTRA");
        back.setTextColor(Color.WHITE);
        back.setTextSize(14);
        back.setPadding(8, 8, 16, 8);
        back.setOnClickListener(v -> SitePanelVisibility.hideForChat(host, this));
        header.addView(back, new LayoutParams(-2, -2));
        status = new TextView(host);
        status.setTextColor(Color.WHITE);
        status.setTextSize(12);
        setStatus("BING · подключаю фоновый генератор");
        status.setPadding(8, 4, 8, 4);
        header.addView(status, new LayoutParams(0, -2, 1f));
        addView(header, new LayoutParams(-1, -2));

        webView = new WebView(host);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                boolean microsoftAuth = isMicrosoftAuthUrl(url);
                pageLoaded = !microsoftAuth;
                warmupUntilMs = pageLoaded ? SystemClock.elapsedRealtime() + 30_000L : 0L;
                warmupChecks = 0;
                warmupFinished = !pageLoaded;
                setStatus(microsoftAuth
                        ? "BING · заверши вход в Microsoft в этом окне"
                        : "BING · страница загружена, прогреваю интерфейс · проверка 1/3 через 30 секунд");
                baselineImages = -1;
                main.removeCallbacks(observer);
                if (pageLoaded) {
                    main.post(observer);
                    main.postDelayed(BingBrowserPanel.this::probeWarmup, 30_000L);
                }
                inspectLoginState();
                Log.i(TAG, "Bing page loaded: " + url + " microsoftAuth=" + microsoftAuth);
            }
        });
        addView(webView, new LayoutParams(-1, 0, 1f));
        webView.loadUrl(HOME);
    }

    private void setStatus(String value) {
        if (status != null) status.setText(value);

    }

    private boolean isMicrosoftAuthUrl(String url) {
        if (url == null) return false;
        String value = url.toLowerCase(java.util.Locale.US);
        return value.contains("login.live.com")
                || value.contains("login.microsoftonline.com")
                || value.contains("account.live.com");
    }

    private void inspectLoginState() {
        if (webView == null) return;
        String currentUrl = webView.getUrl();
        if (isMicrosoftAuthUrl(currentUrl)) {
            loginRequired = false;
            pageLoaded = false;
            setStatus("BING · заверши вход в Microsoft в этом окне");
            return;
        }
        String js = "(function(){const t=(document.body&&document.body.innerText||'').toLowerCase();"
                + "return (/sign in|войти|вход в учетную запись|войдите в учетную запись/.test(t)&&"
                + "/microsoft|bing|image creator/.test(t))?'LOGIN_REQUIRED':'PAGE_READY';})()";
        webView.evaluateJavascript(js, raw -> {
            String result = decode(raw);
            loginRequired = result.contains("LOGIN_REQUIRED");
            if (loginRequired) {
                setStatus("BING · требуется вход в Microsoft. Заверши авторизацию, не закрывая это окно.");
            } else {
                pageLoaded = true;
                setStatus("BING · страница доступна · проверяю готовность интерфейса");
                if (warmupChecks == 0 && !warmupFinished) {
                    main.removeCallbacks(BingBrowserPanel.this::attemptPrompt);
                }
            }
        });
    }

    private void probeWarmup() {
        if (disposed || webView == null || !pageLoaded || loginRequired || warmupFinished) return;
        warmupChecks++;
        final int check = warmupChecks;
        String js = "(function(){const vis=x=>{const r=x.getBoundingClientRect(),s=getComputedStyle(x);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden';};"
                + "const field=[...document.querySelectorAll('textarea,input,[contenteditable=true],[role=textbox]')].some(vis);"
                + "const create=[...document.querySelectorAll('button,[role=button]')].some(x=>vis(x)&&/create|создать|generate/i.test((x.innerText||x.textContent||'').trim()));"
                + "const ratio=/2:3|3:2|1:1|16:9|9:16/.test(document.body&&document.body.innerText||'');"
                + "return document.readyState==='complete'&&(field||create||ratio)?'READY':'WAIT';})()";
        webView.evaluateJavascript(js, raw -> {
            if (disposed || webView == null) return;
            String state = decode(raw);
            if (state.contains("READY")) {
                warmupFinished = true;
                warmupUntilMs = 0L;
                setStatus("BING · интерфейс готов · запускаю цепочку");
                if (promptSubmitted && pendingPrompt != null) main.post(this::attemptPrompt);
            } else if (check < 3) {
                setStatus("BING · интерфейс ещё загружается · проверка " + (check + 1) + "/3 через 30 секунд");
                main.postDelayed(this::probeWarmup, 30_000L);
            } else {
                warmupFinished = true;
                warmupUntilMs = 0L;
                setStatus("BING · прогрев 90 секунд завершён · проверяю элементы генератора");
                if (promptSubmitted && pendingPrompt != null) main.post(this::attemptPrompt);
            }
        });
    }

    public void submitPrompt(String prompt) {
        if (disposed || prompt == null || prompt.trim().isEmpty()) return;
        pendingPrompt = prompt.trim();
        promptSubmitted = true;
        editorOpened = false;
        ratioMenuOpened = false;
        ratioConfigured = false;
        promptInjected = false;
        attempts = 0;
        if (pageLoaded) main.postDelayed(this::attemptPrompt, 300L);
    }

    private void attemptPrompt() {
        if (disposed || webView == null || !pageLoaded || !promptSubmitted
                || pendingPrompt == null || pendingPrompt.trim().isEmpty()
                || host.isFinishing() || host.isDestroyed()) return;
        if (!warmupFinished) {
            setStatus("BING · ожидаю подтверждения готовности интерфейса");
            return;
        }
        if (loginRequired) {
            setStatus("BING · вход не выполнен. Открой СЕРВИСЫ → Bing Image Creator · вход в аккаунт");
            reportError("Требуется войти в аккаунт Microsoft. Открой Bing и заверши вход.");
            return;
        }
        if (++attempts > 50) {
            setStatus("BING · не удалось подтвердить поле или кнопку генерации");
            reportError("Не удалось открыть редактор, выбрать формат 2:3 или запустить генерацию. Проверь соединение и вход в Microsoft.");
            Log.w(TAG, "Automation timeout; url=" + webView.getUrl());
            pendingPrompt = null;
            promptSubmitted = false;
            return;
        }
        String script;
        if (!editorOpened) {
            // First perform a real user-like click on the landing composer. Bing
            // navigates to its dedicated "Create" editor only after this action.
            script = "(function(){try{const visible=x=>{const r=x.getBoundingClientRect(),s=getComputedStyle(x);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden';};"
                    + "const candidates=[...document.querySelectorAll('textarea,input,[contenteditable=true],[role=textbox],button,[role=button]')].filter(visible);"
                    + "const e=candidates.find(x=>{const t=((x.getAttribute('placeholder')||'')+' '+(x.getAttribute('aria-label')||'')+' '+(x.innerText||x.textContent||'')).toLowerCase();"
                    + "return /describe|prompt|what.*create|опишите|что.*созд|создать изображ|image/i.test(t);});"
                    + "if(!e)return 'LANDING_COMPOSER_NOT_FOUND';"
                    + "const r=e.getBoundingClientRect();const target=e.closest('button,[role=button]')||e;"
                    + "target.click();return 'LANDING_COMPOSER_CLICKED';"
                    + "}catch(x){return 'ERROR:'+x.message;}})()";
        } else if (!ratioConfigured) {
            script = ratioMenuOpened
                    ? "(function(){const vis=x=>{const r=x.getBoundingClientRect(),s=getComputedStyle(x);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden';};const xs=[...document.querySelectorAll('button,[role=option],[role=menuitem],li,div,span')].filter(vis);const e=xs.find(x=>(x.innerText||x.textContent||'').trim()==='2:3');if(e){e.click();return 'RATIO_SET';}return 'RATIO_OPTION_NOT_FOUND';})()"
                    : "(function(){const vis=x=>{const r=x.getBoundingClientRect(),s=getComputedStyle(x);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden';};const xs=[...document.querySelectorAll('button,[role=button],div,span')].filter(vis);const e=xs.find(x=>/^(1:1|3:2|2:3|16:9|9:16)$/.test((x.innerText||x.textContent||'').trim()));if(!e)return 'RATIO_CONTROL_NOT_FOUND';if((e.innerText||e.textContent||'').trim()==='2:3')return 'RATIO_ALREADY_SET';e.click();return 'RATIO_MENU_OPENED';})()";
        } else if (!promptInjected) {
            script = "(function(p){try{const es=[...document.querySelectorAll('textarea,input,[contenteditable=true],[role=textbox]')];"
                    + "const e=es.find(x=>{const r=x.getBoundingClientRect(),s=getComputedStyle(x);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&!x.disabled"
                    + "&&(/prompt|describe|созда|изображ|image/i.test((x.getAttribute('placeholder')||'')+' '+(x.getAttribute('aria-label')||'')+' '+(x.id||''))||x.tagName==='TEXTAREA');});"
                    + "if(!e)return 'EDITOR_FIELD_NOT_FOUND';e.focus();if(e.isContentEditable)e.textContent=p;else{const proto=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const d=Object.getOwnPropertyDescriptor(proto,'value');if(d&&d.set)d.set.call(e,p);else e.value=p;}"
                    + "e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));e.dispatchEvent(new Event('change',{bubbles:true}));return 'FIELD_SET';"
                    + "}catch(x){return 'ERROR:'+x.message;}})(" + org.json.JSONObject.quote(pendingPrompt) + ")";
        } else {
            script = "(function(){const bs=[...document.querySelectorAll('button,[role=button],input[type=submit]')];"
                    + "const b=bs.find(x=>{const t=((x.innerText||x.textContent||'')+' '+(x.getAttribute('aria-label')||'')+' '+(x.id||'')).replace(/\\s+/g,' ').trim();"
                    + "return /^(create|создать|generate|создать изображения)$/i.test(t)||/create_btn/i.test(x.id||'');});"
                    + "if(!b)return 'BUTTON_NOT_FOUND';if(b.disabled||b.getAttribute('aria-disabled')==='true')return 'BUTTON_DISABLED';"
                    + "window.__astraBingBaseline=new Set([...document.images].map(i=>i.currentSrc||i.src||''));b.click();return 'GENERATE_CLICKED';})()";
        }
        webView.evaluateJavascript(script, result -> {
            String value = decode(result);
            Log.i(TAG, "automation attempt=" + attempts + " result=" + value);
            if (value.contains("LANDING_COMPOSER_CLICKED")) {
                setStatus("BING · открываю редактор создания");
                main.postDelayed(() -> {
                    if (webView == null || disposed) return;
                    webView.evaluateJavascript("(function(){const t=(document.body&&document.body.innerText||'').toLowerCase();"
                            + "return (/создать/.test(t)&&/3:2|2:3|1:1|16:9|9:16/.test(t))?'CREATE_EDITOR_READY':'WAIT';})()", ready -> {
                        String state = decode(ready);
                        if (state.contains("CREATE_EDITOR_READY")) {
                            editorOpened = true;
                            attempts = 0;
                            main.post(this::attemptPrompt);
                        } else {
                            main.postDelayed(this::attemptPrompt, 900L);
                        }
                    });
                }, 900L);
            } else if (value.contains("RATIO_MENU_OPENED")) {
                ratioMenuOpened = true;
                setStatus("BING · выбираю формат 2:3");
                main.postDelayed(this::attemptPrompt, 500L);
            } else if (value.contains("RATIO_SET") || value.contains("RATIO_ALREADY_SET")) {
                ratioConfigured = true;
                setStatus("BING · формат 2:3 установлен");
                main.postDelayed(this::attemptPrompt, 350L);
            } else if (value.contains("FIELD_SET")) {
                promptInjected = true;
                setStatus("BING · запрос введён в редактор");
                main.postDelayed(this::attemptPrompt, 650L);
            } else if (value.contains("GENERATE_CLICKED")) {
                pendingPrompt = null;
                promptSubmitted = false;
                baselineImages = -1;
                generationActive = true;
                generationStartedAt = SystemClock.elapsedRealtime();
                lastResultSeenAt = 0L;
                savedResultCount = 0;
                pendingDownloads = 0;
                setStatus("BING · генерация отправлена, ожидаю все варианты");
                main.postDelayed(observer, 1500L);
            } else {
                setStatus("BING · ожидаю интерфейс генератора");
                main.postDelayed(this::attemptPrompt, 1000L);
            }
        });
    }

    private void reportError(String message) {
        setStatus("BING · ошибка: " + message);
        if (resultListener != null) resultListener.onBingError(message);
    }

    private String decode(String raw) {
        if (raw == null) return "";
        try {
            Object value = new org.json.JSONTokener(raw).nextValue();
            return value instanceof String ? (String) value : String.valueOf(value);
        } catch (Exception e) { return raw; }
    }

    private void scanResults() {
        if (webView == null || !generationActive) return;
        String js = "(function(){const body=(document.body&&document.body.innerText||'').toLowerCase();if(/something went wrong|произошла ошибка|не удалось создать|try again later|content moderated|нарушает правила/.test(body))return 'BING_ERROR';const out=[];for(const i of [...document.images]){const u=i.currentSrc||i.src||'';const r=i.getBoundingClientRect();"
                + "if(r.width<70||r.height<70||!i.complete||i.naturalWidth<180||i.naturalHeight<180)continue;"
                + "if(!/^https:\\/\\/th\\.bing\\.com\\/th\\/id\\//i.test(u))continue;"
                + "if(!/(OIG|image)/i.test(u))continue;"
                + "if(window.__astraBingBaseline&&window.__astraBingBaseline.has(u))continue;out.push(u);}return JSON.stringify([...new Set(out)]);})()";
        webView.evaluateJavascript(js, raw -> {
            try {
                Object parsed = new org.json.JSONTokener(raw == null ? "[]" : raw).nextValue();
                if (parsed instanceof String && "BING_ERROR".equals(parsed)) {
                    generationActive = false;
                    reportError("Bing сообщил об ошибке генерации или фильтрации запроса. Измени описание и попробуй ещё раз.");
                    return;
                }
                org.json.JSONArray array = new org.json.JSONArray(parsed instanceof String ? (String) parsed : "[]");
                if (array.length() == 0) {
                    long now = SystemClock.elapsedRealtime();
                    if (generationActive && generationStartedAt > 0L && now - generationStartedAt > GENERATION_TIMEOUT_MS && savedResultCount == 0) {
                        generationActive = false;
                        reportError("Bing не показал изображения за 3 минуты. Попробуй повторить запрос.");
                    } else if (generationActive && savedResultCount > 0 && pendingDownloads == 0 && now - lastResultSeenAt >= RESULT_QUIET_MS) {
                        generationActive = false;
                        setStatus("BING · готово · получено изображений: " + savedResultCount);
                        if (resultListener != null) resultListener.onBingProgress("Получено изображений Bing: " + savedResultCount);
                    }
                    return;
                }
                int newlyFound = 0;
                for (int i = 0; i < array.length(); i++) {
                    String url = array.optString(i, "");
                    String imageKey = url;
                    int queryStart = imageKey.indexOf('?');
                    if (queryStart >= 0) imageKey = imageKey.substring(0, queryStart);
                    int fragmentStart = imageKey.indexOf('#');
                    if (fragmentStart >= 0) imageKey = imageKey.substring(0, fragmentStart);
                    if (!url.isEmpty() && seen.add(imageKey)) {
                        newlyFound++;
                        lastResultSeenAt = SystemClock.elapsedRealtime();
                        synchronized (this) { pendingDownloads++; }
                        downloads.execute(() -> saveImage(url));
                    }
                }
                if (newlyFound > 0) {
                    setStatus("BING · обнаружены новые варианты: " + newlyFound + " · сохраняю все");
                } else if (savedResultCount > 0 && pendingDownloads == 0
                        && SystemClock.elapsedRealtime() - lastResultSeenAt >= RESULT_QUIET_MS) {
                    generationActive = false;
                    setStatus("BING · готово · получено изображений: " + savedResultCount);
                    if (resultListener != null) resultListener.onBingProgress("Получено изображений Bing: " + savedResultCount);
                }
            } catch (Exception e) { Log.w(TAG, "Result scan parse failed", e); }
        });
    }

    private void saveImage(String imageUrl) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(imageUrl);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
            connection.setRequestProperty("Referer", HOME);
            String cookie = CookieManager.getInstance().getCookie(imageUrl);
            if (cookie != null) connection.setRequestProperty("Cookie", cookie);
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
            String mime = connection.getContentType();
            if (mime != null) mime = mime.split(";")[0].trim().toLowerCase(java.util.Locale.US);
            if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[16384]; int n; long total = 0;
                while ((n = in.read(buffer)) != -1) {
                    total += n; if (total > MAX_IMAGE_BYTES) throw new java.io.IOException("image too large");
                    bytes.write(buffer, 0, n);
                }
            }
            if (bytes.size() == 0) throw new java.io.IOException("empty image");
            store(bytes.toByteArray(), mime);
        } catch (Exception e) {
            seen.remove(imageUrl);
            Log.w(TAG, "Bing image save failed: " + e.getMessage(), e);
            main.post(() -> reportError("Не удалось скачать один из вариантов изображения (" + e.getClass().getSimpleName() + ")."));
        } finally {
            if (connection != null) connection.disconnect();
            synchronized (this) { pendingDownloads = Math.max(0, pendingDownloads - 1); }
        }
    }

    private void store(byte[] data, String mime) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder fingerprint = new StringBuilder();
        for (byte value : digest) fingerprint.append(String.format(java.util.Locale.US, "%02x", value & 0xff));
        if (!seenContent.add(fingerprint.toString())) {
            Log.i(TAG, "Skipping duplicate Bing image payload");
            return;
        }
        String ext = mime.contains("png") ? ".png" : mime.contains("webp") ? ".webp" : ".jpg";
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "ASTRA_BING_" + System.currentTimeMillis() + ext);
        values.put(MediaStore.Images.Media.MIME_TYPE, mime);
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ASTRA/Bing");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        Uri target = host.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (target == null) throw new java.io.IOException("MediaStore insert failed");
        try (OutputStream out = host.getContentResolver().openOutputStream(target)) {
            if (out == null) throw new java.io.IOException("MediaStore stream unavailable");
            out.write(data); out.flush();
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues ready = new ContentValues(); ready.put(MediaStore.Images.Media.IS_PENDING, 0);
            host.getContentResolver().update(target, ready, null, null);
        }
        Log.i(TAG, "Bing image saved: " + target + " bytes=" + data.length);
        savedResultCount++;
        lastResultSeenAt = SystemClock.elapsedRealtime();
        if (resultListener != null) main.post(() -> resultListener.onBingImageReady(target));
        main.post(() -> {
            setStatus("BING · сохранён вариант " + savedResultCount + " · проверяю остальные");
            if (resultListener != null) resultListener.onBingProgress("Сохранён вариант Bing №" + savedResultCount);
        });
    }

    @Override public SiteProfile profile() { return SiteProfile.bing(); }
    @Override public View panelView() { return this; }
    @Override public void showForLogin() { SitePanelVisibility.showForLogin(host, this); onHostResume(); inspectLoginState(); }

    @Override public void onHostResume() {
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
            CookieManager.getInstance().flush();
            // Do not navigate away from Microsoft's OAuth pages on Activity resume.
            // Bing redirects back to the creator itself after authentication.
            if (!isMicrosoftAuthUrl(webView.getUrl())) inspectLoginState();
        }
    }
    /** Persist the default Bing WebView session before the app is paused or the panel is destroyed. */
    private void flushBingSession() {
        try {
            CookieManager.getInstance().flush();
            Log.i(TAG, "Bing session cookies flushed");
        } catch (Throwable error) {
            Log.w(TAG, "Could not flush Bing session cookies", error);
        }
    }

    @Override public void onHostPause() {
        flushBingSession();
        if (webView != null) webView.onPause();
    }
    @Override public void dispose() {
        flushBingSession();
        disposed = true; main.removeCallbacks(observer);
        if (webView != null) { webView.stopLoading(); webView.destroy(); webView = null; }
        downloads.shutdown();
    }
}
