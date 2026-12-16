package com.astra.publicapp;

import android.app.Activity;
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
                hideForBackground();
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
            js = "(function(){try{const b=Array.from(document.querySelectorAll('button,[role=button]')).find(x=>{const s=((x.getAttribute('aria-label')||'')+' '+(x.innerText||'')).toLowerCase();return s.includes('начать генерацию')||s.includes('generate');});if(!b||b.disabled)return 'WAIT';b.click();return 'GENERATE_CLICKED';}catch(e){return 'ERR:'+e;}})()";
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
                report("Запрос отправлен в Google 3 · ожидаю результат");
            } else {
                main.postDelayed(this::trySubmit, 1000L);
            }
        });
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
        setVisibility(GONE);
    }
}
