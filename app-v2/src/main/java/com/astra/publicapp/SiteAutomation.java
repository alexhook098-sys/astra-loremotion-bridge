package com.astra.publicapp;

import android.os.Handler;
import android.os.Looper;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import org.json.JSONObject;

/** Safe, reusable Java-to-DOM commands shared by all site adapters. */
public final class SiteAutomation {
    public interface WaitCallback { void onComplete(boolean found, String lastValue); }
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private SiteAutomation() { }

    public static void click(WebView webView, String selector, ValueCallback<String> callback) {
        String q = JSONObject.quote(selector == null ? "" : selector);
        evaluate(webView, "(function(){try{const e=document.querySelector(" + q + ");"
                + "if(!e)return 'NOT_FOUND';if(e.disabled||e.getAttribute('aria-disabled')==='true')return 'DISABLED';"
                + "e.click();return 'CLICKED';}catch(x){return 'ERROR:'+x.message;}})()", callback);
    }

    public static void clickByText(WebView webView, String text, ValueCallback<String> callback) {
        String q = JSONObject.quote(text == null ? "" : text.trim().toLowerCase(java.util.Locale.ROOT));
        evaluate(webView, "(function(){try{const q=" + q + ";const e=[...document.querySelectorAll('button,[role=button],a')].find(x=>"
                + "((x.innerText||x.textContent||'').replace(/\\s+/g,' ').trim().toLowerCase()===q)"
                + "||(x.getAttribute('aria-label')||'').trim().toLowerCase()===q);"
                + "if(!e)return 'NOT_FOUND';if(e.disabled||e.getAttribute('aria-disabled')==='true')return 'DISABLED';"
                + "e.click();return 'CLICKED';}catch(x){return 'ERROR:'+x.message;}})()", callback);
    }

    public static void fill(WebView webView, String selector, String value, ValueCallback<String> callback) {
        String q = JSONObject.quote(selector == null ? "" : selector);
        String v = JSONObject.quote(value == null ? "" : value);
        evaluate(webView, "(function(){try{const e=document.querySelector(" + q + ");if(!e)return 'NOT_FOUND';"
                + "e.focus();if(e.isContentEditable){e.textContent=" + v + ";}"
                + "else{const p=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;"
                + "const d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(e," + v + ");else e.value=" + v + ";}"
                + "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));"
                + "return 'FILLED';}catch(x){return 'ERROR:'+x.message;}})()", callback);
    }

    public static void scroll(WebView webView, String selector, int deltaY, ValueCallback<String> callback) {
        String q = JSONObject.quote(selector == null ? "" : selector);
        evaluate(webView, "(function(){try{const e=document.querySelector(" + q + ")||document.scrollingElement;"
                + "if(!e)return 'NOT_FOUND';e.scrollBy({top:" + deltaY + ",behavior:'instant'});return 'SCROLLED';"
                + "}catch(x){return 'ERROR:'+x.message;}})()", callback);
    }

    public static void inspect(WebView webView, String selector, ValueCallback<String> callback) {
        String q = JSONObject.quote(selector == null ? "" : selector);
        evaluate(webView, "(function(){try{return JSON.stringify([...document.querySelectorAll(" + q + ")].map(e=>({"
                + "tag:e.tagName.toLowerCase(),text:(e.innerText||e.textContent||'').trim().slice(0,240),"
                + "disabled:!!e.disabled,visible:!!(e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none'),"
                + "aria:e.getAttribute('aria-label')||'',placeholder:e.getAttribute('placeholder')||''})));"
                + "}catch(x){return JSON.stringify({error:x.message});}})()", callback);
    }

    public static void waitFor(WebView webView, String selector, long timeoutMs,
                               long intervalMs, WaitCallback callback) {
        if (webView == null) { callback.onComplete(false, "WEBVIEW_UNAVAILABLE"); return; }
        final long started = android.os.SystemClock.elapsedRealtime();
        final long timeout = Math.max(250L, Math.min(timeoutMs, 120000L));
        final long interval = Math.max(100L, Math.min(intervalMs, 5000L));
        final String q = JSONObject.quote(selector == null ? "" : selector);
        final Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (webView.getParent() == null) { callback.onComplete(false, "WEBVIEW_DETACHED"); return; }
            webView.evaluateJavascript("(function(){try{return !!document.querySelector(" + q + ");}catch(e){return false;}})()", value -> {
                boolean found = "true".equals(value);
                if (found) callback.onComplete(true, value);
                else if (android.os.SystemClock.elapsedRealtime() - started >= timeout)
                    callback.onComplete(false, "TIMEOUT");
                else MAIN.postDelayed(poll[0], interval);
            });
        };
        MAIN.post(poll[0]);
    }

    public static void evaluate(WebView webView, String script, ValueCallback<String> callback) {
        if (webView == null) {
            if (callback != null) callback.onReceiveValue(null);
            return;
        }
        MAIN.post(() -> webView.evaluateJavascript(script, callback));
    }
}
