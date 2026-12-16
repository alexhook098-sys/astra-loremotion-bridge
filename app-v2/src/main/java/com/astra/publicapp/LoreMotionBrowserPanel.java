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
import android.webkit.JavascriptInterface;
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
public final class LoreMotionBrowserPanel extends LinearLayout implements SiteAdapter {
    public static final String LOREMOTION_URL = "https://loremotion.com/generate/";
    private final Activity host;
    private final LoreMotionVideoCaptureBridge captureBridge;
    private final GeneratorResultListener resultListener;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private WebView webView;
    private WebView popup;
    private TextView status;
    private boolean disposed;
    private boolean pageLoaded;
    private String pendingPrompt;
    private int promptAttempts;
    private int pageLoads;
    private boolean aspectPreparationStarted;
    private boolean aspectPreparationDone;
    private final SiteSettingsStore settingsStore;

    @Override public SiteProfile profile() { return SiteProfile.loreMotion(); }
    @Override public View panelView() { return this; }

    public LoreMotionBrowserPanel(Activity host, GeneratorResultListener listener) {
        super(host);
        this.host = host;
        this.resultListener = listener;
        this.captureBridge = new LoreMotionVideoCaptureBridge(host, listener);
        this.settingsStore = new SiteSettingsStore(host, SiteProfile.loreMotion().id);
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
        SiteWebViewFactory.configure(webView, SiteProfile.loreMotion());
        webView.addJavascriptInterface(captureBridge, "LoreMotionCapture");
        webView.addJavascriptInterface(new ProviderTaskBridge(), "ASTRALoreMotionTask");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture,
                                                     android.os.Message resultMsg) {
                destroyPopup();
                popup = new WebView(host);
                SiteWebViewFactory.configurePopup(popup, SiteProfile.loreMotion(),
                        webView.getSettings().getUserAgentString());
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
                pageLoaded = false;
                status.setText("LoreMotion: загрузка страницы…");
                Log.i("ASTRA-LOREMOTION", "page_started url=" + safeUrl(url));
            }
            @Override public void onPageFinished(WebView view, String url) {
                pageLoads++;
                status.setText("LoreMotion: сайт открыт · загрузок " + pageLoads);
                SiteWebViewFactory.flushSession();
                Log.i("ASTRA-LOREMOTION", "page_ready url=" + safeUrl(url) + " loads=" + pageLoads);
                pageLoaded = true;
                restoreSiteSettings();
                installSettingsPersistence();
                installSettingsDiagnostics();
                installVideoObserver();
                silencePageMedia();
                if (pendingPrompt != null) main.postDelayed(LoreMotionBrowserPanel.this::runPendingPrompt, 900L);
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
        SitePanelVisibility.showForLogin(host, this);
        onHostResume();
        if (webView != null && webView.getUrl() == null) webView.loadUrl(LOREMOTION_URL);
    }

    /** Keep site advertisements and previews silent; pause every player when the panel is hidden. */
    private void silencePageMedia() {
        if (webView == null || disposed) return;
        webView.evaluateJavascript("(function(){try{"
                + "const silence=m=>{try{m.muted=true;m.volume=0;m.pause();}catch(_){}};"
                + "document.querySelectorAll('video,audio').forEach(silence);"
                + "if(!window.__astraLoreMotionMediaGuard){window.__astraLoreMotionMediaGuard=true;"
                + "new MutationObserver(ms=>ms.forEach(m=>m.addedNodes&&m.addedNodes.forEach(n=>{"
                + "if(n&&n.matches&&n.matches('video,audio'))silence(n);"
                + "if(n&&n.querySelectorAll)n.querySelectorAll('video,audio').forEach(silence);"
                + "}))).observe(document.documentElement,{childList:true,subtree:true});"
                + "document.addEventListener('play',e=>{if(e.target&&/^(VIDEO|AUDIO)$/.test(e.target.tagName))silence(e.target);},true);"
                + "}return 'media-muted';}catch(e){return 'media-guard-error';}})()", null);
    }

    private void pausePageMedia() {
        silencePageMedia();
        if (popup != null) popup.evaluateJavascript("(function(){document.querySelectorAll('video,audio').forEach(m=>{try{m.muted=true;m.pause();}catch(_){}})})()", null);
    }

