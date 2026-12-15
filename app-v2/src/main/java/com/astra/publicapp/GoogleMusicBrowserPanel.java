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
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.ClipData;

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
    private final java.util.ArrayDeque<String> diagnosticLines = new java.util.ArrayDeque<>();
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
        LinearLayout statusRow = new LinearLayout(host);
        statusRow.setOrientation(HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.addView(status, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        Button diagButton = new Button(host);
        diagButton.setText("Диагностика");
        diagButton.setTextSize(9);
        diagButton.setOnClickListener(v -> showDiagnostics());
        statusRow.addView(diagButton, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(statusRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        Button inspectButton = new Button(host);
        inspectButton.setText("ИССЛЕДОВАТЬ ИНТЕРФЕЙС САЙТА");
        inspectButton.setTextSize(10);
        inspectButton.setOnClickListener(v -> inspectServicePage());
        addView(inspectButton, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        Button accessibilityButton = new Button(host);
        accessibilityButton.setText("ИССЛЕДОВАТЬ ANDROID ACCESSIBILITY");
        accessibilityButton.setTextSize(10);
        accessibilityButton.setOnClickListener(v -> inspectAccessibilityTree());
        addView(accessibilityButton, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        diag("panel_created", "Google Music panel initialized");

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
                diag("page_started", url);
                pageLoaded = false;
                if (status != null) status.setText("Google Music · загружается…");
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (status != null && !disposed) {
                    status.setText("Google Music · отдельная сессия · готово к работе");
                    pageLoaded = true;
                    diag("page_finished", url);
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

    private synchronized void diag(String event, String detail) {
        String line = new java.text.SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new java.util.Date())
                + " [" + event + "] " + (detail == null ? "" : detail.replace('\n', ' '));
        while (diagnosticLines.size() >= 150) diagnosticLines.removeFirst();
        diagnosticLines.addLast(line);
        StringBuilder all = new StringBuilder();
        for (String item : diagnosticLines) all.append(item).append('\n');
        host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                .putString("google_music_diagnostics", all.toString()).apply();
    }

    private void showDiagnostics() {
        StringBuilder report = new StringBuilder("ASTRA Google Music diagnostics\n")
                .append("Page loaded: ").append(pageLoaded).append("\n")
                .append("WebView: ").append(webView != null).append("\n")
                .append("Pending prompt: ").append(pendingPrompt != null).append("\n")
                .append("Last song URL: ").append(host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE)
                        .getString("google_music_last_song_url", "—")).append("\n\n");
        synchronized (this) { for (String line : diagnosticLines) report.append(line).append('\n'); }
        new AlertDialog.Builder(host).setTitle("Диагностика Google Music")
                .setMessage(report.toString()).setNegativeButton("Закрыть", null)
                .setPositiveButton("Копировать", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("ASTRA Google Music diagnostics", report.toString()));
                    Toast.makeText(host, "Диагностика скопирована", Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void inspectServicePage() {
        if (webView == null || disposed) {
            Toast.makeText(host, "Страница сайта ещё не готова", Toast.LENGTH_SHORT).show();
            return;
        }
        status.setText("Исследую DOM: элементы управления, ссылки, изображения и аудио…");
        UniversalServiceInspector.capture(webView, new UniversalServiceInspector.Callback() {
            @Override public void onCaptured(JSONObject snapshot) {
                if (disposed) return;
                int controls = snapshot.optJSONObject("counts") == null ? 0 : snapshot.optJSONObject("counts").optInt("controls");
                int links = snapshot.optJSONObject("counts") == null ? 0 : snapshot.optJSONObject("counts").optInt("links");
                int media = snapshot.optJSONObject("counts") == null ? 0 : snapshot.optJSONObject("counts").optInt("media");
                int images = snapshot.optJSONObject("counts") == null ? 0 : snapshot.optJSONObject("counts").optInt("images");
                diag("service_inspection", "controls=" + controls + " links=" + links + " media=" + media + " images=" + images);
                status.setText("Исследование завершено · элементов: " + controls + ", медиа: " + media);
                String report = "ASTRA UNIVERSAL SERVICE INSPECTOR\n"
                        + "URL: " + snapshot.optString("url", "—") + "\n"
                        + "TITLE: " + snapshot.optString("title", "—") + "\n"
                        + "CONTROLS: " + controls + " · LINKS: " + links
                        + " · MEDIA: " + media + " · IMAGES: " + images + "\n\n"
                        + "VISIBLE PAGE TEXT:\n" + snapshot.optString("bodyText", "")
                        + "\n\nSTRUCTURED SNAPSHOT:\n" + snapshot.toString();
                AlertDialog dialog = new AlertDialog.Builder(host)
                        .setTitle("Исследование интерфейса")
                        .setMessage(report)
                        .setNegativeButton("Закрыть", null)
                        .setPositiveButton("Сохранить как «ДО»", (d, w) -> {
                            host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                                    .putString("universal_inspector_google_music_baseline", snapshot.toString()).apply();
                            diag("inspection_baseline_saved", "Google Music baseline stored");
                            Toast.makeText(host, "Снимок ДО сохранён. Выполни действие на сайте и сними следующий снимок.", Toast.LENGTH_LONG).show();
                        })
                        .setNeutralButton("Сравнить с «ДО»", (d, w) -> compareInspection(snapshot))
                        .create();
                dialog.show();
            }
            @Override public void onError(String message) {
                diag("service_inspection_error", message);
                status.setText("Ошибка исследования интерфейса");
                new AlertDialog.Builder(host).setTitle("Не удалось исследовать сайт")
                        .setMessage(message).setPositiveButton("Закрыть", null).show();
            }
        });
    }

    private void inspectAccessibilityTree() {
        if (!UniversalAccessibilityInspector.isConnected()) {
            new AlertDialog.Builder(host)
                    .setTitle("Нужно разрешить Accessibility")
                    .setMessage("Включи «ASTRA Universal Inspector» в настройках специальных возможностей Android. Сервис только читает дерево окон и элементов: он не нажимает кнопки и не вводит текст.")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Открыть настройки", (d, w) -> {
                        try {
                            host.startActivity(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                        } catch (Exception e) {
                            Toast.makeText(host, "Не удалось открыть настройки", Toast.LENGTH_SHORT).show();
                        }
                    }).show();
            return;
        }
        JSONObject snapshot = UniversalAccessibilityInspector.capture(host.getPackageName());
        diag("accessibility_inspection", snapshot.toString().substring(0, Math.min(1200, snapshot.toString().length())));
        String report = "ASTRA ACCESSIBILITY SNAPSHOT\n"
                + "Только окна ASTRA · без действий над элементами\n\n"
                + snapshot.toString();
        new AlertDialog.Builder(host)
                .setTitle("Дерево Android-интерфейса")
                .setMessage(report)
                .setNegativeButton("Закрыть", null)
                .setPositiveButton("Копировать", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("ASTRA Accessibility snapshot", report));
                    Toast.makeText(host, "Дерево скопировано", Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void compareInspection(JSONObject after) {
        String saved = host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE)
                .getString("universal_inspector_google_music_baseline", null);
        if (saved == null) {
            new AlertDialog.Builder(host).setTitle("Нет исходного снимка")
                    .setMessage("Сначала сними интерфейс до генерации и сохрани его кнопкой «Сохранить как ДО».")
                    .setPositiveButton("Понятно", null).show();
            return;
        }
        try {
            JSONObject before = new JSONObject(saved);
            String comparison = UniversalServiceInspector.compare(before, after);
            diag("inspection_compared", comparison.replace('\n', ' ').substring(0, Math.min(300, comparison.length())));
            new AlertDialog.Builder(host).setTitle("Изменения интерфейса")
                    .setMessage(comparison)
                    .setNegativeButton("Закрыть", null)
                    .setPositiveButton("Копировать", (d, w) -> {
                        ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("ASTRA service inspection comparison", comparison));
                        Toast.makeText(host, "Сравнение скопировано", Toast.LENGTH_SHORT).show();
                    }).show();
        } catch (Exception e) {
            diag("inspection_compare_error", e.toString());
            Toast.makeText(host, "Не удалось прочитать исходный снимок", Toast.LENGTH_SHORT).show();
        }
    }

    private final class MusicBlobBridge {
        @JavascriptInterface public void onDiagnostic(String event, String detail) { diag("web_" + event, detail); }
        @JavascriptInterface public void onTrackDetected(String title, String duration, String description, String coverUrl) {
            if (disposed) return;
            diag("song_detected", "title=" + title + " duration=" + duration);
            mainHandler.post(() -> {
                if (!disposed && status != null)
                    status.setText("Найдена новая песня: " + (title == null ? "Google Music" : title) + " · запускаю сохранение…");
            });
        }
        @JavascriptInterface public void onSongUrl(String title, String songUrl) {
            if (disposed || songUrl == null || !songUrl.matches("https://www\\.flowmusic\\.app/song/[0-9a-fA-F-]{30,}")) return;
            host.getSharedPreferences("astra_v2", Context.MODE_PRIVATE).edit()
                    .putString("google_music_last_song_url", songUrl)
                    .putString("google_music_last_song_title", title == null ? "Google Music" : title)
                    .apply();
        }
        @JavascriptInterface public void onDownloadState(String title, String state) {
            if (disposed) return;
            mainHandler.post(() -> {
                if (!disposed && status != null) {
                    if ("mp3_selected".equals(state))
                        status.setText("Песня найдена: " + title + " · MP3 выбран, ожидаю аудиофайл…");
                    else status.setText("Не удалось автоматически выбрать MP3 для " + title);
                }
            });
        }
        @JavascriptInterface public void onTrack(String audioBase64, String title, String coverBase64, String mimeType) {
            if (disposed || audioBase64 == null || audioBase64.isEmpty()) { diag("audio_bridge_empty", "base64 missing"); return; }
            diag("audio_bridge_received", "title=" + title + " chars=" + audioBase64.length() + " mime=" + mimeType);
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
                    diag("audio_saved", audioFile.getAbsolutePath() + " bytes=" + audio.length);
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
                            diag("result_delivered", audioFile.getName());
                        } else diag("result_not_delivered", "disposed=" + disposed + " listener=" + (resultListener != null));
                    });
                } catch (Exception e) {
                    diag("audio_save_error", e.toString());
                    host.runOnUiThread(() -> { if (status != null) status.setText("Не удалось сохранить песню: " + e.getMessage()); });
                }
            }).start();
        }
    }

    private void installTrackObserver(WebView view) {
        // Capture a baseline before generation. New song cards are detected by
        // title + duration + artwork even when the SPA does not expose a song URL.
        String js = "(function(){const b=window.ASTRAMusicBridge;if(!b){setTimeout(()=>{try{delete window.__astraMusicObserverV3;}catch(e){}},500);return;}if(window.__astraMusicObserverV3)return;window.__astraMusicObserverV3=true;"
            + "try{b.onDiagnostic(\"observer_installed\",location.href);}catch(e){}const baseline=new Set(),reported=new Set(),downloading=new Set(),blobSeen=new Set();"
            + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim();"
            + "const visible=e=>{if(!e)return false;const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>30&&r.height>20&&s.display!=='none'&&s.visibility!=='hidden';};"
            + "const duration=s=>/\\b\\d{1,2}:\\d{2}\\b/.test(s||'');"
            + "const image=e=>{const im=e.querySelector('img');return im?(im.currentSrc||im.src||im.getAttribute('src')||''):'';};"
            + "const cardData=e=>{const t=norm(e.innerText);if(t.length<5||t.length>1100||!duration(t))return null;"
            + "const lines=(e.innerText||'').split('\n').map(norm).filter(Boolean);const title=lines.find(x=>x.length>1&&x.length<100&&!/^\\d{1,2}:\\d{2}$/.test(x));"
            + "if(!title)return null;const im=image(e);if(!im)return null;const dm=t.match(/\\b\\d{1,2}:\\d{2}\\b/);"
            + "const link=[...e.querySelectorAll('a[href]')].map(x=>x.href).find(h=>/\\/song\\/[0-9a-f-]{30,}/i.test(h))||'';"
            + "return {title,duration:dm?dm[0]:'',cover:im,link,text:t.slice(0,400),key:title+'|'+(dm?dm[0]:'')+'|'+im};};"
            + "const cards=()=>{const all=[...document.querySelectorAll('article,[role=article],[data-testid],section,li,button,[role=button],div')].filter(visible);"
            + "const out=[];for(const e of all){const d=cardData(e);if(!d)continue;"
            + "if(e.querySelectorAll('article,[role=article],[data-testid],section,li').length>5)continue;const r=e.getBoundingClientRect();out.push({e,d,area:r.width*r.height});}out.sort((a,b)=>a.area-b.area);const unique=new Map();for(const x of out)if(!unique.has(x.d.key))unique.set(x.d.key,x);return [...unique.values()];};"
            + "const label=e=>norm([e.innerText,e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-testid'),e.getAttribute('data-tooltip')].join(' ')).toLowerCase();"
            + "const tap=async e=>{if(!e)return false;e.click();await new Promise(r=>setTimeout(r,650));return true;};"
            + "const sendBlob=async(blob,title,cover)=>{try{if(!blob||blob.size<4096||blob.size>80*1024*1024)return;"
            + "const type=blob.type||'audio/mpeg';if(!/audio|mpeg|mp4|wav|ogg|octet-stream/i.test(type))return;"
            + "const key=(title||'song')+'|'+blob.size+'|'+type;if(blobSeen.has(key))return;blobSeen.add(key);"
            + "const base64=await new Promise((ok,no)=>{const fr=new FileReader();fr.onload=()=>ok(String(fr.result).split(',')[1]||'');fr.onerror=no;fr.readAsDataURL(blob);});"
            + "if(base64){try{b.onDiagnostic(\"blob_captured\",\"title=\"+title+\" bytes=\"+blob.size+\" type=\"+type);}catch(e){}b.onTrack(base64,title||'Google Music','',type);}"
            + "}catch(e){}};"
            + "const fetchBlob=async(url,title)=>{try{if(!url||!url.startsWith('blob:'))return;const r=await fetch(url);if(!r.ok){try{b.onDiagnostic(\"blob_fetch_http\",\"status=\"+r.status);}catch(e){}return;}await sendBlob(await r.blob(),title,'');}catch(e){}};"
            + "const originalCreate=URL.createObjectURL.bind(URL);URL.createObjectURL=function(obj){const u=originalCreate(obj);"
            + "try{if(obj instanceof Blob&&obj.size>4096)setTimeout(()=>sendBlob(obj,activeTitle,''),0);}catch(e){}return u;};"
            + "let activeTitle='Google Music';"
            + "const route=()=>{const u=(location.href||'').match(/https?:\\/\\/www\\.flowmusic\\.app\\/song\\/[0-9a-f-]{30,}/i);if(u)try{b.onSongUrl(activeTitle,u[0]);}catch(e){}"
            + "for(const x of document.querySelectorAll('a[href*=\"/song/\"]'))if(/\\/song\\/[0-9a-f-]{30,}/i.test(x.href))try{b.onSongUrl(activeTitle,x.href);}catch(e){}};"
            + "const download=async(e,d)=>{if(downloading.has(d.key))return;downloading.add(d.key);activeTitle=d.title;try{"
            + "if(d.link)try{b.onSongUrl(d.title,d.link);}catch(x){}"
            + "let root=e,bs=[];for(let depth=0;root&&depth<6;depth++,root=root.parentElement){bs=[...root.querySelectorAll('button,[role=button]')].filter(visible);if(bs.some(x=>/more|options|дополнительно|меню/i.test(label(x)))||bs.filter(x=>x.querySelector('svg')&&!label(x)).length===1)break;}"
            + "let more=bs.find(x=>/more|options|дополнительно|меню/i.test(label(x)));"
            + "if(!more){const candidates=bs.filter(x=>x.querySelector('svg')&&!label(x));if(candidates.length===1)more=candidates[0];}"
            + "if(!more){try{b.onDiagnostic(\"menu_button_missing\",d.title);}catch(x){}return;}try{b.onDiagnostic(\"menu_open\",d.title);}catch(x){}await tap(more);let items=[...document.querySelectorAll('button,[role=button],[role=menuitem]')].filter(visible);"
            + "let dl=items.filter(x=>/^(download|скачать|загрузить)(\\b|$)/i.test(label(x)));if(dl.length!==1){try{b.onDiagnostic(\"download_menu_missing\",d.title+\" matches=\"+dl.length);}catch(x){}return;}try{b.onDiagnostic(\"download_menu_found\",d.title);}catch(x){}await tap(dl[0]);"
            + "items=[...document.querySelectorAll('button,[role=button],[role=menuitem]')].filter(visible);"
            + "let mp3=items.filter(x=>/^mp3(\\b|$)/i.test(label(x)));if(mp3.length===1){try{b.onDiagnostic(\"mp3_selected\",d.title);}catch(x){}b.onDownloadState(d.title,'mp3_selected');await tap(mp3[0]);"
            + "setTimeout(()=>{for(const x of document.querySelectorAll('a[download][href^=\"blob:\"]'))fetchBlob(x.href,d.title);},350);}"
            + "}catch(x){try{b.onDiagnostic(\"download_exception\",String(x));b.onDownloadState(d.title,'download_error');}catch(y){}}};"
            + "let scanReported=false;const scan=()=>{try{route();const found=cards();if(!scanReported){scanReported=true;try{b.onDiagnostic(\"observer_scan_ready\",\"cards=\"+found.length+\" url=\"+location.href);}catch(e){}}for(const x of found){const d=x.d;if(!baseline.has(d.key)){if(!reported.has(d.key)){reported.add(d.key);activeTitle=d.title;"
            + "try{b.onTrackDetected(d.title,d.duration,d.text,d.cover);b.onDiagnostic(\"new_song_card\",d.title+\" \"+d.duration+\" link=\"+d.link);}catch(e){}download(x.e,d);}}}"
            + "for(const a of document.querySelectorAll('audio,audio source,source[src],a[download][href^=\"blob:\"]')){const u=a.currentSrc||a.src||a.href||a.getAttribute('src')||'';if(u.startsWith('blob:'))fetchBlob(u,activeTitle);}}catch(err){try{b.onDiagnostic(\"observer_scan_error\",String(err));}catch(e){}}};"
            + "for(const x of cards())baseline.add(x.d.key);"
            + "document.addEventListener('click',e=>{const a=e.target&&e.target.closest('a[download],a[href^=\"blob:\"]');if(a){const u=a.href||a.getAttribute('href')||'';if(u.startsWith('blob:'))fetchBlob(u,activeTitle);}},true);"
            + "scan();new MutationObserver(scan).observe(document.documentElement,{childList:true,subtree:true,attributes:true});setInterval(scan,1200);})();";
        view.evaluateJavascript(js, result -> { if (!disposed) diag("observer_eval_result", result == null ? "null" : result); });
    }

    private void enqueueAudioDownload(String rawUrl, String userAgent, String mimeType) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) { diag("download_callback_empty", "url missing"); return; }
        diag("download_callback", rawUrl.substring(0, Math.min(140, rawUrl.length())) + " mime=" + mimeType);
        if (rawUrl.startsWith("blob:")) {
            // DownloadListener may intercept the site's blob download before
            // the DOM click observer sees it. Fetch it inside the originating page.
            if (status != null) status.setText("Получен blob-аудио адрес · забираю байты песни…");
            if (webView != null) {
                String quoted = org.json.JSONObject.quote(rawUrl);
                webView.evaluateJavascript("(async function(u){try{const r=await fetch(u);if(!r.ok)throw new Error('HTTP '+r.status);"
                        + "const blob=await r.blob();if(!blob||blob.size<4096)throw new Error('empty audio blob');"
                        + "const fr=new FileReader();fr.onload=()=>{const s=String(fr.result),i=s.indexOf(',');"
                        + "if(i<0)throw new Error('bad data URL');if(window.ASTRAMusicBridge)"
                        + "window.ASTRAMusicBridge.onTrack(s.slice(i+1),'Google Music','',blob.type||'audio/mpeg');};"
                        + "fr.onerror=()=>{};fr.readAsDataURL(blob);}catch(e){}})(" + quoted + ")", null);
            }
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
        diag("prompt_attempt", "length=" + pendingPrompt.length());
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
                diag("prompt_result", state);
                promptAttemptRunning = false;
                if ("clicked".equals(state) || "form_submitted".equals(state)) {
                    pendingPrompt = null;
                    status.setText("Запрос отправлен. Отслеживаю появление новой песни и аудио — отдельное подтверждение от сайта не требуется.");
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
        diag("host_resume", "pageLoaded=" + pageLoaded + " url=" + (webView == null ? "null" : webView.getUrl()));
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
            // Flow Music sometimes restores only the Producer shell after Android
            // recreates/resumes the host. A Library -> Chat tab cycle forces the
            // site's SPA to hydrate its conversation list without discarding login.
            mainHandler.postDelayed(() -> recoverProducerScreen(), 1600);
            if (pendingPrompt != null) mainHandler.postDelayed(() -> attemptPendingPrompt(), 2200);
        }
    }

    private void recoverProducerScreen() {
        if (disposed || webView == null || !pageLoaded) return;
        String js = "(function(){try{"
                + "const norm=s=>(s||'').replace(/\\s+/g,' ').trim().toLowerCase();"
                + "const vis=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.display!=='none'&&s.visibility!=='hidden';};"
                + "const nodes=()=>[...document.querySelectorAll('button,[role=tab],[role=button],a,[role=menuitem]')].filter(vis);"
                + "const find=(re)=>nodes().find(e=>re.test(norm(e.innerText||e.getAttribute('aria-label')||e.getAttribute('title'))));"
                + "const body=norm(document.body?document.body.innerText:'');"
                + "const hasSong=[...document.querySelectorAll('article,[role=article],audio,[data-testid*=song]')].some(e=>vis(e));"
                + "const composer=[...document.querySelectorAll('textarea,[contenteditable=true],[role=textbox]')].some(vis);"
                + "const blankProducer=body.includes('producer')&&composer&&!hasSong&&body.length<320;"
                + "if(!blankProducer)return 'healthy';"
                + "const library=find(/^(library|библиотека)$/),chat=find(/^(chat|чат)$/);"
                + "const hamburger=()=>nodes().find(e=>{const r=e.getBoundingClientRect(),t=norm(e.innerText||e.getAttribute('aria-label')||e.getAttribute('title'));return (r.left<150&&r.top<360)&&(!t||/menu|меню|navigation|навигац/i.test(t))&&!!e.querySelector('svg');});"
                + "const clickChat=()=>{const c=find(/^(chat|чат)$/);if(c)c.click();};"
                + "if(library&&chat){library.click();setTimeout(clickChat,650);return 'recovered';}"
                + "const h=hamburger();if(!h)return 'blank_nav_unavailable';h.click();"
                + "setTimeout(()=>{try{const l=find(/^(library|библиотека)$/);if(!l)return;l.click();"
                + "setTimeout(()=>{try{const h2=hamburger();if(h2)h2.click();setTimeout(clickChat,350);}catch(e){}},650);}catch(e){}},450);"
                + "return 'drawer_recovery_started';"
                + "}catch(e){return 'error';}})()";
        webView.evaluateJavascript(js, value -> {
            if (disposed || status == null || value == null) return;
            if (value.contains("recovered") || value.contains("drawer_recovery_started")) {
                status.setText("Восстанавливаю экран Google Music…");
                mainHandler.postDelayed(() -> {
                    if (!disposed && webView != null) {
                        installTrackObserver(webView);
                        status.setText("Google Music · экран восстановлен, отслеживаю новые песни");
                    }
                }, 1800);
            } else if (value.contains("blank_nav_unavailable")) {
                status.setText("Экран Producer не загрузился. Перезагружаю Google Music…");
                webView.postDelayed(() -> { if (!disposed && webView != null) webView.reload(); }, 900);
            }
        });
    }

    private void flushMusicSession() {
        try {
            if (webView != null) {
                androidx.webkit.WebViewCompat.getProfile(webView).getCookieManager().flush();
            }
        } catch (Throwable ignored) { }
    }

    @Override public void onHostPause() {
        diag("host_pause", "url=" + (webView == null ? "null" : webView.getUrl()));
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
