package com.astra.publicapp;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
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
    private EditText promptInput;
    private Button createButton;
    private boolean disposed;
    private boolean producerOpenRequested;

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

        android.content.SharedPreferences musicPrefs =
                host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE);
        promptInput = createMusicField("Идея / промпт: о чём песня, настроение, сюжет…", 2, 4);
        promptInput.setText(initialPrompt == null || initialPrompt.trim().isEmpty()
                ? musicPrefs.getString("google_music_prompt", "") : initialPrompt);
        EditText styleInput = createMusicField("Стиль: жанр, звучание, темп, инструменты, вокал…", 2, 4);
        styleInput.setText(musicPrefs.getString("google_music_style", ""));
        EditText lyricsInput = createMusicField("Текст песни целиком (куплеты, припев, бридж)…", 5, 12);
        lyricsInput.setText(musicPrefs.getString("google_music_lyrics", ""));
        attachSavedField(promptInput, "google_music_prompt");
        attachSavedField(styleInput, "google_music_style");
        attachSavedField(lyricsInput, "google_music_lyrics");
        addView(promptInput, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(styleInput, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(lyricsInput, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(host);
        actions.setOrientation(HORIZONTAL);
        actions.setPadding(10, 5, 10, 8);
        createButton = new Button(host);
        createButton.setText("Создать песню");
        createButton.setOnClickListener(v -> submitPrompt(buildCombinedPrompt()));
        actions.addView(createButton, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(actions, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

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
                    installTrackObserver(view);\n                    // Open the Producer workspace automatically after the page is ready.
                    // This avoids requiring a second manual tap before generation.
                    view.postDelayed(() -> {
                        if (!disposed && webView == view) openProducerMode();
                    }, 900);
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

    private EditText createMusicField(String hint, int minLines, int maxLines) {
        EditText field = new EditText(host);
        field.setTextColor(Color.WHITE);
        field.setHintTextColor(Color.rgb(135, 145, 165));
        field.setHint(hint);
        field.setTextSize(14);
        field.setMinLines(minLines);
        field.setMaxLines(maxLines);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setPadding(14, 10, 14, 10);
        field.setBackgroundColor(Color.rgb(25, 30, 45));
        return field;
    }

    private void attachSavedField(EditText field, String key) {
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                        .putString(key, value.toString()).apply();
            }
            @Override public void afterTextChanged(android.text.Editable value) { }
        });
    }

    private String buildCombinedPrompt() {
        String idea = promptInput == null ? "" : promptInput.getText().toString().trim();
        // Style and lyrics fields are attached to the panel's view hierarchy.
        EditText style = (EditText) getChildAt(3);
        EditText lyrics = (EditText) getChildAt(4);
        String sound = style == null ? "" : style.getText().toString().trim();
        String words = lyrics == null ? "" : lyrics.getText().toString().trim();
        StringBuilder combined = new StringBuilder();
        if (!idea.isEmpty()) combined.append("SONG IDEA / PROMPT:\\n").append(idea);
        if (!sound.isEmpty()) {
            if (combined.length() > 0) combined.append("\\n\\n");
            combined.append("STYLE PROMPT:\\n").append(sound);
        }
        if (!words.isEmpty()) {
            if (combined.length() > 0) combined.append("\\n\\n");
            combined.append("FULL LYRICS:\\n").append(words);
        }
        return combined.toString().trim();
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
                    File audioFile = new File(dir, safe + "_" + System.currentTimeMillis() + ".mp3");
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
            + "const sent=new Set();const b=window.ASTRAMusicBridge;if(!b)return;"
            + "const data=async u=>{try{const r=await fetch(u);const x=await r.blob();return await new Promise(ok=>{const f=new FileReader();f.onload=()=>ok(String(f.result).split(',')[1]||'');f.onerror=()=>ok('');f.readAsDataURL(x);});}catch(e){return '';}};"
            + "const scan=async()=>{for(const a of document.querySelectorAll('audio')){const u=a.currentSrc||a.src;if(!u||!u.startsWith('blob:')||sent.has(u))continue;sent.add(u);"
            + "const root=a.closest('[data-testid],article,section,[role=article]')||a.parentElement?.parentElement||document.body;"
            + "const title=(root.innerText||'').split('\\n').map(x=>x.trim()).filter(Boolean).find(x=>x.length>2&&x.length<100)||'Google Music';"
            + "const img=root.querySelector('img');const cover=img&&img.src?await data(img.src):'';const audio=await data(u);if(audio)b.onTrack(audio,title,cover,'audio/mpeg');"
            + "}};scan();new MutationObserver(scan).observe(document.documentElement,{childList:true,subtree:true,attributes:true});setInterval(scan,2500);})();";
        view.evaluateJavascript(js, null);
    }

    private void enqueueAudioDownload(String rawUrl, String userAgent, String mimeType) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return;
        if (rawUrl.startsWith("blob:")) {
            status.setText("Сайт передал blob-аудио. Для автоматического сохранения нужен отдельный blob-мост.");
            Toast.makeText(host, "Этот формат загрузки пока требует отдельного аудиомоста", Toast.LENGTH_LONG).show();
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
        if (promptInput != null && prompt != null && !prompt.contains("STYLE PROMPT:") && !prompt.contains("FULL LYRICS:")) promptInput.setText(prompt);
        if (prompt == null || prompt.trim().isEmpty()) {
            status.setText("Сначала введи описание песни.");
            return;
        }
        host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                .putString("google_music_prompt", prompt.trim()).apply();
        if (webView == null) return;
        createButton.setEnabled(false);
        status.setText("Проверяю поле Producer и готовность кнопки создания…");
        final String quoted = JSONObject.quote(prompt.trim());
        String js = "(function(){try{"
            + "const p=" + quoted + ";const norm=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();"
            + "const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none'};"
            + "const fields=[...document.querySelectorAll('textarea,[contenteditable=true],[role=textbox]')].filter(visible);"
            + "const score=e=>{const s=norm([e.getAttribute('placeholder'),e.getAttribute('aria-label'),e.getAttribute('data-placeholder'),e.getAttribute('name')].join(' '));return (/song|music|describe|prompt|напиши|опиши|песня|музык/.test(s)?10:0)+(e.isContentEditable?1:0)};"
            + "fields.sort((a,b)=>score(b)-score(a));if(!fields.length)return JSON.stringify({state:'field_missing'});"
            + "const f=fields[0];f.focus();if(f.isContentEditable)f.textContent=p;else{const setter=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(f),'value')?.set;if(setter)setter.call(f,p);else f.value=p;}"
            + "f.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:p}));f.dispatchEvent(new Event('change',{bubbles:true}));"
            + "const labels=[...document.querySelectorAll('button,[role=button]')].filter(visible).filter(e=>!e.disabled&&e.getAttribute('aria-disabled')!=='true');"
            + "const matches=labels.filter(e=>/^(create|generate|make song|создать|сгенерировать|создать песню)$/i.test(norm(e.innerText||e.getAttribute('aria-label'))));"
            + "if(matches.length===1){matches[0].click();return JSON.stringify({state:'clicked',field:f.tagName,button:norm(matches[0].innerText)});}"
            + "return JSON.stringify({state:matches.length?'button_ambiguous':'button_missing',field:f.tagName});"
            + "}catch(e){return JSON.stringify({state:'error',message:String(e)});}})()";
        webView.evaluateJavascript(js, value -> {
            createButton.setEnabled(true);
            String raw = value == null ? "" : value;
            try {
                Object decoded = new org.json.JSONTokener(raw).nextValue();
                JSONObject result = decoded instanceof JSONObject ? (JSONObject) decoded : new JSONObject(String.valueOf(decoded));
                String state = result.optString("state", "unknown");
                if ("clicked".equals(state)) status.setText("Команда создания отправлена. Проверяю появление результата на странице.");
                else if ("field_missing".equals(state)) status.setText("Не нашла поле Producer. Нажми Producer на сайте и повтори.");
                else if ("button_missing".equals(state)) status.setText("Промпт вставлен, но кнопка создания не распознана. Проверь сайт и нажми её вручную.");
                else if ("button_ambiguous".equals(state)) status.setText("Найдено несколько возможных кнопок. Автоматический клик отменён во избежание ошибочного запуска.");
                else status.setText("Не удалось безопасно отправить промпт: " + result.optString("message", state));
            } catch (Exception e) {
                status.setText("Сайт не подтвердил отправку промпта. Проверь Producer вручную.");
            }
        });
    }

    @Override public boolean observeTask(String providerTaskId) { return false; }
    @Override public void onHostResume() {
        if (webView != null) { webView.onResume(); webView.resumeTimers(); }
    }
    @Override public void onHostPause() {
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
        disposed = true;
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        setVisibility(View.GONE);
    }
}
