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
    private boolean promptInjected;
    private int automationAttempts;
    private boolean backgroundRequested=true;
    private boolean autoOpenCompleted=false;
    private long generationStartedAt=0L;
    private int baselineFlowTileCount=-1;
    private String generationState="idle";
    private String generationEvidence="";
    private int generationObserverPolls=0;
    private int diagPollCount=0;
    private long lastDiagAt=0L;
    private String lastPageDiag="";
    private String lastLifecycleEvent="created";
    private final Runnable diagPoll=new Runnable(){public void run(){
        if(webView==null||host.isFinishing()||host.isDestroyed())return;
        String js="(function(){const d=document,t=(d.body&&d.body.innerText)||'';return {visibility:d.visibilityState,hidden:d.hidden,ready:d.readyState,title:d.title,tail:t.slice(-900)};})()";
        webView.evaluateJavascript(js,value->{
            if(value!=null){lastPageDiag=value;lastDiagAt=SystemClock.elapsedRealtime();diagPollCount++;Log.i("ASTRA-GOOGLE3-DIAG","poll="+diagPollCount+" lifecycle="+lastLifecycleEvent+" page="+value);}
            if(webView!=null&&!host.isFinishing()&&!host.isDestroyed())main.postDelayed(this,5000L);
        });
    }};

    private final Runnable generationObserver = new Runnable(){ public void run(){
        if(webView==null||host.isFinishing()||host.isDestroyed()||generationStartedAt==0L)return;
        String js="(function(){try{const roots=[],seen=new Set();function walk(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)walk(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)walk(f.contentDocument);}catch(e){}});}catch(e){}}walk(document);const nodes=[];roots.forEach(r=>{try{r.querySelectorAll('flow-grid-tile-container flow-image-tile,flow-image-tile').forEach(t=>nodes.push(t));}catch(e){}});const sig=t=>{const i=t.querySelector('img');return (i?(i.currentSrc||i.src||''):'')+'|'+(t.getAttribute('data-state')||'')+'|'+((t.innerText||'').trim().slice(0,120));};let fresh=0,busy=0,stable=0;const changed=[];window.__astraG3StableCandidates=window.__astraG3StableCandidates||new Map();nodes.forEach(t=>{const now=sig(t),base=window.__astraG3BaselineSignatures&&window.__astraG3BaselineSignatures.get(t),isFresh=!window.__astraG3BaselineCardNodes||!window.__astraG3BaselineCardNodes.has(t)||base!==now;if(isFresh){fresh++;changed.push(t);const old=window.__astraG3StableCandidates.get(t);const count=old&&old.sig===now?old.count+1:1;window.__astraG3StableCandidates.set(t,{sig:now,count:count});if(count>=2)stable++;}else window.__astraG3StableCandidates.delete(t);if(t.querySelector('[aria-busy=true],[role=progressbar],mat-progress-spinner,progress')||/generating|созда(е|ё)тся|обработка|processing/i.test(t.innerText||''))busy++;});window.__astraG3ChangedCards=changed;return {cards:nodes.length,fresh:fresh,busy:busy,stable:stable};}catch(e){return {error:String(e)};}})()";
        webView.evaluateJavascript(js,v->{
            generationObserverPolls++;generationEvidence=v==null?"":v;
            try{org.json.JSONObject o=new org.json.JSONObject(generationEvidence);int busy=o.optInt("busy",0),stable=o.optInt("stable",0);
                if(busy>0)generationState="running";
                else if(stable>0&&!autoOpenStarted){generationState="new_image_stable";main.post(Google3BrowserPanel.this::tryOpenLatestImage);}
                else generationState="waiting_for_confirmed_result";
            }catch(Exception e){Log.w("ASTRA-GOOGLE3-OBSERVER","Could not parse page evidence: "+generationEvidence,e);}
            Log.i("ASTRA-GOOGLE3-OBSERVER","poll="+generationObserverPolls+" state="+generationState+" evidence="+generationEvidence);
            if(webView!=null&&!host.isFinishing()&&!host.isDestroyed())main.postDelayed(this,5000L);
        });
    }};
    private android.os.PowerManager.WakeLock wakeLock;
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

        android.os.PowerManager pm=(android.os.PowerManager)host.getSystemService(android.content.Context.POWER_SERVICE);
        if(pm!=null){wakeLock=pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"ASTRA:Google3Generation");wakeLock.setReferenceCounted(false);wakeLock.acquire();}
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
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                lastLifecycleEvent = "renderProcessGone";
                generationState = "webview_renderer_crashed";
                Log.e("ASTRA-GOOGLE3-CRASH", "WebView renderer gone didCrash="
                        + (detail != null && detail.didCrash())
                        + " priority=" + (detail == null ? -1 : detail.rendererPriorityAtExit()));
                if (webView == view) webView = null;
                try { view.destroy(); } catch (Exception ignored) { }
                report("WebView аварийно завершился. ASTRA сохранена; повторный запуск Google 3 требуется вручную.");
                return true;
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
                lastLifecycleEvent="pageFinished";
                main.postDelayed(Google3BrowserPanel.this::diagnoseFlowPage,700L);
                main.postDelayed(Google3BrowserPanel.this::installImageDiagnostics,1400L);
                view.evaluateJavascript("(function(){if(window.__astraG3Heartbeat)clearInterval(window.__astraG3Heartbeat);window.__astraG3Heartbeat=setInterval(function(){window.__astraG3HeartbeatAt=Date.now();},2000);return 'heartbeat-installed';})()",v->Log.i("ASTRA-GOOGLE3-DIAG","heartbeat="+v));
                main.removeCallbacks(diagPoll);
                main.postDelayed(diagPoll,2000L);
                if (submitRequested && !pendingPrompt.isEmpty() && !generationClicked) {
                    main.postDelayed(Google3BrowserPanel.this::attemptFlowAutomation, 1200L);
                }
            }
        });
        webView.loadUrl(profile().startUrl);
    }

    private void diagnoseFlowPage() {
        if(webView==null||host.isFinishing()||host.isDestroyed())return;
        String js="(function(){try{const roots=[],frames=[],seen=new Set();function collect(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{Array.from(r.querySelectorAll('iframe')).forEach((f,i)=>{let same=false;try{same=!!f.contentDocument;}catch(e){}frames.push({index:i,src:f.src||'',title:f.title||'',sameOrigin:same});if(same)collect(f.contentDocument);});Array.from(r.querySelectorAll('*')).forEach(n=>{if(n.shadowRoot)collect(n.shadowRoot);});}catch(e){}}collect(document);const visible=e=>{try{const b=e.getBoundingClientRect(),s=e.ownerDocument.defaultView.getComputedStyle(e);return b.width>0&&b.height>0&&s.display!=='none'&&s.visibility!=='hidden';}catch(x){return false;}};const fields=[],buttons=[];roots.forEach((r,i)=>{try{Array.from(r.querySelectorAll('textarea,input,[contenteditable],[role=textbox]')).filter(visible).slice(0,35).forEach(e=>fields.push({root:i,tag:e.tagName,placeholder:e.getAttribute('placeholder')||'',aria:e.getAttribute('aria-label')||'',role:e.getAttribute('role')||'',disabled:!!e.disabled}));Array.from(r.querySelectorAll('button,[role=button],[role=tab]')).filter(visible).slice(0,60).forEach(e=>buttons.push({root:i,text:((e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim()).slice(0,90),aria:e.getAttribute('aria-label')||'',disabled:!!e.disabled}));}catch(e){}});return {url:location.href,title:document.title,ready:document.readyState,frameCount:frames.length,rootCount:roots.length,fields:fields,buttons:buttons,frames:frames};}catch(e){return {error:String(e),url:location.href};}})()";
        webView.evaluateJavascript(js,value->{lastPageDiag=value==null?"":value;Log.i("ASTRA-GOOGLE3-DIAG","FLOW_PAGE_DIAGNOSTIC "+lastPageDiag);});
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
        // Constructor may already have queued this prompt for first page load.
        // Do not reject the explicit dispatch merely because that queue exists.
        pendingPrompt = prompt.trim();
        submitRequested = true;
        submitCheckInFlight = false;
        generationClicked = false;
        autoOpenStarted = false;
        autoOpenAttempts = 0;
        attempts = 0;
        promptEntered = false;
        promptInjected=false; automationAttempts=0;
        generationStartedAt=0L; baselineFlowTileCount=-1; generationState="queued"; generationObserverPolls=0;
        if (pageLoaded) main.postDelayed(this::attemptFlowAutomation, 500L);
    }

    private void attemptFlowAutomation() {
        if (webView == null || pendingPrompt == null || host.isFinishing() || host.isDestroyed()) return;
        if (++automationAttempts > 45) {
            Log.w("ASTRA-FLOW-AUTO", "Timeout waiting for Flow controls");
            generationState = "automation_timeout";
            pendingPrompt = null;
            return;
        }
        webView.evaluateJavascript(buildFlowAutomationScript(pendingPrompt, promptInjected), result -> {
            String value = result == null ? "" : result;
            Log.i("ASTRA-FLOW-AUTO", "attempt=" + automationAttempts + " result=" + value);
            if (value.contains("FIELD_SET")) {
                promptInjected = true;
                generationState = "prompt_entered";
                status.setText("ASTRA Flow: prompt entered");
                main.postDelayed(Google3BrowserPanel.this::attemptFlowAutomation, 700L);
            } else if (value.contains("GENERATE_CLICK_DISPATCHED")) {
                try {
                    int marker=value.indexOf("GENERATE_CLICK_DISPATCHED:");
                    baselineFlowTileCount=marker>=0?Integer.parseInt(value.substring(marker+"GENERATE_CLICK_DISPATCHED:".length()).replaceAll("[^0-9].*$","")):-1;
                } catch(Exception ignored) { baselineFlowTileCount=-1; }
                generationStartedAt = System.currentTimeMillis();
                autoOpenAttempts = 0;
                autoOpenCompleted = false;
                autoOpenStarted = false;
                generationState = "submitted_unconfirmed";
                generationEvidence = "Generate button click dispatched; awaiting page evidence";
                status.setText("ASTRA Flow: отправлено · проверяю выполнение");
                Log.i("ASTRA-FLOW-AUTO", "Generate click dispatched; native observer started");
                pendingPrompt = null;
                main.removeCallbacks(generationObserver);
                main.postDelayed(generationObserver, 1500L);
                if (backgroundRequested) main.postDelayed(() -> {
                    if (!host.isFinishing() && !host.isDestroyed()) {
                        setVisibility(View.VISIBLE);
                        Log.i("ASTRA-FLOW", "Background task reaffirmed after generate click; native observer remains active");
                    }
                }, 250L);
            } else {
                main.postDelayed(Google3BrowserPanel.this::attemptFlowAutomation, 1000L);
            }
        });
    }

    private String buildFlowAutomationScript(String prompt, boolean clickGenerate) {
        String quoted = org.json.JSONObject.quote(prompt);
        if (clickGenerate) {
            return "(function(){try{"
                + "const roots=[],seen=new Set();function walk(r){if(!r||seen.has(r))return;seen.add(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)walk(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)walk(f.contentDocument);}catch(e){}});}catch(e){}}walk(document);"
                + "const all=[];roots.forEach(r=>{try{r.querySelectorAll('button,[role=button]').forEach(x=>all.push(x));}catch(e){}});"
                + "const norm=x=>(x||'').toLowerCase().replace(/\\s+/g,' ').trim();"
                + "const b=all.find(x=>{const label=norm(x.getAttribute('aria-label')||x.getAttribute('title')||x.getAttribute('data-tooltip')||x.innerText||x.textContent);return /начать генерац|сгенерир|создать изображ|generate|create image/.test(label);});"
                + "if(!b)return 'GENERATE_BUTTON_NOT_FOUND roots='+roots.length+' buttons='+all.length;"
                + "if(b.disabled||b.getAttribute('aria-disabled')==='true')return 'GENERATE_BUTTON_DISABLED';"
                + "const cards=[];roots.forEach(r=>{try{r.querySelectorAll('flow-grid-tile-container flow-image-tile,flow-image-tile').forEach(t=>cards.push(t));}catch(e){}});"
                + "window.__astraG3BaselineCards=cards.length;window.__astraG3BaselineCardNodes=new Set(cards);window.__astraG3BaselineSignatures=new Map(cards.map(t=>{const i=t.querySelector('img');return [t,(i?(i.currentSrc||i.src||''):'')+'|'+(t.getAttribute('data-state')||'')+'|'+((t.innerText||'').trim().slice(0,120))];}));window.__astraG3StableCandidates=new Map();window.__astraG3BaselineReady=true;"
                + "b.click();return 'GENERATE_CLICK_DISPATCHED:'+cards.length+':'+norm(b.getAttribute('aria-label')||b.title||b.innerText);"
                + "}catch(e){return 'ERROR:'+e.message;}})()";
        }
        return "(function(p){try{"
            + "const roots=[],seen=new Set();function walk(r){if(!r||seen.has(r))return;seen.add(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)walk(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)walk(f.contentDocument);}catch(e){}});}catch(e){}}walk(document);"
            + "const fields=[];roots.forEach(r=>{try{r.querySelectorAll('[role=textbox],textarea,input,[contenteditable=true]').forEach(e=>fields.push(e));}catch(e){}});"
            + "const e=fields.find(x=>(x.getAttribute('aria-label')||'').includes('Что вы хотите создать'))||fields.find(x=>x.matches('.ProseMirror[contenteditable=true]'))||fields.find(x=>x.isContentEditable);"
            + "if(!e)return 'PROMPT_FIELD_NOT_FOUND roots='+roots.length;"
            + "e.focus();if(e.isContentEditable){e.innerText=p;}else{const setter=Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value')?.set||Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value')?.set;if(setter)setter.call(e,p);else e.value=p;}"
            + "e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));e.dispatchEvent(new Event('change',{bubbles:true}));"
            + "return 'FIELD_SET';"
            + "}catch(e){return 'ERROR:'+e.message;}})(" + quoted + ")";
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
            + "const fresh=cards.filter(t=>{const i=t.querySelector('img');const sig=(i?(i.currentSrc||i.src||''):'')+'|'+(t.getAttribute('data-state')||'')+'|'+((t.innerText||'').trim().slice(0,120));const before=window.__astraG3BaselineSignatures&&window.__astraG3BaselineSignatures.get(t);return !window.__astraG3BaselineCardNodes||!window.__astraG3BaselineCardNodes.has(t)||before!==sig;});if(!fresh.length)return 'NO_NEW_OR_CHANGED_IMAGE_CARD:'+cards.length+':'+baseline;"
            + "const ready=fresh.filter(t=>{if(t.querySelector('[aria-busy=true],[role=progressbar],mat-progress-spinner,progress')||/generating|созда(е|ё)тся|обработка|processing/i.test(t.innerText||''))return false;const im=t.querySelector('img');return !im||(im.complete&&im.naturalWidth>64&&im.naturalHeight>64);});"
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

    @Override public void onHostResume() { lastLifecycleEvent="onResume"; if (webView != null) { webView.onResume(); webView.resumeTimers(); } }
    @Override public void onHostPause() { lastLifecycleEvent="onPause"; if (webView != null) webView.onPause(); }
    @Override public void dispose() {
        lastLifecycleEvent="onDestroy";
        main.removeCallbacks(diagPoll);
        main.removeCallbacksAndMessages(null);
        main.removeCallbacks(generationObserver);
        if (webView != null) { webView.stopLoading(); webView.destroy(); webView = null; }
        if(wakeLock!=null&&wakeLock.isHeld())wakeLock.release();
        wakeLock=null;
        imageExecutor.shutdownNow();
        setVisibility(GONE);
    }
}