    /** Hide only the panel; keep the WebView, cookies, login and current page alive. */
    public void hideForChat() {
        saveSiteSettings();
        pausePageMedia();
        SitePanelVisibility.hideForChat(host, this);
        onHostPause();
        Log.i("ASTRA-LOREMOTION", "returned to chat; WebView retained");
    }


    /**
     * Persist non-sensitive generation settings when returning to chat.
     * Match controls by stable DOM identity first; use the original index only
     * as a guarded fallback for sites that render anonymous native controls.
     * Text, email, password and file inputs are deliberately excluded.
     */
    private static final String SETTINGS_SNAPSHOT_JS =
            "(function(){try{"
            + "const nq='select,input[type=range],input[type=number],input[type=radio],input[type=checkbox],input[type=color]';"
            + "const cq='[role=radio],[role=checkbox],[role=switch],button[aria-pressed],[aria-checked],[data-selected],[data-state=checked]';"
            + "const native=[...document.querySelectorAll(nq)].map((e,i)=>({i,t:e.tagName.toLowerCase(),type:(e.type||'').toLowerCase(),name:e.name||'',id:e.id||'',aria:e.getAttribute('aria-label')||'',value:e.value,checked:!!e.checked,selected:e.tagName==='SELECT'?[...e.selectedOptions].map(o=>o.value):[]}));"
            + "const visible=e=>!!(e&&e.getClientRects&&e.getClientRects().length&&getComputedStyle(e).display!=='none'&&getComputedStyle(e).visibility!=='hidden');"
            + "const custom=[...document.querySelectorAll(cq)].filter(visible).map((e,i)=>({i,tag:e.tagName.toLowerCase(),role:e.getAttribute('role')||'',id:e.id||'',aria:e.getAttribute('aria-label')||'',text:(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim().slice(0,100),pressed:e.getAttribute('aria-pressed'),checked:e.getAttribute('aria-checked'),selected:e.getAttribute('data-selected'),state:e.getAttribute('data-state')}));"
            + "const aspectButtons=[...document.querySelectorAll('button,[role=button]')].filter(visible);"
            + "const aspectButton=aspectButtons.find(e=>/^(16:9|9:16|1:1|4:3)$/.test((e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim())&&String(e.className||'').includes('bg-white')&&String(e.className||'').includes('text-black'));"
            + "const aspect=aspectButton?(aspectButton.innerText||aspectButton.textContent||'').replace(/\\s+/g,' ').trim():'';"
            + "return JSON.stringify({version:4,url:location.origin+location.pathname,controls:native,custom:custom,aspect:aspect});"
            + "}catch(e){return JSON.stringify({error:String(e)});}})()";

    private void saveSiteSettings() {
        if (webView == null || disposed) return;
        webView.evaluateJavascript(SETTINGS_SNAPSHOT_JS, raw -> {
            try {
                Object decoded = new org.json.JSONTokener(raw == null ? "null" : raw).nextValue();
                if (!(decoded instanceof String)) throw new IllegalStateException("No settings payload");
                JSONObject payload = new JSONObject((String) decoded);
                JSONArray nativeValues = payload.optJSONArray("controls");
                JSONArray customValues = payload.optJSONArray("custom");
                int count = (nativeValues == null ? 0 : nativeValues.length())
                        + (customValues == null ? 0 : customValues.length());
                String aspect = payload.optString("aspect", "");
                if (count == 0 && aspect.isEmpty()) {
                    Log.i("ASTRA-LOREMOTION", "settings_save_skipped no_supported_controls_or_aspect");
                    return;
                }
                boolean saved = settingsStore.save(payload.toString());
                Log.i("ASTRA-LOREMOTION", "settings_saved version=4 controls=" + count
                        + " aspect=" + aspect + " durable=" + saved);
                if (status != null) status.setText(saved
                        ? "LoreMotion: настройки сохранены · " + count
                        : "LoreMotion: ошибка записи настроек");
            } catch (Exception e) {
                Log.w("ASTRA-LOREMOTION", "settings_save_failed " + e.getClass().getSimpleName());
                if (status != null) status.setText("LoreMotion: не удалось сохранить настройки");
            }
        });
    }

