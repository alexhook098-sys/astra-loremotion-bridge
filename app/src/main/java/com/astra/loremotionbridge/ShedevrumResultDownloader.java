package com.astra.loremotionbridge;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.os.Handler;
import android.os.Looper;
import android.webkit.ValueCallback;

import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Downloads the original image behind a public Shedevrum post and delivers it to ASTRA chat. */
public final class ShedevrumResultDownloader {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final int MAX_HTML_BYTES = 5 * 1024 * 1024;
    private static final int MAX_IMAGE_BYTES = 30 * 1024 * 1024;

    private ShedevrumResultDownloader() {}

    public static void downloadAndDeliver(Context context, String postUrl) {
        if (context == null || postUrl == null || postUrl.trim().isEmpty()) return;
        final Context app = context.getApplicationContext();
        final String source = postUrl.trim();
        EXECUTOR.execute(() -> {
            try {
                Uri post = Uri.parse(source);
                String host = post.getHost();
                if (!"shedevrum.ai".equalsIgnoreCase(host) && !"www.shedevrum.ai".equalsIgnoreCase(host))
                    throw new IllegalArgumentException("Ожидалась ссылка shedevrum.ai");
                String html = readText(new URL(source), MAX_HTML_BYTES);
                String imageUrl = extractImageUrl(html, source);
                if (imageUrl == null) {
                    android.util.Log.i("ASTRA-SHEDEVRUM", "Static HTML has no image URL; inspecting rendered page DOM.");
                    imageUrl = extractImageUrlFromRenderedPage(app, source);
                }
                if (imageUrl == null) throw new IllegalStateException("Не удалось найти изображение ни в HTML, ни после отрисовки страницы");
                byte[] image = readImage(new URL(imageUrl));
                Uri saved = saveImage(app, image, imageUrl);
                ChatActivity.onShedevrumImageReady(app, saved, source);
            } catch (Exception e) {
                android.util.Log.e("ASTRA-SHEDEVRUM", "Result download failed", e);
                ChatActivity.onShedevrumImageFailed(app, source,
                        e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
            }
        });
    }

    private static String readText(URL url, int maxBytes) throws Exception {
        HttpURLConnection c = open(url);
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("Страница вернула HTTP " + code);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buffer = new byte[8192]; int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > maxBytes) throw new IllegalStateException("HTML страницы слишком большой");
                    out.write(buffer, 0, n);
                }
            }
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } finally { c.disconnect(); }
    }

    /**
     * Shedevrum may render post content client-side, after the initial HTML response.
     * Use an off-screen WebView as a fallback and inspect the rendered DOM.
     */
    private static String extractImageUrlFromRenderedPage(Context context, String pageUrl) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        AtomicReference<WebView> viewRef = new AtomicReference<>();
        Handler main = new Handler(Looper.getMainLooper());

        Runnable cleanup = () -> {
            WebView view = viewRef.getAndSet(null);
            if (view != null) {
                try { view.stopLoading(); view.loadUrl("about:blank"); view.destroy(); }
                catch (Exception ignored) {}
            }
        };

        main.post(() -> {
            try {
                WebView web = new WebView(context);
                viewRef.set(web);
                WebSettings settings = web.getSettings();
                settings.setJavaScriptEnabled(true);
                settings.setDomStorageEnabled(true);
                settings.setLoadsImagesAutomatically(true);
                settings.setBlockNetworkImage(false);
                settings.setUserAgentString("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
                web.setWebViewClient(new WebViewClient() {
                    private int attempts = 0;
                    private final Runnable inspect = new Runnable() {
                        @Override public void run() {
                            WebView current = viewRef.get();
                            if (current == null || latch.getCount() == 0) return;
                            String js = "(function(){"
                                    + "const bad=u=>!u||/avatar|\\\\bicon\\\\b|logo|emoji/i.test(u);"
                                    + "const urls=[];"
                                    + "document.querySelectorAll('meta[property=\\\"og:image\\\"],meta[name=\\\"twitter:image\\\"]').forEach(e=>urls.push(e.content));"
                                    + "document.querySelectorAll('img').forEach(e=>{"
                                    + "if(e.currentSrc)urls.push(e.currentSrc);if(e.src)urls.push(e.src);"
                                    + "if(e.srcset) e.srcset.split(',').forEach(x=>urls.push(x.trim().split(/\\\\s+/)[0]));"
                                    + "});"
                                    + "document.querySelectorAll('source[srcset]').forEach(e=>e.srcset.split(',').forEach(x=>urls.push(x.trim().split(/\\\\s+/)[0])));"
                                    + "const uniq=[...new Set(urls.map(x=>{try{return new URL(x,location.href).href}catch(_){return ''}}))].filter(u=>u.startsWith('http')&&!bad(u));"
                                    + "const imgs=[...document.images].filter(i=>i.naturalWidth>=256&&i.naturalHeight>=256);"
                                    + "imgs.sort((a,b)=>(b.naturalWidth*b.naturalHeight)-(a.naturalWidth*a.naturalHeight));"
                                    + "if(imgs.length)return imgs[0].currentSrc||imgs[0].src;"
                                    + "return uniq.find(u=>/\\\\.(jpe?g|png|webp|avif)([?#]|$)/i.test(u))||uniq[0]||'';"
                                    + "})()";
                            current.evaluateJavascript(js, value -> {
                                try {
                                    Object parsed = new JSONTokener(value == null ? "\"\"" : value).nextValue();
                                    String candidate = parsed == null ? "" : String.valueOf(parsed);
                                    if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
                                        result.set(candidate);
                                        latch.countDown();
                                        cleanup.run();
                                        return;
                                    }
                                } catch (Exception ignored) {}
                                if (++attempts < 16 && latch.getCount() > 0) {
                                    Handler h = new Handler(Looper.getMainLooper());
                                    h.postDelayed(this, 1000L);
                                } else {
                                    latch.countDown();
                                    cleanup.run();
                                }
                            });
                        }
                    };
                    @Override public void onPageFinished(WebView v, String url) {
                        new Handler(Looper.getMainLooper()).postDelayed(inspect, 700L);
                    }
                });
                web.loadUrl(pageUrl);
            } catch (Exception e) {
                android.util.Log.e("ASTRA-SHEDEVRUM", "Rendered page inspection failed to start", e);
                latch.countDown();
                cleanup.run();
            }
        });

        if (!latch.await(22, TimeUnit.SECONDS)) {
            main.post(cleanup);
            throw new IllegalStateException("Шедеврум не успел отрисовать изображение за 22 секунды");
        }
        main.post(cleanup);
        return result.get();
    }

    private static String extractImageUrl(String html, String pageUrl) throws Exception {
        Matcher tags = Pattern.compile("(?is)<meta\\b[^>]*>").matcher(html);
        while (tags.find()) {
            String tag = tags.group();
            String key = attribute(tag, "property");
            if (key == null) key = attribute(tag, "name");
            if (key == null) continue;
            String normalized = key.toLowerCase(Locale.ROOT);
            if (!"og:image".equals(normalized) && !"twitter:image".equals(normalized)
                    && !"twitter:image:src".equals(normalized)) continue;
            String value = attribute(tag, "content");
            if (value != null && !value.trim().isEmpty()) return new URI(pageUrl).resolve(value.trim()).toString();
        }
        String decoded = html.replace("\\/", "/").replace("\\u0026", "&")
                .replace("\\u003d", "=").replace("&amp;", "&").replace("&#x2F;", "/");
        String[] keys = {"originalImageUrl", "original_image_url", "imageUrl", "image_url", "image"};
        for (String key : keys) {
            Matcher json = Pattern.compile("(?is)[\\\"']" + Pattern.quote(key)
                    + "[\\\"']\\s*:\\s*[\\\"'](https?://[^\\\"']+)[\\\"']").matcher(decoded);
            if (json.find()) return cleanUrl(json.group(1));
        }
        Matcher source = Pattern.compile("(?is)(?:src|href|content)\\s*=\\s*(['\\\"])((?:https?:)?//[^'\\\"]+)\\1").matcher(decoded);
        while (source.find()) {
            String candidate = cleanUrl(source.group(2));
            String lower = candidate.toLowerCase(Locale.ROOT);
            if ((lower.contains("image") || lower.contains("picture") || lower.contains("media")
                    || lower.matches(".*\\.(?:jpe?g|png|webp|avif)(?:[?#].*)?$"))
                    && !lower.contains("avatar") && !lower.contains("icon"))
                return new URI(pageUrl).resolve(candidate).toString();
        }
        return null;
    }

    private static String cleanUrl(String value) {
        if (value == null) return null;
        return value.replace("\\/", "/").replace("\\u0026", "&")
                .replace("&amp;", "&").replace("&#38;", "&").replace("&quot;", "\\\"")
                .replace("&#x2F;", "/").trim();
    }

    private static String attribute(String tag, String name) {
        Matcher m = Pattern.compile("(?is)\\b" + Pattern.quote(name) + "\\s*=\\s*(['\\\"])(.*?)\\1").matcher(tag);
        return m.find() ? m.group(2).replace("&amp;", "&").replace("&#38;", "&") : null;
    }

    private static byte[] readImage(URL url) throws Exception {
        HttpURLConnection c = open(url);
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("Изображение вернуло HTTP " + code);
            String type = c.getContentType();
            if (type != null && !(type.toLowerCase(Locale.ROOT).startsWith("image/")
                    || type.toLowerCase(Locale.ROOT).contains("octet-stream")
                    || type.toLowerCase(Locale.ROOT).contains("binary")))
                throw new IllegalStateException("Ссылка не вернула изображение: " + type);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buffer = new byte[8192]; int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > MAX_IMAGE_BYTES) throw new IllegalStateException("Файл больше лимита 30 МБ");
                    out.write(buffer, 0, n);
                }
            }
            byte[] data = out.toByteArray();
            android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth < 128 || options.outHeight < 128)
                throw new IllegalStateException("Полученный файл не похож на полноценную картину");
            return data;
        } finally { c.disconnect(); }
    }

    private static HttpURLConnection open(URL url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36");
        c.setRequestProperty("Accept", "text/html,image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        return c;
    }

    private static Uri saveImage(Context context, byte[] data, String imageUrl) throws Exception {
        String mime = "image/jpeg";
        String lower = imageUrl.toLowerCase(Locale.ROOT);
        if (lower.contains(".png")) mime = "image/png";
        else if (lower.contains(".webp")) mime = "image/webp";
        else if (lower.contains(".avif")) mime = "image/avif";
        String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        if (ext == null) ext = "jpg";
        String name = "ASTRA_Shedevrum_" + System.currentTimeMillis() + "." + ext;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ASTRA/Shedevrum");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IllegalStateException("Не удалось создать файл в Галерее");
            try (java.io.OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("Не удалось открыть файл Галереи");
                out.write(data); out.flush();
            } catch (Exception e) {
                context.getContentResolver().delete(uri, null, null); throw e;
            }
            ContentValues ready = new ContentValues();
            ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
            context.getContentResolver().update(uri, ready, null, null);
            return uri;
        }

        File dir = new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "ASTRA/Shedevrum");
        if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Не удалось создать папку ASTRA");
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(data); out.flush(); }
        return androidx.core.content.FileProvider.getUriForFile(context,
                context.getPackageName() + ".fileprovider", file);
    }
}
