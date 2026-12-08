package com.astra.loremotionbridge.motion;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.SegmentationMask;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

/**
 * ASTRA's first layered image-motion renderer.
 * ML Kit extracts a human foreground; a softened background plate and a separately
 * transformed foreground create a restrained 2.5D parallax effect. This is not
 * generative video synthesis and does not invent hidden pixels behind the subject.
 */
public final class AstraMotionRenderer {
    private static final int WIDTH = 576;
    private static final int HEIGHT = 896;

    private AstraMotionRenderer() {}

    public static Uri render(Context context, Uri sourceImage, String prompt,
                             float durationSeconds, int fps) throws Exception {
        if (sourceImage == null) throw new IllegalArgumentException("Не выбрано исходное изображение");
        final int safeFps = Math.max(12, Math.min(30, fps));
        MotionPlan plan = AstraMotionPlanner.INSTANCE.plan(prompt, durationSeconds, safeFps);
        Bitmap source;
        try (InputStream in = context.getContentResolver().openInputStream(sourceImage)) {
            if (in == null) throw new IllegalArgumentException("Не удалось открыть исходное изображение");
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            opts.inSampleSize = 1;
            source = BitmapFactory.decodeStream(in, null, opts);
        }
        if (source == null) throw new IllegalArgumentException("Файл не является поддерживаемым изображением");

        File root = new File(context.getCacheDir(), "astra_motion_intelligence");
        if (!root.exists() && !root.mkdirs()) throw new IllegalStateException("Не удалось создать рабочую папку");
        File job = new File(root, "job_" + System.nanoTime());
        File frames = new File(job, "frames");
        if (!frames.mkdirs()) throw new IllegalStateException("Не удалось создать папку кадров");
        File output = new File(job, "astra_motion_intelligence.mp4");
        Bitmap base = null;
        Bitmap foreground = null;
        Bitmap backgroundPlate = null;
        try {
            base = centerCrop(source, WIDTH, HEIGHT);
            source.recycle();
            source = null;

            // Person segmentation is performed once per still image, not once per frame.
            // If the model rejects an unusual image, retain the safe camera-only fallback.
            foreground = extractHumanForeground(base);
            backgroundPlate = makeSoftBackground(base);

            int frameCount = plan.getFrameCount();
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            for (int i = 0; i < frameCount; i++) {
                MotionSample sample = AstraMotionTimeline.INSTANCE.sample(plan, i);
                Bitmap frame = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(frame);
                canvas.drawColor(Color.BLACK);

                Matrix camera = buildMatrix(sample, 0f, 0f, 1f);
                canvas.drawBitmap(backgroundPlate, camera, paint);

                if (foreground != null) {
                    // Foreground receives a smaller independent translation/scale.
                    Matrix subject = buildMatrix(sample,
                            sample.getSubjectX() * WIDTH,
                            sample.getSubjectY() * HEIGHT,
                            sample.getSubjectScale());
                    canvas.drawBitmap(foreground, subject, paint);
                } else {
                    // Non-human images remain usable with camera motion only.
                    canvas.drawBitmap(base, camera, paint);
                }

                File png = new File(frames, String.format(Locale.US, "frame_%05d.png", i + 1));
                try (FileOutputStream out = new FileOutputStream(png)) {
                    if (!frame.compress(Bitmap.CompressFormat.PNG, 100, out))
                        throw new IllegalStateException("Не удалось сохранить кадр " + (i + 1));
                } finally {
                    frame.recycle();
                }
            }
            encode(context, frames, output, frameCount, safeFps);
            return publish(context, output);
        } finally {
            if (source != null && !source.isRecycled()) source.recycle();
            if (base != null && !base.isRecycled()) base.recycle();
            if (foreground != null && !foreground.isRecycled()) foreground.recycle();
            if (backgroundPlate != null && !backgroundPlate.isRecycled()) backgroundPlate.recycle();
            deleteTree(job);
        }
    }

    private static Matrix buildMatrix(MotionSample sample, float extraX, float extraY, float extraScale) {
        float zoom = sample.getCameraZoom() * extraScale;
        Matrix matrix = new Matrix();
        matrix.postTranslate(-WIDTH / 2f, -HEIGHT / 2f);
        matrix.postScale(zoom, zoom);
        matrix.postRotate(sample.getCameraRotationDegrees());
        matrix.postTranslate(WIDTH / 2f + sample.getCameraX() * WIDTH + extraX,
                HEIGHT / 2f + sample.getCameraY() * HEIGHT + extraY);
        return matrix;
    }