    private void restoreSiteSettings() {
        if (webView == null || disposed) return;
        final String saved = settingsStore.load();
        if (saved == null || saved.isEmpty()) {
            Log.i("ASTRA-LOREMOTION", "settings_restore_skipped no_saved_settings");
            return;
        }
        final String quoted = JSONObject.quote(saved);
        final String script = "(function(){try{"
            + "const data=JSON.parse(" + quoted + ");"
            + "const nativeSaved=Array.isArray(data)?data:(data.controls||[]);"
            + "const customSaved=data.custom||[];"
            + "const nq='select,input[type=range],input[type=number],input[type=radio],input[type=checkbox],input[type=color]';"
            + "const cq='[role=radio],[role=checkbox],[role=switch],button[aria-pressed],[aria-checked],[data-selected],[data-state=checked]';"
            + "const a=[...document.querySelectorAll(nq)];let restored=0,missed=0,customRestored=0,customMissed=0;"
            + "for(const s of nativeSaved){let e=null;if(s.id)e=document.getElementById(s.id);"
            + "if(!e&&s.name)e=a.find(x=>x.name===s.name&&((x.type||'').toLowerCase()===s.type));"
            + "if(!e&&s.aria)e=a.find(x=>(x.getAttribute('aria-label')||'')===s.aria);"
            + "if(!e&&Number.isInteger(s.i)){const c=a[s.i];if(c&&c.tagName.toLowerCase()===s.t&&((c.type||'').toLowerCase()===s.type))e=c;}"
            + "if(!e){missed++;continue;}if(e.type==='radio'){if(e.value===s.value)e.checked=!!s.checked;else if(s.checked)e.checked=false;}"
            + "else if(e.type==='checkbox')e.checked=!!s.checked;"
            + "else if(e.tagName==='SELECT'&&Array.isArray(s.selected)&&s.selected.length){for(const o of e.options)o.selected=s.selected.includes(o.value);}"
            + "else{const p=e.tagName==='SELECT'?HTMLSelectElement.prototype:HTMLInputElement.prototype;const d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(e,s.value);else e.value=s.value;}"
            + "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));restored++;}"
            + "const c=[...document.querySelectorAll(cq)];"
            + "for(const s of customSaved){let e=null;if(s.id)e=document.getElementById(s.id);"
            + "if(!e&&s.role&&s.aria)e=c.find(x=>x.getAttribute('role')===s.role&&x.getAttribute('aria-label')===s.aria);"
            + "if(!e&&s.role&&s.text){const matches=c.filter(x=>x.getAttribute('role')===s.role&&(x.innerText||x.textContent||'').replace(/\\s+/g,' ').trim().slice(0,100)===s.text);if(matches.length===1)e=matches[0];}"
            + "if(!e){customMissed++;continue;}"
            + "const wanted=s.pressed==='true'||s.checked==='true'||s.selected==='true'||s.state==='checked';"
            + "const current=e.getAttribute('aria-pressed')==='true'||e.getAttribute('aria-checked')==='true'||e.getAttribute('data-selected')==='true'||e.getAttribute('data-state')==='checked';"
            + "if(wanted!==current)e.click();customRestored++;}"
            + "return JSON.stringify({restored:restored,missed:missed,customRestored:customRestored,customMissed:customMissed,total:nativeSaved.length+customSaved.length});"
            + "}catch(e){return JSON.stringify({error:String(e)});}})()";
        main.postDelayed(() -> {
            if (webView == null || disposed) return;
            webView.evaluateJavascript(script, result -> {
                Log.i("ASTRA-LOREMOTION", "settings_restore_result=" + result);
                if (status != null && result != null && result.contains("restored"))
                    status.setText("LoreMotion: настройки восстановлены");
            });
        }, 1100L);
    }

