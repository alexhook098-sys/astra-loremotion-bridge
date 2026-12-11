package com.astra.publicapp;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import android.webkit.JavascriptInterface;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.app.DownloadManager;
import android.os.Environment;
import java.io.OutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class FlowBrowserPanel extends LinearLayout implements SiteAdapter {
    public static final String FLOW_PROJECT_URL = "https://flow.google.com/u/1/project/c311a6f3-e3de-4490-b97c-54ddd8610af1";
    public static final String EXTRA_AUTOMATE = "astra_flow_automate";
    public static final String EXTRA_PROMPT = "astra_flow_prompt";
    private final Activity host;
    private final GeneratorResultListener resultListener;
    private final SiteProfile siteProfile;
    private WebView webView;
    private FlowVideoCaptureBridge videoCaptureBridge;
    private final Set<String> directDownloads = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> successfulDownloads = Collections.synchronizedSet(new HashSet<>());
    private volatile long lastSuccessfulFlowDownloadAt = 0L;
    private final ExecutorService flowDownloadExecutor = Executors.newSingleThreadExecutor();
    private PowerManager.WakeLock flowWakeLock;
    private TextView status;
    private boolean hideAfterPageLoad;
    private boolean reloadMoveToBackAfterLoad;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String lastLifecycleEvent = "created";
    private String lastPageDiag = "";
    private long lastDiagAt = 0L;
    private int diagPollCount = 0;
    private boolean diagRequestPending = false;
    private String pendingPrompt;
    private boolean promptInjected;
    private boolean pageLoaded;
    private boolean projectRouteRetryUsed;
    private boolean backgroundRequested;
    private int automationAttempts;
    private String generationState = "idle";
    private String generationEvidence = "";
    private long generationStartedAt = 0L;
    private int generationObserverPolls = 0;
    private int autoOpenAttempts = 0;
    private boolean autoOpenCompleted = false;
    private int baselineFlowTileCount = -1;
    // Preserve the project composer route while the newly generated card is opened for MP4 capture.
    private String flowProjectUrlBeforeAutoOpen = "";
    private String flowUserAgent = "";
    private final Runnable generationObserver = new Runnable() {
        @Override public void run() {
            if (webView == null || host.isFinishing() || host.isDestroyed()
                    || generationStartedAt == 0L) return;
            String script = "(function(){try{"
                + "const t=(document.body&&document.body.innerText)||'';let videos=0,busy=0,tiles=0;const roots=[],seen=new Set();function collect(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)collect(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)collect(f.contentDocument);}catch(e){}});}catch(e){}}collect(document);roots.forEach(r=>{try{videos+=Array.from(r.querySelectorAll('video')).filter(x=>x.getBoundingClientRect().width>0).length;busy+=r.querySelectorAll('[aria-busy=true],[role=progressbar]').length;tiles+=r.querySelectorAll('flow-grid-tile-container flow-video-tile,flow-video-tile').length;}catch(e){}});"
                + "const baseline=Number.isFinite(window.__astraFlowBaselineTiles)?window.__astraFlowBaselineTiles:-1;return {tail:t.slice(-1400),videos:videos,busy:busy,tiles:tiles,baseline:baseline,roots:roots.length};"
                + "}catch(e){return {error:String(e)};}})()";
            webView.evaluateJavascript(script, value -> {
                generationObserverPolls++;
                if (webView != null) webView.evaluateJavascript(videoCaptureScanScript(), null);
                generationEvidence = value == null ? "" : value;
                try {
                    org.json.JSONObject evidence = new org.json.JSONObject(generationEvidence);
                    String tail = evidence.optString("tail", "").toLowerCase(java.util.Locale.ROOT);
                    int busy = evidence.optInt("busy", 0);
                    int tiles = evidence.optInt("tiles", 0);
                    if (baselineFlowTileCount < 0) baselineFlowTileCount = evidence.optInt("baseline", -1);
                    if (tail.contains("ошибка генерац") || tail.contains("generation failed")
                            || tail.contains("не удалось создать")) {
                        generationState = "failed";
                    } else if (baselineFlowTileCount >= 0
                            && tiles > baselineFlowTileCount && !autoOpenCompleted
                            && (busy == 0 || System.currentTimeMillis() - generationStartedAt > 12000L)) {
                        generationState = "completed_waiting_for_card";
                        Log.i("ASTRA-FLOW-OBSERVER", "New Flow result tile detected; opening from background observer");
                        main.post(FlowBrowserPanel.this::tryAutoOpenLatestFlowVideo);
                    } else if (busy > 0) {
                        generationState = "running";
                    } else {
                        generationState = "submitted_unconfirmed";
                    }
                } catch (Exception parseError) {
                    Log.w("ASTRA-FLOW-OBSERVER", "Could not parse page evidence: " + generationEvidence, parseError);
                }
                Log.i("ASTRA-FLOW-OBSERVER", "poll=" + generationObserverPolls
                        + " state=" + generationState + " evidence=" + generationEvidence);
                if (webView != null && !host.isFinishing() && !host.isDestroyed())
                    main.postDelayed(this, 5000L);
            });
        }
    };

    private final Runnable diagPoll = new Runnable() {
        @Override public void run() {
            if (webView == null || host.isFinishing() || host.isDestroyed()) return;
            if (diagRequestPending) return;

            diagRequestPending = true;
            final long startedAt = android.os.SystemClock.elapsedRealtime();
            final boolean[] completed = {false};

            Runnable timeout = new Runnable() {
                @Override public void run() {
                    if (completed[0]) return;
                    completed[0] = true;
                    diagRequestPending = false;
                    Log.w("ASTRA-FLOW-DIAG",
                        "JavaScript diagnostic callback timeout");
                    if (webView != null && !host.isFinishing() && !host.isDestroyed()) {
                        main.postDelayed(diagPoll, 5000L);
                    }
                }
            };

            main.postDelayed(timeout, 3000L);

            try {
                webView.evaluateJavascript(
                    "(function(){var d=document;var h=window.__astraFlowDiag||{};" +
                    "var t=(d.body&&d.body.innerText)||'';" +
                    "return JSON.stringify({visibility:d.visibilityState,hidden:d.hidden," +
                    "ready:d.readyState,title:d.title,heartbeat:h.tick||0," +
                    "heartbeatAt:h.at||0,tail:t.slice(-900)});})()",
                    value -> {
                        if (completed[0]) return;
                        completed[0] = true;
                        main.removeCallbacks(timeout);
                        diagRequestPending = false;
                        diagPollCount++;
                        lastPageDiag = value == null ? "" : value;
                        lastDiagAt = android.os.SystemClock.elapsedRealtime();

                        Log.i("ASTRA-FLOW-DIAG",
                            "poll=" + diagPollCount
                            + " lifecycle=" + lastLifecycleEvent
                            + " elapsedMs=" + (lastDiagAt - startedAt)
                            + " page=" + lastPageDiag);

                        if (webView != null && !host.isFinishing() && !host.isDestroyed()) {
                            main.postDelayed(diagPoll, 5000L);
                        }
                    }
                );
            } catch (Exception e) {
                main.removeCallbacks(timeout);
                completed[0] = true;
                diagRequestPending = false;
                Log.e("ASTRA-FLOW-DIAG", "Diagnostic request failed", e);
                if (webView != null && !host.isFinishing() && !host.isDestroyed()) {
                    main.postDelayed(diagPoll, 5000L);
                }
            }
        }
    };
    private String flowMediaFolderName() {
        return "ASTRA/" + ("google_flow_2".equals(siteProfile.id) ? "Flow2" : "Flow");
    }
    private String flowRelativeMediaPath() {
        return Environment.DIRECTORY_MOVIES + "/" + flowMediaFolderName();
    }
    private void notifyFlowProgress(String message) {
        if (resultListener == null) return;
        if ("google_flow_2".equals(siteProfile.id)) resultListener.onFlow2Progress(message);
        else resultListener.onFlowProgress(message);
    }
    private void notifyFlowVideoReady(Uri uri) {
        if (resultListener == null) return;
        if ("google_flow_2".equals(siteProfile.id)) resultListener.onFlow2VideoReady(uri);
        else resultListener.onFlowVideoReady(uri);
    }

    @Override public SiteProfile profile() { return siteProfile; }
    @Override public View panelView() { return this; }

    public FlowBrowserPanel(Activity host, String prompt, GeneratorResultListener resultListener) {
        this(host, prompt, resultListener, SiteProfile.flow());
    }

    public FlowBrowserPanel(Activity host, String prompt, GeneratorResultListener resultListener, SiteProfile siteProfile) {
        super(host);
        this.host = host;
        this.resultListener = resultListener;
        this.siteProfile = siteProfile == null ? SiteProfile.flow() : siteProfile;
        this.pendingPrompt = prompt == null ? null : prompt.trim();
        setOrientation(LinearLayout.VERTICAL);
        setBackgroundColor(android.graphics.Color.rgb(8, 11, 24));
PowerManager powerManager = (PowerManager) host.getSystemService(android.content.Context.POWER_SERVICE);
        if (powerManager != null) {
            flowWakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "ASTRA:FlowGeneration"
            );
            flowWakeLock.setReferenceCounted(false);
            flowWakeLock.acquire();
            Log.i("ASTRA-FLOW", "Partial WakeLock acquired");
        }

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout flowTop = new LinearLayout(host);
        flowTop.setOrientation(LinearLayout.HORIZONTAL);
        flowTop.setGravity(android.view.Gravity.CENTER_VERTICAL);
        flowTop.setPadding(18, 10, 18, 10);
        flowTop.setBackgroundColor(android.graphics.Color.rgb(18, 22, 36));
        TextView flowHeading = new TextView(host);
        flowHeading.setText("GOOGLE FLOW");
        flowHeading.setTextColor(android.graphics.Color.WHITE);
        flowHeading.setTextSize(14);
        flowHeading.setTypeface(null, android.graphics.Typeface.BOLD);
        flowTop.addView(flowHeading, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView returnButton = new TextView(host);
        returnButton.setText("←  В ЧАТ");
        returnButton.setTextColor(android.graphics.Color.WHITE);
        returnButton.setTextSize(14);
        returnButton.setTypeface(null, android.graphics.Typeface.BOLD);
        returnButton.setPadding(18, 12, 18, 12);
        returnButton.setBackgroundColor(android.graphics.Color.rgb(83, 54, 130));
        returnButton.setClickable(true);
        returnButton.setFocusable(true);
        returnButton.setOnClickListener(v -> hideForChat());
        flowTop.addView(returnButton);
        root.addView(flowTop);
        status = new TextView(host);
        status.setText("ASTRA Flow: starting...");
        status.setPadding(24, 10, 24, 10);
        root.addView(status);

        webView = new WebView(host);
        boolean profileReady = true;
        try {
            SiteWebViewFactory.configure(webView, this.siteProfile);
        } catch (UnsupportedOperationException | IllegalStateException profileError) {
            profileReady = false;
            Log.e("ASTRA-FLOW-PROFILE", "Could not create isolated browser profile " + this.siteProfile.id, profileError);
        }
        videoCaptureBridge = new FlowVideoCaptureBridge();
        webView.addJavascriptInterface(videoCaptureBridge, "ASTRAFlowVideo");
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(
                WebView.RENDERER_PRIORITY_IMPORTANT, false
            );
            Log.i("ASTRA-FLOW", "Renderer priority set to IMPORTANT; waivedWhenNotVisible=false");
        }
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus();
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1f));
        addView(root, new LinearLayout.LayoutParams(-1, -1));

        if (!profileReady) {
            status.setText("Google Flow 2 недоступен: WebView на устройстве не поддерживает независимые профили аккаунтов.");
            return;
        }
        flowUserAgent = webView.getSettings().getUserAgentString();

        webView.setWebChromeClient(new WebChromeClient());

        webView.setDownloadListener((downloadUrl, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (downloadUrl == null || downloadUrl.isEmpty()) return;
            if (downloadUrl.startsWith("blob:")) {
                Log.w("ASTRA-FLOW-DOWNLOAD", "Blob URL download requires page-side blob bridge; not handing it to DownloadManager");
                status.setText("ASTRA Flow: получена blob-ссылка, нужен отдельный мост загрузки");
                return;
            }
            try {
                DownloadManager manager = (DownloadManager) host.getSystemService(android.content.Context.DOWNLOAD_SERVICE);
                if (manager == null) throw new IllegalStateException("DownloadManager unavailable");
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(downloadUrl));
                request.setTitle("ASTRA · Google Flow video");
                request.setDescription("Сохранение результата Google Flow");
                request.setMimeType(mimeType == null ? "video/mp4" : mimeType);
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES,
                        flowMediaFolderName() + "/flow_" + System.currentTimeMillis() + ".mp4");
                String downloadCookies = SiteWebViewFactory.cookieManager(webView, siteProfile).getCookie(downloadUrl);
                if (downloadCookies != null && !downloadCookies.isEmpty()) request.addRequestHeader("Cookie", downloadCookies);
                if (userAgent != null && !userAgent.isEmpty()) request.addRequestHeader("User-Agent", userAgent);
                manager.enqueue(request);
                status.setText(siteProfile.displayName + ": загрузка видео в Movies/" + flowMediaFolderName());
                Log.i("ASTRA-FLOW-DOWNLOAD", "Download queued; mime=" + mimeType + ", bytes=" + contentLength);
            } catch (Exception e) {
                Log.e("ASTRA-FLOW-DOWNLOAD", "Could not queue video download", e);
                status.setText("ASTRA Flow: ошибка загрузки · " + e.getClass().getSimpleName());
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            // Native Chromium request observer. Keep the existing card-opening flow untouched.
            // Only signed MP4 CDN requests are handed to the existing downloader.
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    captureNativeFlowVideoRequest(request.getUrl().toString(), "webresource");
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView view, String requestUrl) {
                captureNativeFlowVideoRequest(requestUrl, "legacy-webresource");
                return super.shouldInterceptRequest(view, requestUrl);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                status.setText("ASTRA Flow: " + url);
                pageLoaded = true;
                // Google Flow may restore the workspace instead of the saved project after WebView recreation.
                // Retry the exact configured route once; never click provider UI or loop on redirects.
                String expectedProjectId = siteProfile.startUrl.substring(
                        siteProfile.startUrl.lastIndexOf("/project/") + "/project/".length());
                boolean expectedProjectRoute = url != null && url.contains("/project/" + expectedProjectId);
                boolean flowHost = url != null && (url.startsWith("https://flow.google.com/")
                        || url.startsWith("https://labs.google/"));
                if (flowHost && !expectedProjectRoute && !projectRouteRetryUsed) {
                    projectRouteRetryUsed = true;
                    Log.w("ASTRA-FLOW-SESSION", "Flow opened workspace instead of configured project; retrying saved project route once");
                    main.postDelayed(() -> {
                        if (webView != null && !host.isFinishing() && !host.isDestroyed()) {
                            webView.loadUrl(siteProfile.startUrl);
                        }
                    }, 1400L);
                }
                main.postDelayed(FlowBrowserPanel.this::diagnoseFlowPage, 700L);
                main.postDelayed(FlowBrowserPanel.this::installVideoCapture, 1400L);
                main.postDelayed(FlowBrowserPanel.this::installNetworkDiagnostics, 1700L);
                if (pendingPrompt != null) main.postDelayed(FlowBrowserPanel.this::attemptFlowAutomation, 1200L);
                Log.i("ASTRA-FLOW", "Page finished: " + url);
                logProfileDiagnostics("pageFinished", view, url);
                lastLifecycleEvent = "pageFinished";
                view.evaluateJavascript(
                    "(function(){if(window.__astraFlowDiag)clearInterval(window.__astraFlowDiag.timer);" +
                    "var h=window.__astraFlowDiag={tick:0,at:Date.now(),timer:null};" +
                    "h.timer=setInterval(function(){h.tick++;h.at=Date.now();},2000);" +
                    "return 'heartbeat-installed';})()",
                    value -> Log.i("ASTRA-FLOW-DIAG", "heartbeat setup=" + value)
                );
                main.removeCallbacks(diagPoll);
                main.postDelayed(diagPoll, 2000L);
                if (reloadMoveToBackAfterLoad
                        && url != null
                        && url.equals(view.getUrl())) {
                    reloadMoveToBackAfterLoad = false;
                    main.postDelayed(() -> {
                        if (!host.isFinishing() && !host.isDestroyed()) {
                            setVisibility(View.VISIBLE);
                            Log.i("ASTRA-FLOW",
                                    "Background mode restored after reload page finished");
                        }
                    }, 250L);
                }
                if (hideAfterPageLoad) {
                    hideAfterPageLoad = false;
                    main.postDelayed(() -> {
                        if (!host.isFinishing() && !host.isDestroyed()) {
                            setVisibility(View.VISIBLE);
                            Log.i("ASTRA-FLOW", "Background mode: moved task to back after page load");
                        }
                    }, 250L);
                }
            }
        });

        String url = siteProfile.startUrl;
        backgroundRequested = true;
        hideAfterPageLoad = false;
        pageLoaded = false;
        webView.loadUrl(url);

        // Perchance pattern: retain the dedicated generator Activity while
        // immediately returning the user to ASTRA. Automation and observation
        // continue in this hidden task.
        if (backgroundRequested) {
            main.postDelayed(() -> {
                if (!host.isFinishing() && !host.isDestroyed()) {
                    setVisibility(View.VISIBLE);
                    Log.i("ASTRA-FLOW", "Perchance-style background task started; WebView retained");
                }
            }, 120L);
        }
    
    }

    private void diagnoseFlowPage() {
        if (webView == null || host.isFinishing() || host.isDestroyed()) return;
        String script = "(function(){try{const roots=[],frames=[],seen=new Set();"
            + "function collect(root){if(!root||seen.has(root))return;seen.add(root);roots.push(root);"
            + "try{Array.from(root.querySelectorAll('iframe')).forEach((f,i)=>{let same=false;try{same=!!f.contentDocument;}catch(e){}"
            + "frames.push({index:i,src:f.src||'',title:f.title||'',sameOrigin:same});if(same)collect(f.contentDocument);});"
            + "Array.from(root.querySelectorAll('*')).forEach(n=>{if(n.shadowRoot)collect(n.shadowRoot);});}catch(e){}}"
            + "collect(document);const visible=e=>{try{const r=e.getBoundingClientRect(),s=e.ownerDocument.defaultView.getComputedStyle(e);"
            + "return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden';}catch(x){return false;}};"
            + "const fields=[],buttons=[];roots.forEach((r,i)=>{try{Array.from(r.querySelectorAll('textarea,input,[contenteditable],[role=textbox]')).filter(visible).slice(0,35).forEach(e=>fields.push({root:i,tag:e.tagName,placeholder:e.getAttribute('placeholder')||'',aria:e.getAttribute('aria-label')||'',role:e.getAttribute('role')||'',disabled:!!e.disabled}));"
            + "Array.from(r.querySelectorAll('button,[role=button],[role=tab]')).filter(visible).slice(0,60).forEach(e=>buttons.push({root:i,text:((e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim()).slice(0,90),aria:e.getAttribute('aria-label')||'',disabled:!!e.disabled}));}catch(e){}});"
            + "return JSON.stringify({url:location.href,title:document.title,ready:document.readyState,frameCount:frames.length,rootCount:roots.length,fields:fields,buttons:buttons,frames:frames});"
            + "}catch(e){return JSON.stringify({error:String(e),url:location.href});}})();";
        webView.evaluateJavascript(script, value -> {
            lastPageDiag = value == null ? "" : value;
            Log.i("ASTRA-FLOW-DIAG", "FLOW_PAGE_DIAGNOSTIC " + lastPageDiag);
            status.setText("ASTRA Flow: диагностика интерфейса записана");
        });
    }

    private void readAutomationIntent(android.content.Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_AUTOMATE, false)) return;
        String prompt = intent.getStringExtra(EXTRA_PROMPT);
        if (prompt == null || prompt.trim().isEmpty()) return;
        pendingPrompt = prompt.trim();
        backgroundRequested = intent.getBooleanExtra("background", true);
        hideAfterPageLoad = false;
        promptInjected = false;
        automationAttempts = 0;
        Log.i("ASTRA-FLOW-AUTO", "Background prompt queued; length=" + pendingPrompt.length());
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
                main.postDelayed(FlowBrowserPanel.this::attemptFlowAutomation, 700L);
            } else if (value.contains("GENERATE_CLICKED")) {
                generationStartedAt = System.currentTimeMillis();
                autoOpenAttempts = 0;
                autoOpenCompleted = false;
                baselineFlowTileCount = -1;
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
                main.postDelayed(FlowBrowserPanel.this::attemptFlowAutomation, 1000L);
            }
        });
    }

    private String buildFlowAutomationScript(String prompt, boolean clickGenerate) {
        String quoted = org.json.JSONObject.quote(prompt);
        if (clickGenerate) {
            return "(function(){try{"
                + "const roots=[],seen=new Set();"
                + "function collect(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{Array.from(r.querySelectorAll('*')).forEach(n=>{if(n.shadowRoot)collect(n.shadowRoot);});Array.from(r.querySelectorAll('iframe')).forEach(f=>{try{if(f.contentDocument)collect(f.contentDocument);}catch(e){}});}catch(e){}}collect(document);"
                + "const visible=e=>{try{const r=e.getBoundingClientRect(),s=e.ownerDocument.defaultView.getComputedStyle(e);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden'&&Number(s.opacity||1)>0.01;}catch(x){return false;}};"
                + "const fields=[];roots.forEach((r,ri)=>{try{Array.from(r.querySelectorAll('[role=textbox],[contenteditable=true],textarea,input')).filter(visible).forEach(e=>{const a=((e.getAttribute('aria-label')||'')+' '+(e.getAttribute('placeholder')||'')+' '+(e.getAttribute('data-placeholder')||'')).toLowerCase();if(e.tagName==='INPUT'&&!/prompt|create|describe|video|введите|созда|опиши|промпт/.test(a))return;const b=e.getBoundingClientRect();let score=(e.getAttribute('role')==='textbox'?30:0)+(e.isContentEditable?25:0)+(/prompt|create|describe|video|введите|созда|опиши|промпт/.test(a)?100:0)+(b.top>e.ownerDocument.defaultView.innerHeight*0.35?15:0);fields.push({e,root:r,score,rect:b});});}catch(x){}});"
                + "fields.sort((a,b)=>b.score-a.score);const f=fields[0];if(!f)return 'PROMPT_FIELD_NOT_FOUND';"
                + "const e=f.e,fr=f.rect;let buttons=[],ancestor=e;for(let depth=0;ancestor&&depth<14;depth++,ancestor=ancestor.parentElement){try{const found=Array.from(ancestor.querySelectorAll('button,[role=button]')).filter(visible);if(found.length){buttons=found;if(found.length>=2)break;}}catch(x){}}"
                + "const usable=buttons.filter(b=>{const t=((b.innerText||b.textContent||'')+' '+(b.getAttribute('aria-label')||'')+' '+(b.getAttribute('title')||'')+' '+(b.getAttribute('data-tooltip')||'')).toLowerCase();const r=b.getBoundingClientRect();return !b.disabled&&b.getAttribute('aria-disabled')!=='true'&&r.width>=24&&r.height>=24&&r.top<fr.bottom+180&&r.bottom>fr.top-180&&!/attach|upload|image|photo|add media|добавить|прикреп|загрузить|изображен|фото|settings|настройк/.test(t);});"
                + "if(!usable.length)return 'GENERATE_BUTTON_NOT_FOUND';"
                + "usable.sort((a,b)=>{const label=x=>((x.getAttribute('aria-label')||'')+' '+(x.getAttribute('title')||'')+' '+(x.innerText||x.textContent||'')).toLowerCase();const semantic=x=>/generate|create|send|submit|создать|генер|отправ|начать/.test(label(x))?100000:0;const ar=a.getBoundingClientRect(),br=b.getBoundingClientRect();const as=semantic(a)+(ar.left>=fr.left?10000:0)+ar.left-Math.abs((ar.top+ar.bottom)/2-(fr.top+fr.bottom)/2)*30;const bs=semantic(b)+(br.left>=fr.left?10000:0)+br.left-Math.abs((br.top+br.bottom)/2-(fr.top+fr.bottom)/2)*30;return bs-as;});"
                + "const b=usable[0];if(!b)return 'GENERATE_BUTTON_NOT_FOUND';"
                + "window.__astraFlowBaselineTiles=roots.reduce((n,r)=>{try{return n+r.querySelectorAll('flow-grid-tile-container flow-video-tile,flow-video-tile').length;}catch(e){return n;}},0);"
                + "b.scrollIntoView({block:'nearest',inline:'nearest'});b.click();return 'GENERATE_CLICKED';"
                + "}catch(e){return 'ERROR:'+e.message;}})()";
        }
        // Preserve the previously working Flow prompt injection path.
        return "(function(p){try{"
            + "const e=Array.from(document.querySelectorAll('[role=textbox]')).find(x=>x.getAttribute('aria-label')==='Что вы хотите создать?')||document.querySelector('.ProseMirror[contenteditable=true]');"
            + "if(!e)return 'PROMPT_FIELD_NOT_FOUND';"
            + "e.focus();const setter=Object.getOwnPropertyDescriptor(HTMLElement.prototype,'innerText')?.set;"
            + "if(setter)setter.call(e,p);else e.innerText=p;"
            + "e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));"
            + "e.dispatchEvent(new Event('change',{bubbles:true}));"
            + "return 'FIELD_SET';"
            + "}catch(e){return 'ERROR:'+e.message;}})(" + quoted + ")";
    }

    private void publishFlowDownloadProgress(String message) {
        if (message == null || message.trim().isEmpty()) return;
        Log.i("ASTRA-FLOW-DOWNLOAD", message);
        main.post(() -> {
            if (status != null) status.setText("ASTRA Flow: " + message);
            notifyFlowProgress(message);
        });
    }

    // Called on Chromium's request thread. Do not block or alter the request;
    // hand only signed Flow MP4 URLs to the existing bounded downloader.
    private void captureNativeFlowVideoRequest(String requestUrl, String source) {
        if (requestUrl == null || requestUrl.length() > 8192) return;
        try {
            Uri parsed = Uri.parse(requestUrl);
            if (!"https".equalsIgnoreCase(parsed.getScheme())
                    || !"flow-content.google".equalsIgnoreCase(parsed.getHost())
                    || parsed.getPath() == null
                    || !parsed.getPath().startsWith("/video/")) return;
            Log.i("ASTRA-FLOW-NATIVE-NET", "MP4 request observed source=" + source
                    + " host=" + parsed.getHost() + " path=" + parsed.getPath());
            videoCaptureBridge.downloadVideo(requestUrl);
        } catch (Exception e) {
            Log.w("ASTRA-FLOW-NATIVE-NET", "Could not process native request candidate", e);
        }
    }

    // Captures Flow's page-owned blob: video and streams it to MediaStore in bounded chunks.
    private final class FlowVideoCaptureBridge {
        private Uri target;
        private OutputStream output;
        private long written;
        private static final long MAX_VIDEO_BYTES = 250L * 1024L * 1024L;

        // Diagnostic only: report a signed Flow video URL found in a network response.
        // Never log or persist the temporary signature/query string.
        @JavascriptInterface
        public void reportNetworkCandidate(String videoUrl, String source) {
            if (videoUrl == null || videoUrl.length() > 8192 || successfulDownloads.contains(videoUrl)
                    || directDownloads.contains(videoUrl)) return;
            try {
                Uri parsed = Uri.parse(videoUrl);
                if (!"https".equalsIgnoreCase(parsed.getScheme())
                        || !"flow-content.google".equalsIgnoreCase(parsed.getHost())
                        || parsed.getPath() == null
                        || !parsed.getPath().startsWith("/video/")) return;
                String safeSource = source == null ? "unknown" : source.replaceAll("[^A-Za-z0-9_:/.-]", "_");
                Log.i("ASTRA-FLOW-NET", "VIDEO_URL_CANDIDATE source=" + safeSource
                        + " host=" + parsed.getHost() + " path=" + parsed.getPath());
                // A network response can expose the real MP4 URL even when the visible
                // <video> element only points at Flow's /asb preview rendition.
                // Consume the signed URL immediately; never log or persist it.
                downloadVideo(videoUrl);
            } catch (Exception ignored) {}
        }

        // Accept only a signed MP4 URL resolved by Flow's own authenticated
        // batchexecute RPCs in the page context. The /asb/ HTMLMediaElement URL
        // is a preview rendition, never the source file.
        @JavascriptInterface
        public boolean downloadResolvedVideo(String mediaId, String videoUrl, String title) {
            if (mediaId == null || !mediaId.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                    || videoUrl == null || videoUrl.length() > 8192) {
                publishFlowDownloadProgress("Ошибка: Flow вернул некорректный ID или ссылку на видео");
                return false;
            }
            try {
                Uri parsed = Uri.parse(videoUrl);
                if (!"https".equalsIgnoreCase(parsed.getScheme())
                        || !"flow-content.google".equalsIgnoreCase(parsed.getHost())
                        || parsed.getPath() == null || !parsed.getPath().startsWith("/video/")) {
                    publishFlowDownloadProgress("Ошибка: Flow не выдал прямую ссылку на MP4");
                    return false;
                }
                if (successfulDownloads.contains(mediaId) || !directDownloads.add(mediaId)) return true;
                publishFlowDownloadProgress("Прямая ссылка получена. Подключаюсь к видеохранилищу…");
                flowDownloadExecutor.execute(() -> downloadSignedFlowVideo(videoUrl, mediaId, title));
                return true;
            } catch (Exception e) {
                Log.e("ASTRA-FLOW-DOWNLOAD", "Could not queue resolved video", e);
                publishFlowDownloadProgress("Ошибка запуска загрузки: " +
                        (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
                return false;
            }
        }

        @JavascriptInterface
        public void reportDownloadProgress(String message) {
            if (message == null || message.length() > 240) return;
            publishFlowDownloadProgress(message);
        }

        // Downloads a signed MP4 URL exposed by Flow's current batchexecute API.
        // The URL is short-lived; consume it immediately and never persist it in app state.
        @JavascriptInterface
        public boolean downloadVideo(String videoUrl) {
            if (videoUrl == null || videoUrl.length() > 8192) return false;
            final Uri parsed;
            try {
                parsed = Uri.parse(videoUrl);
                if (!"https".equalsIgnoreCase(parsed.getScheme())
                        || !"flow-content.google".equalsIgnoreCase(parsed.getHost())
                        || parsed.getPath() == null
                        || !parsed.getPath().startsWith("/video/")) {
                    Log.w("ASTRA-FLOW-DOWNLOAD", "Rejected non-Flow video URL");
                    return false;
                }
            } catch (Exception e) {
                return false;
            }
            if (successfulDownloads.contains(videoUrl) || !directDownloads.add(videoUrl)) return true;
            flowDownloadExecutor.execute(() -> downloadSignedFlowVideo(videoUrl, videoUrl,
                    "flow_" + System.currentTimeMillis() + ".mp4"));
            return true;
        }

        private void reportVideoDownloadResult(String videoUrl, boolean success) {
            String quoted = org.json.JSONObject.quote(videoUrl);
            main.post(() -> {
                if (webView == null || host.isFinishing() || host.isDestroyed()) return;
                webView.evaluateJavascript(
                    "(function(){if(window.__astraFlowVideoDownloadResult)"
                    + "window.__astraFlowVideoDownloadResult(" + quoted + "," + success + ");return 'reported';})()",
                    value -> Log.i("ASTRA-FLOW-DOWNLOAD", "Capture result reported=" + value
                            + " success=" + success));
            });
        }

        private void downloadSignedFlowVideo(String videoUrl, String mediaId, String title) {
            Uri target = null;
            boolean published = false;
            boolean deferredAuthError = false;
            HttpURLConnection connection = null;
            try {
                URL requestUrl = new URL(videoUrl);
                connection = (HttpURLConnection) requestUrl.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(30000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("Accept", "video/mp4,video/*,application/octet-stream,*/*");
                if (flowUserAgent != null && !flowUserAgent.isEmpty())
                    connection.setRequestProperty("User-Agent", flowUserAgent);
                connection.setRequestProperty("Referer", "https://flow.google.com/");
                int code = connection.getResponseCode();
                if (code == 401 || code == 403) {
                    long sinceSuccess = System.currentTimeMillis() - lastSuccessfulFlowDownloadAt;
                    if (lastSuccessfulFlowDownloadAt > 0L && sinceSuccess >= 0L && sinceSuccess < 120000L) {
                        successfulDownloads.add(mediaId);
                        Log.w("ASTRA-FLOW-DOWNLOAD", "Ignoring expired duplicate Flow URL after a valid MP4 was already saved");
                        reportVideoDownloadResult(videoUrl, true);
                        return;
                    }
                    deferredAuthError = true;
                    throw new java.io.IOException("CDN отклонил устаревшую подписанную ссылку (HTTP " + code + ")");
                }
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL)
                    throw new java.io.IOException("Видеохранилище Flow вернуло HTTP " + code);
                String mime = connection.getContentType();
                String normalizedMime = mime == null ? "" : mime.split(";")[0].trim().toLowerCase(java.util.Locale.ROOT);
                if (!normalizedMime.startsWith("video/")
                        && !"application/octet-stream".equals(normalizedMime)
                        && !"binary/octet-stream".equals(normalizedMime))
                    throw new java.io.IOException("Flow вернул не видео, а " + (mime == null ? "неизвестный тип" : mime));
                long expected = connection.getContentLengthLong();
                if (expected > FlowVideoCaptureBridge.MAX_VIDEO_BYTES)
                    throw new java.io.IOException("Flow video exceeds 250 MB");

                ContentValues values = new ContentValues();
                String safeTitle = title == null ? "" : title.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
                if (safeTitle.length() > 64) safeTitle = safeTitle.substring(0, 64).trim();
                if (safeTitle.isEmpty()) safeTitle = "flow_" + System.currentTimeMillis();
                if (!safeTitle.toLowerCase(java.util.Locale.ROOT).endsWith(".mp4")) safeTitle += ".mp4";
                values.put(MediaStore.Video.Media.DISPLAY_NAME, safeTitle);
                values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                if (Build.VERSION.SDK_INT >= 29) {
                    values.put(MediaStore.Video.Media.RELATIVE_PATH,
                            flowRelativeMediaPath());
                    values.put(MediaStore.Video.Media.IS_PENDING, 1);
                }
                target = host.getContentResolver().insert(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                if (target == null) throw new java.io.IOException("MediaStore insert failed");

                long written = 0L;
                long lastUpdate = 0L;
                int lastPercent = -1;
                try (InputStream input = connection.getInputStream();
                     OutputStream output = host.getContentResolver().openOutputStream(target, "w")) {
                    if (output == null) throw new java.io.IOException("Android не открыл файл для записи");
                    byte[] buffer = new byte[64 * 1024];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        written += count;
                        if (written > FlowVideoCaptureBridge.MAX_VIDEO_BYTES)
                            throw new java.io.IOException("Видео Flow превысило лимит 250 МБ");
                        output.write(buffer, 0, count);
                        long now = android.os.SystemClock.elapsedRealtime();
                        int percent = expected > 0L ? (int) Math.min(100L, (written * 100L) / expected) : -1;
                        if (now - lastUpdate >= 450L || (percent >= 0 && percent != lastPercent)) {
                            lastUpdate = now;
                            lastPercent = percent;
                            String amount = String.format(java.util.Locale.US, "%.1f МБ", written / (1024.0 * 1024.0));
                            String total = expected > 0L ? String.format(java.util.Locale.US, " / %.1f МБ", expected / (1024.0 * 1024.0)) : "";
                            publishFlowDownloadProgress("Скачиваю MP4: " + amount + total + (percent >= 0 ? " · " + percent + "%" : ""));
                        }
                    }
                    output.flush();
                }
                if (written == 0L)
                    throw new java.io.IOException("Flow вернул пустой файл");
                if (expected > 0L && written != expected)
                    throw new java.io.IOException("Загрузка оборвалась: получено " + written + " из " + expected + " байт");

                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues ready = new ContentValues();
                    ready.put(MediaStore.Video.Media.IS_PENDING, 0);
                    if (host.getContentResolver().update(target, ready, null, null) <= 0)
                        throw new java.io.IOException("MediaStore publish failed");
                }
                published = true;
                successfulDownloads.add(mediaId);
                lastSuccessfulFlowDownloadAt = System.currentTimeMillis();
                Log.i("ASTRA-FLOW-DOWNLOAD", "Direct MP4 saved: " + target + " bytes=" + written);
                notifyFlowVideoReady(target);
                reportVideoDownloadResult(videoUrl, true);
                publishFlowDownloadProgress("Готово · MP4 сохранён в " + flowRelativeMediaPath() + " и отправлен в чат");
                // Return Flow to its project composer after capture so the next prompt can run
                // in the same authenticated WebView without closing or recreating the chat.
                main.postDelayed(FlowBrowserPanel.this::restoreFlowProjectComposer, 1800L);
            } catch (Exception e) {
                reportVideoDownloadResult(videoUrl, false);
                Log.e("ASTRA-FLOW-DOWNLOAD", "Direct Flow MP4 download failed media=" + mediaId, e);
                String reason = e.getMessage();
                if (reason == null || reason.trim().isEmpty()) reason = e.getClass().getSimpleName();
                if (deferredAuthError) {
                    final String delayedReason = reason;
                    final long failedAt = System.currentTimeMillis();
                    main.postDelayed(() -> {
                        if (lastSuccessfulFlowDownloadAt < failedAt)
                            publishFlowDownloadProgress("Ссылка Flow устарела, и резервная загрузка не завершилась: " + delayedReason);
                    }, 9000L);
                } else {
                    publishFlowDownloadProgress("Ошибка скачивания: " + reason);
                }
            } finally {
                if (!published && target != null) {
                    try { host.getContentResolver().delete(target, null, null); }
                    catch (Exception ignored) {}
                }
                if (connection != null) connection.disconnect();
                directDownloads.remove(mediaId);
            }
        }

        @JavascriptInterface
        public synchronized boolean beginVideo(String mime, String fileName) {
            try {
                if (output != null) return false;
                String cleanMime = (mime == null || !mime.startsWith("video/")) ? "video/mp4" : mime.split(";")[0];
                ContentValues values = new ContentValues();
                String safeName = (fileName == null || !fileName.matches("[A-Za-z0-9_.-]+"))
                        ? "flow_" + System.currentTimeMillis() + ".mp4" : fileName;
                values.put(MediaStore.Video.Media.DISPLAY_NAME, safeName);
                values.put(MediaStore.Video.Media.MIME_TYPE, cleanMime);
                if (Build.VERSION.SDK_INT >= 29) {
                    values.put(MediaStore.Video.Media.RELATIVE_PATH, flowRelativeMediaPath());
                    values.put(MediaStore.Video.Media.IS_PENDING, 1);
                }
                target = host.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                if (target == null) throw new java.io.IOException("MediaStore insert failed");
                output = host.getContentResolver().openOutputStream(target, "w");
                if (output == null) throw new java.io.IOException("MediaStore stream unavailable");
                written = 0L;
                Log.i("ASTRA-FLOW-CAPTURE", "Video capture started: " + target);
                return true;
            } catch (Exception e) {
                Log.e("ASTRA-FLOW-CAPTURE", "beginVideo failed", e);
                cleanupVideo(true);
                return false;
            }
        }

        @JavascriptInterface
        public synchronized boolean appendChunk(String base64) {
            try {
                if (output == null || base64 == null) return false;
                byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                if (bytes.length == 0) return true;
                if (written + bytes.length > MAX_VIDEO_BYTES) throw new java.io.IOException("video exceeds 250 MB");
                output.write(bytes);
                written += bytes.length;
                return true;
            } catch (Exception e) {
                Log.e("ASTRA-FLOW-CAPTURE", "appendChunk failed", e);
                cleanupVideo(true);
                return false;
            }
        }

        @JavascriptInterface
        public synchronized boolean finishVideo() {
            try {
                if (output == null || target == null || written == 0L) throw new java.io.IOException("empty video");
                output.flush();
                output.close();
                output = null;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues ready = new ContentValues();
                    ready.put(MediaStore.Video.Media.IS_PENDING, 0);
                    if (host.getContentResolver().update(target, ready, null, null) <= 0)
                        throw new java.io.IOException("publish failed");
                }
                Uri saved = target;
                target = null;
                Log.i("ASTRA-FLOW-CAPTURE", "Video saved: " + saved + " bytes=" + written);
                notifyFlowVideoReady(saved);
                written = 0L;
                return true;
            } catch (Exception e) {
                Log.e("ASTRA-FLOW-CAPTURE", "finishVideo failed", e);
                cleanupVideo(true);
                return false;
            }
        }

        @JavascriptInterface
        public synchronized void failVideo(String reason) {
            Log.w("ASTRA-FLOW-CAPTURE", "Page capture failed: " + reason);
            cleanupVideo(true);
        }

        private void cleanupVideo(boolean deleteTarget) {
            try { if (output != null) output.close(); } catch (Exception ignored) {}
            output = null;
            if (deleteTarget && target != null) {
                try { host.getContentResolver().delete(target, null, null); } catch (Exception ignored) {}
            }
            target = null;
            written = 0L;
        }
    }

    private void installNetworkDiagnostics() {
        if (webView == null || host.isFinishing() || host.isDestroyed()) return;
        String js = "(function(){try{"
            + "if(window.__astraFlowNetDiagInstalled)return 'already-installed';"
            + "window.__astraFlowNetDiagInstalled=true;"
            + "const report=(src,value)=>{try{if(value==null)return;const text=typeof value==='string'?value:JSON.stringify(value);"
            + "const re=/https:\\/\\/flow-content\\.google\\/video\\/[^\\\"'\\\\\\s<>]+/g;"
            + "let m;while((m=re.exec(text))!==null){try{window.ASTRAFlowVideo.reportNetworkCandidate(m[0],src);}catch(e){}}"
            + "}catch(e){}};"
            + "const originalFetch=window.fetch;"
            + "if(originalFetch){window.fetch=function(){const args=arguments;let requestUrl='';try{const q=args[0];requestUrl=typeof q==='string'?q:(q&&q.url)||'';}catch(e){}"
            + "const promise=originalFetch.apply(this,args);promise.then(response=>{try{"
            + "if(requestUrl)report('fetch-request',requestUrl);"
            + "const type=response.headers&&response.headers.get('content-type')||'';"
            + "if(/json|text|javascript/i.test(type))response.clone().text().then(body=>report('fetch-response',body));"
            + "}catch(e){}}).catch(()=>{});return promise;};}"
            + "const XHR=window.XMLHttpRequest;"
            + "if(XHR&&XHR.prototype){const oldOpen=XHR.prototype.open;const oldSend=XHR.prototype.send;"
            + "XHR.prototype.open=function(method,url){this.__astraFlowUrl=String(url||'');return oldOpen.apply(this,arguments);};"
            + "XHR.prototype.send=function(){this.addEventListener('load',function(){try{"
            + "if(this.__astraFlowUrl)report('xhr-request',this.__astraFlowUrl);"
            + "if(this.responseType===''||this.responseType==='text')report('xhr-response',this.responseText);"
            + "else if(this.responseType==='json')report('xhr-response',this.response);"
            + "}catch(e){}},{once:true});return oldSend.apply(this,arguments);};}"
            + "return 'network-diagnostics-installed';"
            + "}catch(e){return 'network-diagnostics-error:'+String(e);}})()";
        webView.evaluateJavascript(js, value ->
                Log.i("ASTRA-FLOW-NET", "Network diagnostics setup=" + value));
    }

    private String videoCaptureScanScript() {
        return "(function(){try{window.__astraFlowVideoScan&&window.__astraFlowVideoScan();return 'scan';}catch(e){return String(e);}})()";
    }

    private void installVideoCapture() {
        if (webView == null || host.isFinishing() || host.isDestroyed()) return;
        String js = "(function(){"
            + "if(window.__astraFlowVideoCaptureInstalled){window.__astraFlowVideoScan&&window.__astraFlowVideoScan();return 'already-installed-rescanned';}"
            + "window.__astraFlowVideoCaptureInstalled=true;"
            + "window.__astraFlowCaptureDone=window.__astraFlowCaptureDone||new Set();"
            + "window.__astraFlowCaptureBusy=window.__astraFlowCaptureBusy||new Set();"
            + "const observed=window.__astraFlowObservedRoots=window.__astraFlowObservedRoots||new WeakSet();"
            + "function isUuid(x){return typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(x);}"
            + "function scanEnd(t,start){let d=0,q=false,e=false;for(let i=start;i<t.length;i++){const c=t[i];if(q){if(e)e=false;else if(c==='\\\\')e=true;else if(c==='\\\"')q=false;continue;}if(c==='\\\"')q=true;else if(c==='['||c==='{')d++;else if(c===']'||c==='}'){d--;if(d===0)return i+1;}}return -1;}"
            + "function walkFrames(node,rpc,out){if(!Array.isArray(node))return;if(node[0]==='wrb.fr'&&node[1]===rpc&&typeof node[2]==='string'){try{out.push(JSON.parse(node[2]));}catch(e){}}for(const x of node)walkFrames(x,rpc,out);}"
            + "function parseBatch(t,rpc){if(t.startsWith(\")]}'\")){const n=t.indexOf('\\n');t=n<0?'':t.slice(n+1);}const out=[];let i=0;while(i<t.length){const p=t.indexOf('[',i);if(p<0)break;const e=scanEnd(t,p);if(e<0)break;try{walkFrames(JSON.parse(t.slice(p,e)),rpc,out);}catch(x){}i=e;}if(!out.length)throw new Error('Flow не вернул ответ RPC '+rpc);return out[0];}"
            + "function collectUrls(n,out,depth){out=out||[];depth=depth||0;if(depth>40||n==null)return out;if(typeof n==='string'){if(n.startsWith('https://')||n.startsWith('http://'))out.push(n);}else if(Array.isArray(n)){n.forEach(x=>collectUrls(x,out,depth+1));}else if(typeof n==='object'){Object.keys(n).forEach(k=>collectUrls(n[k],out,depth+1));}return out;}"
            + "function pairTime(x){if(!Array.isArray(x)||x.length<1||typeof x[0]!=='number')return 0;const sec=x[0];if(sec>1000000000&&sec<4000000000)return sec*1000+(typeof x[1]==='number'?x[1]/1000000:0);return 0;}"
            + "async function flowRpc(rpc,inner){const w=window.WIZ_global_data||{};let at=w.SNlM0e,sid=String(w.FdrFJe||''),bl=w.cfb2h||'';if(!at)throw new Error('Нет токена сессии Flow. Перезагрузи страницу проекта.');"
            + "const seen=performance.getEntriesByType('resource').map(e=>e.name).filter(n=>n.includes('/data/batchexecute'));const pref=(location.pathname.match(/^\\/u\\/\\d+/)||[])[0]||'';const paths=[];"
            + "if(seen.length){try{paths.push(new URL(seen[seen.length-1]).pathname);}catch(e){}}"
            + "paths.push(pref+'/_/AiSandboxAngularFrontend/data/batchexecute',pref+'/_/FlowUi/data/batchexecute');if(pref)paths.push('/_/AiSandboxAngularFrontend/data/batchexecute');"
            + "const unique=[...new Set(paths)];const hl=(document.documentElement.lang||navigator.language||'en').split('-')[0];let last='не удалось обратиться к Flow';"
            + "for(const path of unique){try{const reqid=Math.floor(Math.random()*900000)+100000;const query=path+'?rpcids='+encodeURIComponent(rpc)+'&source-path='+encodeURIComponent(location.pathname||'/')+'&bl='+encodeURIComponent(bl)+'&f.sid='+encodeURIComponent(sid)+'&hl='+encodeURIComponent(hl)+'&_reqid='+reqid+'&rt=c';"
            + "const payload=JSON.stringify([[[rpc,JSON.stringify(inner),null,'generic']]]);const response=await fetch(query,{method:'POST',credentials:'include',headers:{'content-type':'application/x-www-form-urlencoded;charset=UTF-8','x-same-domain':'1'},body:new URLSearchParams({'f.req':payload,at})});"
            + "const body=await response.text();if(response.status===404){last='RPC Flow: HTTP 404';continue;}if(body.trimStart().startsWith('<'))throw new Error('Flow вернул страницу входа. Проверь авторизацию Google.');if(!response.ok)throw new Error('RPC '+rpc+': HTTP '+response.status);return parseBatch(body,rpc);"
            + "}catch(e){last=String(e.message||e);}}throw new Error(last);}"
            + "async function requestProjectVideo(){if(window.__astraFlowRpcBusy)return;const match=location.pathname.match(/\\/project\\/([0-9a-f-]{36})/i);if(!match){window.ASTRAFlowVideo.reportDownloadProgress('Не найден ID открытого проекта Flow');return;}window.__astraFlowRpcBusy=true;"
            + "try{window.ASTRAFlowVideo.reportDownloadProgress('Читаю список материалов проекта…');const projectId=match[1];const listing=await flowRpc('Zzl0ze',['projects/'+projectId,null,null,null,[1]]);"
            + "const entries=new Map(),records=new Map(),trashed=new Set();let order=0;function walk(n,depth){if(!Array.isArray(n)||depth>40)return;order++;"
            + "if(n.length>=4&&isUuid(n[0])&&Array.isArray(n[3])&&n[3].length>=5&&isUuid(n[3][4])){const d=n[3];if(d[2]===true)trashed.add(d[4]);else entries.set(d[4],{title:typeof d[0]==='string'?d[0]:'',time:pairTime(d[6])||pairTime(d[1]),order});}"
            + "if(n.length>=6&&n.length<=10&&isUuid(n[0])&&isUuid(n[1])&&isUuid(n[2])&&Array.isArray(n[5])){const urls=collectUrls(n);const video=(n.length>=8&&n[7]!=null)||urls.some(u=>u.includes('flow-content.google/video/'));if(video&&!records.has(n[0]))records.set(n[0],{id:n[0],order,urls});}"
            + "n.forEach(x=>walk(x,depth+1));}walk(listing,0);const candidates=[];for(const [id,record] of records){const entry=entries.get(id)||{};candidates.push({id,title:entry.title||'flow_'+id.slice(0,8),time:entry.time||0,order:entry.order||record.order});}"
            + "for(let i=candidates.length-1;i>=0;i--)if(trashed.has(candidates[i].id))candidates.splice(i,1);"
            + "if(!candidates.length)throw new Error('В проекте не найдено готовое видео (найдено записей: '+records.size+'). Открой готовый результат и повтори.');"
            + "candidates.sort((a,b)=>(b.time-a.time)||(a.order-b.order));const item=candidates[0];window.ASTRAFlowVideo.reportDownloadProgress('Найдено видео. Получаю оригинальный MP4…');"
            + "const resolved=await flowRpc('as29s',[item.id]);const links=collectUrls(resolved).filter(u=>u.startsWith('https://flow-content.google/video/'));if(!links.length)throw new Error('Flow не выдал прямую ссылку на MP4 (as29s).');"
            + "if(!window.ASTRAFlowVideo.downloadResolvedVideo(item.id,links[0],item.title)){throw new Error('ASTRA отклонила прямую ссылку на видео.');}"
            + "}catch(e){const reason=String(e&&e.message||e).slice(0,200);window.ASTRAFlowVideo.reportDownloadProgress('Ошибка: '+reason);console.error('ASTRA_FLOW_RPC_DOWNLOAD:'+reason);const failedPreview=window.__astraFlowRpcLastPreview;setTimeout(()=>{if(window.__astraFlowRpcLastPreview===failedPreview)window.__astraFlowRpcLastPreview=null;},10000);}"
            + "finally{window.__astraFlowRpcBusy=false;}}"
            + "async function capture(v){let u='';try{u=v.currentSrc||v.src||'';if(!u){const s=v.querySelector('source[src]');u=s?s.src:'';}"
            + "if(!u||window.__astraFlowCaptureDone.has(u)||window.__astraFlowCaptureBusy.has(u))return;"
            + "if(!u.startsWith('blob:')&&!u.startsWith('https://flow-content.google/video/')&&!u.startsWith('https://flow.google.com/asb/')&&!u.startsWith('https://labs.google/asb/'))return;"
            + "window.__astraFlowCaptureBusy.add(u);"
            + "if(u.startsWith('https://flow.google.com/asb/')||u.startsWith('https://labs.google/asb/')){window.__astraFlowCaptureBusy.delete(u);if(window.__astraFlowRpcLastPreview!==u){window.__astraFlowRpcLastPreview=u;requestProjectVideo();}return;}"
            + "if(u.startsWith('https://flow-content.google/video/')){if(!window.ASTRAFlowVideo.downloadVideo(u)){window.__astraFlowCaptureBusy.delete(u);console.warn('ASTRA_FLOW_DOWNLOAD_QUEUE_REJECTED');}return;}"
            + "const r=await fetch(u,{credentials:'include'});if(!r.ok)throw new Error('media_http_'+r.status);"
            + "const b=await r.blob();if(!b.size)throw new Error('empty_media_blob');if(!/^video\\//i.test(b.type||'')&&!u.startsWith('blob:'))throw new Error('unexpected_media_type_'+(b.type||'unknown'));"
            + "if(!window.ASTRAFlowVideo.beginVideo(b.type||'video/mp4','flow_'+Date.now()+'.mp4'))throw new Error('native_begin_failed');"
            + "const size=48*1024;for(let i=0;i<b.size;i+=size){const a=new Uint8Array(await b.slice(i,Math.min(i+size,b.size)).arrayBuffer());"
            + "let bin='';for(let j=0;j<a.length;j++)bin+=String.fromCharCode(a[j]);"
            + "if(!window.ASTRAFlowVideo.appendChunk(btoa(bin)))throw new Error('native_chunk_failed_'+i);}"
            + "if(!window.ASTRAFlowVideo.finishVideo())throw new Error('native_finish_failed');"
            + "window.__astraFlowCaptureDone.add(u);window.__astraFlowCaptureBusy.delete(u);"
            + "}catch(e){window.__astraFlowCaptureBusy.delete(u);try{window.ASTRAFlowVideo.failVideo(String(e));}catch(x){}"
            + "console.error('ASTRA_FLOW_VIDEO_CAPTURE:'+e);}}"
            + "function scanRoot(root){if(!root)return;try{root.querySelectorAll('video').forEach(v=>{if(v.readyState>=1)capture(v);});"
            + "if(!observed.has(root)){observed.add(root);new MutationObserver(()=>window.__astraFlowVideoScan()).observe(root,{childList:true,subtree:true,attributes:true,attributeFilter:['src']});}"
            + "root.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)scanRoot(n.shadowRoot);});"
            + "root.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)scanRoot(f.contentDocument);}catch(e){}});"
            + "}catch(e){console.warn('ASTRA_FLOW_SCAN_ROOT:'+e);}}"
            + "window.__astraFlowVideoScan=function(){scanRoot(document);try{performance.getEntriesByType('resource').forEach(e=>{const u=e.name||'';if(u.startsWith('https://flow-content.google/video/')&&!window.__astraFlowCaptureDone.has(u)&&!window.__astraFlowCaptureBusy.has(u)){window.__astraFlowCaptureBusy.add(u);window.ASTRAFlowVideo.reportNetworkCandidate(u,'performance-resource');}});}catch(e){}};"
            + "window.__astraFlowVideoDownloadResult=function(u,ok){if(!u)return;if(window.__astraFlowCaptureBusy)window.__astraFlowCaptureBusy.delete(u);"
            + "if(ok)window.__astraFlowCaptureDone.add(u);else console.warn('ASTRA_FLOW_DIRECT_DOWNLOAD_FAILED; retrying');};"
            + "window.__astraFlowVideoScan();setInterval(window.__astraFlowVideoScan,2500);"
            + "return 'video-capture-installed-shadow-aware-retryable';})()";
        webView.evaluateJavascript(js, value -> Log.i("ASTRA-FLOW-CAPTURE", "Capture bridge setup=" + value));
    }

    public void submitPrompt(String prompt) {
        if (prompt == null || prompt.trim().isEmpty() || host.isFinishing()) return;
        pendingPrompt = prompt.trim();
        promptInjected = false;
        automationAttempts = 0;
        backgroundRequested = true;
        generationState = "queued";
        generationStartedAt = 0L;
        lastSuccessfulFlowDownloadAt = 0L;
        autoOpenAttempts = 0;
        autoOpenCompleted = false;
        baselineFlowTileCount = -1;
        if (pageLoaded) main.postDelayed(FlowBrowserPanel.this::attemptFlowAutomation, 500L);
    }

    public void openUrl(String url) {
        main.post(() -> {
            if (webView != null && url != null && !url.isEmpty()) {
                webView.loadUrl(url);
            }
        });
    }

    public void openUrlInBackground(String url) {
        main.post(() -> {
            if (webView != null && url != null && !url.isEmpty()) {
                hideAfterPageLoad = false;
                webView.loadUrl(url);
                main.postDelayed(() -> {
                    if (!host.isFinishing() && !host.isDestroyed()) {
                        setVisibility(View.VISIBLE);
                        Log.i("ASTRA-FLOW", "Background mode: moved task to back after load start");
                    }
                }, 250L);
            }
        });
    }

    public void reloadInBackground() {
        main.post(() -> {
            if (webView == null || host.isFinishing() || host.isDestroyed()) {
                Log.w("ASTRA-FLOW", "reloadInBackground: WebView unavailable");
                return;
            }

            reloadMoveToBackAfterLoad = true;
            Log.i("ASTRA-FLOW", "Background reload requested: url=" + webView.getUrl());
            webView.reload();
        });
    }

    public void evaluate(String script, android.webkit.ValueCallback<String> callback) {
        main.post(() -> {
            if (webView == null) {
                callback.onReceiveValue(null);
                return;
            }
            webView.evaluateJavascript(script, callback);
        });
    }

    public String statusJson() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return statusJsonOnMain();
        }
        final Object lock = new Object();
        final String[] result = new String[1];
        final boolean[] done = new boolean[1];
        main.post(() -> {
            String json = statusJsonOnMain();
            synchronized (lock) {
                result[0] = json;
                done[0] = true;
                lock.notifyAll();
            }
        });
        synchronized (lock) {
            try {
                if (!done[0]) lock.wait(3000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "{\"ok\":false,\"error\":\"interrupted\"}";
            }
        }
        return done[0] ? result[0]
                : "{\"ok\":false,\"error\":\"flow_status_timeout\"}";
    }

    private String statusJsonOnMain() {
        if (webView == null) {
            return "{\"ok\":true,\"ready\":false,\"state\":\"stopped\"}";
        }

        String url = webView.getUrl();
        String title = webView.getTitle();
        long diagAge = lastDiagAt == 0L ? -1L
                : android.os.SystemClock.elapsedRealtime() - lastDiagAt;

        return "{\"ok\":true,\"ready\":"
                + (url != null && !url.isEmpty() && !"about:blank".equals(url))
                + ",\"url\":\"" + esc(url)
                + "\",\"title\":\"" + esc(title)
                + "\",\"lifecycle\":\"" + esc(lastLifecycleEvent)
                + "\",\"diagPollCount\":" + diagPollCount
                + ",\"lastDiagAgeMs\":" + diagAge
                + ",\"generationState\":\"" + esc(generationState) + "\""
                + ",\"generationObserverPolls\":" + generationObserverPolls
                + ",\"generationEvidence\":\"" + esc(generationEvidence) + "\""
                + ",\"pageDiag\":\"" + esc(lastPageDiag) + "\"}";
    }

    public void minimizeFlow() { main.post(() -> setVisibility(View.GONE)); }

    public void closeFlow() { dispose(); }







    // When the user returns to Flow after generation, open the newest project tile
    // automatically. The existing video bridge then downloads video.currentSrc.
    private void tryAutoOpenLatestFlowVideo() {
        String currentProjectUrl = webView == null ? null : webView.getUrl();
        if (currentProjectUrl != null && currentProjectUrl.contains("/project/")) {
            flowProjectUrlBeforeAutoOpen = currentProjectUrl;
        }
        if (webView == null || host.isFinishing() || host.isDestroyed() || autoOpenCompleted) return;
        if (++autoOpenAttempts > 20) {
            Log.w("ASTRA-FLOW-AUTOOPEN", "No ready video tile after resume; attempts=" + autoOpenAttempts);
            return;
        }
        String js = "(function(){try{if(!location.href.includes('/project/'))return 'NOT_PROJECT';"
            + "if(window.__astraFlowCardOpenPending)return 'CLICK_PENDING';const roots=[],seen=new Set();"
            + "function collect(r){if(!r||seen.has(r))return;seen.add(r);roots.push(r);try{r.querySelectorAll('*').forEach(n=>{if(n.shadowRoot)collect(n.shadowRoot);});r.querySelectorAll('iframe').forEach(f=>{try{if(f.contentDocument)collect(f.contentDocument);}catch(e){}});}catch(e){}}collect(document);"
            + "const cards=[];roots.forEach(r=>{try{r.querySelectorAll('flow-grid-tile-container flow-video-tile,flow-video-tile').forEach(t=>{const b=t.getBoundingClientRect(),s=getComputedStyle(t);if(b.width>0&&b.height>0&&s.display!=='none'&&s.visibility!=='hidden')cards.push(t);});}catch(e){}});"
            + "if(!cards.length)return 'NO_CARD';const t=cards[0],target=t.closest('button,[role=button]')||t;window.__astraFlowCardOpenPending=true;setTimeout(()=>{window.__astraFlowCardOpenPending=false;},4000);"
            + "try{target.click();}catch(e){}if(!target.matches('button,[role=button]')){try{t.click();}catch(e){}}return 'OPENED:'+cards.length;"
            + "}catch(e){window.__astraFlowCardOpenPending=false;return 'ERROR:'+String(e);}})()";
        webView.evaluateJavascript(js, value -> {
            String result = value == null ? "" : value;
            Log.i("ASTRA-FLOW-AUTOOPEN", "attempt=" + autoOpenAttempts + " result=" + result);
            if (result.contains("OPENED") || result.contains("ALREADY_OPEN")) {
                autoOpenCompleted = true;
                main.postDelayed(() -> {
                    if (webView != null && !host.isFinishing() && !host.isDestroyed()) {
                        webView.evaluateJavascript(videoCaptureScanScript(), null);
                        main.postDelayed(FlowBrowserPanel.this::installVideoCapture, 900L);
                    }
                }, 1200L);
            } else if (result.contains("NOT_PROJECT")) {
                Log.w("ASTRA-FLOW-AUTOOPEN", "Current page is not the Flow project grid");
            } else if (autoOpenAttempts < 20) {
                main.postDelayed(FlowBrowserPanel.this::tryAutoOpenLatestFlowVideo, 1500L);
            }
        });
    }


    /**
     * The result-card click can leave Flow on its video viewer. Restore the
     * same project composer after the MP4 has been safely published so the
     * next submitPrompt() sees the same controls as the first generation.
     * This deliberately keeps the existing WebView, cookies and download bridge.
     */
    private void restoreFlowProjectComposer() {
        if (webView == null || host.isFinishing() || host.isDestroyed()) return;
        final String projectUrl = flowProjectUrlBeforeAutoOpen;
        String inspect = "(function(){try{"
            + "const e=Array.from(document.querySelectorAll('[role=textbox]')).find(x=>x.getAttribute('aria-label')==='Что вы хотите создать?')||document.querySelector('.ProseMirror[contenteditable=true]');"
            + "return e?'COMPOSER_READY':'COMPOSER_MISSING';"
            + "}catch(e){return 'CHECK_ERROR:'+String(e);}})()";
        webView.evaluateJavascript(inspect, value -> {
            if (webView == null || host.isFinishing() || host.isDestroyed()) return;
            String state = value == null ? "" : value;
            if (state.contains("COMPOSER_READY")) {
                Log.i("ASTRA-FLOW-SESSION", "Project composer already ready for next generation");
                return;
            }
            String currentUrl = webView.getUrl();
            if (projectUrl != null && !projectUrl.isEmpty()
                    && currentUrl != null && !currentUrl.equals(projectUrl)) {
                Log.i("ASTRA-FLOW-SESSION", "Returning from result viewer to saved Flow project route");
                webView.loadUrl(projectUrl);
                return;
            }
            String backScript = "(function(){try{"
                + "const buttons=Array.from(document.querySelectorAll('button,[role=button]'));"
                + "const back=buttons.find(b=>{const v=((b.getAttribute('aria-label')||'')+' '+(b.getAttribute('title')||'')+' '+(b.innerText||'')).toLowerCase().trim();return v==='back'||v==='назад'||v.includes('go back')||v.includes('вернуться к проекту');});"
                + "if(back){back.click();return 'BACK_BUTTON_CLICKED';}"
                + "if(history.length>1){history.back();return 'HISTORY_BACK';}"
                + "return 'NO_BACK_CONTROL';"
                + "}catch(e){return 'BACK_ERROR:'+String(e);}})()";
            webView.evaluateJavascript(backScript, result -> {
                Log.i("ASTRA-FLOW-SESSION", "Composer restore fallback=" + result);
                main.postDelayed(() -> {
                    if (webView != null && !host.isFinishing() && !host.isDestroyed()) {
                        webView.evaluateJavascript(inspect, check -> {
                            Log.i("ASTRA-FLOW-SESSION", "Composer after restore=" + check);
                        });
                    }
                }, 1200L);
            });
        });
    }



    private static String esc(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    /**
     * Bring the authenticated WebView above ASTRA for interactive sign-in.
     */
    public void showForLogin() {
        SitePanelVisibility.showForLogin(host, this);
        onHostResume();
    }

    /** Return to ASTRA without destroying the authenticated Flow session. */
    private void hideForChat() {
        if (webView != null) webView.evaluateJavascript(
            "(function(){document.querySelectorAll('video,audio').forEach(m=>{try{m.pause();m.muted=true;}catch(e){}});return 'media-paused';})()", null);
        SitePanelVisibility.hideForChat(host, this);
        onHostPause();
    }

    private void logProfileDiagnostics(String phase, WebView view, String pageUrl) {
        if (siteProfile == null || siteProfile.webViewProfileName == null) return;
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                Log.w("ASTRA-FLOW-PROFILE", phase + ": MULTI_PROFILE unsupported");
                return;
            }
            ProfileStore store = ProfileStore.getInstance();
            Profile expected = store.getProfile(siteProfile.webViewProfileName);
            Profile assigned = view == null ? null : WebViewCompat.getProfile(view);
            String assignedName = assigned == null ? "null" : assigned.getName();
            android.webkit.CookieManager cookies = expected == null ? null : expected.getCookieManager();
            boolean accountsCookie = cookies != null && cookies.getCookie("https://accounts.google.com/") != null;
            boolean googleCookie = cookies != null && cookies.getCookie("https://www.google.com/") != null;
            boolean flowCookie = cookies != null && cookies.getCookie("https://flow.google.com/") != null;
            Log.i("ASTRA-FLOW-PROFILE", phase
                    + " expected=" + siteProfile.webViewProfileName
                    + " exists=" + (expected != null)
                    + " assigned=" + assignedName
                    + " names=" + store.getAllProfileNames()
                    + " cookies(accounts/google/flow)=" + accountsCookie + "/" + googleCookie + "/" + flowCookie
                    + " page=" + (pageUrl == null ? "" : pageUrl));
        } catch (Exception e) {
            Log.w("ASTRA-FLOW-PROFILE", phase + " diagnostic failed: " + e.getClass().getSimpleName());
        }
    }

    public void onHostPause() {
        lastLifecycleEvent = "onPause";
        logProfileDiagnostics("onPause", webView, webView == null ? null : webView.getUrl());
        // Flush the account-specific cookie jar before ASTRA backgrounds or replaces the panel.
        SiteWebViewFactory.flushSession(webView, siteProfile);
        if (webView != null) webView.onPause();
    }
    public void onHostResume() {
        lastLifecycleEvent = "onResume";
        if (webView != null) { webView.onResume(); webView.resumeTimers(); }
    }
    public void dispose() {
        lastLifecycleEvent = "onDestroy";
        logProfileDiagnostics("dispose", webView, webView == null ? null : webView.getUrl());
        main.removeCallbacks(diagPoll);
        main.removeCallbacks(generationObserver);
        // Flush once more before destroying the WebView so the named profile survives process restart.
        SiteWebViewFactory.flushSession(webView, siteProfile);
        if (flowWakeLock != null && flowWakeLock.isHeld()) flowWakeLock.release();
        flowWakeLock = null;
        if (webView != null) { webView.stopLoading(); webView.destroy(); webView = null; }
        flowDownloadExecutor.shutdown();
        setVisibility(View.GONE);
    }

}