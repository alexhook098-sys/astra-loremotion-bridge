package com.astra.publicapp;

import android.app.Activity;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native receiver for LoreMotion Blob videos and HTTPS MP4 media URLs. */
public final class LoreMotionVideoCaptureBridge {
    private static final String TAG = "ASTRA-LOREMOTION-CAPTURE";
    private static final long MAX_VIDEO_BYTES = 250L * 1024L * 1024L;
    private final Activity activity;
    private final GeneratorResultListener resultListener;
    private final SiteMediaDownloader siteMediaDownloader;
    private final SiteSettingsStore settingsStore;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private Uri target;
    private OutputStream output;
    private long written;

    public LoreMotionVideoCaptureBridge(Activity activity, GeneratorResultListener listener) {
        this.activity = activity;
        this.resultListener = listener;
        this.settingsStore = new SiteSettingsStore(activity, SiteProfile.loreMotion().id);
        this.siteMediaDownloader = new SiteMediaDownloader(activity, "loremotion", "ASTRA/LoreMotion",
                "loremotion", new String[]{"videos.loremotion.com"}, false,
                new SiteMediaDownloader.Callback() {
                    @Override public void onReady(Uri uri) { if (resultListener != null) resultListener.onLoreMotionVideoReady(uri); }
                    @Override public void onFailure(String reason) {
                        Log.w("ASTRA-LOREMOTION-CAPTURE", "Shared media downloader failed: " + reason);
                    }
                });
    }

    /**
     * Queue an authenticated HTTPS media download on a native worker.
     * No DownloadManager notification is shown; ChatActivity receives the
     * MediaStore URI only after the complete file has been published.
     */
    /** Persist LoreMotion's non-sensitive native form settings immediately on change. */
    @JavascriptInterface
    public boolean persistSettings(String payload) {
        if (payload == null || payload.length() > 65536) return false;
        try {
            return settingsStore.save(payload);
        } catch (Exception e) {
            Log.w(TAG, "Could not persist site settings", e);
            return false;
        }
    }

    @JavascriptInterface
    public boolean downloadRemoteVideo(String videoUrl, String userAgent, String pageUrl) {
        return siteMediaDownloader.enqueue(videoUrl, userAgent, pageUrl);
    }

    @JavascriptInterface
    public synchronized boolean beginVideo(String mime, String fileName) {
        try {
            if (output != null) return false;
            String cleanMime = (mime != null && mime.startsWith("video/"))
                    ? mime.split(";")[0] : "video/mp4";
            String safeName = (fileName != null && fileName.matches("[A-Za-z0-9_.-]+"))
                    ? fileName : "loremotion_" + System.currentTimeMillis() + ".mp4";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, safeName);
            values.put(MediaStore.Video.Media.MIME_TYPE, cleanMime);
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/ASTRA/LoreMotion");
                values.put(MediaStore.Video.Media.IS_PENDING, 1);
            }
            target = activity.getContentResolver().insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (target == null) throw new java.io.IOException("MediaStore insert failed");
            output = activity.getContentResolver().openOutputStream(target, "w");
            if (output == null) throw new java.io.IOException("MediaStore output unavailable");
            written = 0L;
            Log.i(TAG, "Blob capture started");
            return true;
        } catch (Exception e) {
            Log.e(TAG, "beginVideo failed", e);
            cleanup(true);
            return false;
        }
    }

    @JavascriptInterface
    public synchronized boolean appendChunk(String base64) {
        try {
            if (output == null || base64 == null) return false;
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            if (written + bytes.length > MAX_VIDEO_BYTES)
                throw new java.io.IOException("video exceeds 250 MB");
            output.write(bytes);
            written += bytes.length;
            return true;
        } catch (Exception e) {
            Log.e(TAG, "appendChunk failed", e);
            cleanup(true);
            return false;
        }
    }

    @JavascriptInterface
    public synchronized boolean finishVideo() {
        try {
            if (output == null || target == null || written == 0L)
                throw new java.io.IOException("empty video");
            output.flush();
            output.close();
            output = null;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.Video.Media.IS_PENDING, 0);
                if (activity.getContentResolver().update(target, ready, null, null) <= 0)
                    throw new java.io.IOException("MediaStore publish failed");
            }
            Uri savedUri = target;
            Log.i(TAG, "Blob video saved uri=" + savedUri + " bytes=" + written);
            target = null;
            written = 0L;
            if (resultListener != null) main.post(() -> resultListener.onLoreMotionVideoReady(savedUri));
            return true;
        } catch (Exception e) {
            Log.e(TAG, "finishVideo failed", e);
            cleanup(true);
            return false;
        }
    }

    @JavascriptInterface
    public synchronized void failVideo(String reason) {
        Log.w(TAG, "page capture failed: " + reason);
        cleanup(true);
    }

    public synchronized void abortVideo() { cleanup(true); }

    private void cleanup(boolean deleteTarget) {
        try { if (output != null) output.close(); } catch (Exception ignored) {}
        output = null;
        if (deleteTarget && target != null) {
            try { activity.getContentResolver().delete(target, null, null); }
            catch (Exception ignored) {}
        }
        target = null;
        written = 0L;
    }
}