    /** Persist standard fields and explicitly stateful custom controls after user interaction. */
    private void installSettingsPersistence() {
        if (webView == null || disposed) return;
        final String script = "(function(){try{if(window.__astraLoreMotionSettingsHook)return 'settings-hook-active';"
            + "window.__astraLoreMotionSettingsHook=true;let timer=0;"
            + "function persist(){try{const snapshot=" + SETTINGS_SNAPSHOT_JS + ";"
            + "if(window.LoreMotionCapture)window.LoreMotionCapture.persistSettings(snapshot);}catch(e){console.warn('ASTRA settings persist',e);}}"
            + "function changed(e){const t=e&&e.target;if(!t)return;const q='select,input[type=range],input[type=number],input[type=radio],input[type=checkbox],input[type=color],[role=radio],[role=checkbox],[role=switch],button[aria-pressed],[aria-checked],[data-selected],[data-state=checked]';"
            + "const body=document.body.innerText||'';const sheet=body.includes('FORMAT')&&body.includes('ASPECT')&&body.includes('QUALITY');"
            + "if(!(t.closest&&t.closest(q))&&!(sheet&&t.closest&&t.closest('button,[role=button]')))return;clearTimeout(timer);timer=setTimeout(persist,260);}"
            + "document.addEventListener('change',changed,true);document.addEventListener('input',changed,true);document.addEventListener('click',changed,true);"
            + "return 'settings-hook-installed-v4';}catch(e){return 'settings-hook-error:'+e.message;}})()";
        webView.evaluateJavascript(script, result ->
                Log.i("ASTRA-LOREMOTION", "settings_persistence=" + result));
        // Restore only the saved Aspect choice when LoreMotion's Settings sheet opens.
        // Model, quality and length are deliberately never inspected or changed.
        String saved = settingsStore.load();
        String savedAspect = "";
        try { if (saved != null && !saved.isEmpty()) savedAspect = new JSONObject(saved).optString("aspect", ""); }
        catch (Exception ignored) { }
        if (!savedAspect.matches("(16:9|9:16|1:1|4:3)")) return;
        final String aspect = JSONObject.quote(savedAspect);
        final String restore = "(function(){try{if(window.__astraLoreMotionAspectRestoreHook)return 'aspect-hook-active';"
            + "window.__astraLoreMotionAspectRestoreHook=true;const wanted=" + aspect + ";let busy=false;"
            + "const norm=e=>(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim();"
            + "const visible=e=>!!(e&&e.getClientRects&&e.getClientRects().length&&getComputedStyle(e).display!=='none'&&getComputedStyle(e).visibility!=='hidden');"
            + "function restore(){if(busy)return;const body=document.body.innerText||'';if(!(body.includes('FORMAT')&&body.includes('ASPECT')&&body.includes('QUALITY')))return;"
            + "const buttons=[...document.querySelectorAll('button,[role=button]')].filter(visible);const target=buttons.find(e=>norm(e)===wanted);if(!target)return;"
            + "const selected=()=>String(target.className||'').includes('bg-white')&&String(target.className||'').includes('text-black');"
            + "busy=true;if(!selected())target.click();setTimeout(()=>{if(!selected()){busy=false;return;}"
            + "const done=buttons.find(e=>/^(done|готово)$/i.test(norm(e)));if(done)done.click();busy=false;"
            + "console.info('ASTRA_LOREMOTION_ASPECT_RESTORED',wanted,selected());},180);}"
            + "new MutationObserver(()=>restore()).observe(document.documentElement,{childList:true,subtree:true,attributes:true});"
            + "document.addEventListener('click',()=>setTimeout(restore,120),true);setTimeout(restore,500);return 'aspect-restore-hook-installed';"
            + "}catch(e){return 'aspect-restore-hook-error:'+e.message;}})()";
        webView.evaluateJavascript(restore, result ->
                Log.i("ASTRA-LOREMOTION-SETTINGS", "aspect_restore_hook=" + result));
    }

