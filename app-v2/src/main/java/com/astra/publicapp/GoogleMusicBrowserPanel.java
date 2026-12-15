package com.astra.publicapp;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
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

    public GoogleMusicBrowserPanel(Activity host, String initialPrompt, GeneratorResultListener listener) {
        super(host);
        this.host = host;
        this.resultListener = listener;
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
        @JavascriptInterface public void onTrackDetected(String title, String duration, String description, String coverUrl) {
            if (disposed) return;
            host.runOnUiThread(() -> {
                if (status != null && !disposed) {
                    String name = title == null || title.isEmpty() ? "новая композиция" : title;
                    status.setText("Найдена новая песня: " + name + (duration == null || duration.isEmpty() ? "" : " · " + duration) + ". Получаю аудио…");
                }
            });
        }
        @JavascriptInterface public void onSongUrl(String title, String songUrl) {
            if (disposed || songUrl == null || !songUrl.startsWith("https://www.flowmusic.app/song/")) return;
            String safeTitle = title == null ? "Google Music" : title;
            host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                    .putString("google_music_last_song_url", songUrl)
                    .putString("google_music_last_song_title", safeTitle)
                    .apply();
            host.runOnUiThread(() -> {
                if (!disposed && status != null)
                    status.setText("Найдена ссылка песни: " + safeTitle + " · готовлю получение аудио…");
            });
        }
        @JavascriptInterface public void onDownloadState(String title, String state) {
            if (disposed) return;
            host.runOnUiThread(() -> {
                if (status == null || disposed) return;
                String name = title == null ? "песня" : title;
                if ("mp3_selected".equals(state)) status.setText("Выбрана загрузка MP3 для «" + name + "». Ожидаю аудиофайл…");
                else status.setText("Автозагрузка «" + name + "»: " + state);
            });
        }
        @JavascriptInterface public void onTrack(String audioBase64, String title, String coverBase64, String mimeType) {
            if (disposed || audioBase64 == null || audioBase64.isEmpty()) return;
            String fingerprint = (title == null ? "" : title) + ":" + audioBase64.hashCode() + ":" + audioBase64.length();
            synchronized (capturedTracks) {
                if (!capturedTracks.add(fingerprint)) return;
            }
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
        String js = "(function(){if(window.__astraMusicObserver)return;window.__astraMusicObserver=true;"
            + "const b=window.ASTRAMusicBridge;if(!b)return;const sent=new Set(),busy=new Set(),knownCards=new Set();"
            + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim();"
            + "const visible=e=>{const r=e.getBoundingClientRect();return r.width>40&&r.height>30;};"
            + "const cardNodes=()=>[...document.querySelectorAll('article,[role=article],[data-testid],section,li')].filter(visible).filter(e=>{const t=norm(e.innerText);return t.length>8&&t.length<1400&&/\\b\\d{1,2}:\\d{2}\\b/.test(t)&&!!e.querySelector('img');});"
            + "const cardInfo=e=>{const lines=(e.innerText||'').split('\\n').map(norm).filter(Boolean);const title=lines.find(x=>x.length>1&&x.length<90&&!/^\\d{1,2}:\\d{2}$/.test(x)&&!/^(download|скачать|загрузить|remix|share|поделиться)$/i.test(x))||'Google Music';"
            + "const duration=lines.find(x=>/^\\d{1,2}:\\d{2}$/.test(x))||'';const desc=lines.filter(x=>x!==title&&x!==duration).slice(0,4).join(' ');const img=e.querySelector('img');return {title,duration,desc,cover:img?img.currentSrc||img.src:''};};"
            + "const cards=cardNodes();for(const e of cards){const d=cardInfo(e);knownCards.add(d.title+'|'+d.duration+'|'+d.desc.slice(0,100));}"
            + "const songUrl=e=>{const nodes=[e,...e.querySelectorAll('a[href]')];for(const n of nodes){const h=n.href||n.getAttribute('href')||'';if(/https?:\\/\\/www\\.flowmusic\\.app\\/song\\/[0-9a-f-]{30,}/i.test(h))return h;const m=h.match(/\\/song\\/[0-9a-f-]{30,}/i);if(m)return 'https://www.flowmusic.app'+m[0];}return '';};"
            + "const data=async u=>{try{const r=await fetch(u);if(!r.ok)return null;const x=await r.blob();if(!x.size)return null;const base64=await new Promise(ok=>{const f=new FileReader();f.onload=()=>ok(String(f.result).split(',')[1]||'');f.onerror=()=>ok('');f.readAsDataURL(x);});return base64?{base64,mime:x.type||'application/octet-stream'}:null;}catch(e){return null;}};"
            + "const label=e=>norm([e.innerText,e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-testid'),e.getAttribute('data-tooltip')].join(' '));"
            + "const tap=async(e)=>{if(!e)return false;e.click();await new Promise(r=>setTimeout(r,650));return true;};"
            + "const downloadTrack=async(card,d,key)=>{if(sent.has('track:'+key))return;sent.add('track:'+key);"
            + "try{const buttons=[...card.querySelectorAll('button,[role=button]')].filter(visible);"
            + "let menu=buttons.find(x=>/more|options|меню|дополнительно|more options/i.test(label(x)));"
            + "if(!menu){const unlabeled=buttons.filter(x=>!label(x)&&x.querySelector('svg'));if(unlabeled.length===1)menu=unlabeled[0];}"
            + "if(!menu){b.onDownloadState(d.title,'menu_button_not_found');return;}await tap(menu);"
            + "let items=[...document.querySelectorAll('[role=menuitem],button,[role=button]')].filter(visible);"
            + "let dl=items.filter(x=>/^(download|скачать|загрузить)(\\b|$)/i.test(label(x)));"
            + "if(dl.length!==1){b.onDownloadState(d.title,dl.length?'download_menu_ambiguous':'download_menu_not_found');return;}await tap(dl[0]);"
            + "items=[...document.querySelectorAll('[role=menuitem],button,[role=button]')].filter(visible);"
            + "let mp3=items.filter(x=>/^mp3$/i.test(label(x)));"
            + "if(mp3.length!==1){b.onDownloadState(d.title,mp3.length?'mp3_option_ambiguous':'mp3_option_not_found');return;}"
            + "b.onDownloadState(d.title,'mp3_selected');await tap(mp3[0]);"
            + "}catch(err){b.onDownloadState(d.title,'error:'+String(err));}};"
            + "const scan=async()=>{for(const e of cardNodes()){const d=cardInfo(e),key=d.title+'|'+d.duration+'|'+d.desc.slice(0,100);const link=songUrl(e);if(link){try{b.onSongUrl(d.title,link);}catch(_){}}if(!knownCards.has(key)){knownCards.add(key);try{b.onTrackDetected(d.title,d.duration,d.desc,d.cover);}catch(_){}downloadTrack(e,d,key);}}}"
            + "for(const a of document.querySelectorAll('audio,source,a[href^=\\\"blob:\\\"]')){const u=a.currentSrc||a.src||a.href;if(!u||!u.startsWith('blob:')||sent.has(u)||busy.has(u))continue;busy.add(u);"
            + "const root=a.closest('article,[role=article],[data-testid],section,li')||a.parentElement?.parentElement||document.body;const d=cardInfo(root);"
            + "const cover=d.cover?await data(d.cover):null;const audio=await data(u);if(audio&&audio.base64){b.onTrack(audio.base64,d.title,cover?cover.base64:'',audio.mime);sent.add(u);}busy.delete(u);}};"
            + "document.addEventListener('click',e=>{const el=e.target&&e.target.closest('button,[role=button],a');if(!el)return;const s=norm([el.innerText,el.getAttribute('aria-label'),el.getAttribute('title'),el.getAttribute('data-testid')].join(' '));if(/download|скачать|загрузить/i.test(s))setTimeout(scan,500);},true);"
            + "scan();new MutationObserver(scan).observe(document.documentElement,{childList:true,subtree:true,attributes:true});setInterval(scan,1800);})();";
        view.evaluateJavascript(js, null);
    }

    private void captureBlobUrl(String rawUrl, String fallbackTitle) {
        if (webView == null || rawUrl == null || !rawUrl.startsWith("blob:")) return;
        status.setText("Получаю аудио из Google Music…");
        String quoted = JSONObject.quote(rawUrl);
        String title = JSONObject.quote(fallbackTitle == null ? "Google Music" : fallbackTitle);
        String js = "(async()=>{try{const u=" + quoted + ";const r=await fetch(u);if(!r.ok)throw new Error('HTTP '+r.status);"
            + "const blob=await r.blob();if(!blob.size)throw new Error('empty blob');"
            + "const base64=await new Promise((ok,no)=>{const fr=new FileReader();fr.onload=()=>ok(String(fr.result).split(',')[1]||'');fr.onerror=no;fr.readAsDataURL(blob);});"
            + "const b=window.ASTRAMusicBridge;if(!b)throw new Error('bridge unavailable');"
            + "b.onTrack(base64," + title + ", '', blob.type||'application/octet-stream');return 'captured';"
            + "}catch(e){return 'error:'+String(e);}})()";
        webView.evaluateJavascript(js, value -> {
            if (status != null && !disposed && value != null && value.contains("error"))
                status.setText("Не удалось получить аудио из blob: " + value);
        });
    }

    private void enqueueAudioDownload(String rawUrl, String userAgent, String mimeType) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return;
        if (rawUrl.startsWith("blob:")) {
            captureBlobUrl(rawUrl, "Google Music");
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
        promptDeadlineMs = android.os.SystemClock.uptimeMillis() + 90000L;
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
            status.setText("Google Music не подготовил Producer за 90 секунд. Проверь вход и экран Producer, затем нажми «Создать песню» ещё раз.");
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
            + "const form=f.closest('form');const all=[...document.querySelectorAll('button,[role=button],input[type=submit]')].filter(visible);"
            + "const label=e=>norm([e.innerText,e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-testid'),e.getAttribute('data-tooltip'),e.getAttribute('type')].join(' '));"
            + "const isSend=e=>/(^|\\b)(send|submit|create|generate|отправить|создать|сгенерировать)(\\b|$)/i.test(label(e))||/arrow.?up|send.?icon|submit.?button|generate.?button/.test(label(e));"
            + "const scoped=all.filter(e=>!form||form.contains(e));const pool=scoped.some(isSend)?scoped:all;const matches=pool.filter(isSend);"
            + "if(matches.length>1)return JSON.stringify({state:'button_ambiguous',count:matches.length});"
            + "if(matches.length===1){const b=matches[0];if(b.disabled||b.getAttribute('aria-disabled')==='true')return JSON.stringify({state:'button_not_ready'});b.click();return JSON.stringify({state:'clicked',label:label(b)});}"
            + "const submitters=pool.filter(e=>/submit/i.test(e.getAttribute('type')||''));if(submitters.length===1){if(submitters[0].disabled)return JSON.stringify({state:'button_not_ready'});submitters[0].click();return JSON.stringify({state:'clicked'});}"
            + "return JSON.stringify({state:'button_missing'});"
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
                    status.setText("Промпт отправлен. Google Music может начать генерацию без сообщения — отслеживаю появление новой песни…");
                }
                else if (("field_missing".equals(state) || "button_not_ready".equals(state)) && pendingPrompt != null) {
                    status.setText("button_not_ready".equals(state)
                            ? "Кнопка отправки пока неактивна. Жду готовности…"
                            : "Жду появления поля Producer…");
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
        if (webView != null) { webView.onResume(); webView.resumeTimers(); if (pendingPrompt != null) mainHandler.postDelayed(() -> attemptPendingPrompt(), 500); }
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
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        setVisibility(View.GONE);
    }
}
