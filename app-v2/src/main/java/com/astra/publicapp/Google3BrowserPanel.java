package com.astra.publicapp;

import android.app.Activity;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.view.InputDevice;
import android.os.SystemClock;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Isolated Google 3 Nano Banana session. Prompt submission is kept separate
 * from Google 1 and Google 2; image acquisition is intentionally implemented
 * by the dedicated image bridge, not by the video downloader.
 */
public final class Google3BrowserPanel extends LinearLayout implements SiteAdapter {
    private final Activity host;
    private final GeneratorResultListener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView webView;
    private TextView status;
    private String pendingPrompt;
    private boolean pageLoaded;
    private int attempts;
    private boolean promptEntered;
    private boolean pageLoadHandled;
    private boolean submitRequested;
    private boolean submitCheckInFlight;
    private boolean generationClicked;
    private final ImageDiagnostics imageDiagnostics = new ImageDiagnostics();
    private final ImageDownloadBridge imageDownloadBridge = new ImageDownloadBridge();
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private boolean autoOpenStarted;
    private int autoOpenAttempts;

    public Google3BrowserPanel(Activity host, String prompt, GeneratorResultListener listener) {
        super(host);
        this.host = host;
        this.listener = listener;
        pendingPrompt = prompt == null ? "" : prompt.trim();
        submitRequested = !pendingPrompt.isEmpty();
        setOrientation(VERTICAL);
        setBackgroundColor(android.graphics.Color.rgb(8, 11, 24));

        LinearLayout top = new LinearLayout(host);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        top.setPadding(18, 10, 18, 10);
        TextView heading = new TextView(host);
        heading.setText("GOOGLE 3 · NANO BANANA");
        heading.setTextColor(android.graphics.Color.WHITE);
        heading.setTextSize(14);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        top.addView(heading, new LayoutParams(0, -2, 1f));
        TextView back = new TextView(host);
        back.setText("←  В ЧАТ");
        back.setTextColor(android.graphics.Color.WHITE);
        back.setPadding(16, 12, 16, 12);
        back.setBackgroundColor(android.graphics.Color.rgb(83, 54, 130));
        back.setOnClickListener(v -> hideForBackground());
        top.addView(back);
        addView(top);

        status = new TextView(host);
        status.setText("Google 3: открываю отдельную сессию…");
        status.setTextColor(android.graphics.Color.WHITE);
        status.setPadding(20, 10, 20, 10);
        addView(status);

        webView = new WebView(host);
        addView(webView, new LayoutParams(-1, 0, 1f));
        try {
            SiteWebViewFactory.configureIsolated(webView, profile(), "astra_google_3");
        } catch (Exception e) {
            status.setText("Google 3: изолированный профиль не поддерживается этой версией Android System WebView");
            Log.e("ASTRA-GOOGLE3", "Could not configure isolated profile", e);
            return;
        }
        webView.addJavascriptInterface(imageDiagnostics, "ASTRAGoogle3Diag");
        webView.addJavascriptInterface(imageDownloadBridge, "ASTRAGoogle3Image");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    android.net.Uri u = request.getUrl();
                    String path = u.getPath() == null ? "" : u.getPath();
                    if (path.contains("/shared/image/") || "flow-content.google".equals(u.getHost())) {
                        Log.i("ASTRA-GOOGLE3-IMAGE-DIAG", "resource host=" + u.getHost() + " path=" + path);
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageLoadHandled = false;
                pageLoaded = false;
            }
            @Override public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                if (!pageLoadHandled) {
                    pageLoadHandled = true;
                    status.setText("Google 3: страница загружена · русский интерфейс");
                    report("Страница Google 3 загружена");
                    main.postDelayed(Google3BrowserPanel.this::installImageDiagnostics, 900L);
                }
                if (submitRequested && !pendingPrompt.isEmpty() && !generationClicked && !submitCheckInFlight) {
                    main.postDelayed(Google3BrowserPanel.this::trySubmit, 1200L);
                }
            }
        });
        webView.loadUrl(profile().startUrl);
    }

    @Override public SiteProfile profile() { return SiteProfile.google3(); }
    @Override public View panelView() { return this; }

    @Override public void showForLogin() {
        SitePanelVisibility.showForLogin(host, this);
        onHostResume();
    }

    @Override public void submitPrompt(String prompt) {
        if (prompt == null || prompt.trim().isEmpty() || webView == null) return;
        hideForBackground();
        prepareHiddenBackgroundSurface();
        onHostResume();
        if (submitRequested && !generationClicked) {
            report("Google 3: предыдущий запрос ещё выполняется · повторный запуск пропущен");
            return;
        }
        pendingPrompt = prompt.trim();
        submitRequested = true;
        submitCheckInFlight = false;
        generationClicked = false;
        autoOpenStarted = false;
        autoOpenAttempts = 0;
        attempts = 0;
        promptEntered = false;
        if (pageLoaded) main.postDelayed(this::trySubmit, 500L);
    }

    private void trySubmit() {
        if (webView == null || pendingPrompt == null || pendingPrompt.isEmpty()
                || !submitRequested || generationClicked || submitCheckInFlight) return;
        submitCheckInFlight = true;
        if (++attempts > 45) {
            submitCheckInFlight = false;
            submitRequested = false;
            report("Не удалось найти поле промпта или кнопку генерации · отправка остановлена");
            return;
        }
        String p = org.json.JSONObject.quote(pendingPrompt);
        String js;
        if (promptEntered) {
            // Follow the proven Google Flow 1/2 DOM-button activation path.
            // Only choose the enabled send control aligned to the lower-right of the composer.
            js = "(function(){try{const roots=[],seen=new Set();function walk(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)walk(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)walk(f.contentDocument);}catch(e){}});}catch(e){}}walk(document);const editors=roots.flatMap(r=>{try{return Array.from(r.querySelectorAll('[role=textbox],.ProseMirror[contenteditable=true]'));}catch(e){return [];}});const field=editors.find(e=>{const r=e.getBoundingClientRect();return r.width>0&&r.height>0;});if(!field)return 'WAIT_EDITOR';const fr=field.getBoundingClientRect();const candidates=[];for(const r of roots){try{for(const e of r.querySelectorAll('button,[role=button]')){const b=e.getBoundingClientRect(),t=((e.getAttribute('aria-label')||'')+' '+(e.getAttribute('title')||'')+' '+(e.innerText||'')).toLowerCase();if(b.width<24||b.height<24||b.width>100||b.height>100||e.disabled||e.getAttribute('aria-disabled')==='true')continue;if(b.left<fr.left||b.top<fr.top-20||b.top>fr.bottom+30||b.right<fr.right-12||b.bottom<fr.bottom-24)continue;const svg=!!e.querySelector('svg');const score=(b.right>=fr.right-10?8:0)+(b.bottom>=fr.bottom-30?4:0)+(svg?3:0)+(/send|отправ|созда|generate/i.test(t)?10:0);candidates.push({e,b,score});}}catch(e){}}if(!candidates.length)return 'WAIT_ARROW';candidates.sort((a,b)=>b.score-a.score);const c=candidates[0];if(!window.__astraG3BaselineReady)return 'BASELINE_MISSING';c.e.click();return 'NANO_CLICKED:'+JSON.stringify({score:c.score,baseline:window.__astraG3BaselineCards||0});}catch(e){return 'ERR:'+String(e);}})()";
        } else {
            js = "(function(p){try{const roots=[],seen=new Set();function walk(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)walk(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)walk(f.contentDocument);}catch(e){}});}catch(e){}}walk(document);const e=roots.flatMap(r=>{try{return Array.from(r.querySelectorAll('[role=textbox],.ProseMirror[contenteditable=true]'));}catch(x){return [];}}).find(x=>x.getAttribute('aria-label')==='Что вы хотите создать?'&&x.getBoundingClientRect().width>0&&x.getBoundingClientRect().height>0)||roots.flatMap(r=>{try{return Array.from(r.querySelectorAll('.ProseMirror[contenteditable=true]'));}catch(x){return [];}}).find(x=>{const b=x.getBoundingClientRect();return b.width>0&&b.height>0;});if(!e)return 'WAIT';const cards=[];roots.forEach(r=>{try{r.querySelectorAll('flow-grid-tile-container flow-image-tile,flow-image-tile').forEach(t=>{const b=t.getBoundingClientRect(),s=t.ownerDocument.defaultView.getComputedStyle(t);if(b.width>80&&b.height>100&&s.display!=='none'&&s.visibility!=='hidden'&&t.querySelector('img,[style*=background]'))cards.push(t);});}catch(x){}});window.__astraG3BaselineCards=cards.length;window.__astraG3BaselineCardNodes=new WeakSet(cards);window.__astraG3BaselineReady=true;e.focus();let inserted=false;try{const d=e.ownerDocument,sel=d.getSelection(),range=d.createRange();range.selectNodeContents(e);sel.removeAllRanges();sel.addRange(range);inserted=d.execCommand('insertText',false,p);}catch(x){}if(!inserted){const setter=Object.getOwnPropertyDescriptor(HTMLElement.prototype,'innerText')?.set;if(setter)setter.call(e,p);else e.innerText=p;e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));}e.dispatchEvent(new Event('change',{bubbles:true}));const actual=(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim();const expected=p.replace(/\\s+/g,' ').trim();if(actual!==expected)return 'FIELD_VERIFY_FAILED:'+JSON.stringify({actual:actual.slice(0,100),expected:expected.slice(0,100)});return 'FIELD_SET:BASELINE:'+cards.length;}catch(e){return 'ERR:'+e;}})(" + p + ")";
        }
        webView.evaluateJavascript(js, value -> {
            submitCheckInFlight = false;
            String v = value == null ? "" : value;
            // evaluateJavascript returns a JSON-encoded JS string. Decode that
            // outer string before parsing the embedded NANO_TOUCH JSON payload.
            try {
                v = new org.json.JSONArray("[" + v + "]").getString(0);
            } catch (Exception decodeError) {
                Log.e("ASTRA-GOOGLE3", "Could not decode WebView callback: " + v, decodeError);
                report("Не удалось разобрать ответ скрытой вкладки");
                return;
            }
            if (v.contains("FIELD_SET")) {
                promptEntered = true;
                report("Промпт введён · запускаю генерацию");
                main.postDelayed(this::trySubmit, 700L);
            } else if (v.contains("NANO_CLICKED:")) {
                generationClicked = true;
                submitRequested = false;
                pendingPrompt = "";
                report("Кнопка Nano Banana нажата · жду подтверждения запуска генерации");
                Log.i("ASTRA-GOOGLE3", "Nano Banana DOM click dispatched; waiting for a new result tile");
                main.postDelayed(Google3BrowserPanel.this::tryOpenLatestImage, 2500L);
            } else if (v.contains("NANO_TOUCH:")) {
                report("Получен устаревший ответ координатного касания · повторяю поиск кнопки");
                main.postDelayed(this::trySubmit, 500L);
            } else {
                if (submitRequested && !generationClicked) main.postDelayed(this::trySubmit, 1000L);
            }
        });
    }

    /** Locate the newest image tile, open it, then extract the full-size image URL from the viewer. */
    private void tryOpenLatestImage() {
        if (webView == null || autoOpenStarted) return;
        if (++autoOpenAttempts > 40) { report("Не удалось найти новую карточку изображения"); return; }
        String js = "(function(){try{if(!location.href.includes('/project/'))return 'NOT_PROJECT';"
            + "if(window.__astraG3CardPending)return 'PENDING';"
            + "const roots=[],seen=new Set();function walk(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);"
            + "try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)walk(n.shadowRoot);});"
            + "r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)walk(f.contentDocument);}catch(e){}});}catch(e){}}walk(document);"
            + "const cards=[];roots.forEach(r=>{try{r.querySelectorAll('flow-grid-tile-container flow-image-tile,flow-image-tile').forEach(t=>{"
            + "const b=t.getBoundingClientRect(),s=t.ownerDocument.defaultView.getComputedStyle(t);if(b.width>80&&b.height>100&&s.display!=='none'&&s.visibility!=='hidden'"
            + "&&t.querySelector('img,[style*=background]'))cards.push(t);});}catch(e){}});"
            + "if(!window.__astraG3BaselineReady)return 'BASELINE_NOT_READY';const baseline=Number(window.__astraG3BaselineCards);if(!Number.isFinite(baseline))return 'BASELINE_INVALID';"
            + "if(cards.length<=baseline)return 'NO_NEW_IMAGE_CARD:'+cards.length+':'+baseline;"
            + "const fresh=cards.filter(t=>!window.__astraG3BaselineCardNodes||!window.__astraG3BaselineCardNodes.has(t));if(!fresh.length)return 'NO_NEW_IMAGE_CARD:'+cards.length+':'+baseline;const ready=fresh.filter(t=>{if(t.querySelector('[aria-busy=true],[role=progressbar],mat-progress-spinner,progress')||/generating|созда(е|ё)тся|обработка|processing/i.test(t.innerText||''))return false;const im=t.querySelector('img');return !im||(im.complete&&im.naturalWidth>64&&im.naturalHeight>64);});"
            + "if(!ready.length)return 'NEW_CARD_STILL_GENERATING:'+fresh.length;"
            + "const t=ready[0],target=t.closest('button,[role=button]')||t;window.__astraG3CardPending=true;"
            + "setTimeout(()=>window.__astraG3CardPending=false,5000);try{target.click();}catch(e){}if(!target.matches('button,[role=button]'))try{t.click();}catch(e){}"
            + "return 'OPENED:'+cards.length;}catch(e){return 'ERR:'+String(e);}})()";
        webView.evaluateJavascript(js, value -> {
            String v=value==null?"":value;
            Log.i("ASTRA-GOOGLE3-AUTOOPEN","attempt="+autoOpenAttempts+" "+v);
            if(v.contains("OPENED")) {
                autoOpenStarted=true;
                main.postDelayed(this::extractOpenedImage, 1300L);
            } else {
                main.postDelayed(this::tryOpenLatestImage, 1800L);
            }
        });
    }

    private void extractOpenedImage() {
        if(webView==null)return;
        String js="(function(){try{const imgs=Array.from(document.querySelectorAll('img')).filter(i=>{const b=i.getBoundingClientRect(),s=getComputedStyle(i);return b.width>180&&b.height>180&&s.display!=='none'&&s.visibility!=='hidden'&&i.complete;});"
            +"imgs.sort((a,b)=>(b.naturalWidth*b.naturalHeight)-(a.naturalWidth*a.naturalHeight));"
            +"const i=imgs[0];if(!i)return 'NO_VIEWER_IMAGE';const u=i.currentSrc||i.src||'';return u?'IMAGE_URL:'+u:'NO_SRC';"
            +"}catch(e){return 'ERR:'+String(e);}})()";
        webView.evaluateJavascript(js,value->{
            String v=value==null?"":value;
            if(v.startsWith("\"IMAGE_URL:")) {
                try {
                    String url=new org.json.JSONArray("["+v+"]").getString(0).substring("IMAGE_URL:".length());
                    imageDownloadBridge.download(url);
                } catch(Exception e){report("Не удалось разобрать ссылку изображения");}
            } else {
                report("Карточка открыта, но оригинал пока не найден · "+v);
            }
        });
    }

    private final class ImageDownloadBridge {
        @JavascriptInterface public void download(String rawUrl) {
            if(rawUrl==null||rawUrl.length()>8192)return;
            Uri parsed=Uri.parse(rawUrl);
            if(!"https".equalsIgnoreCase(parsed.getScheme())||parsed.getHost()==null
                    ||(!"flow-content.google".equalsIgnoreCase(parsed.getHost())
                    &&!"flow.google.com".equalsIgnoreCase(parsed.getHost()))) {
                Log.w("ASTRA-GOOGLE3-IMAGE","Rejected non-Flow image URL");
                return;
            }
            imageExecutor.execute(()->downloadImage(rawUrl));
        }
    }

    private void downloadImage(String imageUrl) {
        Uri target=null; boolean published=false; HttpURLConnection connection=null;
        try {
            connection=(HttpURLConnection)new URL(imageUrl).openConnection();
            connection.setConnectTimeout(20000); connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept","image/avif,image/webp,image/png,image/jpeg,*/*");
            connection.setRequestProperty("Referer","https://flow.google.com/");
            String cookie=androidx.webkit.WebViewCompat.getProfile(webView).getCookieManager().getCookie(imageUrl);
            if(cookie!=null&&!cookie.isEmpty())connection.setRequestProperty("Cookie",cookie);
            int code=connection.getResponseCode();
            if(code!=200)throw new java.io.IOException("HTTP "+code);
            String mime=connection.getContentType(); mime=mime==null?"":mime.split(";")[0].trim().toLowerCase(Locale.ROOT);
            if(!mime.equals("image/png")&&!mime.equals("image/jpeg")&&!mime.equals("image/webp"))
                throw new java.io.IOException("Неожиданный MIME: "+mime);
            long expected=connection.getContentLengthLong();
            if(expected>40L*1024L*1024L)throw new java.io.IOException("Изображение больше 40 МБ");
            String ext=mime.equals("image/png")?".png":mime.equals("image/webp")?".webp":".jpg";
            ContentValues values=new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME,"ASTRA_Google3_"+System.currentTimeMillis()+ext);
            values.put(MediaStore.Images.Media.MIME_TYPE,mime);
            if(Build.VERSION.SDK_INT>=29){values.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/ASTRA/Google3");values.put(MediaStore.Images.Media.IS_PENDING,1);}
            target=host.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
            if(target==null)throw new java.io.IOException("MediaStore insert failed");
            long total=0;
            try(InputStream in=connection.getInputStream();OutputStream out=host.getContentResolver().openOutputStream(target,"w")){
                if(out==null)throw new java.io.IOException("Output stream unavailable");
                byte[] buffer=new byte[32768];int n;
                while((n=in.read(buffer))!=-1){total+=n;if(total>40L*1024L*1024L)throw new java.io.IOException("Image exceeds 40 MB");out.write(buffer,0,n);}
                out.flush();
            }
            if(total==0)throw new java.io.IOException("Empty image");
            if(Build.VERSION.SDK_INT>=29){ContentValues ready=new ContentValues();ready.put(MediaStore.Images.Media.IS_PENDING,0);host.getContentResolver().update(target,ready,null,null);}
            published=true; Uri saved=target;
            main.post(()->{report("Изображение сохранено · передаю в чат");if(listener!=null)listener.onGoogle3ImageReady(saved);});
        } catch(Exception e) {
            Log.e("ASTRA-GOOGLE3-IMAGE","Image download failed",e);
            report("Не удалось скачать оригинал: "+e.getMessage());
        } finally {
            if(connection!=null)connection.disconnect();
            if(!published&&target!=null)try{host.getContentResolver().delete(target,null,null);}catch(Exception ignored){}
        }
    }

    /** Observe only image-related Flow resources and shared-image references. No page images are downloaded here. */
    private void installImageDiagnostics() {
        if (webView == null) return;
        String js = "(function(){try{if(window.__astraG3ImageDiag)return 'already-installed';window.__astraG3ImageDiag=true;"
            + "const seen=new Set();function emit(o){try{window.ASTRAGoogle3Diag.report(JSON.stringify(o));}catch(e){}}"
            + "async function probe(u){try{const r=await fetch(u,{credentials:'include',redirect:'follow'});const type=r.headers.get('content-type')||'';const finalUrl=r.url||u;"
            + "if(type.toLowerCase().startsWith('image/')){emit({kind:'shared-image-response',url:finalUrl,status:r.status,mime:type});return;}"
            + "const body=await r.text();const doc=new DOMParser().parseFromString(body,'text/html');const og=doc.querySelector('meta[property=\"og:image\"],meta[name=\"twitter:image\"]');"
            + "emit({kind:'shared-image-response',url:finalUrl,status:r.status,mime:type,ogImage:og?og.content:'',title:doc.title||'',bodyLength:body.length});"
            + "}catch(e){emit({kind:'shared-image-probe-error',url:u,error:String(e).slice(0,180)});}}"
            + "function scan(){try{document.querySelectorAll('a[href],img[src],source[src]').forEach(e=>{"
            + "const u=e.href||e.currentSrc||e.src||'';if(!u||seen.has(u))return;"
            + "if(u.includes('/shared/image/')){seen.add(u);emit({kind:'shared-image-reference',url:u,tag:e.tagName});probe(u);}"
            + "else if(/^https:\\/\\//.test(u)&&(/flow-content\\.google/i.test(u)||/\\.(png|jpe?g|webp)(?:[?#]|$)/i.test(u))){"
            + "seen.add(u);emit({kind:'image-resource-reference',url:u,tag:e.tagName,mime:e.type||''});}"
            + "});}catch(e){}}"
            + "scan();new MutationObserver(scan).observe(document.documentElement,{subtree:true,childList:true,attributes:true,attributeFilter:['src','href']});"
            + "try{performance.getEntriesByType('resource').forEach(e=>{const u=e.name||'';if(u.includes('/shared/image/')||(/flow-content\\.google/i.test(u)&&/image|media/i.test(u))){if(!seen.has(u)){seen.add(u);emit({kind:'network-resource',url:u});}}});}catch(e){}"
            + "return 'image-diagnostics-installed';}catch(e){return 'diag-error:'+String(e);}})()";
        webView.evaluateJavascript(js, value -> Log.i("ASTRA-GOOGLE3-IMAGE-DIAG", "observer=" + value));
    }

    private final class ImageDiagnostics {
        @JavascriptInterface public void report(String json) {
            if (json == null || json.length() > 6000) return;
            try {
                org.json.JSONObject o = new org.json.JSONObject(json);
                String kind = o.optString("kind", "unknown");
                String raw = o.optString("url", "");
                android.net.Uri u = android.net.Uri.parse(raw);
                String safe = u.getScheme() + "://" + u.getHost() + (u.getPath() == null ? "" : u.getPath());
                Log.i("ASTRA-GOOGLE3-IMAGE-DIAG", "kind=" + kind + " url=" + safe
                        + " tag=" + o.optString("tag", "") + " mime=" + o.optString("mime", ""));
                if (kind.equals("shared-image-reference")) {
                    report("Обнаружена ссылка общего изображения Flow · проверяю структуру результата");
                } else if (kind.equals("image-resource-reference") || kind.equals("network-resource")) {
                    report("Обнаружен кандидат изображения Flow · проверяю источник");
                }
            } catch (Exception e) {
                Log.w("ASTRA-GOOGLE3-IMAGE-DIAG", "Invalid diagnostic event", e);
            }
        }
    }

    /**
     * Match Alice's proven hidden-touch surface: keep Chromium laid out and its
     * compositor alive, while the visible chat root stays above the worker host.
     * A fully transparent host can suppress compositor/touch behavior on some devices.
     */
    private void prepareHiddenBackgroundSurface() {
        View layer = getParent() instanceof View ? (View) getParent() : null;
        setVisibility(View.VISIBLE);
        if (layer != null) {
            layer.setVisibility(View.VISIBLE);
            layer.setAlpha(1f);
            layer.setClickable(false);
            layer.setFocusable(false);
            if (layer.getParent() instanceof ViewGroup && host instanceof MainActivity) {
                View chat = ((MainActivity) host).visibleRootView();
                if (chat != null) ((ViewGroup) layer.getParent()).bringChildToFront(chat);
            }
        }
        if (webView != null) {
            webView.setVisibility(View.VISIBLE);
            webView.setFocusable(true);
            webView.setFocusableInTouchMode(true);
            webView.onResume();
            webView.resumeTimers();
            webView.postInvalidateOnAnimation();
        }
        Log.i("ASTRA-GOOGLE3", "BACKGROUND_SURFACE attached="
                + (webView != null && webView.isAttachedToWindow())
                + " size=" + (webView == null ? "null" : webView.getWidth() + "x" + webView.getHeight())
                + " panel=" + getVisibility()
                + " hostAlpha=" + (layer == null ? -1f : layer.getAlpha()));
    }

    private void hideForBackground() {
        SitePanelVisibility.hideForBackgroundAutomation(host, this);
    }

    private void report(String message) {
        Log.i("ASTRA-GOOGLE3", message);
        main.post(() -> {
            if (status != null) status.setText("Google 3: " + message);
            if (listener != null) listener.onGoogle3Progress(message);
        });
    }

    @Override public void onHostResume() { if (webView != null) { webView.onResume(); webView.resumeTimers(); } }
    @Override public void onHostPause() { if (webView != null) webView.onPause(); }
    @Override public void dispose() {
        main.removeCallbacksAndMessages(null);
        if (webView != null) { webView.stopLoading(); webView.destroy(); webView = null; }
        imageExecutor.shutdownNow();
        setVisibility(GONE);
    }
}