    private static Bitmap extractHumanForeground(Bitmap image) {
        Segmenter segmenter = null;
        try {
            SelfieSegmenterOptions options = new SelfieSegmenterOptions.Builder()
                    .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                    .build();
            segmenter = Segmentation.getClient(options);
            SegmentationMask result = Tasks.await(
                    segmenter.process(InputImage.fromBitmap(image, 0)));
            ByteBuffer mask = result.getBuffer().order(ByteOrder.nativeOrder());
            int maskWidth = result.getWidth();
            int maskHeight = result.getHeight();
            mask.rewind();
            int[] pixels = new int[WIDTH * HEIGHT];
            for (int y = 0; y < HEIGHT; y++) {
                int my = Math.min(maskHeight - 1, (int) ((long) y * maskHeight / HEIGHT));
                for (int x = 0; x < WIDTH; x++) {
                    int mx = Math.min(maskWidth - 1, (int) ((long) x * maskWidth / WIDTH));
                    int index = my * maskWidth + mx;
                    float confidence = mask.getFloat(index * 4);
                    // Feather the edge to reduce a hard cutout contour.
                    float alpha = Math.max(0f, Math.min(1f, (confidence - 0.18f) / 0.62f));
                    int a = Math.round(alpha * 255f);
                    pixels[y * WIDTH + x] = (a << 24) | (image.getPixel(x, y) & 0x00ffffff);
                }
            }
            Bitmap cutout = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
            cutout.setPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
            return cutout;
        } catch (Exception segmentationUnavailable) {
            return null;
        } finally {
            if (segmenter != null) segmenter.close();
        }
    }

    private static Bitmap makeSoftBackground(Bitmap image) {
        // A low-resolution plate hides most of the duplicated subject silhouette.
        // It is a deliberate lightweight approximation, not content-aware inpainting.
        int smallW = Math.max(1, WIDTH / 12);
        int smallH = Math.max(1, HEIGHT / 12);
        Bitmap small = Bitmap.createScaledBitmap(image, smallW, smallH, true);
        Bitmap blurred = Bitmap.createScaledBitmap(small, WIDTH, HEIGHT, true);
        if (small != image && !small.isRecycled()) small.recycle();
        return blurred;
    }

    private static Bitmap centerCrop(Bitmap source, int width, int height) {
        Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(Color.BLACK);
        float scale = Math.max((float) width / source.getWidth(), (float) height / source.getHeight());
        float w = source.getWidth() * scale;
        float h = source.getHeight() * scale;
        RectF dst = new RectF((width - w) / 2f, (height - h) / 2f,
                              (width + w) / 2f, (height + h) / 2f);
        canvas.drawBitmap(source, null, dst, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        return result;
    }

    private static void encode(Context context, File frames, File output, int count, int fps) throws Exception {
        File ffmpeg = new File(context.getApplicationInfo().nativeLibraryDir, "libffmpeg.so");
        if (!ffmpeg.isFile() || !ffmpeg.canExecute())
            throw new IllegalStateException("Встроенный FFmpeg не найден или недоступен");
        Process process = new ProcessBuilder(
                ffmpeg.getAbsolutePath(), "-hide_banner", "-loglevel", "error", "-y",
                "-framerate", String.valueOf(fps),
                "-i", new File(frames, "frame_%05d.png").getAbsolutePath(),
                "-frames:v", String.valueOf(count), "-r", String.valueOf(fps),
                "-an", "-c:v", "mpeg4", "-q:v", "3", "-threads", "2",
                "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                "-f", "mp4", output.getAbsolutePath()
        ).redirectErrorStream(true).start();
        StringBuilder log = new StringBuilder();
        try (InputStream in = process.getInputStream()) {
            byte[] buffer = new byte[2048];
            int n;
            while ((n = in.read(buffer)) != -1 && log.length() < 10000)
                log.append(new String(buffer, 0, n, "UTF-8"));
        }
        int exit = process.waitFor();
        if (exit != 0 || !output.isFile() || output.length() < 1024)
            throw new IllegalStateException("FFmpeg завершился с кодом " + exit + ": " + log);
    }

    private static Uri publish(Context context, File file) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, "ASTRA_AI_MOTION_" + System.currentTimeMillis() + ".mp4");
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ASTRA");
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
        }
        Uri collection = Build.VERSION.SDK_INT >= 29
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        Uri uri = context.getContentResolver().insert(collection, values);
        if (uri == null) throw new IllegalStateException("Не удалось создать видео в галерее");
        boolean complete = false;
        try (InputStream in = new FileInputStream(file);
             OutputStream out = context.getContentResolver().openOutputStream(uri, "w")) {
            if (out == null) throw new IllegalStateException("Не удалось записать видео");
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            out.flush();
            complete = true;
        } finally {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.Video.Media.IS_PENDING, 0);
                if (complete) context.getContentResolver().update(uri, done, null, null);
                else context.getContentResolver().delete(uri, null, null);
            } else if (!complete) context.getContentResolver().delete(uri, null, null);
        }
        return uri;
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
