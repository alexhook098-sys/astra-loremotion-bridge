package com.astra.loremotionbridge;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Base64;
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
    private boolean monitorStarted;
    private boolean destroyed;
    private Uri queuedAutomationImage;
    private String queuedAutomationPrompt;
    private boolean automationUploadStarted;
    private int photoMenuRetryCount;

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
                if (queuedAutomationImage != null) {
                    Uri image = queuedAutomationImage;
                    queuedAutomationImage = null;
                    callback.onReceiveValue(new Uri[]{image});
                    Log.i(TAG, "Automation image supplied directly to Alice file chooser");
                    progress("Изображение передано; проверяю миниатюру…");
                    main.postDelayed(() -> verifyImageAndContinue(), 1800L);
                    return true;
                }
                if (automationUploadStarted && queuedAutomationPrompt != null
                        && host instanceof ChatActivity) {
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
                    callback.onReceiveValue(null);
                    return false;
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageLoaded = false;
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
                if (status != null) status.setText("Alice: страница загружена · наблюдатель активен");
                Log.i(TAG, "Page finished: " + safeUrl(url));
                if (!monitorStarted) captureBaselineAndStartMonitor(view);
                if (queuedAutomationPrompt != null && automationUploadStarted
                        && queuedAutomationImage == null && pendingFileCallback == null) {
                    Log.i(TAG, "Queued Alice photo-first task resumed after page load");
                    main.postDelayed(() -> clickUploadControl(), 700L);
                }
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
        if (destroyed || prompt == null || prompt.trim().isEmpty() || automationUploadStarted) {
            progress("Не удалось начать: промпт отсутствует или задание уже выполняется."); return;
        }
        queuedAutomationImage = null;
        queuedAutomationPrompt = prompt.trim();
        automationUploadStarted = true;
        progress("Готовлю Alice: сначала загружаю фотографию…");
        if (!pageLoaded || webView == null) { progress("Жду загрузки Alice…"); return; }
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
            else { progress("Не нашла поле промпта Alice. Задание остановлено."); queuedAutomationPrompt=null; automationUploadStarted=false; }
        });
    }
    public void submitImageAndPrompt(Uri image, String prompt) {
        if (destroyed || image == null || prompt == null || prompt.trim().isEmpty()) {
            progress("Не удалось начать: нет изображения или промпта");
            return;
        }
        if (automationUploadStarted) {
            progress("Предыдущее задание Alice ещё выполняется; повторный запуск не отправлен.");
            return;
        }
        queuedAutomationImage = image;
        queuedAutomationPrompt = prompt.trim();
        automationUploadStarted = true;
        progress("Подготавливаю загрузку изображения…");
        if (!pageLoaded || webView == null) {
            progress("Жду загрузки Alice…");
            return;
        }
        clickUploadControl();
    }

    private void clickUploadControl() {
        if (destroyed || webView == null || queuedAutomationPrompt == null || !automationUploadStarted) return;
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
                // Android/WebView may deliver onShowFileChooser asynchronously after the
                // page's upload sheet animation. Do not discard the queued ASTRA URI after
                // 3.5 seconds: that raced the native chooser and caused a second manual picker.
                main.postDelayed(() -> {
                    if (!destroyed && queuedAutomationImage != null && automationUploadStarted) {
                        progress("Alice не запросила файл за 30 секунд. Остановилась без ручного выбора; фото осталось в ASTRA.");
                        queuedAutomationImage = null;
                        queuedAutomationPrompt = null;
                        automationUploadStarted = false;
                    }
                }, 120000L);
            } else if (raw != null && raw.contains("upload-button-only")) {
                // Alice's visible upload tile may open its own Photo/Files sheet before
                // the actual HTML file input is requested. Keep the selected URI alive:
                // onShowFileChooser below will consume it without opening Android's picker.
                progress("Alice открыла меню загрузки. Показываю выбор фото в чате…");
                // Keep Alice hidden. Let the user choose the image from ASTRA chat;
                // only after selection do we activate Alice's Photo menu item.
                if (host instanceof ChatActivity) {
                    ((ChatActivity) host).requestAliceGalleryForPendingChooser();
                }
                // Allow time for the Photo Picker and the user's selection on slower phones.
                main.postDelayed(() -> {
                    if (!destroyed && automationUploadStarted && queuedAutomationPrompt != null
                            && pendingFileCallback == null) {
                        progress("Alice не запросила файл за 120 секунд. Задание остановлено; промпт и исходное фото не потеряны.");
                        queuedAutomationImage = null;
                        queuedAutomationPrompt = null;
                        automationUploadStarted = false;
                    }
                }, 120000L);
            } else {
                progress("Не найден элемент загрузки Alice. Исходное фото сохранено в ASTRA; генерация не запущена.");
                queuedAutomationImage = null;
                queuedAutomationPrompt = null;
                automationUploadStarted = false;
            }
        });
    }

    private void clickPhotoMenuOption() {
        if (destroyed || webView == null || !automationUploadStarted || queuedAutomationImage == null) return;
        // Read the actual visible Photo control's viewport bounds. Do not use DOM .click():
        // Alice's source sheet requires a trusted pointer gesture before it opens its picker.
        String js = "(function(){"
                + "var roots=[document],seen=new Set(),hits=[];"
                + "while(roots.length){var root=roots.shift();if(!root||seen.has(root))continue;seen.add(root);"
                + "var all=root.querySelectorAll('*');for(var i=0;i<all.length;i++){var e=all[i];if(e.shadowRoot)roots.push(e.shadowRoot);"
                + "var r=e.getBoundingClientRect(),s=getComputedStyle(e);"
                + "if(!r.width||!r.height||s.display==='none'||s.visibility==='hidden'||Number(s.opacity)===0)continue;"
                + "var label=(e.innerText||e.getAttribute('aria-label')||e.textContent||'').replace(/\\\\s+/g,' ').trim().toLowerCase();"
                + "if(label==='фото'||label==='photo'){var t=e,chosen=e;"
                + "for(var k=0;k<5&&t;k++,t=t.parentElement){var role=(t.getAttribute('role')||'').toLowerCase();"
                + "if(t.tagName==='BUTTON'||role==='button'||role==='menuitem'||t.hasAttribute('onclick')||s.cursor==='pointer'){chosen=t;break;}}"
                + "var b=chosen.getBoundingClientRect();if(b.width&&b.height)hits.push({x:b.left+b.width/2,y:b.top+b.height/2,w:b.width,h:b.height,tag:chosen.tagName,role:chosen.getAttribute('role')||'',label:label});"
                + "}}}"
                + "if(!hits.length)return JSON.stringify({ok:false,reason:'visible-photo-control-not-found',roots:seen.size});"
                + "hits.sort((a,b)=>(a.w*a.h)-(b.w*b.h));var h=hits[0];return JSON.stringify({ok:true,x:h.x,y:h.y,w:h.w,h:h.h,tag:h.tag,role:h.role});"
                + "})()";
        webView.evaluateJavascript(js, raw -> {
            try {
                Object decoded = new org.json.JSONTokener(raw == null ? "null" : raw).nextValue();
                JSONObject hit = decoded instanceof String
                        ? new JSONObject((String) decoded) : new JSONObject();
                if (!hit.optBoolean("ok")) {
                    progress("Не нашла видимую кнопку «Фото» в меню Alice. Фото сохранено в ASTRA.");
                    Log.w(TAG, "Photo source control not found: " + raw);
                    return;
                }
                int[] location = new int[2];
                webView.getLocationOnScreen(location);
                float density = host.getResources().getDisplayMetrics().density;
                float scale = webView.getScale();
                float x = location[0] + (float) (hit.optDouble("x") * density * scale);
                float y = location[1] + (float) (hit.optDouble("y") * density * scale);
                boolean dispatched = AstraAccessibilityService.tap(x, y);
                Log.i(TAG, "Trusted tap on Alice Photo control x=" + x + " y=" + y
                        + " dispatched=" + dispatched + " target=" + hit.optString("tag"));
                if (!dispatched) {
                    progress("Android не принял касание кнопки «Фото». Проверь, что служба специальных возможностей ASTRA включена.");
                    return;
                }
                progress("Нажала «Фото» настоящим касанием. Жду системный запрос Alice…");
                main.postDelayed(() -> {
                    if (destroyed || !automationUploadStarted || queuedAutomationImage == null) return;
                    if (pendingFileCallback == null) {
                        progress("После настоящего нажатия Alice не открыла запрос файла. Фото осталось в ASTRA; генерацию не запускаю.");
                        Log.w(TAG, "Trusted Photo tap dispatched but WebChromeClient.onShowFileChooser was not called");
                        queuedAutomationImage = null;
                        queuedAutomationPrompt = null;
                        automationUploadStarted = false;
                    }
                }, 12000L);
            } catch (Exception e) {
                Log.e(TAG, "Could not resolve Alice Photo control bounds", e);
                progress("Не удалось определить положение кнопки «Фото». Исходное фото сохранено.");
            }
        });
    }

    private void verifyImageAndContinue() {
        if (destroyed || webView == null || queuedAutomationPrompt == null) return;
        progress("Проверяю, приняла ли Alice изображение…");
        String js = "(function(){var vis=e=>!!(e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden');"
                + "var fields=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].filter(vis);"
                + "var field=fields.find(e=>/например|что сделать|описание/i.test((e.getAttribute('placeholder')||e.getAttribute('aria-label')||'')))||fields.find(e=>e.matches('[contenteditable=true],[role=textbox]'))||fields.find(e=>e.tagName==='TEXTAREA')||fields[0];"
                + "var files=[...document.querySelectorAll('input[type=file]')].reduce((n,e)=>n+(e.files?e.files.length:0),0);"
                + "var preview=false;for(var p=field,i=0;p&&i<6;p=p.parentElement,i++){if([...p.querySelectorAll('img')].some(im=>/^(blob:|data:image\\/)/i.test(im.currentSrc||im.src||''))){preview=true;break;}}"
                + "return JSON.stringify({files:files,preview:preview});})()";
        webView.evaluateJavascript(js, raw -> {
            try {
                Object parsed = new org.json.JSONTokener(raw).nextValue();
                JSONObject state = parsed instanceof String ? new JSONObject((String)parsed) : new JSONObject();
                if (state.optInt("files",0)>0 || state.optBoolean("preview")) {
                    progress("Картина принята. Ввожу промпт…");
                    enterPromptAndStart();
                } else {
                    progress("Alice не подтвердила картину. Остановилась до запуска.");
                    queuedAutomationPrompt = null;
                    automationUploadStarted = false;
                    Log.w(TAG, "Upload not verified: " + raw);
                }
            } catch (Exception e) {
                progress("Не удалось проверить загрузку; генерацию не запускаю");
                queuedAutomationPrompt = null;
                automationUploadStarted = false;
                Log.w(TAG, "Upload verification failed: " + raw, e);
            }
        });
    }

    private void enterPromptAndStart() {
        if (destroyed || webView == null || queuedAutomationPrompt == null) return;
        final String prompt = queuedAutomationPrompt;
        final String quoted = JSONObject.quote(prompt);
        progress("Ищу поле промпта…");
        String js = "(function(){"
                + "var vis=e=>!!(e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden');"
                + "var fields=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].filter(vis);"
                + "var field=fields.find(e=>/например|что сделать|описание/i.test((e.getAttribute('placeholder')||e.getAttribute('aria-label')||'')))"
                + "||fields.find(e=>e.matches('[contenteditable=true],[role=textbox]'))||fields.find(e=>e.tagName==='TEXTAREA')||fields[0];"
                + "if(!field)return JSON.stringify({ok:false,stage:'prompt-field-not-found',fields:fields.length});"
                + "field.focus();"
                + "if(field.isContentEditable||field.getAttribute('role')==='textbox'){field.textContent=" + quoted + ";}"
                + "else{var proto=field.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;"
                + "var setter=Object.getOwnPropertyDescriptor(proto,'value');if(setter&&setter.set)setter.set.call(field," + quoted + ");else field.value=" + quoted + ";}"
                + "field.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:" + quoted + "}));"
                + "field.dispatchEvent(new Event('change',{bubbles:true}));"
                + "var root=field;for(var i=0;i<8&&root;i++,root=root.parentElement){"
                + "var bs=[...root.querySelectorAll('button,[role=button]')].filter(e=>vis(e)&&!e.disabled);"
                + "var rect=e=>e.getBoundingClientRect();"
                + "var arrows=bs.filter(e=>e.querySelector('svg')&&!/что сделать/i.test(e.innerText||'')).sort((a,b)=>{var x=rect(a),y=rect(b);return (y.bottom-x.bottom)||(y.right-x.right)});"
                + "if(arrows.length){var target=arrows[0];target.click();return JSON.stringify({ok:true,stage:'prompt-entered-and-composer-arrow-clicked',button:target.outerHTML.slice(0,500)});}"
                + "}"
                + "return JSON.stringify({ok:false,stage:'prompt-entered-but-launch-button-not-found'});"
                + "})()";
        webView.evaluateJavascript(js, raw -> {
            Log.i(TAG, "Alice automation result: " + raw);
            if (raw != null && raw.contains("composer-arrow-clicked")) progress("Нажала стрелку отправки. Ожидаю генерацию…");
            else progress("Не удалось подтвердить нажатие стрелки: " + raw);
            queuedAutomationPrompt = null;
            automationUploadStarted = false;
        });
    }

    public boolean hasPendingFileChooser() {
        return pendingFileCallback != null;
    }

    public boolean hasActiveAutomation() {
        return automationUploadStarted;
    }

    public String getQueuedAutomationPrompt() {
        return queuedAutomationPrompt;
    }

    public void replaceQueuedAutomationImage(Uri image) {
        if (destroyed || image == null || !automationUploadStarted) return;
        queuedAutomationImage = image;
        progress("Фото выбрано в ASTRA Gallery. Жду запрос файла от Alice для передачи…");
        Log.i(TAG, "Queued automation image replaced from in-chat ASTRA Gallery");
    }

    public void provideQueuedImageToAlice(Uri image) {
        if (destroyed || image == null || !automationUploadStarted || queuedAutomationPrompt == null) {
            progress("Не удалось принять фото из ASTRA Gallery: задание Alice уже остановлено.");
            return;
        }
        queuedAutomationImage = image;
        photoMenuRetryCount = 0;
        // Most important handoff: Alice has already opened its HTML file chooser
        // before ASTRA displayed Gallery. Deliver the selected URI to that exact
        // pending callback instead of clicking the website's Photo menu again.
        if (pendingFileCallback != null) {
            ValueCallback<Uri[]> callback = pendingFileCallback;
            pendingFileCallback = null;
            callback.onReceiveValue(new Uri[]{image});
            queuedAutomationImage = null;
            progress("Фото передано в ожидающий запрос Alice. Проверяю миниатюру…");
            main.postDelayed(() -> verifyImageAndContinue(), 1800L);
            Log.i(TAG, "ASTRA Gallery URI delivered to the already-pending Alice chooser");
            return;
        }
        // Do not interact with Alice's Camera/Photo/Files sheet. Inject the image
        // selected in ASTRA chat into Alice's real HTML file input instead.
        injectSelectedImageIntoAlice(image);
    }

    private void injectSelectedImageIntoAlice(Uri image) {
        if (destroyed || image == null || webView == null || !automationUploadStarted) return;
        progress("Фото выбрано в чате ASTRA. Передаю файл напрямую в Alice…");
        io.execute(() -> {
            try (InputStream in = host.getContentResolver().openInputStream(image);
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                if (in == null) throw new IllegalStateException("Не удалось открыть выбранное фото");
                byte[] buffer = new byte[8192];
                int count, total = 0;
                while ((count = in.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_UPLOAD_BYTES) throw new IllegalStateException("Фото больше 20 МБ");
                    out.write(buffer, 0, count);
                }
                String mime = host.getContentResolver().getType(image);
                if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";
                String name = "astra-upload." + (mime.contains("png") ? "png" : mime.contains("webp") ? "webp" : "jpg");
                String b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                final String js = "(function(){try{"
                        + "var inputs=[...document.querySelectorAll('input[type=file]')].filter(e=>!e.disabled);"
                        + "if(!inputs.length)return JSON.stringify({ok:false,reason:'no-file-input'});"
                        + "var input=inputs.find(e=>/image|\\*/i.test(e.accept||''))||inputs[0];"
                        + "var bin=atob(" + JSONObject.quote(b64) + "),bytes=new Uint8Array(bin.length);"
                        + "for(var i=0;i<bin.length;i++)bytes[i]=bin.charCodeAt(i);"
                        + "var file=new File([bytes]," + JSONObject.quote(name) + ",{type:" + JSONObject.quote(mime) + "});"
                        + "var transfer=new DataTransfer();transfer.items.add(file);input.files=transfer.files;"
                        + "input.dispatchEvent(new Event('input',{bubbles:true}));"
                        + "input.dispatchEvent(new Event('change',{bubbles:true}));"
                        + "return JSON.stringify({ok:input.files&&input.files.length===1,name:file.name});"
                        + "}catch(e){return JSON.stringify({ok:false,reason:String(e)})}})()";
                main.post(() -> {
                    if (destroyed || webView == null) return;
                    webView.evaluateJavascript(js, raw -> {
                        try {
                            Object value = new org.json.JSONTokener(raw == null ? "null" : raw).nextValue();
                            JSONObject result = value instanceof String ? new JSONObject((String)value) : new JSONObject();
                            if (result.optBoolean("ok")) {
                                queuedAutomationImage = null;
                                progress("Фото прикреплено к Alice. Проверяю миниатюру…");
                                main.postDelayed(() -> verifyImageAndContinue(), 1800L);
                                Log.i(TAG, "In-chat image injected into Alice input: " + result.optString("name"));
                            } else {
                                progress("Alice не приняла файл через поле загрузки: " + result.optString("reason") + ". Генерацию не запускаю.");
                                Log.w(TAG, "Direct Alice file input injection failed: " + raw);
                            }
                        } catch (Exception e) {
                            progress("Не удалось подтвердить прикрепление фото к Alice. Генерацию не запускаю.");
                            Log.e(TAG, "Could not parse direct upload result", e);
                        }
                    });
                });
            } catch (Exception e) {
                main.post(() -> progress("Не удалось прочитать выбранное фото: " + e.getMessage()));
                Log.e(TAG, "Could not read ASTRA Gallery image", e);
            }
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
        if (automationUploadStarted && pendingFileCallback == null) {
            progress("Предыдущее задание Alice ещё выполняется; повторная отправка не запущена.");
            return;
        }
        // Preserve the prompt already entered into Alice. Manual Gallery flows may
        // supply it here when no prompt-first automation is active.
        if (queuedAutomationPrompt == null || queuedAutomationPrompt.trim().isEmpty()) {
            queuedAutomationPrompt = prompt.trim();
        }
        automationUploadStarted = true;
        ValueCallback<Uri[]> callback = pendingFileCallback;
        pendingFileCallback = null;
        callback.onReceiveValue(new Uri[]{image});
        Log.i(TAG, "ASTRA Gallery image and prompt supplied to pending Alice chooser");
        progress("Фото и промпт переданы в Alice. Проверяю миниатюру…");
        main.postDelayed(() -> verifyImageAndContinue(), 1800L);
    }

    public void cancelPendingFileChooser() {
        if (pendingFileCallback != null) {
            try { pendingFileCallback.onReceiveValue(null); } catch (Exception ignored) {}
            pendingFileCallback = null;
        }
        queuedAutomationPrompt = null;
        queuedAutomationImage = null;
        automationUploadStarted = false;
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
                        progress("Фото передано Alice. Проверяю загрузку…");
                        main.postDelayed(() -> verifyImageAndContinue(), 1800L);
                    }
                } else {
                    callback.onReceiveValue(null);
                    if (automationUploadStarted) { queuedAutomationPrompt = null; automationUploadStarted = false; progress("Фото не выбрано. Задание отменено."); }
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
            } else {
                downloadedIds.remove(id);
                Log.w(TAG, "MP4 download failed id=" + id + " error=" + result.optString("error"));
            }
        } catch (Exception e) {
            downloadedIds.remove(id);
            Log.e(TAG, "MP4 download/delivery failed", e);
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
        if (progressListener != null) main.post(() -> progressListener.onProgress(message));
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
        main.removeCallbacks(monitor);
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