    /**
     * Temporary, read-only DOM diagnostics for LoreMotion's custom FORMAT sheet.
     * It records visible controls and their state markers after user interaction;
     * it does not click controls or change generation settings.
     */
    private void installSettingsDiagnostics() {
        if (webView == null || disposed) return;
        final String script = "(function(){try{if(window.__astraLoreMotionDiag)return 'settings-diag-active';"
            + "window.__astraLoreMotionDiag=true;let timer=0;"
            + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim();"
            + "const visible=e=>!!(e&&e.getClientRects&&e.getClientRects().length&&getComputedStyle(e).display!=='none'&&getComputedStyle(e).visibility!=='hidden');"
            + "function dump(){try{const all=[...document.querySelectorAll('button,[role=button],input,select,[role=radio],[role=switch],[role=slider],[aria-pressed],[aria-checked],[data-state],[data-selected]')].filter(visible);"
            + "const relevant=all.map((e,i)=>{const r=e.getBoundingClientRect();const text=norm((e.innerText||e.textContent||e.getAttribute('aria-label')||'').slice(0,100));"
            + "const parent=norm((e.parentElement&&e.parentElement.innerText)||'').slice(0,180);"
            + "return {i,tag:e.tagName.toLowerCase(),type:e.type||'',role:e.getAttribute('role')||'',text,parent,"
            + "id:e.id||'',name:e.getAttribute('name')||'',cls:String(e.className||'').slice(0,180),"
            + "ariaPressed:e.getAttribute('aria-pressed'),ariaChecked:e.getAttribute('aria-checked'),"
            + "dataState:e.getAttribute('data-state'),dataSelected:e.getAttribute('data-selected'),"
            + "value:e.value||'',checked:!!e.checked,disabled:!!e.disabled,"
            + "rect:[Math.round(r.x),Math.round(r.y),Math.round(r.width),Math.round(r.height)]};});"
            + "const body=norm(document.body.innerText||'');const sheet=body.includes('FORMAT')&&body.includes('ASPECT')&&body.includes('QUALITY');"
            + "if(sheet&&window.ASTRALoreMotionTask)window.ASTRALoreMotionTask.reportSettingsDiagnostics(JSON.stringify({kind:'loremotion_settings_dom',url:location.pathname,controls:relevant}));"
            + "}catch(e){console.warn('ASTRA settings diagnostic',e);}}"
            + "document.addEventListener('click',()=>{clearTimeout(timer);timer=setTimeout(dump,450);},true);"
            + "document.addEventListener('change',()=>{clearTimeout(timer);timer=setTimeout(dump,250);},true);"
            + "setTimeout(dump,1400);return 'settings-diag-installed';}catch(e){return 'settings-diag-error:'+e.message;}})()";
        webView.evaluateJavascript(script, result ->
                Log.i("ASTRA-LOREMOTION-SETTINGS", "diagnostic_install=" + result));
    }

    /** Submit a prompt while leaving all website-selected generation settings untouched. */
    public void submitPrompt(String prompt) {
        if (prompt == null || prompt.trim().isEmpty() || disposed) return;
        pendingPrompt = prompt.trim();
        promptAttempts = 0;
        aspectPreparationStarted = false;
        aspectPreparationDone = false;
        if (pageLoaded) main.postDelayed(this::runPendingPrompt, 350L);
        else status.setText("LoreMotion: жду загрузки сайта…");
    }

    private void runPendingPrompt() {
        if (webView == null || disposed || !pageLoaded || pendingPrompt == null
                || host.isFinishing() || host.isDestroyed()) return;
        if (!aspectPreparationDone) {
            if (!aspectPreparationStarted) {
                aspectPreparationStarted = true;
                prepareSavedAspectBeforePrompt();
            }
            return;
        }
        insertPendingPrompt();
    }

