package com.astra.publicapp

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** First-pass local video upscaler: FFmpeg decode/encode + existing RealSR JNI per frame. */
class RealSrVideoActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val pickVideo = 7501
    private var sourceUri: Uri? = null
    private var busy = false
    private lateinit var status: TextView
    private lateinit var choose: Button
    private lateinit var upscale: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundColor(0xFF090B13.toInt())
        }
        page.addView(TextView(this).apply {
            text = "ASTRA · Video Enhance"; textSize = 24f; setTextColor(0xFFFFFFFF.toInt())
        })
        page.addView(TextView(this).apply {
            text = "Локальный апскейл видео RealSR x2. Кадры обрабатываются по одному, оригинал сохраняется."
            textSize = 14f; setTextColor(0xFF9BA3BB.toInt()); setPadding(0, 12, 0, 16)
        })
        choose = Button(this).apply { text = "ВЫБРАТЬ ВИДЕО"; setOnClickListener { pick() } }
        upscale = Button(this).apply { text = "УЛУЧШИТЬ ВИДЕО x2"; isEnabled = false; setOnClickListener { startUpscale() } }
        status = TextView(this).apply {
            text = "Подготавливаю модели RealSR…"; textSize = 14f
            setTextColor(0xFFB9C5DD.toInt()); setPadding(0, 18, 0, 0); setTextIsSelectable(true)
        }
        page.addView(choose); page.addView(upscale); page.addView(status)
        setContentView(ScrollView(this).apply { addView(page) })
        worker.execute {
            try {
                RealSrModelInstaller.install(this)
                runOnUiThread { status.text = "Модели готовы. Выбери короткое видео для первого теста." }
            } catch (t: Throwable) {
                runOnUiThread { status.text = "Ошибка подготовки моделей: ${t.message}" }
            }
        }
    }

    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickVideo)
    }

    @Deprecated("Deprecated callback retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickVideo || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        sourceUri = uri
        status.text = "Видео выбрано. Нажми «Улучшить видео x2»."
        upscale.isEnabled = true
    }

    private fun startUpscale() {
        val uri = sourceUri ?: return
        if (busy) return
        busy = true; choose.isEnabled = false; upscale.isEnabled = false
        status.text = "Копирую исходное видео…"
        worker.execute {
            try {
                val work = File(cacheDir, "video-enhance-${System.currentTimeMillis()}").apply { mkdirs() }
                val input = File(work, "input.mp4")
                contentResolver.openInputStream(uri).use { src ->
                    requireNotNull(src); input.outputStream().use { dst -> src.copyTo(dst) }
                }
                val frames = File(work, "frames").apply { mkdirs() }
                val decoded = runFfmpeg("-y -i ${q(input)} -map 0:v:0 -vsync 0 ${q(File(frames, "frame_%08d.png"))}")
                check(decoded) { "FFmpeg не смог извлечь кадры." }
                val list = frames.listFiles { f -> f.extension.equals("png", true) }?.sortedBy { it.name } ?: emptyList()
                check(list.isNotEmpty()) { "В видео не найдены кадры." }
                val modelRoot = RealSrModelInstaller.modelRoot(this)
                val modelDir = File(modelRoot, "models-Real-x2")
                val param = File(modelDir, "x2.param")
                val weights = File(modelDir, "x2.bin")
                check(RealSrModelInstaller.isInstalled(this)) { "Модели RealSR не установлены." }
                val outputDir = File(work, "upscaled")
                check((outputDir.mkdirs() || outputDir.isDirectory) && outputDir.canWrite()) {
                    "Не удалось создать папку кадров результата: ${outputDir.absolutePath}"
                }
                var handle = 0L
                try {
                    check(RealSrNative.nativeGpuCount() > 0) { "Vulkan GPU не обнаружен." }
                    handle = RealSrNative.nativeCreate(param.absolutePath, weights.absolutePath, 2, 128, false)
                    check(handle != 0L) { "Не удалось создать RealSR-сессию." }
                    list.forEachIndexed { index, frame ->
                        check(frame.isFile && frame.length() > 0L) {
                            "Исходный кадр ${index + 1} отсутствует или пуст: ${frame.name}"
                        }
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(frame.absolutePath, bounds)
                        check(bounds.outWidth > 0 && bounds.outHeight > 0) {
                            "Кадр ${index + 1} повреждён или не PNG (${frame.length()} байт): ${frame.name}"
                        }
                        val bitmap = BitmapFactory.decodeFile(frame.absolutePath)
                            ?: error("Не удалось декодировать кадр ${index + 1} (${bounds.outWidth}×${bounds.outHeight}, ${frame.length()} байт).")
                        var out: Bitmap? = null
                        try {
                            require(bitmap.width.toLong() * bitmap.height <= 3_000_000L) {
                                "Кадр слишком большой для безопасной обработки: ${bitmap.width}×${bitmap.height}."
                            }
                            out = Bitmap.createBitmap(bitmap.width * 2, bitmap.height * 2, Bitmap.Config.ARGB_8888)
                            check(RealSrNative.nativeUpscale(handle, bitmap, out)) { "Ошибка RealSR на кадре ${index + 1}." }
                            val target = File(outputDir, "frame_%08d.png".format(java.util.Locale.US, index + 1))
                            check(outputDir.isDirectory && outputDir.canWrite()) {
                                "Папка результата стала недоступна: ${outputDir.absolutePath}"
                            }
                            FileOutputStream(target, false).use { stream ->
                                check(out.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                                    "Не удалось записать PNG кадра ${index + 1}."
                                }
                                stream.flush()
                            }
                            check(target.isFile && target.length() > 0L) {
                                "Файл результата кадра ${index + 1} не создан."
                            }
                        } finally {
                            bitmap.recycle(); out?.recycle()
                        }
                        if (index % 5 == 0 || index == list.lastIndex) {
                            val progress = (index + 1) * 100 / list.size
                            runOnUiThread { status.text = "RealSR x2: кадр ${index + 1}/${list.size} · ${progress}%" }
                        }
                    }
                } finally {
                    if (handle != 0L) try { RealSrNative.nativeDestroy(handle) } catch (_: Throwable) {}
                }
                val retriever = MediaMetadataRetriever()
                val fps = try {
                    retriever.setDataSource(input.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                        ?.toFloatOrNull()?.takeIf { it > 0f } ?: 30f
                } finally { retriever.release() }
                val output = File(work, "ASTRA_Video_Enhance_x2.mp4")
                val fpsArg = String.format(java.util.Locale.US, "%.3f", fps)
                val encoded = runFfmpeg("-y -framerate $fpsArg -i ${q(File(outputDir, "frame_%08d.png"))} -i ${q(input)} -map 0:v:0 -map 1:a? -c:v libx264 -preset ultrafast -crf 18 -pix_fmt yuv420p -c:a copy -shortest ${q(output)}")
                check(encoded && output.exists() && output.length() > 0) { "Не удалось собрать MP4. Проверь поддержку H.264 в FFmpeg." }
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, output.name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ASTRA")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val dest = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Не удалось создать видео в галерее.")
                contentResolver.openOutputStream(dest).use { stream ->
                    requireNotNull(stream); output.inputStream().use { it.copyTo(stream) }
                }
                values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
                contentResolver.update(dest, values, null, null)
                work.deleteRecursively()
                runOnUiThread { status.text = "Готово! Видео x2 сохранено в Галерея → Movies/ASTRA. Кадров: ${list.size}; FPS: $fpsArg." }
            } catch (t: Throwable) {
                runOnUiThread { status.text = "Ошибка Video Enhance: ${t.message}" }
            } finally {
                busy = false
                runOnUiThread { choose.isEnabled = true; upscale.isEnabled = sourceUri != null }
            }
        }
    }

    private fun runFfmpeg(command: String): Boolean {
        val session = FFmpegKit.execute(command)
        if (!ReturnCode.isSuccess(session.returnCode)) {
            val detail = session.failStackTrace ?: session.allLogsAsString
            runOnUiThread { status.text = "FFmpeg: ${detail.takeLast(900)}" }
        }
        return ReturnCode.isSuccess(session.returnCode)
    }

    private fun q(file: File) = "\"" + file.absolutePath.replace("\"", "\\\"") + "\""

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
