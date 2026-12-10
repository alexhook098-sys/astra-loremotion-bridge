package com.astra.publicapp;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.util.Log;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * LoreMotion's existing website embedded in ASTRA V2.
 * The WebView is retained when the user returns to chat, preserving cookies and page state.
 * This first integration deliberately does not alter LoreMotion's generation workflow.
 */
public final class LoreMotionBrowserPanel extends LinearLayout {
    public static final String LOREMOTION_URL = "https://loremotion.com/generate/";
    private final Activity host;
    private final LoreMotionVideoCaptureBridge captureBridge;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private WebView webView;
    private WebView popup;
    private TextView status;
    private boolean disposed;
    private int pageLoads;
    private final SharedPreferences settingsPrefs;
    private static final String SETTINGS_KEY = "form_settings_v1";

    public LoreMotionBrowserPanel(Activity host, GeneratorResultListener listener) {
        super(host);
        this.host = host;
        this.captureBridge = new LoreMotionVideoCaptureBridge(host, listener);
        this.settingsPrefs = host.getSharedPreferences("astra_loremotion", Activity.MODE_PRIVATE);
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF080B18);

        LinearLayout toolbar = new LinearLayout(host);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(8), dp(6), dp(8), dp(6));
        Button back = new Button(host);
        back.setText("←  НАЗАД В ЧАТ");
        back.setAllCaps(false);
        back.setTextSize(12);
        back.setTextColor(0xFFFFFFFF);
        back.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF6F55D9));
        back.setOnClickListener(v -> hideForChat());
        toolbar.addView(back, new LinearLayout.LayoutParams(-2, dp(44)));

        status = new TextView(host);
        status.setText("LoreMotion: подключение…");
        status.setTextColor(0xFFE5C7FF);
        status.setTextSize(11);
        status.setPadding(dp(10), 0, 0, 0);
        toolbar.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
        addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        webView = new WebView(host);
        webView.setBackgroundColor(0xFF080B18);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        webView.addJavascriptInterface(captureBridge, "LoreMotionCapture");
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture,
                                                     android.os.Message resultMsg) {
                destroyPopup();
                popup = new WebView(host);
                WebSettings ps = popup.getSettings();
                ps.setJavaScriptEnabled(true);
                ps.setDomStorageEnabled(true);
                ps.setJavaScriptCanOpenWindowsAutomatically(true);
                ps.setUserAgentString(webView.getSettings().getUserAgentString());
                popup.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                        return false;
                    }
                });
                popup.setWebChromeClient(new WebChromeClient());
                ((WebView.WebViewTransport) resultMsg.obj).setWebView(popup);
                resultMsg.sendToTarget();
                status.setText("LoreMotion: открыто дополнительное окно");
                return true;
            }
            @Override public void onCloseWindow(WebView window) {
                if (window == popup) destroyPopup();
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
                status.setText("LoreMotion: загрузка страницы…");
                Log.i("ASTRA-LOREMOTION", "page_started url=" + safeUrl(url));
            }
            @Override public void onPageFinished(WebView view, String url) {
                pageLoads++;
                status.setText("LoreMotion: сайт открыт · загрузок " + pageLoads);
                CookieManager.getInstance().flush();
                Log.i("ASTRA-LOREMOTION", "page_ready url=" + safeUrl(url) + " loads=" + pageLoads);
                restoreSiteSettings();
                installVideoObserver();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }
        });
        addView(webView, new LinearLayout.LayoutParams(-1, 0, 1f));
        setVisibility(View.GONE);
        webView.loadUrl(LOREMOTION_URL);
        Log.i("ASTRA-LOREMOTION", "embedded panel created");
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String safeUrl(String value) {
        if (value == null) return "";
        try {
            android.net.Uri u = android.net.Uri.parse(value);
            return u.getScheme() + "://" + u.getHost() + u.getPath();
        } catch (Exception e) { return "url_unavailable"; }
    }

    public void showForLogin() {
        if (disposed) return;
        setVisibility(View.VISIBLE);
        View layer = getParent() instanceof View ? (View) getParent() : null;
        if (layer != null) {
            layer.setAlpha(1f);
            layer.setVisibility(View.VISIBLE);
            layer.setClickable(true);
            layer.setFocusable(true);
            layer.bringToFront();
            if (host instanceof MainActivity) {
                View ui = ((MainActivity) host).visibleRootView();
                if (ui != null && layer.getParent() instanceof android.view.ViewGroup)
                    ((android.view.ViewGroup) layer.getParent()).bringChildToFront(ui);
                layer.bringToFront();
            }
        }
        onHostResume();
        if (webView != null && webView.getUrl() == null) webView.loadUrl(LOREMOTION_URL);
    }

    /** Hide only the panel; keep the WebView, cookies, login and current page alive. */
    public void hideForChat() {
        saveSiteSettings();
        View layer = getParent() instanceof View ? (View) getParent() : null;
        if (layer != null) {
            layer.setAlpha(0f);
            layer.setClickable(false);
            layer.setFocusable(false);
            if (layer.getParent() instanceof android.view.ViewGroup && host instanceof MainActivity) {
                View ui = ((MainActivity) host).visibleRootView();
                if (ui != null) ((android.view.ViewGroup) layer.getParent()).bringChildToFront(ui);
            }
        }
        setVisibility(View.GONE);
        onHostPause();
        Log.i("ASTRA-LOREMOTION", "returned to chat; WebView retained");
    }


    /**
     * Persist non-sensitive generation settings when returning to chat.
     * Match controls by stable DOM identity first; use the original index only
     * as a guarded fallback for sites that render anonymous native controls.
     * Text, email, password and file inputs are deliberately excluded.
     */
    private void saveSiteSettings() {
        if (webView == null || disposed) return;
        final String script = "(function(){try{"
            + "const q='select,input[type=range],input[type=number],input[type=radio],input[type=checkbox]';"
            + "const a=[...document.querySelectorAll(q)];"
            + "const out=a.map((e,i)=>({i,t:e.tagName.toLowerCase(),type:(e.type||'').toLowerCase(),"
            + "name:e.name||'',id:e.id||'',aria:e.getAttribute('aria-label')||'',"
            + "value:e.value,checked:!!e.checked,selected:e.tagName==='SELECT'?[...e.selectedOptions].map(o=>o.value):[]}));"
            + "return JSON.stringify({version:2,url:location.origin+location.pathname,controls:out});"
            + "}catch(e){return JSON.stringify({error:String(e)});}})()";
        webView.evaluateJavascript(script, raw -> {
            try {
                Object decoded = new org.json.JSONTokener(raw == null ? "null" : raw).nextValue();
                if (!(decoded instanceof String)) throw new IllegalStateException("No settings payload");
                JSONObject payload = new JSONObject((String) decoded);
                JSONArray values = payload.optJSONArray("controls");
                if (values == null || values.length() == 0) {
                    Log.i("ASTRA-LOREMOTION", "settings_save_skipped no_supported_controls");
                    if (status != null) status.setText("LoreMotion: стандартные настройки формы не найдены");
                    return;
                }
                settingsPrefs.edit().putString(SETTINGS_KEY, payload.toString()).apply();
                Log.i("ASTRA-LOREMOTION", "settings_saved version=2 controls=" + values.length());
                if (status != null) status.setText("LoreMotion: настройки сохранены · " + values.length());
            } catch (Exception e) {
                Log.w("ASTRA-LOREMOTION", "settings_save_failed " + e.getClass().getSimpleName());
                if (status != null) status.setText("LoreMotion: не удалось сохранить настройки");
            }
        });
    }

    private void restoreSiteSettings() {
        if (webView == null || disposed) return;
        final String saved = settingsPrefs.getString(SETTINGS_KEY, "");
        if (saved == null || saved.isEmpty()) {
            Log.i("ASTRA-LOREMOTION", "settings_restore_skipped no_saved_settings");
            return;
        }
        final String quoted = JSONObject.quote(saved);
        final String script = "(function(){try{"
            + "const data=JSON.parse(" + quoted + ");const saved=Array.isArray(data)?data:(data.controls||[]);"
            + "const q='select,input[type=range],input[type=number],input[type=radio],input[type=checkbox]';"
            + "const a=[...document.querySelectorAll(q)];let restored=0,missed=0;"
            + "for(const s of saved){let e=null;"
            + "if(s.id)e=document.getElementById(s.id);"
            + "if(!e&&s.name)e=a.find(x=>x.name===s.name&&((x.type||'').toLowerCase()===s.type));"
            + "if(!e&&s.aria)e=a.find(x=>(x.getAttribute('aria-label')||'')===s.aria);"
            + "if(!e&&Number.isInteger(s.i)){const candidate=a[s.i];if(candidate&&candidate.tagName.toLowerCase()===s.t&&((candidate.type||'').toLowerCase()===s.type))e=candidate;}"
            + "if(!e){missed++;continue;}"
            + "if(e.type==='radio'){if(e.value===s.value)e.checked=!!s.checked;else if(s.checked)e.checked=false;}"
            + "else if(e.type==='checkbox')e.checked=!!s.checked;"
            + "else if(e.tagName==='SELECT'&&Array.isArray(s.selected)&&s.selected.length){"
            + "for(const o of e.options)o.selected=s.selected.includes(o.value);"
            + "}else{const proto=e.tagName==='SELECT'?HTMLSelectElement.prototype:(e.type==='range'||e.type==='number'?HTMLInputElement.prototype:null);"
            + "const d=proto&&Object.getOwnPropertyDescriptor(proto,'value');if(d&&d.set)d.set.call(e,s.value);else e.value=s.value;}"
            + "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));restored++;}"
            + "return JSON.stringify({restored:restored,missed:missed,total:saved.length});"
            + "}catch(e){return JSON.stringify({error:String(e)});}})()";
        main.postDelayed(() -> {
            if (webView == null || disposed) return;
            webView.evaluateJavascript(script, result -> {
                Log.i("ASTRA-LOREMOTION", "settings_restore_result=" + result);
                if (status != null && result != null && result.contains("restored"))
                    status.setText("LoreMotion: проверка восстановления настроек выполнена");
            });
        }, 1100L);
    }


    /** Watch only LoreMotion's documented media host; never capture unrelated page URLs. */
    private void installVideoObserver() {
        if (webView == null || disposed) return;
        final String script = "(function(){try{if(window.__astraLoreMotionWatcher)return;window.__astraLoreMotionWatcher=true;"
            + "const seen=new Set();function scan(){try{"
            + "const urls=[];document.querySelectorAll('video').forEach(v=>{if(v.currentSrc)urls.push(v.currentSrc);if(v.src)urls.push(v.src);});"
            + "performance.getEntriesByType('resource').forEach(e=>{if(e.name)urls.push(e.name);});"
            + "urls.forEach(u=>{try{const x=new URL(u,location.href);if(x.protocol!=='https:'||x.hostname!=='videos.loremotion.com'||!/\\.mp4(?:$|[?#])/i.test(x.href)||seen.has(x.href))return;"
            + "seen.add(x.href);if(window.LoreMotionCapture&&window.LoreMotionCapture.downloadRemoteVideo)"
            + "window.LoreMotionCapture.downloadRemoteVideo(x.href,navigator.userAgent,location.href);"
            + "}catch(_){}});"
            + "}catch(_){}}scan();window.__astraLoreMotionTimer=setInterval(scan,2500);"
            + "new MutationObserver(scan).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['src']});"
            + "return 'watching';}catch(e){return String(e);}})()";
        webView.evaluateJavascript(script, result ->
                Log.i("ASTRA-LOREMOTION", "video_observer=" + result));
    }

    public void onHostResume() {
        if (webView != null) { webView.onResume(); webView.resumeTimers(); }
        if (popup != null) popup.onResume();
    }

    public void onHostPause() {
        if (webView != null) webView.onPause();
        if (popup != null) popup.onPause();
    }

    private void destroyPopup() {
        if (popup != null) {
            try { popup.stopLoading(); popup.destroy(); } catch (Exception ignored) { }
            popup = null;
        }
    }

    public void dispose() {
        if (disposed) return;
        disposed = true;
        destroyPopup();
        if (webView != null) {
            webView.evaluateJavascript("if(window.__astraLoreMotionTimer)clearInterval(window.__astraLoreMotionTimer);", null);
            webView.removeJavascriptInterface("LoreMotionCapture");
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.destroy();
            webView = null;
        }
        setVisibility(View.GONE);
    }
}