    /**
     * Before touching the prompt field, open LoreMotion's Settings only when a
     * saved Aspect exists. The existing page hook selects that Aspect and closes
     * the sheet. No model, quality or duration controls are queried or changed.
     */
    private void prepareSavedAspectBeforePrompt() {
        String saved = settingsStore.load();
        String aspect = "";
        try { if (saved != null && !saved.isEmpty()) aspect = new JSONObject(saved).optString("aspect", ""); }
        catch (Exception ignored) { }
        if (!aspect.matches("(16:9|9:16|1:1|4:3)")) {
            aspectPreparationDone = true;
            main.post(this::insertPendingPrompt);
            return;
        }
        status.setText("LoreMotion: применяю сохранённый формат " + aspect);
        final String script = "(function(){try{"
            + "const norm=e=>(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim().toLowerCase();"
            + "const visible=e=>!!(e&&e.getClientRects&&e.getClientRects().length&&getComputedStyle(e).display!=='none'&&getComputedStyle(e).visibility!=='hidden');"
            + "const body=document.body.innerText||'';const open=body.includes('FORMAT')&&body.includes('ASPECT')&&body.includes('QUALITY');"
            + "if(open)return 'SETTINGS_ALREADY_OPEN';"
            + "const controls=[...document.querySelectorAll('button,[role=button]')].filter(visible);"
            + "const candidates=controls.filter(e=>/(settings|настройки|options|параметры)/i.test(norm(e)+' '+(e.getAttribute('aria-label')||'')+' '+(e.getAttribute('title')||'')));"
            + "if(candidates.length!==1)return 'SETTINGS_TRIGGER_COUNT:'+candidates.length;"
            + "candidates[0].click();return 'SETTINGS_TRIGGER_CLICKED';"
            + "}catch(e){return 'ERROR:'+e.message;}})()";
        webView.evaluateJavascript(script, result -> {
            String value = result == null ? "" : result;
            Log.i("ASTRA-LOREMOTION-SETTINGS", "aspect_prepare=" + value);
            if (value.contains("SETTINGS_TRIGGER_CLICKED") || value.contains("SETTINGS_ALREADY_OPEN")) {
                waitForAspectSheetToClose(0);
            } else {
                // Fail open: preserve the working generation chain if the site
                // changes its Settings launcher or does not expose one accessibly.
                Log.w("ASTRA-LOREMOTION-SETTINGS", "aspect_prepare_skipped; settings launcher not uniquely identified");
                aspectPreparationDone = true;
                main.post(this::insertPendingPrompt);
            }
        });
    }

    private void waitForAspectSheetToClose(int attempt) {
        if (webView == null || disposed || pendingPrompt == null) return;
        if (attempt >= 40) {
            Log.w("ASTRA-LOREMOTION-SETTINGS", "aspect_prepare_timeout; continuing existing generation flow");
            aspectPreparationDone = true;
            main.post(this::insertPendingPrompt);
            return;
        }
        webView.evaluateJavascript("(function(){const t=document.body.innerText||'';return "
                + "(t.includes('FORMAT')&&t.includes('ASPECT')&&t.includes('QUALITY'))?'SETTINGS_OPEN':'SETTINGS_CLOSED';})()",
                result -> {
                    String value = result == null ? "" : result;
                    if (value.contains("SETTINGS_CLOSED")) {
                        aspectPreparationDone = true;
                        Log.i("ASTRA-LOREMOTION-SETTINGS", "aspect_prepare_complete");
                        main.post(this::insertPendingPrompt);
                    } else main.postDelayed(() -> waitForAspectSheetToClose(attempt + 1), 500L);
                });
    }

    private void insertPendingPrompt() {
        if (webView == null || disposed || !pageLoaded || pendingPrompt == null
                || host.isFinishing() || host.isDestroyed()) return;
        if (++promptAttempts > 35) {
            status.setText("LoreMotion: не удалось определить поле промпта");
            pendingPrompt = null;
            return;
        }
        String js = "(function(p){try{const norm=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();"
            + "const all=[...document.querySelectorAll('textarea,input[type=text],[contenteditable=true],[role=textbox]')];"
            + "const fields=all.filter(e=>{const t=norm([e.getAttribute('placeholder'),e.getAttribute('aria-label'),e.getAttribute('name'),e.getAttribute('data-placeholder')].join(' '));return /(prompt|describe|опиши|сцена|текст)/.test(t)&&!e.disabled;});"
            + "if(fields.length!==1)return 'FIELD_COUNT:'+fields.length;const e=fields[0];e.focus();"
            + "if(e.isContentEditable){e.textContent=p;e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));}"
            + "else{const proto=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const d=Object.getOwnPropertyDescriptor(proto,'value');if(!d||!d.set)return 'NO_SETTER';d.set.call(e,p);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}"
            + "return ((e.isContentEditable?e.textContent:e.value)||'').trim()===p?'PROMPT_SET':'VERIFY_FAILED';}catch(x){return 'ERROR:'+x.message;}})("
            + JSONObject.quote(pendingPrompt) + ")";
        webView.evaluateJavascript(js, result -> {
            String value = result == null ? "" : result;
            Log.i("ASTRA-LOREMOTION-AUTO", "prompt attempt=" + promptAttempts + " result=" + value);
            if (value.contains("PROMPT_SET")) {
                pendingPrompt = null;
                clickGenerateAfterPrompt();
            } else main.postDelayed(this::runPendingPrompt, 1000L);
        });
    }

