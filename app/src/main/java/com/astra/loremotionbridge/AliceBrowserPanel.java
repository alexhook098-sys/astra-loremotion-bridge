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
import android.webkit.JavascriptInterface;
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
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashSet;
import android.util.Base64;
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
        String js = "(function(){"
                + "var roots=[document], seen=new Set(), hits=[];"
                + "while(roots.length){var root=roots.shift();if(!root||seen.has(root))continue;seen.add(root);"
                + "var all=root.querySelectorAll('*');for(var i=0;i<all.length;i++){var e=all[i];"
                + "if(e.shadowRoot)roots.push(e.shadowRoot);"
                + "var st=getComputedStyle(e),r=e.getBoundingClientRect();"
                + "if(!r.width||!r.height||st.display==='none'||st.visibility==='hidden')continue;"
                + "var label=(e.innerText||e.getAttribute('aria-label')||e.textContent||'').replace(/\\s+/g,' ').trim().toLowerCase();"
                + "if(label==='фото'||label==='photo'){"
                + "var t=e,score=0;for(var k=0;k<6&&t;k++,t=t.parentElement){"
                + "var role=(t.getAttribute('role')||'').toLowerCase();"
                + "if(t.tagName==='BUTTON'||role==='button'||role==='menuitem'||t.hasAttribute('onclick')||t.hasAttribute('tabindex')||getComputedStyle(t).cursor==='pointer'){e=t;score=10-k;break;}}"
                + "hits.push({e:e,score:score,area:r.width*r.height});}}}"
                + "if(!hits.length)return JSON.stringify({ok:false,reason:'photo-option-not-found',roots:seen.size});"
                + "hits.sort((a,b)=>b.score-a.score||b.area-a.area);var target=hits[0].e;"
                + "try{target.click();return JSON.stringify({ok:true,tag:target.tagName,role:target.getAttribute('role'),text:(target.innerText||target.textContent||'').trim().slice(0,80),roots:seen.size});}"
                + "catch(err){return JSON.stringify({ok:false,reason:String(err),roots:seen.size});}"
                + "})()";
        webView.evaluateJavascript(js, raw -> {
            Log.i(TAG, "Alice Photo menu deep action: " + raw);
            if (raw != null && raw.contains("\\\"ok\\\":true")) {
                progress("Пункт «Фото» выбран. Проверяю настоящий запрос файла Alice…");
                // Some Alice upload-sheet versions acknowledge the Photo menu click but
                // do not activate their hidden file input. If WebChromeClient has not
                // received onShowFileChooser, trigger the page's image input once as a
                // controlled fallback. onShowFileChooser consumes queuedAutomationImage.
                main.postDelayed(() -> {
                    if (destroyed || !automationUploadStarted || queuedAutomationImage == null
                            || pendingFileCallback != null || webView == null) return;
                    String fallback = "(function(){"
                            + "var xs=[...document.querySelectorAll('input[type=file]')].filter(e=>!e.disabled);"
                            + "if(!xs.length)return 'ASTRA_NO_FILE_INPUT';"
                            + "var f=xs.find(e=>/image|\\\\*/i.test(e.accept||''))||xs[0];"
                            + "try{f.click();return 'ASTRA_FILE_INPUT_FALLBACK:'+String(f.accept||'');}"
                            + "catch(err){return 'ASTRA_FILE_INPUT_FALLBACK_ERROR:'+String(err)}"
                            + "})()";
                    webView.evaluateJavascript(fallback, result -> {
                        Log.i(TAG, "Alice file-input fallback: " + result);
                        if (result != null && result.contains("ASTRA_FILE_INPUT_FALLBACK:")) {
                            progress("Запрос файла Alice повторно вызван через поле изображения…");
                        } else {
                            progress("Alice не открыла запрос файла; исходное фото пока сохранено в ASTRA.");
                        }
                    });
                }, 850L);
                main.postDelayed(() -> {
                    if (!destroyed && automationUploadStarted && queuedAutomationImage != null
                            && pendingFileCallback == null) {
                        progress("Alice не запросила файл после двух проверенных способов. Фото сохранено; генерацию не запускаю.");
                        queuedAutomationImage = null;
                        queuedAutomationPrompt = null;
                        automationUploadStarted = false;
                    }
                }, 15000L);
            } else {
                progress("Не удалось выбрать пункт «Фото» одним нажатием. Фото сохранено в ASTRA.");
                Log.w(TAG, "Single Photo menu action failed: " + raw);
                queuedAutomationImage = null;
                queuedAutomationPrompt = null;
                automationUploadStarted = false;
            }
        });
    }

    private void verifyImageAndContinue() {
        verifyImageAndContinue(0);
    }

    private void verifyImageAndContinue(final int attempt) {
        if (destroyed || webView == null || queuedAutomationPrompt == null || !automationUploadStarted) return;
        progress(attempt == 0 ? "Проверяю предпросмотр фотографии в Alice…" : "Повторно проверяю миниатюру Alice…");
        String js = "(function(){"
                + "var vis=e=>!!(e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none');"
                + "var fields=[...document.querySelectorAll('textarea,input:not([type=file]),[contenteditable=true],[role=textbox]')].filter(vis);"
                + "var field=fields.find(e=>/например|что сделать|описание/i.test((e.getAttribute('placeholder')||e.getAttribute('aria-label')||'')))||fields.find(e=>e.matches('[contenteditable=true],[role=textbox]'))||fields.find(e=>e.tagName==='TEXTAREA')||fields[0];"
                + "var files=[...document.querySelectorAll('input[type=file]')].reduce((n,e)=>n+(e.files?e.files.length:0),0);"
                + "var preview=false,previewCount=0;for(var p=field,i=0;p&&i<16;p=p.parentElement,i++){"
                + "var imgs=[...p.querySelectorAll('img')].filter(im=>vis(im)&&((im.naturalWidth||im.width||0)>48)&&((im.naturalHeight||im.height||0)>48));"
                + "if(imgs.some(im=>/^(blob:|data:image\\/)/i.test(im.currentSrc||im.src||'')||(im.currentSrc||im.src||'').length>0)){preview=true;previewCount=imgs.length;break;}"
                + "var bg=[...p.querySelectorAll('*')].some(e=>vis(e)&&/url\\(/i.test(getComputedStyle(e).backgroundImage||''));if(bg){preview=true;break;}}"
                + "return JSON.stringify({files:files,preview:preview,previewCount:previewCount,fields:fields.length});})()";
        webView.evaluateJavascript(js, raw -> {
            try {
                Object parsed = new org.json.JSONTokener(raw).nextValue();
                JSONObject state = parsed instanceof String ? new JSONObject((String)parsed) : new JSONObject();
                if (state.optInt("files",0)>0 || state.optBoolean("preview")) {
                    progress("Фото принято Alice. Проверка пройдена.");
                    enterPromptAndStart();
                } else if (attempt < 3 && !destroyed && automationUploadStarted) {
                    Log.i(TAG, "Alice preview not visible yet; retry " + (attempt + 1) + ": " + raw);
                    main.postDelayed(() -> verifyImageAndContinue(attempt + 1), 900L);
                } else {
                    progress("Alice пока не показала подтверждение фото. Задание оставлено без запуска.");
                    Log.w(TAG, "Upload not verified after retries: " + raw);
                    queuedAutomationPrompt = null;
                    automationUploadStarted = false;
                }
            } catch (Exception e) {
                if (attempt < 3 && !destroyed && automationUploadStarted) {
                    main.postDelayed(() -> verifyImageAndContinue(attempt + 1), 900L);
                } else {
                    progress("Не удалось проверить предпросмотр Alice; генерацию не запускаю.");
                    queuedAutomationPrompt = null;
                    automationUploadStarted = false;
                }
                Log.w(TAG, "Upload verification failed: " + raw, e);
            }
        });
    }

    private void enterPromptAndStart() {
        if (destroyed || webView == null || queuedAutomationPrompt == null) return;
        final String prompt = queuedAutomationPrompt;
        final String quoted = JSONObject.quote(prompt);
        // The Gallery handoff can temporarily hide/pause Alice. Resume its WebView
        // before continuing the same composer task after returning to the chat.
        webView.onResume();
        webView.resumeTimers();
        progress("Возвращаюсь к полю промпта Alice…");
        String js = "(function(){"
                + "var vis=e=>!!(e&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none');"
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
                + "var composer=null,buttons=[];for(var p=field,i=0;p&&i<12;p=p.parentElement,i++){"
                + "var found=[...p.querySelectorAll('button,[role=button]')].filter(e=>vis(e)&&!e.disabled&&e.getAttribute('aria-disabled')!=='true');"
                + "if(found.length){composer=p;buttons=found;break;}}"
                + "if(!composer)return JSON.stringify({ok:false,stage:'prompt-entered-no-composer-buttons'});"
                + "var label=e=>[(e.getAttribute('aria-label')||''),(e.getAttribute('title')||''),(e.getAttribute('data-testid')||''),(e.innerText||'')].join(' ').toLowerCase();"
                + "var send=buttons.filter(e=>/send|submit|generate|создать|отправить|сгенерировать|запустить/.test(label(e))&&!/оживить/.test(label(e)));"
                + "var rect=e=>e.getBoundingClientRect(),target=null;"
                + "if(send.length){send.sort((a,b)=>{var x=rect(a),y=rect(b);return (y.bottom-x.bottom)||(y.right-x.right)});target=send[0];}"
                + "if(!target){var fr=rect(field);var candidates=buttons.filter(e=>{var r=rect(e),t=label(e);"
                + "return !!e.querySelector('svg')&&!/оживить/.test(t)&&r.bottom>=fr.bottom-12&&r.right>=fr.right-24"
                + "&&r.width>=28&&r.height>=28;});"
                + "candidates.sort((a,b)=>{var x=rect(a),y=rect(b);return (y.bottom-x.bottom)||(y.right-x.right)});"
                + "if(candidates.length)target=candidates[0];}"
                + "if(!target)return JSON.stringify({ok:false,stage:'prompt-entered-but-composer-arrow-not-found',buttons:buttons.length});"
                + "var chosen=label(target);if(/оживить/.test(chosen))return JSON.stringify({ok:false,stage:'refused-animate-label',button:chosen});"
                + "return new Promise(resolve=>setTimeout(()=>{"
                + "var current=field.isContentEditable?field.textContent:field.value;"
                + "if(String(current||'').trim()!==String(" + quoted + ").trim()){resolve(JSON.stringify({ok:false,stage:'prompt-value-not-retained'}));return;}"
                + "target.click();resolve(JSON.stringify({ok:true,stage:'prompt-entered-and-purple-composer-arrow-clicked',button:chosen.slice(0,120)}));"
                + "},450));"
                + "})()";
        webView.evaluateJavascript(js, raw -> {
            Log.i(TAG, "Alice prompt-and-arrow automation result: " + raw);
            if (raw != null && raw.contains("purple-composer-arrow-clicked")) {
                progress("Промпт введён. Нажата стрелка отправки справа внизу. Ожидаю генерацию…");
            } else {
                progress("Промпт подготовлен, но нажатие стрелки не подтверждено: " + raw);
            }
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
        progress("Фото выбрано в чате. Передаю его прямо в загрузчик Alice…");
        injectChatImageIntoAlice(image);
    }

    /** Installs the ASTRA Gallery image into Alice's actual HTML file input without opening
     * Android's chooser and without waiting for WebChromeClient.onShowFileChooser(). */
    private void injectChatImageIntoAlice(Uri image) {
        io.execute(() -> {
            byte[] bytes = null;
            String mime = null;
            try (InputStream in = host.getContentResolver().openInputStream(image);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                if (in == null) throw new java.io.IOException("image_stream_unavailable");
                mime = host.getContentResolver().getType(image);
                if (mime == null || !mime.toLowerCase(Locale.US).startsWith("image/")) mime = "image/jpeg";
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > MAX_UPLOAD_BYTES) throw new java.io.IOException("image_too_large");
                    out.write(buffer, 0, n);
                }
                bytes = out.toByteArray();
                if (bytes.length == 0) throw new java.io.IOException("empty_image");
            } catch (Exception e) {
                Log.e(TAG, "Could not read ASTRA Gallery image for direct injection", e);
                final String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> {
                    progress("Не удалось прочитать фото из галереи: " + error);
                    queuedAutomationImage = null;
                    queuedAutomationPrompt = null;
                    automationUploadStarted = false;
                });
                return;
            }
            final String base64 = Base64.encodeToString(bytes, Base64.NO_WRAP);
            final String contentType = mime;
            final int uploadByteCount = bytes.length;
            main.post(() -> {
                if (destroyed || webView == null || !automationUploadStarted) return;
                webView.addJavascriptInterface(new AliceChatUploadBridge(base64, contentType), "ASTRAChatUpload");
                String js = "(async function(){"
                        + "const bridge=window.ASTRAChatUpload;if(!bridge)return {ok:false,reason:'bridge_missing'};"
                        + "const mime=bridge.getMime();const raw=atob(bridge.getBase64());"
                        + "const bytes=new Uint8Array(raw.length);for(let i=0;i<raw.length;i++)bytes[i]=raw.charCodeAt(i);"
                        + "const blob=new Blob([bytes],{type:mime});"
                        + "const ext=mime.includes('png')?'png':mime.includes('webp')?'webp':mime.includes('gif')?'gif':'jpg';"
                        + "const file=new File([blob],'astra-gallery.'+ext,{type:mime,lastModified:Date.now()});"
                        + "let input=null;for(let attempt=0;attempt<12&&!input;attempt++){"
                        + "const all=[...document.querySelectorAll('input[type=file]:not(:disabled)')];"
                        + "input=all.find(e=>/image|\\*/i.test(e.accept||''))||all[0]||null;"
                        + "if(!input)await new Promise(r=>setTimeout(r,350));}"
                        + "if(!input)return {ok:false,reason:'file_input_not_found'};"
                        + "try{const dt=new DataTransfer();dt.items.add(file);input.files=dt.files;"
                        + "input.dispatchEvent(new Event('input',{bubbles:true}));input.dispatchEvent(new Event('change',{bubbles:true}));"
                        + "return {ok:!!(input.files&&input.files.length),files:input.files?input.files.length:0,"
                        + "name:input.files&&input.files[0]?input.files[0].name:'',accept:input.accept||'',mime:mime};"
                        + "}catch(e){return {ok:false,reason:'file_assignment_failed',detail:String(e)}}"
                        + "})().then(r=>window.ASTRAChatUpload.onResult(JSON.stringify(r)))"
                        + ".catch(e=>window.ASTRAChatUpload.onResult(JSON.stringify({ok:false,reason:String(e)})));";
                progress("Передаю изображение непосредственно в поле загрузки Alice…");
                webView.evaluateJavascript(js, null);
                Log.i(TAG, "Direct chat-to-Alice file injection started; bytes=" + uploadByteCount + " mime=" + contentType);
            });
        });
    }

    private final class AliceChatUploadBridge {
        private final String base64;
        private final String mime;
        AliceChatUploadBridge(String base64, String mime) { this.base64 = base64; this.mime = mime; }
        @JavascriptInterface public String getBase64() { return base64; }
        @JavascriptInterface public String getMime() { return mime; }
        @JavascriptInterface public void onResult(String raw) {
            main.post(() -> {
                if (webView != null) webView.removeJavascriptInterface("ASTRAChatUpload");
                Log.i(TAG, "Direct Alice file injection result: " + raw);
                try {
                    JSONObject result = new JSONObject(raw);
                    if (result.optBoolean("ok") && result.optInt("files", 0) > 0) {
                        queuedAutomationImage = null;
                        progress("Фото установлено в поле Alice. Проверяю появление предпросмотра…");
                        main.postDelayed(() -> verifyImageAndContinue(), 1800L);
                    } else {
                        progress("Alice не приняла файл напрямую: " + result.optString("reason", "unknown") +
                                ". Фото осталось в ASTRA; генерацию не запускаю.");
                        queuedAutomationImage = null;
                        queuedAutomationPrompt = null;
                        automationUploadStarted = false;
                    }
                } catch (Exception e) {
                    progress("Не удалось проверить передачу файла Alice. Генерацию не запускаю.");
                    queuedAutomationImage = null;
                    queuedAutomationPrompt = null;
                    automationUploadStarted = false;
                }
            });
        }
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
