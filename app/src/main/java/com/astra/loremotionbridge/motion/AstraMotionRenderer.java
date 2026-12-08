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
import com.google.mlkit.vision.pose.PoseLandmark;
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
        // Probe dimensions first, then decode near 2x output resolution. Decoding
        // a 12–48 MP phone photo at full size can exhaust the heap on 4 GB devices.
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(sourceImage)) {
            if (in == null) throw new IllegalArgumentException("Не удалось открыть исходное изображение");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
            throw new IllegalArgumentException("Не удалось определить размер исходного изображения");
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight,
                WIDTH * 2, HEIGHT * 2);
        opts.inDither = false;
        Bitmap source;
        try (InputStream in = context.getContentResolver().openInputStream(sourceImage)) {
            if (in == null) throw new IllegalArgumentException("Не удалось повторно открыть исходное изображение");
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
            // Analyze the same cropped frame once. The torso anchor lets the subject
            // layer transform around the detected body instead of the image center.
            // Pose failure is non-fatal: the renderer falls back to the frame center.
            AstraPoseAnalyzer.PoseSnapshot pose = null;
            if (foreground != null) {
                try { pose = AstraPoseAnalyzer.analyze(base); }
                catch (Exception ignored) { pose = null; }
            }
            // Reconstruct the area behind the cut-out at low resolution, then blend it
            // into the original plate. This preserves untouched background detail.
            backgroundPlate = foreground != null
                    ? reconstructBackground(base, foreground)
                    : base.copy(Bitmap.Config.ARGB_8888, false);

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
                    Matrix subject = buildSubjectMatrix(sample, pose);
                    if (pose != null && pose.hasReliableBody()) {
                        canvas.save();
                        canvas.concat(subject);
                        drawPoseWarpedForeground(canvas, foreground, pose, sample, paint);
                        canvas.restore();
                    } else {
                        canvas.drawBitmap(foreground, subject, paint);
                    }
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

    /**
     * Uses the detected torso center as the transform pivot. This is pose-guided
     * framing, not articulated limb animation: the segmented person remains one
     * foreground layer. If shoulders/hips are unavailable, use the image center.
     */
    private static Matrix buildSubjectMatrix(MotionSample sample,
                                             AstraPoseAnalyzer.PoseSnapshot pose) {
        float anchorX = WIDTH / 2f;
        float anchorY = HEIGHT / 2f;
        if (pose != null && pose.hasReliableBody()) {
            float sumX = 0f, sumY = 0f, weight = 0f;
            int[] torsoPoints = {
                    PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER,
                    PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_HIP
            };
            for (int type : torsoPoints) {
                AstraPoseAnalyzer.Landmark point = pose.get(type);
                if (point != null && point.confidence >= 0.55f) {
                    float w = point.confidence;
                    sumX += point.x * WIDTH * w;
                    sumY += point.y * HEIGHT * w;
                    weight += w;
                }
            }
            if (weight >= 1.1f) {
                anchorX = sumX / weight;
                anchorY = sumY / weight;
            }
        }
        float zoom = sample.getCameraZoom() * sample.getSubjectScale();
        Matrix matrix = new Matrix();
        matrix.postTranslate(-anchorX, -anchorY);
        matrix.postScale(zoom, zoom);
        matrix.postRotate(sample.getCameraRotationDegrees());
        matrix.postTranslate(anchorX + sample.getCameraX() * WIDTH
                        + sample.getSubjectX() * WIDTH,
                anchorY + sample.getCameraY() * HEIGHT
                        + sample.getSubjectY() * HEIGHT);
        return matrix;
    }


    /**
     * A conservative 2D skeletal warp. ML Kit landmarks guide a smooth mesh:
     * wrists/ankles receive the largest periodic offsets, elbows/knees smaller
     * offsets. This adds subtle pose-aware motion without pretending to be 3D.
     */
    private static void drawPoseWarpedForeground(Canvas canvas, Bitmap bitmap,
            AstraPoseAnalyzer.PoseSnapshot pose, MotionSample sample, Paint paint) {
        final int meshW = 12, meshH = 18;
        final int columns = meshW + 1, rows = meshH + 1;
        float[] vertices = new float[columns * rows * 2];
        float phase = sample.getTimeSeconds() * 2.0f * (float) Math.PI;
        float energy = Math.max(0.12f, sample.getMotionEnergy());
        float gait = (float) Math.sin(phase * 1.35f) * energy;
        float[] jointX = new float[8], jointY = new float[8];
        float[] shiftX = new float[8], shiftY = new float[8];
        int[] types = {
                PoseLandmark.LEFT_ELBOW, PoseLandmark.RIGHT_ELBOW,
                PoseLandmark.LEFT_WRIST, PoseLandmark.RIGHT_WRIST,
                PoseLandmark.LEFT_KNEE, PoseLandmark.RIGHT_KNEE,
                PoseLandmark.LEFT_ANKLE, PoseLandmark.RIGHT_ANKLE
        };
        float[] amplitudes = {5f, 5f, 11f, 11f, 6f, 6f, 10f, 10f};
        for (int j = 0; j < types.length; j++) {
            AstraPoseAnalyzer.Landmark point = pose.get(types[j]);
            if (point == null || point.confidence < 0.55f) {
                jointX[j] = Float.NaN;
                continue;
            }
            jointX[j] = point.x * WIDTH;
            jointY[j] = point.y * HEIGHT;
            float side = (j % 2 == 0) ? 1f : -1f;
            float limbPhase = gait * side;
            shiftX[j] = amplitudes[j] * limbPhase;
            shiftY[j] = amplitudes[j] * (j < 4 ? Math.abs(limbPhase) * 0.35f : -Math.abs(limbPhase) * 0.45f);
        }
        int index = 0;
        final float radiusSquared = 92f * 92f;
        for (int gy = 0; gy <= meshH; gy++) {
            float y = HEIGHT * gy / (float) meshH;
            for (int gx = 0; gx <= meshW; gx++) {
                float x = WIDTH * gx / (float) meshW;
                float dx = 0f, dy = 0f, total = 0f;
                for (int j = 0; j < types.length; j++) {
                    if (Float.isNaN(jointX[j])) continue;
                    float ox = x - jointX[j], oy = y - jointY[j];
                    float weight = (float) Math.exp(-(ox * ox + oy * oy) * 3f / radiusSquared);
                    dx += shiftX[j] * weight;
                    dy += shiftY[j] * weight;
                    total += weight;
                }
                float attenuation = Math.min(1f, total);
                vertices[index++] = x + dx * attenuation;
                vertices[index++] = y + dy * attenuation;
            }
        }
        canvas.drawBitmapMesh(bitmap, meshW, meshH, vertices, 0, null, 0, paint);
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
            float[] confidenceMap = new float[maskWidth * maskHeight];
            for (int i = 0; i < confidenceMap.length; i++)
                confidenceMap[i] = mask.getFloat(i * 4);

            int[] sourcePixels = new int[WIDTH * HEIGHT];
            image.getPixels(sourcePixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
            int[] pixels = new int[WIDTH * HEIGHT];
            for (int y = 0; y < HEIGHT; y++) {
                float my = ((y + 0.5f) * maskHeight / HEIGHT) - 0.5f;
                int y0 = Math.max(0, Math.min(maskHeight - 1, (int) Math.floor(my)));
                int y1 = Math.min(maskHeight - 1, y0 + 1);
                float fy = Math.max(0f, Math.min(1f, my - (float) Math.floor(my)));
                for (int x = 0; x < WIDTH; x++) {
                    float mx = ((x + 0.5f) * maskWidth / WIDTH) - 0.5f;
                    int x0 = Math.max(0, Math.min(maskWidth - 1, (int) Math.floor(mx)));
                    int x1 = Math.min(maskWidth - 1, x0 + 1);
                    float fx = Math.max(0f, Math.min(1f, mx - (float) Math.floor(mx)));
                    float top = confidenceMap[y0 * maskWidth + x0] * (1f - fx)
                            + confidenceMap[y0 * maskWidth + x1] * fx;
                    float bottom = confidenceMap[y1 * maskWidth + x0] * (1f - fx)
                            + confidenceMap[y1 * maskWidth + x1] * fx;
                    float confidence = top * (1f - fy) + bottom * fy;
                    // Smoothstep over a narrow confidence band gives softer, less jagged edges.
                    float t = Math.max(0f, Math.min(1f, (confidence - 0.22f) / 0.48f));
                    float alpha = t * t * (3f - 2f * t);
                    int a = Math.round(alpha * 255f);
                    int color = sourcePixels[y * WIDTH + x];
                    pixels[y * WIDTH + x] = (a << 24) | (color & 0x00ffffff);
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

    /**
     * Lightweight diffusion inpainting. It estimates only pixels covered by the person
     * mask; all unmasked source pixels are copied unchanged. This is not a neural
     * inpainting model, but avoids smearing the entire background plate.
     */
    private static Bitmap reconstructBackground(Bitmap image, Bitmap foreground) {
        final int smallW = Math.max(1, WIDTH / 8);
        final int smallH = Math.max(1, HEIGHT / 8);
        Bitmap smallImage = Bitmap.createScaledBitmap(image, smallW, smallH, true);
        Bitmap smallForeground = Bitmap.createScaledBitmap(foreground, smallW, smallH, true);
        int count = smallW * smallH;
        int[] colors = new int[count];
        int[] next = new int[count];
        int[] subject = new int[count];
        smallImage.getPixels(colors, 0, smallW, 0, 0, smallW, smallH);
        smallForeground.getPixels(subject, 0, smallW, 0, 0, smallW, smallH);
        boolean[] hole = new boolean[count];
        for (int i = 0; i < count; i++) hole[i] = Color.alpha(subject[i]) > 36;

        // Jacobi diffusion from the known boundary into the masked region.
        // The coarse grid keeps the operation bounded on older mobile CPUs.
        for (int iteration = 0; iteration < 96; iteration++) {
            System.arraycopy(colors, 0, next, 0, count);
            for (int y = 1; y < smallH - 1; y++) {
                for (int x = 1; x < smallW - 1; x++) {
                    int i = y * smallW + x;
                    if (!hole[i]) continue;
                    int c1 = colors[i - 1], c2 = colors[i + 1];
                    int c3 = colors[i - smallW], c4 = colors[i + smallW];
                    int red = (Color.red(c1) + Color.red(c2) + Color.red(c3) + Color.red(c4)) / 4;
                    int green = (Color.green(c1) + Color.green(c2) + Color.green(c3) + Color.green(c4)) / 4;
                    int blue = (Color.blue(c1) + Color.blue(c2) + Color.blue(c3) + Color.blue(c4)) / 4;
                    next[i] = Color.rgb(red, green, blue);
                }
            }
            int[] swap = colors; colors = next; next = swap;
        }

        Bitmap filledSmall = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888);
        filledSmall.setPixels(colors, 0, smallW, 0, 0, smallW, smallH);
        Bitmap filled = Bitmap.createScaledBitmap(filledSmall, WIDTH, HEIGHT, true);
        int[] original = new int[WIDTH * HEIGHT];
        int[] maskPixels = new int[WIDTH * HEIGHT];
        int[] fillPixels = new int[WIDTH * HEIGHT];
        image.getPixels(original, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        foreground.getPixels(maskPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        filled.getPixels(fillPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        for (int i = 0; i < original.length; i++) {
            float a = Color.alpha(maskPixels[i]) / 255f;
            // Feather the reconstructed patch edge to avoid a visible rectangular seam.
            float blend = Math.max(0f, Math.min(1f, (a - 0.04f) / 0.34f));
            if (blend <= 0f) continue;
            int src = original[i], patch = fillPixels[i];
            int red = Math.round(Color.red(src) * (1f - blend) + Color.red(patch) * blend);
            int green = Math.round(Color.green(src) * (1f - blend) + Color.green(patch) * blend);
            int blue = Math.round(Color.blue(src) * (1f - blend) + Color.blue(patch) * blend);
            original[i] = Color.rgb(red, green, blue);
        }
        Bitmap result = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        result.setPixels(original, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        smallImage.recycle();
        smallForeground.recycle();
        filledSmall.recycle();
        filled.recycle();
        return result;
    }

    private static int calculateInSampleSize(int sourceWidth, int sourceHeight,
                                             int requestedWidth, int requestedHeight) {
        int sample = 1;
        // Use powers of two as recommended by BitmapFactory; never upscale here.
        while (sourceWidth / (sample * 2) >= requestedWidth
                && sourceHeight / (sample * 2) >= requestedHeight) {
            sample *= 2;
        }
        return sample;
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
        File packagedFfmpeg = new File(context.getApplicationInfo().nativeLibraryDir, "libffmpeg.so");
        if (!packagedFfmpeg.isFile())
            throw new IllegalStateException("Встроенный FFmpeg отсутствует в APK");
        // Some Android/OEM package layouts may expose nativeLibraryDir files without
        // executable permission. Copy to app-private storage and explicitly chmod it.
        File ffmpeg = packagedFfmpeg;
        if (!ffmpeg.canExecute()) {
            File executableDir = new File(context.getFilesDir(), "native-tools");
            if (!executableDir.exists() && !executableDir.mkdirs())
                throw new IllegalStateException("Не удалось создать папку native-tools");
            ffmpeg = new File(executableDir, "ffmpeg");
            try (InputStream in = new FileInputStream(packagedFfmpeg);
                 FileOutputStream out = new FileOutputStream(ffmpeg)) {
                byte[] copyBuffer = new byte[65536];
                int copied;
                while ((copied = in.read(copyBuffer)) != -1) out.write(copyBuffer, 0, copied);
                out.getFD().sync();
            }
            if (!ffmpeg.setExecutable(true, true) || !ffmpeg.canExecute())
                throw new IllegalStateException("Android не разрешил запуск встроенного FFmpeg");
        }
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
