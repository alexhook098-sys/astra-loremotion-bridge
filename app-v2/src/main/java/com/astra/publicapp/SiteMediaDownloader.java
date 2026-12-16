package com.astra.publicapp;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.util.Log;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared authenticated HTTPS media downloader for all website adapters. */
public final class SiteMediaDownloader {
    public interface Callback {
        void onReady(Uri uri);
        void onFailure(String reason);
    }

    private static final long MAX_BYTES = 250L * 1024L * 1024L;
    private final Context context;
    private final String siteId;
    private final String relativeFolder;
    private final String fallbackPrefix;
    private final String[] allowedHosts;
    private final boolean allowAnyHttpsHost;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Set<String> queued = Collections.synchronizedSet(new HashSet<>());

    public SiteMediaDownloader(Context context, String siteId, String relativeFolder,
                               String fallbackPrefix, String[] allowedHosts,
                               boolean allowAnyHttpsHost, Callback callback) {
        this.context = context.getApplicationContext();
        this.siteId = siteId;
        this.relativeFolder = relativeFolder;
        this.fallbackPrefix = fallbackPrefix;
        this.allowedHosts = allowedHosts == null ? new String[0] : allowedHosts.clone();
        this.allowAnyHttpsHost = allowAnyHttpsHost;
        this.callback = callback;
    }

    public boolean enqueue(String mediaUrl, String userAgent, String pageUrl) {
        if (mediaUrl == null || mediaUrl.length() > 8192) return false;
        final Uri uri;
        try {
            uri = Uri.parse(mediaUrl);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || !isAllowedHost(host))
                return false;
            String path = uri.getPath();
            if (path == null || !path.toLowerCase(Locale.ROOT).endsWith(".mp4")) return false;
        } catch (Exception e) {
            return false;
        }
        if (!queued.add(mediaUrl)) return true;
        final String ua = userAgent == null ? "" : userAgent.substring(0, Math.min(userAgent.length(), 512));
        final String referer = safeReferer(pageUrl);
        try {
            executor.execute(() -> download(mediaUrl, ua, referer));
            return true;
        } catch (Exception e) {
            queued.remove(mediaUrl);
            Log.e("ASTRA-SITE-DOWNLOAD", siteId + " could not queue media", e);
            return false;
        }
    }

    private boolean isAllowedHost(String host) {
        if (allowAnyHttpsHost) return true;
        String normalized = host.toLowerCase(Locale.ROOT);
        for (String allowed : allowedHosts) {
            String domain = allowed.toLowerCase(Locale.ROOT);
            if (normalized.equals(domain) || normalized.endsWith("." + domain)) return true;
        }
        return false;
    }

    private String safeReferer(String value) {
        if (value == null) return "";
        try {
            Uri uri = Uri.parse(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    ? uri.getScheme() + "://" + uri.getHost() + (uri.getPath() == null ? "" : uri.getPath())
                    : "";
        } catch (Exception e) { return ""; }
    }

    private void download(String mediaUrl, String userAgent, String referer) {
        HttpURLConnection connection = null;
        Uri saved = null;
        boolean published = false;
        try {
            connection = (HttpURLConnection) new URL(mediaUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "video/mp4,video/*,application/octet-stream,*/*");
            if (!userAgent.isEmpty()) connection.setRequestProperty("User-Agent", userAgent);
            if (!referer.isEmpty()) connection.setRequestProperty("Referer", referer);
            String cookie = CookieManager.getInstance().getCookie(mediaUrl);
            if (cookie != null && !cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);

            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL)
                throw new java.io.IOException("HTTP " + code);
            URL finalUrl = connection.getURL();
            if (!"https".equalsIgnoreCase(finalUrl.getProtocol()) || finalUrl.getHost() == null
                    || !isAllowedHost(finalUrl.getHost()))
                throw new java.io.IOException("Media redirect left the provider's allowed host set");
            String mime = connection.getContentType();
            if (mime != null) mime = mime.split(";")[0].trim().toLowerCase(Locale.ROOT);
            boolean mp4 = Uri.parse(mediaUrl).getPath().toLowerCase(Locale.ROOT).endsWith(".mp4");
            if (!(mime != null && (mime.startsWith("video/") || mime.equals("application/octet-stream")) || mp4))
                throw new java.io.IOException("Unexpected media type");

            long expected = connection.getContentLengthLong();
            if (expected > MAX_BYTES) throw new java.io.IOException("Media exceeds 250 MB");
            String name = safeFileName(Uri.parse(mediaUrl).getLastPathSegment());
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Video.Media.MIME_TYPE,
                    mime != null && mime.startsWith("video/") ? mime : "video/mp4");
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + relativeFolder);
                values.put(MediaStore.Video.Media.IS_PENDING, 1);
            }
            saved = context.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (saved == null) throw new java.io.IOException("MediaStore insert failed");

            long total = 0L;
            try (InputStream in = connection.getInputStream();
                 OutputStream out = context.getContentResolver().openOutputStream(saved, "w")) {
                if (out == null) throw new java.io.IOException("MediaStore output unavailable");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_BYTES) throw new java.io.IOException("Media exceeds 250 MB");
                    out.write(buffer, 0, count);
                }
                if (total == 0L) throw new java.io.IOException("Empty media response");
                out.flush();
            }
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.Video.Media.IS_PENDING, 0);
                if (context.getContentResolver().update(saved, ready, null, null) <= 0)
                    throw new java.io.IOException("MediaStore publish failed");
            }
            published = true;
            Uri readyUri = saved;
            Log.i("ASTRA-SITE-DOWNLOAD", siteId + " media saved bytes=" + total + " expected=" + expected);
            if (callback != null) main.post(() -> callback.onReady(readyUri));
        } catch (Exception e) {
            Log.e("ASTRA-SITE-DOWNLOAD", siteId + " media download failed", e);
            String reason = e.getClass().getSimpleName();
            if (callback != null) main.post(() -> callback.onFailure(reason));
        } finally {
            if (!published && saved != null) {
                try { context.getContentResolver().delete(saved, null, null); } catch (Exception ignored) { }
            }
            if (!published) queued.remove(mediaUrl);
            if (connection != null) connection.disconnect();
        }
    }

    private String safeFileName(String raw) {
        String name = raw == null ? "" : raw;
        try { name = URLDecoder.decode(name, "UTF-8"); } catch (Exception ignored) { }
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() > 100) name = name.substring(name.length() - 100);
        if (name.length() < 5 || !name.toLowerCase(Locale.ROOT).endsWith(".mp4"))
            name = fallbackPrefix + "_" + System.currentTimeMillis() + ".mp4";
        return name;
    }
}