    /**
     * Complete the real LoreMotion UI sequence after prompt insertion.
     * The settings sheet has its own Done button; generation must not be attempted
     * while that sheet is covering the page. Wait for it to close, then wait for
     * one visible, enabled Generate control before clicking exactly once.
     */
    private int generateAttempts;
    private void clickGenerateAfterPrompt() {
        if (webView == null || disposed || !pageLoaded || host.isFinishing() || host.isDestroyed()) return;
        if (++generateAttempts > 45) {
            status.setText("LoreMotion: не удалось найти активную кнопку Generate");
            if (resultListener != null) resultListener.onLoreMotionProgress("Промпт вставлен, но кнопка запуска не найдена");
            return;
        }
        final String script = "(function(){try{"
            + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();"
            + "const visible=e=>!!(e&&e.getClientRects&&e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none');"
            + "const buttons=[...document.querySelectorAll('button,[role=button]')].filter(visible);"
            + "const ready=buttons.filter(b=>{const t=norm((b.innerText||b.textContent||'')+' '+(b.getAttribute('aria-label')||'')+' '+(b.getAttribute('title')||''));"
            + "return /^(generate(?:\\\\s+free)?|generate video|create video|создать видео|сгенерировать)(\\b|$)/.test(t)&&!b.disabled&&b.getAttribute('aria-disabled')!=='true';});"
            + "if(ready.length!==1)return 'WAIT_BUTTON:'+ready.length;"
            + "window.__astraLoreMotionArm&&window.__astraLoreMotionArm();ready[0].click();return 'GENERATE_CLICKED';"
            + "}catch(e){return 'ERROR:'+e.message;}})()";
        webView.evaluateJavascript(script, result -> {
            String value = result == null ? "" : result;
            Log.i("ASTRA-LOREMOTION-AUTO", "generate attempt=" + generateAttempts + " result=" + value);
            if (value.contains("GENERATE_CLICKED")) {
                generateAttempts = 0;
                status.setText("LoreMotion: генерация запущена · жду новое видео");
                if (resultListener != null) resultListener.onLoreMotionProgress("Промпт отправлен, ожидаю новое видео");
            } else {
                main.postDelayed(this::clickGenerateAfterPrompt, value.contains("SETTINGS_CLOSED") ? 900L : 1000L);
            }
        });
    }

    private final class ProviderTaskBridge {
        @JavascriptInterface public void reportSettingsDiagnostics(String details) {
            if (details == null) return;
            String safe = details.length() > 12000 ? details.substring(0, 12000) : details;
            Log.i("ASTRA-LOREMOTION-SETTINGS", safe);
        }

        @JavascriptInterface public void reportTaskId(String providerTaskId) {
            if (providerTaskId == null || !providerTaskId.matches("(?i)[a-f0-9-]{12,}")) return;
            main.post(() -> {
                if (!disposed && resultListener != null)
                    resultListener.onLoreMotionTaskId(providerTaskId);
            });
        }
    }

