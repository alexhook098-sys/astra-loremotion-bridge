package com.astra.publicapp;

import android.webkit.WebView;
import org.json.JSONObject;

/** Read-only V1-style page inspector, specialized for Google Flow Music. */
public final class GoogleMusicDiagnostics {
    public interface Callback { void onResult(JSONObject report); }
    private GoogleMusicDiagnostics() {}

    public static void capture(WebView webView, Callback callback) {
        if (webView == null) {
            JSONObject e = new JSONObject();
            try { e.put("ok", false); e.put("error", "Google Music WebView is unavailable"); } catch (Exception ignored) {}
            callback.onResult(e);
            return;
        }
        webView.evaluateJavascript(script(), value -> {
            JSONObject result;
            try {
                Object decoded = new org.json.JSONTokener(value == null ? "null" : value).nextValue();
                result = decoded instanceof String ? new JSONObject((String) decoded) : new JSONObject().put("error", "Empty WebView response");
            } catch (Exception e) {
                result = new JSONObject();
                try { result.put("ok", false); result.put("error", "Snapshot parse failed: " + e.getMessage()); } catch (Exception ignored) {}
            }
            callback.onResult(result);
        });
    }

    private static String script() {
        return "(function(){try{"
          + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim();"
          + "const vis=e=>{if(!e)return false;const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden'&&Number(s.opacity)!==0;};"
          + "const attr=(e,n)=>e.getAttribute(n)||'';const safeUrl=u=>{try{const x=new URL(u,location.href);return x.origin+x.pathname;}catch(e){return '';}};"
          + "const label=e=>norm([e.innerText,e.getAttribute('aria-label'),e.title,e.getAttribute('data-testid')].join(' ')).slice(0,160);"
          + "const rect=e=>{const r=e.getBoundingClientRect();return{x:Math.round(r.x),y:Math.round(r.y),w:Math.round(r.width),h:Math.round(r.height)};};"
          + "const controls=[...document.querySelectorAll('button,[role=button],input,textarea,[contenteditable=true],[role=menuitem]')].filter(vis).slice(0,100).map(e=>({tag:e.tagName,text:label(e),aria:attr(e,'aria-label'),testid:attr(e,'data-testid'),rect:rect(e)}));"
          + "const links=[...document.querySelectorAll('a[href]')].filter(vis).slice(0,120).map(e=>({text:label(e),href:safeUrl(e.href),download:attr(e,'download')}));"
          + "const media=[...document.querySelectorAll('audio,video,source')].slice(0,100).map(e=>{const u=e.currentSrc||e.src||attr(e,'src')||'';return{tag:e.tagName,visible:vis(e),src:safeUrl(u),hasSrc:!!u,scheme:(u.split(':')[0]||''),isBlob:u.startsWith('blob:'),type:e.currentType||attr(e,'type')||'',duration:Number.isFinite(e.duration)?e.duration:null,paused:e.paused??null,ended:e.ended??null,readyState:e.readyState??null,networkState:e.networkState??null,error:e.error?String(e.error.code):null,rect:rect(e)};});"
          + "const cards=[...document.querySelectorAll('article,[role=article],section,[data-testid],li,div')].filter(vis).map(e=>({e,r:e.getBoundingClientRect()})).filter(x=>x.r.width>170&&x.r.height>55&&x.r.height<460).map(x=>{const e=x.e,t=norm(e.innerText).slice(0,500),m=t.match(/\\b\\d{1,2}:\\d{2}\\b/),a=e.querySelector('a[href*=\"/song/\"]');return {text:t,duration:m?m[0]:'',songUrl:a?safeUrl(a.href):'',hasImage:!!e.querySelector('img'),rect:{w:Math.round(x.r.width),h:Math.round(x.r.height)}};}).filter(x=>x.duration||x.songUrl).slice(0,40);"
          + "const allResources=performance.getEntriesByType('resource');const resources=allResources.filter(e=>/audio|music|song|media|mp3|wav|m4a|blob|stream|producer|sound|track/i.test(e.name)).slice(-160).map(e=>({url:safeUrl(e.name),scheme:(e.name.split(':')[0]||''),isBlob:e.name.startsWith('blob:'),initiator:e.initiatorType||'',size:e.transferSize||0,encodedSize:e.encodedBodySize||0,decodedSize:e.decodedBodySize||0,duration:Math.round(e.duration||0)}));const mediaSources=[...document.querySelectorAll('audio,video,source')].map(e=>({tag:e.tagName,srcPresent:!!(e.currentSrc||e.src||attr(e,'src')),srcScheme:((e.currentSrc||e.src||attr(e,'src')||'').split(':')[0]||''),type:attr(e,'type')}));"
          + "const body=norm(document.body?document.body.innerText:'');"
          + "return JSON.stringify({ok:true,version:'V1-compatible-GMusic-1',capturedAt:new Date().toISOString(),url:location.origin+location.pathname,title:document.title,readyState:document.readyState,counts:{controls:controls.length,links:links.length,media:media.length,images:document.images.length,songCards:cards.length,mediaResources:resources.length,allNetworkResources:allResources.length,blobMedia:media.filter(x=>x.isBlob).length},audioContext:{serviceWorker:!!(navigator.serviceWorker&&navigator.serviceWorker.controller),observerInstalled:!!window.__astraMusicObserverV3,bridgeAvailable:!!window.ASTRAMusicBridge,mediaSourceSupported:typeof MediaSource!=='undefined',mediaSourceActive:typeof MediaSource!=='undefined'&&MediaSource.activeSourceBuffers!==undefined,objectUrlApi:typeof URL.createObjectURL==='function',audioTags:document.querySelectorAll('audio').length,sourceTags:document.querySelectorAll('source').length},controls,links,media,mediaSources,songCards:cards,mediaResources:resources,downloadTrace:window.__astraMusicDownloadTrace||[] });"
          + "}catch(e){return JSON.stringify({ok:false,error:String(e),url:location.origin+location.pathname});}})()";
    }
}
