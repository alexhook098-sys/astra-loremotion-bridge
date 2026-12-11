package com.astra.publicapp;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.ContentValues;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.util.Base64;
import java.io.OutputStream;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashSet;
import java.util.Set;

/** Browser-first Leonardo video adapter. Site-specific selectors stay isolated here. */
public final class LeonardoVideoPanel extends LinearLayout implements SiteAdapter {
    private static final String TAG = "ASTRA-LEONARDO";
    private final Activity host;
    private final GeneratorResultListener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> seenVideoUrls = new HashSet<>();
    private WebView webView;
    private TextView status;
    private String pendingPrompt;
    private String submittedPrompt = "";
    private boolean resultCardOpened;
    private boolean pageLoaded;
    private boolean promptSubmitted;
    private int baselineVideoCount = -1;
    private int attempts;
    private final Set<Long> activeDownloads = new HashSet<>();

    private final Runnable observer = new Runnable() {
        @Override public void run() {
            if (webView == null || host.isFinishing() || host.isDestroyed()) return;
            webView.evaluateJavascript(scanScript(), value -> {
                if (value == null) return;
                try {
                    org.json.JSONObject data = new org.json.JSONObject(value);
                    String url = data.optString("videoUrl", "");
                    boolean cardFound = data.optBoolean("matchingCard", false);
                    if (cardFound && !resultCardOpened) {
                        setStatus("Leonardo · найдена карточка генерации, открываю результат");
                        webView.evaluateJavascript(openResultCardScript(), opened -> {
                            Log.i(TAG, "Open matching result card: " + opened);
                            boolean clicked = opened != null && opened.contains("CARD_CLICKED");
                            if (clicked) {
                                resultCardOpened = true;
                                setStatus("Leonardo · карточка открыта, ищу видеоплеер");
                            } else {
                                resultCardOpened = false;
                                Log.w(TAG, "Leonardo result card click did not succeed; will retry");
                            }
                            main.postDelayed(observer, clicked ? 1800L : 2200L);
                        });
                        return;
                    }
                    if (!url.isEmpty() && seenVideoUrls.add(url)) {
                        setStatus("Leonardo · найден видеорезультат");
                        if (url.startsWith("https://") || url.startsWith("http://")) enqueueDownload(url);
                        else if (url.startsWith("blob:")) {
                            setStatus("Leonardo · видео открыто, получен blob URL");
                            progress("Карточка найдена и видео открыто. Нужен отдельный перехват blob-файла.");
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Could not parse video observer result: " + value, e);
                }
            });
            main.postDelayed(this, 3500L);
        }
    };

    public LeonardoVideoPanel(Activity host, String initialPrompt, GeneratorResultListener listener) {
        super(host);
        this.host = host;
        this.listener = listener;
        this.pendingPrompt = initialPrompt == null ? "" : initialPrompt.trim();
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF080B18);
        LinearLayout bar = new LinearLayout(host);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(host);
        back.setText("‹ ASTRA");
        back.setOnClickListener(v -> SitePanelVisibility.hideForChat(host, this));
        bar.addView(back, new LayoutParams(-2, -2));
        status = new TextView(host);
        status.setTextColor(0xFFFFFFFF);
        status.setText("LEONARDO · открываю видеогенератор");
        status.setPadding(12, 0, 8, 0);
        bar.addView(status, new LayoutParams(0, -2, 1));
        addView(bar, new LayoutParams(-1, -2));

        webView = new WebView(host);
        SiteWebViewFactory.configure(webView, profile());
        webView.getSettings().setMediaPlaybackRequiresUserGesture(false);
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new BlobBridge(), "ASTRALeonardoBridge");
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                setStatus("Leonardo · страница готова · войди в аккаунт, если требуется");
                baselineVideoCount = -1;
                main.removeCallbacks(observer);
                main.post(observer);
                if (!pendingPrompt.isEmpty() && !promptSubmitted) main.postDelayed(LeonardoVideoPanel.this::attemptPrompt, 900L);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }
        });
        webView.setDownloadListener((url, userAgent, disposition, mime, length) -> {
            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) enqueueDownload(url);
        });
        addView(webView, new LayoutParams(-1, 0, 1f));
        webView.loadUrl(profile().startUrl);
    }

    @Override public SiteProfile profile() { return SiteProfile.leonardo(); }
    @Override public View panelView() { return this; }
    @Override public void showForLogin() {
        SitePanelVisibility.showForLogin(host, this);
        onHostResume();
    }
    @Override public void submitPrompt(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) return;
        pendingPrompt = prompt.trim();
        promptSubmitted = false;
        resultCardOpened = false;
        submittedPrompt = pendingPrompt;
        attempts = 0;
        baselineVideoCount = -1;
        if (pageLoaded) main.postDelayed(this::attemptPrompt, 250L);
    }
    private void attemptPrompt() {
        if (webView == null || !pageLoaded || promptSubmitted || pendingPrompt.isEmpty() || attempts++ >= 12) return;
        webView.evaluateJavascript(buildPromptScript(pendingPrompt), value -> {
            String result = value == null ? "" : value;
            Log.i(TAG, "Prompt injection: " + result);
            if (result.contains("FIELD_SET")) {
                main.postDelayed(() -> webView.evaluateJavascript(generateScript(), clicked -> {
                    Log.i(TAG, "Generate action: " + clicked);
                    if (clicked != null && clicked.contains("CLICKED")) {
                        promptSubmitted = true;
                        submittedPrompt = pendingPrompt;
                        pendingPrompt = "";
                        progress("Промпт отправлен. Ожидаю новую карточку видео.");
                        setStatus("Leonardo · генерация запущена · жду новое видео");
                    } else {
                        main.postDelayed(this::attemptGenerateOnly, 1200L);
                    }
                }), 700L);
            } else main.postDelayed(this::attemptPrompt, 1200L);
        });
    }
    private void attemptGenerateOnly() {
        if (webView == null || promptSubmitted) return;
        webView.evaluateJavascript(generateScript(), result -> {
            if (result != null && result.contains("CLICKED")) {
                promptSubmitted = true; submittedPrompt = pendingPrompt; pendingPrompt = "";
                progress("Промпт отправлен. Ожидаю новую карточку видео.");
            } else main.postDelayed(this::attemptPrompt, 1800L);
        });
    }
    private String buildPromptScript(String prompt) {
        return "(function(p){try{const es=Array.from(document.querySelectorAll('textarea,input:not([type=hidden]),[contenteditable=true],[role=textbox]'));"
            + "const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden'&&!e.disabled&&!e.readOnly;};"
            + "const fields=es.filter(visible);fields.sort((a,b)=>{const score=e=>{const t=((e.placeholder||'')+' '+(e.getAttribute('aria-label')||'')).toLowerCase();return (/prompt|describe|type a prompt/.test(t)?1000:0)+(e.tagName==='TEXTAREA'?100:0)+(e.isContentEditable?50:0);};return score(b)-score(a);});"
            + "const e=fields[0];if(!e)return 'FIELD_NOT_FOUND';e.focus();if(e.isContentEditable){e.textContent=p;e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));}"
            + "else{const proto=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype,d=Object.getOwnPropertyDescriptor(proto,'value');if(d&&d.set)d.set.call(e,p);else e.value=p;e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));e.dispatchEvent(new Event('change',{bubbles:true}));}"
            + "return 'FIELD_SET';}catch(x){return 'FIELD_ERROR:'+x.message;}})(" + org.json.JSONObject.quote(prompt) + ");";
    }
    private String generateScript() {
        return "(function(){try{const bs=Array.from(document.querySelectorAll('button,[role=button]'));"
            + "const vis=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden';};"
            + "const label=e=>((e.innerText||e.textContent||'')+' '+(e.getAttribute('aria-label')||'')).replace(/\\s+/g,' ').trim();"
            + "const b=bs.filter(vis).find(e=>/generate|создать|генерировать/i.test(label(e)));"
            + "if(!b)return 'BUTTON_NOT_FOUND';if(b.disabled||b.getAttribute('aria-disabled')==='true')return 'BUTTON_DISABLED';b.click();return 'CLICKED';"
            + "}catch(x){return 'CLICK_ERROR:'+x.message;}})();";
    }
    private String scanScript() {
        return "(function(p,opened){try{const norm=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();const key=norm(p).slice(0,Math.min(22,norm(p).length));"
            + "const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>120&&r.height>80&&s.display!=='none'&&s.visibility!=='hidden'&&s.opacity!=='0';};"
            + "const imgs=Array.from(document.querySelectorAll('img')).filter(visible);"
            + "const nodes=Array.from(document.querySelectorAll('div,article,section,button,[role=button]'));"
            + "const matches=nodes.filter(e=>{const t=norm(e.innerText||e.textContent);return key.length>8&&t.includes(key)&&e.querySelector('img,video,canvas');});"
            + "matches.sort((a,b)=>(a.innerText||'').length-(b.innerText||'').length);"
            + "const promptCard=matches[0]||null;const fallback=imgs.length?imgs[imgs.length-1]:null;"
            + "if(!opened)return JSON.stringify({matchingCard:!!(promptCard||fallback),matchType:promptCard?'prompt':'latest-image',imageCount:imgs.length,videoUrl:''});"
            + "const vs=Array.from(document.querySelectorAll('video')).filter(visible);"
            + "vs.sort((a,b)=>{const ar=a.getBoundingClientRect(),br=b.getBoundingClientRect();return (br.width*br.height)-(ar.width*ar.height);});"
            + "const v=vs[0]||null;const url=v?(v.currentSrc||v.src||((v.querySelector('source')||{}).src)||''):'';"
            + "if(v&&url&&!window.__astraLeonardoBlobCapture){window.__astraLeonardoBlobCapture=true;const sendBlob=b=>{if(!b||b.size<1024)throw new Error('empty video blob');const fr=new FileReader();fr.onload=()=>{const x=String(fr.result||'').split(',')[1]||'';if(x)window.ASTRALeonardoBridge.saveVideo(x);};fr.readAsDataURL(b);};"
            + "if(url.startsWith('blob:'))fetch(url).then(r=>r.blob()).then(sendBlob).catch(e=>{window.__astraLeonardoBlobCapture=false;console.error('ASTRA blob capture',e);});"
            + "else if(/^https?:/.test(url))fetch(url,{credentials:'include'}).then(r=>{if(!r.ok)throw new Error('HTTP '+r.status);return r.blob();}).then(sendBlob).catch(e=>{window.__astraLeonardoBlobCapture=false;console.error('ASTRA video fetch',e);});}"
            + "return JSON.stringify({matchingCard:!!(promptCard||fallback),videoUrl:url,videoCount:vs.length,imageCount:imgs.length,ready:v?v.readyState:0,duration:v?v.duration:0});"
            + "}catch(e){return JSON.stringify({matchingCard:false,videoUrl:'',error:String(e)});}})(" + org.json.JSONObject.quote(submittedPrompt) + "," + (resultCardOpened ? "true" : "false") + ");";
    }
    private String openResultCardScript() {
        return "(function(p){try{const n=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();const k=n(p).slice(0,Math.min(22,n(p).length));"
            + "const vis=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>120&&r.height>80&&s.display!=='none'&&s.visibility!=='hidden'&&s.opacity!=='0';};"
            + "const nodes=Array.from(document.querySelectorAll('div,article,section,button,[role=button]'));"
            + "const a=nodes.filter(e=>{const t=n(e.innerText||e.textContent);return k.length>8&&t.includes(k)&&e.querySelector('img,video,canvas');});"
            + "a.sort((x,y)=>(x.innerText||'').length-(y.innerText||'').length);let c=a[0]||null;"
            + "if(!c){const imgs=Array.from(document.querySelectorAll('img')).filter(vis);const img=imgs.length?imgs[imgs.length-1]:null;if(img)c=img;}"
            + "if(!c)return 'CARD_NOT_FOUND';const target=c.tagName==='IMG'?c:(c.querySelector('video,img,canvas')||c);"
            + "const r=target.getBoundingClientRect();if(r.width<80||r.height<60)return 'CARD_TARGET_NOT_VISIBLE';"
            + "target.scrollIntoView({block:'center',behavior:'instant'});target.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));"
            + "return 'CARD_CLICKED';}catch(e){return 'OPEN_ERROR:'+e.message;}})(" + org.json.JSONObject.quote(submittedPrompt) + ");";
    }
    private void enqueueDownload(String url) {
        try {
            DownloadManager dm = (DownloadManager) host.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) return;
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) request.addRequestHeader("Cookie", cookie);
            request.setTitle("Leonardo AI video");
            request.setDescription("Загрузка видео в ASTRA");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "ASTRA/Leonardo/leonardo_" + System.currentTimeMillis() + ".mp4");
            long downloadId = dm.enqueue(request);
            activeDownloads.add(downloadId);
            progress("Ссылка на новое видео передана системному загрузчику Android.");
            setStatus("Leonardo · загружаю MP4");
            pollDownload(downloadId, 0);
        } catch (Exception e) {
            Log.e(TAG, "Could not enqueue Leonardo video download", e);
            progress("Не удалось начать загрузку: " + e.getMessage());
        }
    }
    private void pollDownload(long downloadId, int attempt) {
        if (attempt > 180 || !activeDownloads.contains(downloadId)) {
            activeDownloads.remove(downloadId);
            return;
        }
        DownloadManager dm = (DownloadManager) host.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) { activeDownloads.remove(downloadId); return; }
        DownloadManager.Query query = new DownloadManager.Query().setFilterById(downloadId);
        try (android.database.Cursor cursor = dm.query(query)) {
            if (cursor != null && cursor.moveToFirst()) {
                int statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                int status = statusIndex >= 0 ? cursor.getInt(statusIndex) : -1;
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    Uri downloaded = dm.getUriForDownloadedFile(downloadId);
                    activeDownloads.remove(downloadId);
                    if (downloaded != null && listener != null) {
                        progress("MP4 загружен; передаю результат в чат ASTRA.");
                        listener.onLeonardoVideoReady(downloaded);
                    } else progress("Загрузка завершилась, но Android не вернул URI файла.");
                    return;
                }
                if (status == DownloadManager.STATUS_FAILED) {
                    int reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
                    int reason = reasonIndex >= 0 ? cursor.getInt(reasonIndex) : -1;
                    activeDownloads.remove(downloadId);
                    progress("Ошибка загрузки MP4 (код " + reason + ").");
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Download polling failed", e);
        }
        main.postDelayed(() -> pollDownload(downloadId, attempt + 1), 1000L);
    }

    private final class BlobBridge {
        @JavascriptInterface public void saveVideo(String base64) {
            if (base64 == null || base64.isEmpty()) return;
            new Thread(() -> {
                try {
                    byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                    if (bytes.length < 1024) throw new IllegalStateException("Видео слишком маленькое");
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Video.Media.DISPLAY_NAME, "ASTRA_Leonardo_" + System.currentTimeMillis() + ".mp4");
                    values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    if (android.os.Build.VERSION.SDK_INT >= 29)
                        values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ASTRA/Leonardo");
                    Uri uri = host.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) throw new IllegalStateException("Не удалось создать файл видео");
                    try (OutputStream out = host.getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new IllegalStateException("Не удалось открыть файл");
                        out.write(bytes); out.flush();
                    }
                    main.post(() -> {
                        progress("MP4 извлечён из WebView и сохранён.");
                        if (listener != null) listener.onLeonardoVideoReady(uri);
                    });
                } catch (Exception e) {
                    Log.e(TAG, "Blob video extraction failed", e);
                    main.post(() -> progress("Не удалось извлечь MP4 из WebView: " + e.getMessage()));
                }
            }, "astra-leonardo-blob").start();
        }
    }

    private void progress(String message) {
        if (listener != null) listener.onLeonardoProgress(message);
    }
    private void setStatus(String message) {
        if (status != null) status.setText(message);
    }
    @Override public void onHostResume() {
        if (webView != null) { webView.onResume(); webView.resumeTimers(); }
        if (pageLoaded) { main.removeCallbacks(observer); main.post(observer); }
    }
    @Override public void onHostPause() {
        if (webView != null) webView.onPause();
        main.removeCallbacks(observer);
        SiteWebViewFactory.flushSession();
    }
    @Override public void dispose() {
        main.removeCallbacks(observer);
        if (webView != null) { webView.stopLoading(); webView.destroy(); webView = null; }
    }
}
