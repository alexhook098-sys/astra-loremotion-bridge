package com.astra.publicapp;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.ContentValues;
import android.os.Build;
import android.provider.MediaStore;
import java.io.OutputStream;
import android.util.Log;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.EditText;
import android.widget.Button;
import android.graphics.Color;
import org.json.JSONObject;
import android.widget.Toast;

import java.util.Locale;

/**
 * Embedded Google Flow Music workspace.
 *
 * This first integration stage provides a dedicated isolated login session and
 * user-initiated audio downloads. Generation automation is intentionally not
 * enabled until the live site's controls and result metadata are verified.
 */
public final class GoogleMusicBrowserPanel extends LinearLayout implements SiteAdapter {
    private final Activity host;
    private final GeneratorResultListener resultListener;
    private final java.util.Set<String> capturedTracks = new java.util.HashSet<>();
    private WebView webView;
    private TextView status;
    private boolean disposed;
    private boolean producerOpenRequested;
    private boolean pageLoaded;
    private boolean promptAttemptRunning;
    private String pendingPrompt;
    private long promptDeadlineMs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock musicWakeLock;
    private long lastBackgroundHeartbeatAt = 0L;
    private final java.util.ArrayDeque<String> promptQueue = new java.util.ArrayDeque<>();
    private boolean generationInFlight = false;
    private String activePrompt = null;

    public GoogleMusicBrowserPanel(Activity host, String initialPrompt, GeneratorResultListener listener) {
        super(host);
        this.host = host;
        this.resultListener = listener;
        PowerManager pm = (PowerManager) host.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            musicWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ASTRA:GoogleMusicGeneration");
            musicWakeLock.setReferenceCounted(false);
            musicWakeLock.acquire();
        }
        setOrientation(VERTICAL);
        setBackgroundColor(android.graphics.Color.rgb(8, 11, 24));

        LinearLayout top = new LinearLayout(host);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(16, 10, 16, 10);
        top.setBackgroundColor(android.graphics.Color.rgb(18, 22, 36));

