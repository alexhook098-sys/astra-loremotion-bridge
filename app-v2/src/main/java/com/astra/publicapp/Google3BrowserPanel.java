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
            @Override public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                status.setText("Google 3: страница загружена · русский интерфейс");
                report("Страница Google 3 загружена");
                // Keep the page visible after load so the user can finish Google sign-in and project setup.
                // Background hiding is only applied when an actual generation task is submitted.
                main.postDelayed(Google3BrowserPanel.this::installImageDiagnostics, 900L);
                if (!pendingPrompt.isEmpty()) main.postDelayed(Google3BrowserPanel.this::trySubmit, 1200L);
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
        onHostResume();
        pendingPrompt = prompt.trim();
        autoOpenStarted = false;
        autoOpenAttempts = 0;
        attempts = 0;
        promptEntered = false;
        if (pageLoaded) main.postDelayed(this::trySubmit, 500L);
    }

    private void trySubmit() {
        if (webView == null || pendingPrompt == null || pendingPrompt.isEmpty()) return;
        if (++attempts > 45) {
            report("Не удалось найти поле промпта или кнопку генерации");
            return;
        }
        String p = org.json.JSONObject.quote(pendingPrompt);
        String js;
        if (promptEntered) {
            js = "(function(){try{const roots=[],seen=new Set();function walk(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)walk(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)walk(f.contentDocument);}catch(e){}});}catch(e){}}walk(document);const count=roots.reduce((n,r)=>{try{return n+r.querySelectorAll('flow-grid-tile-container flow-image-tile,flow-image-tile').length;}catch(e){return n;}},0);window.__astraG3BaselineCards=count;const visible=e=>{const b=e.getBoundingClientRect(),s=e.ownerDocument.defaultView.getComputedStyle(e);return b.width>0&&b.height>0&&s.display!=='none'&&s.visibility!=='hidden'&&Number(s.opacity||1)>0;};const editors=roots.flatMap(r=>{try{return Array.from(r.querySelectorAll('[role=textbox],.ProseMirror[contenteditable=true]'));}catch(e){return [];}});const editor=editors.find(e=>visible(e)&&((e.getAttribute('aria-label')||'')==='Что вы хотите создать?'||e.matches('.ProseMirror[contenteditable=true]')));if(!editor)return 'WAIT_EDITOR';let scope=editor;for(let i=0;i<7&&scope;i++,scope=scope.parentElement){const bs=Array.from(scope.querySelectorAll('button,[role=button]')).filter(b=>visible(b)&&!b.disabled&&b.getAttribute('aria-disabled')!=='true');const scored=bs.map(b=>{const label=((b.getAttribute('aria-label')||'')+' '+(b.getAttribute('title')||'')+' '+(b.innerText||'')+' '+(b.getAttribute('data-testid')||'')).toLowerCase();let score=0;if(/send|submit|создать|сгенер|отправ|generate/.test(label))score+=20;if(/arrow|send|submit|create|generate/.test(label))score+=8;if(b.querySelector('svg'))score+=3;const r=b.getBoundingClientRect(),er=editor.getBoundingClientRect();if(r.left>=er.left&&r.top>=er.top-24)score+=2;return {b,score};}).sort((a,b)=>b.score-a.score);if(scored.length){const best=scored[0];if(best.score>=3){best.b.click();return 'GENERATE_CLICKED:arrow-or-submit:baseline='+count+':score='+best.score;}}}const er=editor.getBoundingClientRect();const candidates=roots.flatMap(r=>{try{return Array.from(r.querySelectorAll('button,[role=button],[tabindex]'));}catch(e){return [];}}).filter(b=>visible(b)&&!b.disabled&&b.getAttribute('aria-disabled')!=='true').map(b=>{const r=b.getBoundingClientRect(),s=b.ownerDocument.defaultView.getComputedStyle(b),label=((b.getAttribute('aria-label')||'')+' '+(b.getAttribute('title')||'')+' '+(b.innerText||'')).toLowerCase(),cx=r.left+r.width/2,cy=r.top+r.height/2;let score=0;if(/send|submit|отправ|создать|generate|arrow/.test(label))score+=30;if(b.querySelector('svg'))score+=5;if(r.width>=34&&r.width<=90&&r.height>=34&&r.height<=90)score+=8;if(cx>er.left+er.width*.65)score+=8;if(cy>=er.top-12&&cy<er.bottom+110)score+=10;return {b,r,cx,cy,score};}).sort((a,b)=>b.score-a.score);const c=candidates[0];if(c&&c.score>=18){const doc=c.b.ownerDocument,hit=doc.elementFromPoint(c.cx,c.cy)||c.b;try{['pointerdown','mousedown','pointerup','mouseup','click'].forEach(type=>{const C=type.startsWith('pointer')&&typeof PointerEvent!=='undefined'?PointerEvent:MouseEvent;hit.dispatchEvent(new C(type,{bubbles:true,cancelable:true,view:doc.defaultView,clientX:c.cx,clientY:c.cy,button:0,buttons:type.endsWith('down')?1:0,pointerId:1,pointerType:'mouse'}));});}catch(e){}try{c.b.click();}catch(e){}return 'GENERATE_CLICKED:COORDINATE_FALLBACK:x='+Math.round(c.cx)+':y='+Math.round(c.cy)+':score='+c.score+':baseline='+count;}return 'WAIT_SEND_BUTTON';}catch(e){return 'ERR:'+e;}})()";
        } else {
            js = "(function(p){try{const e=Array.from(document.querySelectorAll('[role=textbox]')).find(x=>x.getAttribute('aria-label')==='Что вы хотите создать?')||document.querySelector('.ProseMirror[contenteditable=true]');if(!e)return 'WAIT';e.focus();e.innerText=p;e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));e.dispatchEvent(new Event('change',{bubbles:true}));return 'FIELD_SET';}catch(e){return 'ERR:'+e;}})(" + p + ")";
        }
        webView.evaluateJavascript(js, value -> {
            String v = value == null ? "" : value;
            if (v.contains("FIELD_SET")) {
                promptEntered = true;
                report("Промпт введён · запускаю генерацию");
                main.postDelayed(this::trySubmit, 700L);
            } else if (v.contains("GENERATE_CLICKED")) {
                pendingPrompt = "";
                report("Запрос отправлен в Google 3 · ожидаю новую карточку изображения");
                main.postDelayed(Google3BrowserPanel.this::tryOpenLatestImage, 2500L);
            } else {
                main.postDelayed(this::trySubmit, 1000L);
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
            + "const baseline=Number(window.__astraG3BaselineCards||0);if(cards.length<=baseline)return 'NO_NEW_IMAGE_CARD:'+cards.length+':'+baseline;"
+"cards.sort((a,b)=>{const x=a.getBoundingClientRect(),y=b.getBoundingClientRect();return y.top-x.top;});"
            + "const t=cards[0],target=t.closest('button,[role=button]')||t;window.__astraG3CardPending=true;"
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
