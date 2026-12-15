package com.astra.publicapp;

import android.webkit.WebView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Reusable, read-only inspector for any ASTRA WebView service.
 * It inventories visible controls and media without clicking or changing page state.
 */
public final class UniversalServiceInspector {
    public interface Callback {
        void onCaptured(JSONObject snapshot);
        void onError(String message);
    }

    private UniversalServiceInspector() { }

    public static void capture(WebView webView, Callback callback) {
        if (webView == null) {
            if (callback != null) callback.onError("WebView is unavailable");
            return;
        }
        webView.evaluateJavascript(snapshotScript(), value -> {
            try {
                Object decoded = new org.json.JSONTokener(value == null ? "null" : value).nextValue();
                if (!(decoded instanceof String)) throw new JSONException("Empty inspector response");
                JSONObject snapshot = new JSONObject((String) decoded);
                if (callback != null) callback.onCaptured(snapshot);
            } catch (Exception e) {
                if (callback != null) callback.onError("Cannot parse page snapshot: " + e.getMessage());
            }
        });
    }

    private static String snapshotScript() {
        return "(function(){try{"
            + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim();"
            + "const visible=e=>{if(!e)return false;const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden'&&Number(s.opacity)!==0;};"
            + "const attr=(e,n)=>e.getAttribute(n)||'';"
            + "const label=e=>norm([e.innerText,e.value,attr(e,'aria-label'),attr(e,'title'),attr(e,'placeholder'),attr(e,'data-testid')].join(' ')).slice(0,180);"
            + "const rect=e=>{const r=e.getBoundingClientRect();return {x:Math.round(r.x),y:Math.round(r.y),w:Math.round(r.width),h:Math.round(r.height)};};"
            + "const nodes=(selector,mapper,limit)=>[...document.querySelectorAll(selector)].filter(visible).slice(0,limit).map(mapper);"
            + "const controls=nodes('button,[role=button],input,textarea,[contenteditable=true],[role=textbox],[role=tab],[role=menuitem]',e=>({tag:e.tagName,role:attr(e,'role'),type:attr(e,'type'),text:label(e),id:attr(e,'id'),name:attr(e,'name'),placeholder:attr(e,'placeholder'),aria:attr(e,'aria-label'),disabled:!!e.disabled,editable:!!(e.isContentEditable||e.tagName==='INPUT'||e.tagName==='TEXTAREA'),rect:rect(e)}),100);"
            + "const links=nodes('a[href]',e=>({text:label(e),href:e.href,download:attr(e,'download'),rect:rect(e)}),100);"
            + "const media=nodes('audio,video,source',e=>({tag:e.tagName,src:e.currentSrc||e.src||attr(e,'src'),type:attr(e,'type'),duration:Number.isFinite(e.duration)?Math.round(e.duration):null,paused:typeof e.paused==='boolean'?e.paused:null,rect:rect(e)}),50);"
            + "const images=nodes('img',e=>({alt:attr(e,'alt'),src:e.currentSrc||e.src||attr(e,'src'),rect:rect(e)}),60);"
            + "const body=norm(document.body?document.body.innerText:'');"
            + "return JSON.stringify({version:1,capturedAt:new Date().toISOString(),url:location.href,title:document.title,readyState:document.readyState,viewport:{w:innerWidth,h:innerHeight},bodyText:body.slice(0,5000),counts:{controls:controls.length,links:links.length,media:media.length,images:images.length},controls,links,media,images});"
            + "}catch(e){return JSON.stringify({error:String(e),url:location.href});}})()";
    }

    public static String compare(JSONObject before, JSONObject after) {
        if (before == null || after == null) return "Для сравнения нужны два снимка.";
        StringBuilder out = new StringBuilder();
        out.append("ДО: ").append(before.optString("url", "—")).append("\n");
        out.append("ПОСЛЕ: ").append(after.optString("url", "—")).append("\n\n");
        JSONObject a = before.optJSONObject("counts");
        JSONObject b = after.optJSONObject("counts");
        String[] keys = {"controls", "links", "media", "images"};
        for (String key : keys) {
            int oldCount = a == null ? 0 : a.optInt(key);
            int newCount = b == null ? 0 : b.optInt(key);
            int delta = newCount - oldCount;
            out.append(key).append(": ").append(oldCount).append(" → ").append(newCount)
                .append(" (").append(delta > 0 ? "+" : "").append(delta).append(")\n");
        }
        String oldText = before.optString("bodyText", "");
        String newText = after.optString("bodyText", "");
        if (!oldText.equals(newText)) {
            out.append("\nТЕКСТ СТРАНИЦЫ ИЗМЕНИЛСЯ. Фрагмент после действия:\n")
                .append(newText.substring(0, Math.min(1800, newText.length())));
        } else out.append("\nВидимый текст страницы не изменился.");
        JSONArray oldMedia = before.optJSONArray("media");
        JSONArray newMedia = after.optJSONArray("media");
        if (newMedia != null && newMedia.length() > 0) {
            out.append("\n\nМЕДИА ПОСЛЕ ДЕЙСТВИЯ:\n");
            for (int i = 0; i < newMedia.length(); i++) {
                JSONObject item = newMedia.optJSONObject(i);
                if (item != null) out.append(item.optString("tag")).append(" · ")
                    .append(item.optString("type")).append(" · ")
                    .append(item.optString("src")).append("\n");
            }
        }
        return out.toString();
    }
}