    /**
     * Capture only the MP4 attached to a newly-created, completed LoreMotion job.
     * Never scrape all video elements or resource entries: those may belong to
     * previous generations still visible in the page.
     */
    private void installVideoObserver() {
        if (webView == null || disposed) return;
        final String script = "(function(){try{"
            + "if(window.__astraLoreMotionWatcher)return 'already-watching';window.__astraLoreMotionWatcher=true;"
            + "const jobs=new Map(),submissionIds=new Set(),queued=new Set();"
            + "function addJob(id,status,urls,allowCreate){if(!id)return;let old=jobs.get(id);if(!old&&!allowCreate)return;old=old||{status:'',urls:[]};"
            + "if(status)old.status=status;for(const u of urls||[])if(typeof u==='string'&&!old.urls.includes(u))old.urls.push(u);jobs.set(id,old);}"
            + "function walk(x,d,parentId,parentStatus,allowCreate){if(!x||d>9)return;if(Array.isArray(x)){x.forEach(v=>walk(v,d+1,parentId,parentStatus,allowCreate));return;}if(typeof x!=='object')return;"
            + "const explicit=x.job_id||x.jobId||x.task_id||x.taskId;const kind=String(x.type||x.object||x.kind||'').toLowerCase();const jobLike=/job|task|generation|video/.test(kind)||!!(x.status||x.state||x.phase);const raw=explicit||(jobLike?x.id:null);const id=raw&&/^[a-f0-9-]{12,}$/i.test(String(raw))?String(raw):parentId;"
            + "const st=String(x.status||x.state||x.phase||parentStatus||'').toLowerCase();"
            + "const urls=[];for(const k of ['video_url','videoUrl','output_url','outputUrl','download_url','downloadUrl','mp4_url','mp4Url'])if(typeof x[k]==='string')urls.push(x[k]);"
            + "if(id){addJob(id,st,urls,allowCreate);if(allowCreate&&submissionIds.size===0){submissionIds.add(id);try{if(window.ASTRALoreMotionTask)window.ASTRALoreMotionTask.reportTaskId(id);}catch(_){}}}"
            + "Object.keys(x).forEach(k=>walk(x[k],d+1,id,st,allowCreate));}"
            + "function inspect(t,allowCreate){try{walk(JSON.parse(t),0,'','',allowCreate);}catch(_){}}"
            + "function isCreateRequest(method,url){return method==='POST'&&/(job|task|generat|video|create)/i.test(url||'');}"
            + "if(!window.__astraLoreMotionNetworkHook){window.__astraLoreMotionNetworkHook=true;"
            + "const originalFetch=window.fetch;window.fetch=function(input,init){const method=String((init&&init.method)||(input&&input.method)||'GET').toUpperCase();const url=String((input&&input.url)||(typeof input==='string'?input:''));const p=originalFetch.apply(this,arguments);return p.then(r=>{try{const create=r.ok&&isCreateRequest(method,url)&&window.__astraLoreMotionCaptureArmed;r.clone().text().then(t=>inspect(t,create)).catch(()=>{});}catch(_){}return r;});};"
            + "const xo=XMLHttpRequest.prototype.open,xs=XMLHttpRequest.prototype.send;XMLHttpRequest.prototype.open=function(m,u){this.__astraMethod=String(m||'GET').toUpperCase();this.__astraUrl=String(u||'');return xo.apply(this,arguments);};"
            + "XMLHttpRequest.prototype.send=function(){this.addEventListener('load',function(){try{if(this.responseType===''||this.responseType==='text')inspect(this.responseText,isCreateRequest(this.__astraMethod,this.__astraUrl)&&window.__astraLoreMotionCaptureArmed);}catch(_){} });return xs.apply(this,arguments);};}"
            + "function queueCompleted(){if(!window.__astraLoreMotionCaptureArmed)return;for(const id of submissionIds){const j=jobs.get(id);if(!j||queued.has(id)||!(/^(done|completed|complete|success|succeeded|finished)$/.test(j.status)))continue;"
            + "const candidate=j.urls.find(u=>{try{const x=new URL(u,location.href);return x.protocol==='https:'&&(x.hostname==='videos.loremotion.com'||x.hostname.endsWith('.videos.loremotion.com'))&&/\\.mp4(?:$|[?#])/i.test(x.href);}catch(_){return false;}});"
            + "if(!candidate)continue;queued.add(id);const ok=window.LoreMotionCapture&&window.LoreMotionCapture.downloadRemoteVideo(candidate,navigator.userAgent,location.href);"
            + "console.info('ASTRA_LOREMOTION_CURRENT_JOB_MP4',id,!!ok);window.__astraLoreMotionCaptureArmed=false;}}"
            + "window.__astraLoreMotionArm=function(){submissionIds.clear();queued.clear();window.__astraLoreMotionCaptureArmed=true;};"
            + "window.__astraLoreMotionScan=queueCompleted;window.__astraLoreMotionTimer=setInterval(queueCompleted,1200);"
            + "return 'watching-current-generation-only';}catch(e){return 'observer-error:'+e.message;}})()";
        webView.evaluateJavascript(script, result ->
                Log.i("ASTRA-LOREMOTION", "video_observer=" + result));
    }

    public void onHostResume() {
        if (webView != null) { webView.onResume(); webView.resumeTimers(); }
        if (popup != null) popup.onResume();
    }

    public void onHostPause() {
        saveSiteSettings();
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
        saveSiteSettings();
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