        TextView title = new TextView(host);
        title.setText("♫  GOOGLE MUSIC");
        title.setTextColor(android.graphics.Color.WHITE);
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        top.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView back = new TextView(host);
        back.setText("←  В ЧАТ");
        back.setTextColor(android.graphics.Color.rgb(104, 204, 255));
        back.setTextSize(13);
        back.setPadding(12, 8, 4, 8);
        back.setOnClickListener(v -> hideForChat());
        top.addView(back, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(top, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        status = new TextView(host);
        status.setText("Отдельная сессия Google Music · войди в свой аккаунт");
        status.setTextColor(android.graphics.Color.rgb(155, 163, 187));
        status.setTextSize(11);
        status.setPadding(14, 7, 14, 7);
        addView(status, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // The prompt editor lives in ASTRA chat. This surface is only the
        // authenticated Google Music workspace; do not duplicate the form here.

        webView = new WebView(host);
        webView.setBackgroundColor(android.graphics.Color.WHITE);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }
        addView(webView, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // Separate persistent WebKit profile: Google Music cookies do not leak
        // into Google Flow (account 1) or Google 2 (account 2).
        SiteWebViewFactory.configureIsolated(webView, SiteProfile.googleMusic(), "astra_google_music");
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new MusicBlobBridge(), "ASTRAMusicBridge");
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (status != null) status.setText("Google Music · загружается…");
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (status != null && !disposed) {
                    status.setText("Google Music · отдельная сессия · готово к работе");
                    pageLoaded = true;
                    installTrackObserver(view);
                    // Queue-based V2 must be resumed after the first page load.
                    // startNextQueuedPrompt() is a no-op before pageLoaded; without
                    // this callback a cold-start request stays queued until the user
                    // manually opens the Music panel and triggers onHostResume().
                    if (pendingPrompt != null) {
                        mainHandler.postDelayed(() -> attemptPendingPrompt(), 30000);
                    } else {
                        mainHandler.postDelayed(() -> startNextQueuedPrompt(), 30000);
                    }
                    // Do not guess or click through onboarding/login screens.
                    // The user signs in explicitly; prompt submission then targets Producer.
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }
        });
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                enqueueAudioDownload(url, userAgent, mimeType));
        webView.loadUrl(profile().startUrl);
    }

    private final class MusicBlobBridge {
        private File pendingFile;
        private FileOutputStream pendingOut;
        private String pendingTitle;
        private String pendingMime;
        private String pendingKey;
        private long pendingExpected;
        private long pendingWritten;

        @JavascriptInterface public synchronized boolean onTrackStart(String title, String mimeType, long totalBytes, String deliveryKey) {
            try {
                abortPending();
                if (disposed || totalBytes < 4096 || totalBytes > 512L * 1024L * 1024L) return false;
                File dir = new File(host.getFilesDir(), "music");
                if (!dir.exists() && !dir.mkdirs()) return false;
                pendingFile = File.createTempFile("astra_music_", ".part", dir);
                pendingOut = new FileOutputStream(pendingFile, false);
                pendingTitle = title == null ? "ASTRA_Music" : title;
                pendingMime = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT);
                pendingKey = deliveryKey;
                pendingExpected = totalBytes;
                pendingWritten = 0;
                return true;
            } catch (Exception e) {
                abortPending();
                Log.e("ASTRA-GOOGLE-MUSIC", "Audio transfer start failed", e);
                return false;
            }
        }

        @JavascriptInterface public synchronized boolean onTrackChunk(String deliveryKey, String chunkBase64) {
            try {
                if (pendingOut == null || chunkBase64 == null || !java.util.Objects.equals(pendingKey, deliveryKey)) return false;
                byte[] chunk = Base64.decode(chunkBase64, Base64.DEFAULT);
                if (chunk.length == 0 || pendingWritten + chunk.length > pendingExpected) return false;
                pendingOut.write(chunk);
                pendingWritten += chunk.length;
                return true;
            } catch (Exception e) {
                Log.e("ASTRA-GOOGLE-MUSIC", "Audio chunk write failed", e);
                abortPending();
                return false;
            }
        }

        @JavascriptInterface public synchronized void onTrackAbort(String deliveryKey) {
            if (java.util.Objects.equals(pendingKey, deliveryKey)) abortPending();
        }

        @JavascriptInterface public synchronized void onTrackFinish(String deliveryKey) {
            File completed = pendingFile;
            String title = pendingTitle;
            String mime = pendingMime;
            long expected = pendingExpected;
            long written = pendingWritten;
            try {
                if (pendingOut == null || !java.util.Objects.equals(pendingKey, deliveryKey) || written != expected) {
                    abortPending();
                    acknowledgeDelivery(deliveryKey, false);
                    return;
                }
                pendingOut.flush();
                pendingOut.getFD().sync();
                pendingOut.close();
                pendingOut = null;
                if (completed == null || !completed.isFile() || completed.length() != expected) {
                    abortPending();
                    acknowledgeDelivery(deliveryKey, false);
                    return;
                }
                String cleaned = title.replaceAll("[^A-Za-z0-9А-Яа-я _-]", "").trim();
                final String safeTitle = cleaned.isEmpty() ? "ASTRA_Music" : cleaned;
                String ext = mime.contains("wav") || mime.contains("wave") ? ".wav" : mime.contains("mp4") || mime.contains("m4a") ? ".m4a" : mime.contains("mpeg") || mime.contains("mp3") ? ".mp3" : mime.contains("ogg") ? ".ogg" : ".audio";
                File audioFile = new File(completed.getParentFile(), safeTitle + "_" + System.currentTimeMillis() + ext);
                if (!completed.renameTo(audioFile)) {
                    try (java.io.InputStream in = new java.io.FileInputStream(completed); FileOutputStream out = new FileOutputStream(audioFile)) {
                        byte[] buffer = new byte[64 * 1024]; int n;
                        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                    }
                    completed.delete();
                }
                savePublicAudio(audioFile, safeTitle, ext, mime);
                abortPendingState();
                host.runOnUiThread(() -> {
                    if (!disposed && resultListener != null) {
                        resultListener.onGoogleMusicTrackReady(Uri.fromFile(audioFile), safeTitle, "");
                        acknowledgeDelivery(deliveryKey, true);
                    } else acknowledgeDelivery(deliveryKey, false);
                });
            } catch (Exception e) {
                Log.e("ASTRA-GOOGLE-MUSIC", "Audio transfer finalization failed", e);
                abortPending();
                host.runOnUiThread(() -> {
                    if (status != null) status.setText("Не удалось завершить передачу аудио: " + e.getMessage());
                    acknowledgeDelivery(deliveryKey, false);
                });
            }
        }

        private void abortPendingState() {
            pendingFile = null; pendingOut = null; pendingTitle = null; pendingMime = null;
            pendingKey = null; pendingExpected = 0; pendingWritten = 0;
        }

        private void abortPending() {
            try { if (pendingOut != null) pendingOut.close(); } catch (Exception ignored) { }
            try { if (pendingFile != null && pendingFile.exists()) pendingFile.delete(); } catch (Exception ignored) { }
            abortPendingState();
        }

        @JavascriptInterface public void onTrack(String audioBase64, String title, String coverBase64, String mimeType, String deliveryKey) {
            if (disposed || audioBase64 == null || audioBase64.isEmpty()) { acknowledgeDelivery(deliveryKey, false); return; }
            new Thread(() -> {
                try {
                    byte[] audio = Base64.decode(audioBase64, Base64.DEFAULT);
                    if (audio.length < 4096 || audio.length > 80 * 1024 * 1024) { acknowledgeDelivery(deliveryKey, false); return; }
                    File dir = new File(host.getFilesDir(), "music");
                    if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Не удалось создать папку Music");
                    String safe = (title == null ? "ASTRA_Music" : title).replaceAll("[^A-Za-z0-9А-Яа-я _-]", "").trim();
                    if (safe.isEmpty()) safe = "ASTRA_Music";
                    String normalizedMime = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT);
                    String ext = normalizedMime.contains("wav") || normalizedMime.contains("wave") ? ".wav" : normalizedMime.contains("mp4") || normalizedMime.contains("m4a") ? ".m4a" : normalizedMime.contains("ogg") ? ".ogg" : normalizedMime.contains("mpeg") || normalizedMime.contains("mp3") ? ".mp3" : ".audio";
                    File audioFile = new File(dir, safe + "_" + System.currentTimeMillis() + ext);
                    try (FileOutputStream out = new FileOutputStream(audioFile)) { out.write(audio); out.flush(); }
                    savePublicAudio(audio, safe, ext, normalizedMime);
                    String coverPath = "";
                    if (coverBase64 != null && !coverBase64.isEmpty()) {
                        byte[] cover = Base64.decode(coverBase64, Base64.DEFAULT);
                        if (cover.length > 0 && cover.length < 8 * 1024 * 1024) {
                            File image = new File(dir, safe + "_" + System.currentTimeMillis() + ".jpg");
                            try (FileOutputStream out = new FileOutputStream(image)) { out.write(cover); }
                            coverPath = image.getAbsolutePath();
                        }
                    }
                    final String name = safe;
                    final String art = coverPath;
                    host.runOnUiThread(() -> {
                        if (!disposed && resultListener != null) {
                            resultListener.onGoogleMusicTrackReady(Uri.fromFile(audioFile), name, art);
                            acknowledgeDelivery(deliveryKey, true);
                        } else acknowledgeDelivery(deliveryKey, false);
                    });
                } catch (Exception e) {
                    host.runOnUiThread(() -> { if (status != null) status.setText("Не удалось сохранить песню: " + e.getMessage()); acknowledgeDelivery(deliveryKey, false); });
                }
            }).start();
        }
    }

    private void acknowledgeDelivery(String key, boolean success) {
        if (key == null || key.isEmpty()) return;
        String js = "window.__astraMusicDeliveryAck&&window.__astraMusicDeliveryAck("
                + org.json.JSONObject.quote(key) + "," + success + ");";
        host.runOnUiThread(() -> {
            if (webView != null && !disposed) webView.evaluateJavascript(js, null);
        });
    }

    /** Save a public Music copy in addition to the private file used by the chat player. */
    private void savePublicAudio(File audioFile, String title, String extension, String mimeType) {
        String mime = mimeType;
        if (mime == null || !mime.startsWith("audio/")) {
            mime = ".mp3".equals(extension) ? "audio/mpeg"
                    : ".m4a".equals(extension) ? "audio/mp4"
                    : ".wav".equals(extension) ? "audio/wav" : "application/octet-stream";
        }
        String displayName = title + "_" + System.currentTimeMillis() + extension;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Audio.Media.DISPLAY_NAME, displayName);
                values.put(MediaStore.Audio.Media.MIME_TYPE, mime);
                values.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/ASTRA");
                values.put(MediaStore.Audio.Media.IS_PENDING, 1);
                Uri publicUri = host.getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
                if (publicUri == null) throw new IllegalStateException("MediaStore не создал запись");
                try (java.io.InputStream in = new java.io.FileInputStream(audioFile);
                     OutputStream out = host.getContentResolver().openOutputStream(publicUri)) {
                    if (out == null) throw new IllegalStateException("Не удалось открыть файл");
                    byte[] buffer = new byte[64 * 1024]; int n;
                    while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                    out.flush();
                }
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.Audio.Media.IS_PENDING, 0);
                host.getContentResolver().update(publicUri, ready, null, null);
            } else {
                File directory = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "ASTRA");
                if (!directory.exists() && !directory.mkdirs()) throw new IllegalStateException("Не удалось создать Music/ASTRA");
                File publicFile = new File(directory, displayName);
                try (java.io.InputStream in = new java.io.FileInputStream(audioFile); FileOutputStream out = new FileOutputStream(publicFile)) {
                    byte[] buffer = new byte[64 * 1024]; int n;
                    while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                }
                android.media.MediaScannerConnection.scanFile(host, new String[]{publicFile.getAbsolutePath()}, new String[]{mime}, null);
            }
        } catch (Exception error) {
            Log.w("ASTRA-GOOGLE-MUSIC", "Public audio copy failed", error);
            host.runOnUiThread(() -> { if (status != null) status.setText("Песня получена, но не сохранена в Музыка/ASTRA: " + error.getMessage()); });
        }
    }

    private void savePublicAudio(byte[] audio, String title, String extension, String mimeType) {
        String mime = mimeType;
        if (mime == null || !mime.startsWith("audio/")) {
            mime = ".mp3".equals(extension) ? "audio/mpeg"
                    : ".m4a".equals(extension) ? "audio/mp4"
                    : ".wav".equals(extension) ? "audio/wav" : "application/octet-stream";
        }
        String displayName = title + "_" + System.currentTimeMillis() + extension;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Audio.Media.DISPLAY_NAME, displayName);
                values.put(MediaStore.Audio.Media.MIME_TYPE, mime);
                values.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/ASTRA");
                values.put(MediaStore.Audio.Media.IS_PENDING, 1);
                Uri publicUri = host.getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
                if (publicUri == null) throw new IllegalStateException("MediaStore не создал запись");
                try (OutputStream out = host.getContentResolver().openOutputStream(publicUri)) {
                    if (out == null) throw new IllegalStateException("Не удалось открыть файл");
                    out.write(audio);
                    out.flush();
                }
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.Audio.Media.IS_PENDING, 0);
                host.getContentResolver().update(publicUri, ready, null, null);
            } else {
                File directory = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "ASTRA");
                if (!directory.exists() && !directory.mkdirs()) throw new IllegalStateException("Не удалось создать Music/ASTRA");
                File publicFile = new File(directory, displayName);
                try (FileOutputStream out = new FileOutputStream(publicFile)) { out.write(audio); }
                android.media.MediaScannerConnection.scanFile(host, new String[]{publicFile.getAbsolutePath()}, new String[]{mime}, null);
            }
        } catch (Exception error) {
            Log.w("ASTRA-GOOGLE-MUSIC", "Public audio copy failed", error);
        }
    }

    private void installTrackObserver(WebView view) {
        String js = "(function(){if(window.__astraMusicObserverV3)return;window.__astraMusicObserverV3=true;"
            + "const b=window.ASTRAMusicBridge;if(!b)return;const sent=new Set(),busy=new Set(),attempted=new Set();let baseline=new Set();try{baseline=new Set(JSON.parse(localStorage.getItem('astraMusicBaselineV1')||'[]'));}catch(e){}let armed=localStorage.getItem('astraMusicArmedV1')==='1',started=Number(localStorage.getItem('astraMusicStartedV1')||0);let manualDownloadUntil=0;"
            + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim();"
            + "const visible=e=>{if(!e)return false;const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>24&&r.height>18&&s.display!=='none'&&s.visibility!=='hidden'};"
            + "const label=e=>norm([e.innerText,e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-testid'),e.getAttribute('data-tooltip')].join(' ')).toLowerCase();"
            + "const titleNow=()=>{const h=[...document.querySelectorAll('h1,h2,[data-testid*=title]')].find(visible);if(h&&norm(h.innerText))return norm(h.innerText);const a=document.querySelector('audio');if(a){const p=a.closest('article,section,[data-testid]')||a.parentElement?.parentElement;if(p&&norm(p.innerText))return norm(p.innerText).split('\\n')[0];}return 'Google Music';};"
            + "const songInfo=c=>{const lines=(c.innerText||'').split(/\\n+/).map(norm).filter(Boolean);const dl=lines.find(x=>/\\b\\d{1,2}:\\d{2}\\b/.test(x))||'';const dm=dl.match(/\\b\\d{1,2}:\\d{2}\\b/);const dur=dm?dm[0]:'';if(!dur)return null;const title=lines.find(x=>x!==dl&&x.length>1&&x.length<100&&!/^(download|скачать|mp3|m4a|wav)$/i.test(x))||'';if(!title)return null;const img=c.querySelector('img');const cover=img?(img.currentSrc||img.src||''):'';const link=[...c.querySelectorAll('a[href]')].map(a=>a.href).find(h=>/\\/song\\/[0-9a-f-]{20,}/i.test(h))||'';return {title,dur,cover,link,key:[title,dur,cover,link].join('|')};};"
            + "const cardCandidates=()=>{const all=[...document.querySelectorAll('article,[role=article],[data-testid],section,li,div')].filter(visible).map(c=>({c,r:c.getBoundingClientRect()})).filter(x=>x.r.width>180&&x.r.height>65&&x.r.height<420&&songInfo(x.c)&&x.c.querySelector('img')&&x.c.querySelector('button,[role=button]'));all.sort((a,b)=>(a.r.width*a.r.height)-(b.r.width*b.r.height));const out=[],seen=new Set();for(const x of all){const i=songInfo(x.c);if(!i||seen.has(i.key))continue;seen.add(i.key);out.push({c:x.c,i});}return out;};"
            + "const pendingAcks=new Map();window.__astraMusicDeliveryAck=(key,ok)=>{const done=pendingAcks.get(key);if(done){pendingAcks.delete(key);done(!!ok);}};const sendBlob=async(blob,title)=>{const type=blob&&blob.type||'application/octet-stream';if(!blob||blob.size<4096||blob.size>512*1024*1024||!/audio|mpeg|mp4|wav|ogg|octet-stream/i.test(type))return;const key=(title||'')+'|'+blob.size+'|'+type;if(sent.has(key)||busy.has(key))return;busy.add(key);try{const delivered=await new Promise(async resolve=>{let done=false;const finish=ok=>{if(done)return;done=true;clearTimeout(timer);pendingAcks.delete(key);resolve(!!ok);};const timer=setTimeout(()=>finish(false),120000);pendingAcks.set(key,finish);try{if(!b.onTrackStart(title||titleNow(),type,blob.size,key)){finish(false);return;}const chunkSize=192*1024;for(let offset=0;offset<blob.size;offset+=chunkSize){const part=blob.slice(offset,Math.min(blob.size,offset+chunkSize));const base64=await new Promise((ok,no)=>{const fr=new FileReader();fr.onload=()=>ok(String(fr.result).split(',')[1]||'');fr.onerror=no;fr.readAsDataURL(part);});if(!base64||!b.onTrackChunk(key,base64)){try{b.onTrackAbort(key);}catch(_){}finish(false);return;}}b.onTrackFinish(key);}catch(e){try{b.onTrackAbort(key);}catch(_){}finish(false);}});if(delivered)sent.add(key);}finally{busy.delete(key);}};"
            + "const fetchBlob=async(u,t)=>{try{const r=await fetch(u);if(r.ok)await sendBlob(await r.blob(),t||titleNow());}catch(e){}};"
            + "const original=URL.createObjectURL.bind(URL);URL.createObjectURL=function(o){const u=original(o);try{if((armed||Date.now()<manualDownloadUntil)&&o instanceof Blob)setTimeout(()=>sendBlob(o,titleNow()),0);}catch(e){}return u;};"
            + "const tap=async e=>{if(!e)return false;e.click();await new Promise(r=>setTimeout(r,650));return true;};"
            + "const autoDownload=async(c,name,key)=>{if(attempted.has(key))return;const controls=[...c.querySelectorAll('button,[role=button]')].filter(visible);let more=controls.filter(e=>/more options|more|options|дополнительно|другие действия|меню/i.test(label(e)));if(more.length!==1){if(more.length>1)return;if(!controls.length)return;const ranked=controls.map(e=>({e,r:e.getBoundingClientRect(),svg:e.querySelector('svg')})).sort((a,b)=>{const score=x=>(x.r.right*2-x.r.top)+(x.svg&&/more|ellipsis|dots|horizontal/i.test([x.svg.getAttribute('aria-label'),x.svg.getAttribute('data-testid'),x.svg.innerHTML].join(' '))?100000:0);return score(b)-score(a);});more=[ranked[0].e];}attempted.add(key);try{await tap(more[0]);await new Promise(r=>setTimeout(r,5000));let items=[...document.querySelectorAll('button,[role=button],[role=menuitem]')].filter(visible);let dl=items.filter(e=>/^(download|скачать|загрузить)(\\\\b|$)/i.test(label(e)));if(dl.length!==1){attempted.delete(key);try{b.onDownloadState(name,'download_menu_not_found');}catch(_){}return;}await tap(dl[0]);await new Promise(r=>setTimeout(r,5000));let chosen=null,chosenFormat='',signature='',stable=0;const formatDeadline=Date.now()+15000;while(Date.now()<formatDeadline){items=[...document.querySelectorAll('button,[role=button],[role=menuitem]')].filter(visible);const formatOf=e=>{const t=label(e).toLowerCase();for(const f of ['m4a','mp3','wav'])if(t===f||t.startsWith(f+' ')||t.includes(' '+f+' '))return f;return '';};const candidates=items.filter(e=>formatOf(e));let next=null,nextFormat='';for(const wanted of ['m4a','mp3','wav']){next=candidates.find(e=>formatOf(e)===wanted)||null;if(next){nextFormat=wanted;break;}}if(next){const rect=next.getBoundingClientRect();const nextSignature=nextFormat+'|'+Math.round(rect.left)+'|'+Math.round(rect.top)+'|'+Math.round(rect.width)+'x'+Math.round(rect.height);if(nextSignature===signature)stable++;else{signature=nextSignature;stable=1;}chosen=next;chosenFormat=nextFormat;if(stable>=3)break;}else{chosen=null;chosenFormat='';signature='';stable=0;}await new Promise(r=>setTimeout(r,400));}if(!chosen||stable<3){attempted.delete(key);try{b.onDownloadState(name,'audio_format_menu_not_found');}catch(_){}return;}manualDownloadUntil=Date.now()+20000;await tap(chosen);try{b.onDownloadState(name,chosenFormat+'_selected');}catch(_){}}catch(e){attempted.delete(key);try{b.onDownloadState(name,'download_menu_error');}catch(_){}}};"
            + "const stable=new Map();const scan=()=>{if(armed||Date.now()<manualDownloadUntil)for(const el of document.querySelectorAll('audio,audio source,video,source[src],a[download]')){const u=el.currentSrc||el.src||el.href||el.getAttribute('src')||'';if(u.startsWith('blob:'))fetchBlob(u,titleNow());}"
            + "for(const x of cardCandidates()){const c=x.c,i=x.i;if(!armed||Date.now()<started||baseline.has(i.key))continue;const prev=stable.get(i.key)||{n:0,at:Date.now(),card:c};prev.n++;prev.card=c;stable.set(i.key,prev);if(prev.n<3)continue;baseline.add(i.key);stable.delete(i.key);try{b.onTrackDetected(i.title,i.link,norm(c.innerText),i.dur);if(i.link)b.onSongUrl(i.title,i.link);}catch(e){}autoDownload(c,i.title,i.key);}for(const k of [...stable.keys()])if(Date.now()-(stable.get(k).at||Date.now())>12000)stable.delete(k);};"
            + "document.addEventListener('click',e=>{const x=e.target&&e.target.closest('a[download],a,button,[role=button]');if(!x)return;const t=label(x);if(/(m4a|mp3|wav)/i.test(t))manualDownloadUntil=Date.now()+20000;const u=x.href||x.getAttribute('href')||'';if(u.startsWith('blob:'))fetchBlob(u,titleNow());},true);"
            + "for(const x of cardCandidates())baseline.add(x.i.key);"
            + "const captureBaseline=()=>{baseline.clear();for(const x of cardCandidates())baseline.add(x.i.key);try{localStorage.setItem('astraMusicBaselineV1',JSON.stringify([...baseline]));}catch(e){}};window.__astraMusicArmGeneration=()=>{captureBaseline();started=Date.now();armed=true;try{localStorage.setItem('astraMusicArmedV1','1');localStorage.setItem('astraMusicStartedV1',String(started));}catch(e){}};window.__astraMusicDisarmGeneration=()=>{armed=false;try{localStorage.removeItem('astraMusicArmedV1');localStorage.removeItem('astraMusicStartedV1');localStorage.removeItem('astraMusicBaselineV1');}catch(e){}};"
            + "scan();new MutationObserver(scan).observe(document.documentElement,{childList:true,subtree:true,attributes:true});setInterval(scan,1200);})();";
        view.evaluateJavascript(js, null);
    }

    private void enqueueAudioDownload(String rawUrl, String userAgent, String mimeType) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return;
        if (rawUrl.startsWith("blob:")) {
            // Blob URLs are origin-bound; the page observer forwards their bytes.
            if (status != null) status.setText("Получен blob-аудио адрес · передаю файл через внутренний аудиомост…");
            return;
        }
        try {
            Uri uri = Uri.parse(rawUrl);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null)
                throw new IllegalArgumentException("Разрешены только HTTPS-загрузки");
            String mime = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            boolean audio = mime.startsWith("audio/")
                    || path.endsWith(".mp3") || path.endsWith(".wav")
                    || path.endsWith(".m4a") || path.endsWith(".aac")
                    || path.endsWith(".flac") || path.endsWith(".ogg");
            if (!audio) {
                status.setText("Загрузка пропущена: ссылка не распознана как аудио.");
                return;
            }
            DownloadManager manager = (DownloadManager) host.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) throw new IllegalStateException("DownloadManager недоступен");
            String extension = path.contains(".wav") ? ".wav"
                    : path.contains(".m4a") ? ".m4a"
                    : path.contains(".flac") ? ".flac"
                    : path.contains(".ogg") ? ".ogg"
                    : path.contains(".aac") ? ".aac" : ".mp3";
            String name = "ASTRA_Music_" + System.currentTimeMillis() + extension;
            DownloadManager.Request request = new DownloadManager.Request(uri);
            request.setTitle("ASTRA Music · " + name);
            request.setDescription("Сохранение композиции Google Music");
            request.setMimeType(mime.isEmpty() ? "audio/mpeg" : mimeType);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(true);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "ASTRA/Music/" + name);
            if (userAgent != null && !userAgent.isEmpty()) request.addRequestHeader("User-Agent", userAgent);
            String cookie = androidx.webkit.WebViewCompat.getProfile(webView).getCookieManager().getCookie(rawUrl);
            if (cookie != null && !cookie.isEmpty()) request.addRequestHeader("Cookie", cookie);
            manager.enqueue(request);
            status.setText("Загрузка аудио запущена · Музыка/ASTRA/Music");
            Toast.makeText(host, "Загрузка аудио началась", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            status.setText("Не удалось начать загрузку: " + e.getMessage());
            Toast.makeText(host, "Ошибка загрузки аудио", Toast.LENGTH_LONG).show();
        }
    }

    @Override public SiteProfile profile() { return SiteProfile.googleMusic(); }
    @Override public View panelView() { return this; }
    @Override public void showForLogin() {
        SitePanelVisibility.showForLogin(host, this);
        onHostResume();
    }
    private void openProducerMode() {
        if (webView == null) return;
        status.setText("Проверяю, на каком экране Google Music…");
        String js = "(function(){const norm=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();"
            + "const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none'};"
            + "const nodes=[...document.querySelectorAll('button,[role=button],a')].filter(visible);"
            + "const producer=nodes.filter(e=>norm(e.innerText||e.getAttribute('aria-label'))==='producer');"
            + "if(producer.length===1){producer[0].click();return 'producer_opened';}"
            + "const start=nodes.filter(e=>/^(get started|начать|начать работу)$/i.test(norm(e.innerText||e.getAttribute('aria-label'))));"
            + "if(start.length===1){start[0].click();return 'onboarding';}"
            + "return producer.length>1?'producer_ambiguous':start.length>1?'start_ambiguous':'not_found';})()";
        webView.evaluateJavascript(js, value -> {
            if (value != null && value.contains("producer_opened"))
                status.setText("Producer открыт. Опиши песню выше и нажми «Создать песню».");
            else if (value != null && value.contains("onboarding"))
                status.setText("Открыт старт Google Music. Заверши вход или регистрацию на сайте, затем снова нажми Producer.");
            else if (value != null && (value.contains("producer_ambiguous") || value.contains("start_ambiguous")))
                status.setText("Нашла несколько похожих элементов. Автоматический переход отменён.");
            else status.setText("Не нашла Producer или Get started. Проверь, завершён ли вход в аккаунт.");
        });
    }

    /** Restore observation after Android recreated the Activity; never resubmit the provider prompt. */
    public void resumePendingGeneration(String prompt) {
        if (disposed || prompt == null || prompt.trim().isEmpty()) return;
        generationInFlight = true;
        activePrompt = prompt.trim();
        pendingPrompt = null;
        promptAttemptRunning = false;
        status.setText("Восстанавливаю отслеживание уже отправленной песни. Повторно отправлять промпт не буду.");
        if (pageLoaded && webView != null) webView.evaluateJavascript("if(window.__astraMusicObserverV3){window.__astraMusicRestoreScan&&window.__astraMusicRestoreScan();}", null);
    }

    @Override public void submitPrompt(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) {
            status.setText("Сначала введи описание песни.");
            return;
        }
        promptQueue.addLast(prompt.trim());
        status.setText("В очереди Google Music: " + promptQueue.size() + (generationInFlight ? " · текущая песня ещё создаётся." : " · готовлю первую песню…"));
        startNextQueuedPrompt();
    }

    private void startNextQueuedPrompt() {
        if (disposed || generationInFlight || promptAttemptRunning || webView == null) return;
        if (!pageLoaded) {
            status.setText("Google Music загружается. В очереди: " + promptQueue.size());
            return;
        }
        String next = promptQueue.pollFirst();
        if (next == null) return;
        activePrompt = next;
        pendingPrompt = next;
        generationInFlight = true;
        promptDeadlineMs = android.os.SystemClock.uptimeMillis() + 120000L;
        status.setText("Отправляю песню. Следующие в очереди: " + promptQueue.size());
        attemptPendingPrompt();
    }

    /** Called only after the current audio file has been received and stored by ASTRA. */
    public void onTrackDelivered() {
        if (disposed) return;
        if (webView != null) webView.evaluateJavascript("if(window.__astraMusicDisarmGeneration)window.__astraMusicDisarmGeneration();", null);
        generationInFlight = false;
        host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                .remove("google_music_submitted_at").apply();
        activePrompt = null;
        pendingPrompt = null;
        promptAttemptRunning = false;
        status.setText(promptQueue.isEmpty()
                ? "Песня получена. Producer готов к следующей генерации."
                : "Песня получена. Запускаю следующую из очереди (" + promptQueue.size() + " осталось)…");
        mainHandler.postDelayed(() -> startNextQueuedPrompt(), 1200);
    }

    private void attemptPendingPrompt() {
        if (disposed || pendingPrompt == null || promptAttemptRunning || webView == null) return;
        if (!pageLoaded) return;
        if (android.os.SystemClock.uptimeMillis() > promptDeadlineMs) {
            status.setText("Google Music не открыл поле Producer за 2 минуты. Текущее задание остановлено; очередь сохранена.");
            generationInFlight = false;
            activePrompt = null;
            pendingPrompt = null;
            mainHandler.postDelayed(() -> startNextQueuedPrompt(), 800);
            return;
        }
        promptAttemptRunning = true;
        submitPromptNow(pendingPrompt);
    }

    private void submitPromptNow(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) {
            status.setText("Сначала введи описание песни.");
            return;
        }
        host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                .putString("google_music_prompt", prompt.trim()).apply();
        if (webView == null) return;
        status.setText("Проверяю поле Producer и готовность кнопки создания…");
        final String quoted = JSONObject.quote(prompt.trim());
        String js = "(function(){try{"
            + "const p=" + quoted + ";const norm=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();"
            + "const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none'};"
            + "const fields=[...document.querySelectorAll('textarea,[contenteditable=true],[role=textbox],input[type=text]')].filter(visible);"
            + "const score=e=>{const s=norm([e.getAttribute('placeholder'),e.getAttribute('aria-label'),e.getAttribute('data-placeholder'),e.getAttribute('name'),e.getAttribute('data-testid')].join(' '));return (/song|music|describe|prompt|напиши|опиши|песня|музык/.test(s)?10:0)+(e.tagName==='TEXTAREA'?2:0)+(e.isContentEditable?1:0)};"
            + "if(!fields.length)return JSON.stringify({state:'field_missing'});fields.sort((a,b)=>score(b)-score(a));"
            + "if(score(fields[0])===0||(fields.length>1&&score(fields[0])===score(fields[1])))return JSON.stringify({state:'field_ambiguous'});"
            + "const f=fields[0];f.focus();if(f.isContentEditable)f.textContent=p;else{const proto=f.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:f.tagName==='INPUT'?HTMLInputElement.prototype:Object.getPrototypeOf(f);const setter=Object.getOwnPropertyDescriptor(proto,'value')?.set;if(setter)setter.call(f,p);else f.value=p;}"
            + "f.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));f.dispatchEvent(new Event('change',{bubbles:true}));"
            + "const form=f.closest('form');const buttons=[...(form||document).querySelectorAll('button,[role=button],input[type=submit]')].filter(visible).filter(e=>!e.disabled&&e.getAttribute('aria-disabled')!=='true');"
            + "const matches=buttons.filter(e=>/create|generate|submit|send|arrow.?up|создать|сгенерировать|отправить/.test(norm([e.innerText,e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-testid'),e.getAttribute('type')].join(' '))));"
            + "if(matches.length===1){if(window.__astraMusicArmGeneration)window.__astraMusicArmGeneration();matches[0].click();return JSON.stringify({state:'clicked'});}if(matches.length>1)return JSON.stringify({state:'button_ambiguous'});"
            + "if(form&&buttons.length===1){if(window.__astraMusicArmGeneration)window.__astraMusicArmGeneration();form.requestSubmit(buttons[0]);return JSON.stringify({state:'form_submitted'});}return JSON.stringify({state:'button_missing'});"
            + "}catch(e){return JSON.stringify({state:'error',message:String(e)});}})()";
        webView.evaluateJavascript(js, value -> {
            String raw = value == null ? "" : value;
            try {
                Object decoded = new org.json.JSONTokener(raw).nextValue();
                JSONObject result = decoded instanceof JSONObject ? (JSONObject) decoded : new JSONObject(String.valueOf(decoded));
                String state = result.optString("state", "unknown");
                promptAttemptRunning = false;
                if ("clicked".equals(state) || "form_submitted".equals(state)) {
                    pendingPrompt = null;
                    host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                            .putLong("google_music_submitted_at", System.currentTimeMillis()).commit();
                    status.setText("Запрос отправлен. Отслеживаю появление новой песни и аудио. В очереди: " + promptQueue.size());
                }
                else if ("field_missing".equals(state) && pendingPrompt != null) {
                    status.setText("Жду появления поля Producer…");
                    mainHandler.postDelayed(() -> attemptPendingPrompt(), 1200);
                }
                else if ("field_ambiguous".equals(state)) status.setText("На странице несколько похожих полей. Открой Producer, чтобы не вставить промпт не туда.");
                else if ("field_missing".equals(state)) status.setText("Не нашла поле Producer. Нажми Producer на сайте и повтори.");
                else if ("button_missing".equals(state)) status.setText("Промпт вставлен, но кнопка создания не распознана. Проверь сайт и нажми её вручную.");
                else if ("button_ambiguous".equals(state)) status.setText("Найдено несколько возможных кнопок. Автоматический клик отменён во избежание ошибочного запуска.");
                else status.setText("Не удалось безопасно отправить промпт: " + result.optString("message", state));
            } catch (Exception e) {
                promptAttemptRunning = false;
                status.setText("Сайт не подтвердил отправку промпта. Проверь Producer вручную.");
            }
        });
    }

    @Override public boolean observeTask(String providerTaskId) { return false; }
    @Override public void onHostResume() {
        if (webView != null) { webView.onResume(); webView.resumeTimers(); if (pendingPrompt != null) mainHandler.postDelayed(() -> attemptPendingPrompt(), 500); else mainHandler.postDelayed(() -> startNextQueuedPrompt(), 500); }
    }
    private void flushMusicSession() {
        try {
            if (webView != null) {
                androidx.webkit.WebViewCompat.getProfile(webView).getCookieManager().flush();
            }
        } catch (Throwable ignored) { }
    }

    @Override public void onHostPause() {
        // Keep the authenticated Producer page executing while ASTRA is backgrounded.
        // Do not call WebView.onPause(): it suspends page timers used by generation observation.
        flushMusicSession();
        if (webView != null) { webView.onResume(); webView.resumeTimers(); }
    }
    private void hideForChat() {
        // Hide visually but keep WebView timers and the page running in the
        // attached workerHost. Pausing here used to interrupt background work.
        SitePanelVisibility.hideForBackgroundAutomation(host, this);
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
        }
    }
    @Override public void dispose() {
        flushMusicSession();
        disposed = true;
        promptQueue.clear();
        mainHandler.removeCallbacksAndMessages(null);
        if (musicWakeLock != null && musicWakeLock.isHeld()) musicWakeLock.release();
        musicWakeLock = null;
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        setVisibility(View.GONE);
    }
}
