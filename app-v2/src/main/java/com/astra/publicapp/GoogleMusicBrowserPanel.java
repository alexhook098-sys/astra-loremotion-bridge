package com.astra.publicapp;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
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
    private boolean generationActive;
    private long generationStartedAt;
    private int generationObserverPolls;
    private final Runnable generationObserver = new Runnable() {
        @Override public void run() {
            if (disposed || webView == null || !generationActive) return;
            webView.evaluateJavascript(
                "(function(){try{const t=(document.body&&document.body.innerText)||'';"
                + "const cards=[...document.querySelectorAll('article,[role=article],[data-testid],section,li')];"
                + "const songs=cards.filter(e=>/\\b\\d{1,2}:\\d{2}\\b/.test(e.innerText||'')).length;"
                + "const audio=document.querySelectorAll('audio').length;"
                + "const busy=document.querySelectorAll('[aria-busy=true],[role=progressbar]').length;"
                + "return JSON.stringify({ready:document.readyState,hidden:document.hidden,visibility:document.visibilityState,"
                + "songs:songs,audio:audio,busy:busy,tail:t.slice(-900)});}catch(e){return JSON.stringify({error:String(e)});}})()",
                value -> {
                    generationObserverPolls++;
                    android.util.Log.i("ASTRA-MUSIC-OBSERVER",
                        "poll=" + generationObserverPolls + " elapsed="
                        + (android.os.SystemClock.elapsedRealtime() - generationStartedAt)
                        + " evidence=" + value);
                    if (generationActive && !disposed && webView != null)
                        mainHandler.postDelayed(this, 5000L);
                });
        }
    };

    private void beginBackgroundGeneration() {
        generationActive = true;
        generationStartedAt = android.os.SystemClock.elapsedRealtime();
        generationObserverPolls = 0;
        try {
            PowerManager pm = (PowerManager) host.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                if (musicWakeLock == null) {
                    musicWakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "ASTRA:GoogleMusicGeneration");
                    musicWakeLock.setReferenceCounted(false);
                }
                if (!musicWakeLock.isHeld()) musicWakeLock.acquire();
                android.util.Log.i("ASTRA-MUSIC", "Partial WakeLock acquired for active generation");
            }
        } catch (Throwable e) {
            android.util.Log.w("ASTRA-MUSIC", "WakeLock unavailable", e);
        }
        if (webView != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
            android.util.Log.i("ASTRA-MUSIC", "Renderer priority set to IMPORTANT; waivedWhenNotVisible=false");
        }
        mainHandler.removeCallbacks(generationObserver);
        mainHandler.postDelayed(generationObserver, 1500L);
    }

    private void releaseGenerationWakeLock(String reason) {
        generationActive = false;
        mainHandler.removeCallbacks(generationObserver);
        if (musicWakeLock != null && musicWakeLock.isHeld()) {
            try { musicWakeLock.release(); } catch (Throwable ignored) { }
        }
        android.util.Log.i("ASTRA-MUSIC", "Generation WakeLock released: " + reason);
    }

    public GoogleMusicBrowserPanel(Activity host, String initialPrompt, GeneratorResultListener listener) {
        super(host);
        this.host = host;
        this.resultListener = listener;
        setOrientation(VERTICAL);
        setBackgroundColor(android.graphics.Color.rgb(8, 11, 24));

        // Match Google Flow: hold a partial CPU WakeLock for the lifetime of
        // this persistent background WebView session, not only after prompt submit.
        try {
            PowerManager pm = (PowerManager) host.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                musicWakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "ASTRA:GoogleMusicGeneration");
                musicWakeLock.setReferenceCounted(false);
                musicWakeLock.acquire();
                android.util.Log.i("ASTRA-MUSIC", "Partial WakeLock acquired for persistent session (Flow parity)");
            }
        } catch (Throwable e) {
            android.util.Log.w("ASTRA-MUSIC", "Persistent session WakeLock unavailable", e);
        }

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
            android.util.Log.i("ASTRA-MUSIC", "Renderer priority set to IMPORTANT; waivedWhenNotVisible=false");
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
                    if (pendingPrompt != null) mainHandler.postDelayed(() -> attemptPendingPrompt(), 700);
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
        @JavascriptInterface public void onTrack(String audioBase64, String title, String coverBase64, String mimeType) {
            if (disposed || audioBase64 == null || audioBase64.isEmpty()) return;
            new Thread(() -> {
                try {
                    byte[] audio = Base64.decode(audioBase64, Base64.DEFAULT);
                    if (audio.length < 4096 || audio.length > 80 * 1024 * 1024) return;
                    File dir = new File(host.getFilesDir(), "music");
                    if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Не удалось создать папку Music");
                    String safe = (title == null ? "ASTRA_Music" : title).replaceAll("[^A-Za-z0-9А-Яа-я _-]", "").trim();
                    if (safe.isEmpty()) safe = "ASTRA_Music";
                    String ext = mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("wav") ? ".wav" : mimeType != null && (mimeType.toLowerCase(Locale.ROOT).contains("mp4") || mimeType.toLowerCase(Locale.ROOT).contains("m4a")) ? ".m4a" : mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("ogg") ? ".ogg" : mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("mpeg") ? ".mp3" : ".audio";
                    File audioFile = new File(dir, safe + "_" + System.currentTimeMillis() + ext);
                    try (FileOutputStream out = new FileOutputStream(audioFile)) { out.write(audio); }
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
                        if (!disposed && resultListener != null)
                            resultListener.onGoogleMusicTrackReady(Uri.fromFile(audioFile), name, art);
                    });
                } catch (Exception e) {
                    host.runOnUiThread(() -> { if (status != null) status.setText("Не удалось сохранить песню: " + e.getMessage()); });
                }
            }).start();
        }
    }

    private void installTrackObserver(WebView view) {
        // The site may never emit a generation-start message. Observe the
        // actual player, song routes, audio elements and blobs instead.
        String js = "(function(){if(window.__astraMusicObserverV2)return;window.__astraMusicObserverV2=true;"
            + "const b=window.ASTRAMusicBridge;if(!b)return;const seen=new Set(),busy=new Set(),known=new Set();"
            + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim();"
            + "const visible=e=>{if(!e)return false;const r=e.getBoundingClientRect();return r.width>24&&r.height>18;};"
            + "const titleNow=()=>{const h=[...document.querySelectorAll('h1,h2,[data-testid*=title]')].find(visible);if(h&&norm(h.innerText))return norm(h.innerText);"
            + "const aud=document.querySelector('audio');if(aud){const p=aud.closest('[data-testid],article,section')||aud.parentElement?.parentElement;if(p){const t=norm(p.innerText).split('\\n').filter(Boolean)[0];if(t)return t;}}"
            + "const text=norm(document.body?document.body.innerText:'');const m=text.match(/(?:^|\\n)([^\\n]{2,80})\\n(?:\\d{1,2}:\\d{2})/);return m?m[1]:'Google Music';};"
            + "const songHref=()=>{const m=(location.href||'').match(/https?:\\/\\/www\\.flowmusic\\.app\\/song\\/[0-9a-f-]{30,}/i);if(m)return m[0];"
            + "for(const a of document.querySelectorAll('a[href]')){const h=a.href||'';if(/\\/song\\/[0-9a-f-]{30,}/i.test(h))return h;}return '';};"
            + "const reportUrl=()=>{const u=songHref();if(u)try{b.onSongUrl(titleNow(),u);}catch(e){}};"
            + "const sendBlob=async(blob,title,cover)=>{try{if(!blob||blob.size<4096||blob.size>80*1024*1024)return;"
            + "const type=blob.type||'application/octet-stream';if(type&&!/audio|octet-stream|mp4/i.test(type))return;"
            + "const key=title+'|'+blob.size+'|'+type;if(seen.has(key)||busy.has(key))return;busy.add(key);"
            + "const base64=await new Promise((ok,no)=>{const fr=new FileReader();fr.onload=()=>ok(String(fr.result).split(',')[1]||'');fr.onerror=no;fr.readAsDataURL(blob);});"
            + "if(base64){b.onTrack(base64,title||'Google Music',cover||'',type);seen.add(key);}busy.delete(key);"
            + "}catch(e){}};"
            + "const fetchBlob=async(url,title)=>{try{const r=await fetch(url);if(!r.ok)return;const blob=await r.blob();await sendBlob(blob,title||titleNow(),'');}catch(e){}};"
            + "const originalCreate=URL.createObjectURL.bind(URL);URL.createObjectURL=function(obj){const u=originalCreate(obj);"
            + "try{if(obj instanceof Blob&&(/audio|mpeg|mp4|wav|ogg/i.test(obj.type)||obj.size>4096&&obj.type===''))"
            + "setTimeout(()=>sendBlob(obj,titleNow(),''),0);}catch(e){}return u;};"
            + "const scan=()=>{reportUrl();const title=titleNow();"
            + "for(const a of document.querySelectorAll('audio, audio source, source[src], a[download][href^=\"blob:\"]')){"
            + "const u=a.currentSrc||a.src||a.href||a.getAttribute('src')||'';if(u.startsWith('blob:'))fetchBlob(u,title);}"
            + "for(const card of document.querySelectorAll('article,[role=article],[data-testid],section,li')){if(!visible(card))continue;"
            + "const t=norm(card.innerText);if(t.length<8||t.length>1200)continue;"
            + "const link=[...card.querySelectorAll('a[href]')].map(a=>a.href).find(h=>/\\/song\\/[0-9a-f-]{30,}/i.test(h));"
            + "if(link){const key=link+'|'+t.slice(0,100);if(!known.has(key)){known.add(key);const name=t.split('\\n').map(norm).find(x=>x.length>1&&x.length<90)||title;"
            + "try{b.onTrackDetected(name,'',t,'');b.onSongUrl(name,link);}catch(e){}autoDownload(card,name,key);}}"
            + "}};"
            + "const label=e=>norm([e.innerText,e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-testid'),e.getAttribute('data-tooltip')].join(' ')).toLowerCase();"
            + "const tap=async e=>{if(!e)return false;e.click();await new Promise(r=>setTimeout(r,700));return true;};"
            + "const autoDownload=async(card,name,key)=>{if(known.has('dl:'+key))return;known.add('dl:'+key);try{"
            + "let btns=[...card.querySelectorAll('button,[role=button]')].filter(visible);"
            + "let more=btns.find(e=>/more|options|дополнительно|меню/i.test(label(e)));"
            + "if(!more){const icon=btns.filter(e=>!label(e)&&e.querySelector('svg'));if(icon.length===1)more=icon[0];}"
            + "if(!more)return;await tap(more);let items=[...document.querySelectorAll('button,[role=button],[role=menuitem]')].filter(visible);"
            + "let dl=items.filter(e=>/^(download|скачать|загрузить)(\\b|$)/i.test(label(e)));if(dl.length!==1)return;await tap(dl[0]);"
            + "items=[...document.querySelectorAll('button,[role=button],[role=menuitem]')].filter(visible);"
            + "let mp3=items.filter(e=>/^mp3(\\b|$)/i.test(label(e)));if(mp3.length===1){try{b.onDownloadState(name,'mp3_selected');}catch(e){}await tap(mp3[0]);}"
            + "}catch(e){try{b.onDownloadState(name,'download_menu_error');}catch(_){}}};"
            + "document.addEventListener('click',e=>{const a=e.target&&e.target.closest('a[download],a[href^=\"blob:\"],button,[role=button]');if(!a)return;"
            + "const u=a.href||a.getAttribute('href')||'';if(u.startsWith('blob:'))fetchBlob(u,titleNow());"
            + "if(/download|скачать|загрузить|mp3/i.test(label(a)))setTimeout(scan,400);},true);"
            + "const audios=()=>{for(const a of document.querySelectorAll('audio')){const u=a.currentSrc||a.src||'';if(u.startsWith('blob:'))fetchBlob(u,titleNow());}};"
            + "scan();audios();new MutationObserver(()=>{scan();audios();}).observe(document.documentElement,{childList:true,subtree:true,attributes:true});"
            + "setInterval(()=>{scan();audios();},1400);})();";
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

    @Override public void submitPrompt(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) {
            status.setText("Сначала введи описание песни.");
            return;
        }
        pendingPrompt = prompt.trim();
        promptDeadlineMs = android.os.SystemClock.uptimeMillis() + 30000L;
        if (!pageLoaded || webView == null) {
            status.setText("Google Music загружается. Отправлю промпт после готовности Producer…");
            return;
        }
        attemptPendingPrompt();
    }

    private void attemptPendingPrompt() {
        if (disposed || pendingPrompt == null || promptAttemptRunning || webView == null) return;
        if (!pageLoaded) return;
        if (android.os.SystemClock.uptimeMillis() > promptDeadlineMs) {
            status.setText("Google Music не открыл поле Producer за 30 секунд. Проверь вход и экран Producer, затем нажми «Создать песню» ещё раз.");
            pendingPrompt = null;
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
            + "if(matches.length===1){matches[0].click();return JSON.stringify({state:'clicked'});}if(matches.length>1)return JSON.stringify({state:'button_ambiguous'});"
            + "if(form&&buttons.length===1){form.requestSubmit(buttons[0]);return JSON.stringify({state:'form_submitted'});}return JSON.stringify({state:'button_missing'});"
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
                    status.setText("Запрос отправлен. Отслеживаю выполнение генерации и появление песни в фоновой сессии…");
                    beginBackgroundGeneration();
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
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
            if (pageLoaded && !disposed) {
                // Restore the existing Producer page in place. Do not reload it
                // and do not navigate through Library/Chat: that can lose SPA state.
                mainHandler.postDelayed(() -> {
                    if (webView == null || disposed) return;
                    webView.evaluateJavascript(
                            "(function(){try{window.dispatchEvent(new Event('focus'));"
                                    + "document.dispatchEvent(new Event('visibilitychange'));"
                                    + "window.dispatchEvent(new Event('pageshow'));"
                                    + "return document.visibilityState;}catch(e){return 'error:'+e;}})()",
                            null);
                    installTrackObserver(webView);
                }, 350);
            }
            if (pendingPrompt != null)
                mainHandler.postDelayed(() -> attemptPendingPrompt(), 500);
            if (generationActive) mainHandler.postDelayed(generationObserver, 1200L);
        }
    }
    private void flushMusicSession() {
        try {
            if (webView != null) {
                androidx.webkit.WebViewCompat.getProfile(webView).getCookieManager().flush();
            }
        } catch (Throwable ignored) { }
    }

    @Override public void onHostPause() {
        flushMusicSession();
        if (webView != null) webView.onPause();
    }
    private void hideForChat() {
        // Hide visually but keep WebView timers and the page running in the
        // attached workerHost. Pausing here used to interrupt background work.
        SitePanelVisibility.hideForChat(host, this);
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
        }
    }
    @Override public void dispose() {
        flushMusicSession();
        disposed = true;
        mainHandler.removeCallbacksAndMessages(null);
        releaseGenerationWakeLock("dispose");
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        setVisibility(View.GONE);
    }
}
