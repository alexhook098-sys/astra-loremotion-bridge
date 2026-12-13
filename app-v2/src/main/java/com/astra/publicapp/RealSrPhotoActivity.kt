package com.astra.publicapp

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.content.ContentValues
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.graphics.Color
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * User-facing still-photo RealSR enhancer.
 * Models are imported by the diagnostic flow and remain in app-private storage.
 * Original media is read-only; results are written to a separate PNG.
 */
class RealSrPhotoActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val pickImage = 7401
    private var sourceUri: Uri? = null
    private var sourceBitmap: Bitmap? = null
    private var resultFile: File? = null
    private lateinit var status: TextView
    private lateinit var sourcePreview: ImageView
    private lateinit var resultPreview: ImageView
    private lateinit var x2Button: Button
    private lateinit var x4Button: Button
    private lateinit var saveButton: Button

    private val modelRoot: File
        get() = File(filesDir, "realsr-diagnostic/astra_esrgan_package/models")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        showModelState()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 20)
            setBackgroundColor(Color.rgb(9, 11, 19))
        }
        val title = TextView(this).apply {
            text = "RealSR · Photo Enhancer"
            textSize = 23f
            setTextColor(Color.WHITE)
        }
        val intro = TextView(this).apply {
            text = "Локальное увеличение фотографий на GPU телефона. Оригинал не изменяется; результат сохраняется отдельным PNG."
            textSize = 14f
            setTextColor(0xFF9BA3BB.toInt())
            setPadding(0, 12, 0, 14)
        }
        val pick = Button(this).apply {
            text = "Выбрать фотографию"
            setOnClickListener { openImagePicker() }
        }
        sourcePreview = previewView()
        resultPreview = previewView()
        x2Button = Button(this).apply {
            text = "УВЕЛИЧИТЬ x2"
            isEnabled = false
            setOnClickListener { runUpscale(2) }
        }
        x4Button = Button(this).apply {
            text = "УВЕЛИЧИТЬ x4"
            isEnabled = false
            setOnClickListener { runUpscale(4) }
        }
        saveButton = Button(this).apply {
            text = "СОХРАНИТЬ В ГАЛЕРЕЮ"
            isEnabled = false
            setOnClickListener { saveResultToGallery() }
        }
        status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFB9C5DD.toInt())
            setPadding(0, 14, 0, 14)
            setTextIsSelectable(true)
        }
        page.addView(title)
        page.addView(intro)
        page.addView(pick)
        page.addView(section("ОРИГИНАЛ"))
        page.addView(sourcePreview, LinearLayout.LayoutParams(-1, dp(210)))
        page.addView(x2Button)
        page.addView(x4Button)
        page.addView(section("РЕЗУЛЬТАТ"))
        page.addView(resultPreview, LinearLayout.LayoutParams(-1, dp(260)))
        page.addView(saveButton)
        page.addView(status)
        val scroll = ScrollView(this).apply { addView(page) }
        setContentView(scroll)
    }

    private fun section(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(0xFF64E0A5.toInt())
        setPadding(0, dp(14), 0, dp(6))
    }

    private fun previewView() = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(0xFF080A11.toInt())
        adjustViewBounds = false
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showModelState() {
        val x2 = File(modelRoot, "models-Real-x2")
        val x4 = File(modelRoot, "models-Real-x4")
        val ready = listOf(
            File(x2, "x2.param"), File(x2, "x2.bin"),
            File(x4, "x4.param"), File(x4, "x4.bin")
        ).all { it.isFile && it.canRead() && it.length() > 0L }
        status.text = if (ready) {
            "Модели x2/x4 готовы. GPU: проверка при запуске обработки."
        } else {
            "Модели не найдены. Сначала открой «RealSR · диагностика» в Лаборатории и импортируй astra_esrgan_package.zip."
        }
    }

    private fun openImagePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickImage)
    }

    @Deprecated("Deprecated callback retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickImage || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        sourceUri = uri
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        executor.execute {
            try {
                val bitmap = decodeForPreview(uri)
                runOnUiThread {
                    sourceBitmap?.recycle()
                    sourceBitmap = bitmap
                    sourcePreview.setImageBitmap(bitmap)
                    resultPreview.setImageDrawable(null)
                    resultFile = null
                    saveButton.isEnabled = false
                    x2Button.isEnabled = true
                    x4Button.isEnabled = true
                    status.text = "Фото загружено: ${bitmap.width}×${bitmap.height}. Выбери x2 или x4."
                }
            } catch (error: Throwable) {
                runOnUiThread { status.text = "Не удалось открыть изображение: ${error.message}" }
            }
        }
    }

    private fun decodeForPreview(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Не удалось открыть файл." }
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Формат изображения не распознан." }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 1, 1_500_000L)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Не удалось повторно открыть файл." }
            requireNotNull(BitmapFactory.decodeStream(stream, null, options)) { "Не удалось декодировать изображение." }
        }
    }

    private fun sampleSize(width: Int, height: Int, scale: Int, maxOutputPixels: Long): Int {
        val projected = width.toDouble() * height.toDouble() * scale.toDouble() * scale.toDouble()
        val ratio = sqrt(projected / maxOutputPixels.toDouble())
        var sample = 1
        while (sample < ceil(ratio).toInt().coerceAtLeast(1)) sample *= 2
        return sample
    }

    private fun runUpscale(scale: Int) {
        val uri = sourceUri ?: return
        val modelDir = File(modelRoot, "models-Real-x$scale")
        val param = File(modelDir, "x$scale.param")
        val weights = File(modelDir, "x$scale.bin")
        if (!param.isFile || !weights.isFile) {
            status.text = "Модель x$scale не найдена. Импортируй ZIP через диагностику."
            return
        }
        setBusy(true, "Подготавливаю фото для RealSR x$scale…")
        executor.execute {
            var input: Bitmap? = null
            var output: Bitmap? = null
            var handle = 0L
            var saved: File? = null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri).use { stream ->
                    requireNotNull(stream) { "Не удалось открыть исходное фото." }
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Некорректные размеры изображения." }
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, scale, 12_000_000L)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                input = contentResolver.openInputStream(uri).use { stream ->
                    requireNotNull(stream) { "Не удалось прочитать исходное фото." }
                    requireNotNull(BitmapFactory.decodeStream(stream, null, options)) { "Декодирование фото не удалось." }
                }
                val outW = input.width * scale
                val outH = input.height * scale
                require(outW.toLong() * outH.toLong() <= 12_000_000L) {
                    "Для безопасности памяти итоговое изображение ограничено 12 Мп."
                }
                output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val gpuCount = RealSrNative.nativeGpuCount()
                check(gpuCount > 0) { "Vulkan GPU не обнаружен." }
                handle = RealSrNative.nativeCreate(param.absolutePath, weights.absolutePath, scale, 128, false)
                check(handle != 0L) { "RealSR не создал сессию." }
                check(RealSrNative.nativeUpscale(handle, input, output)) { "RealSR inference завершился ошибкой." }
                val directory = File(filesDir, "realsr-results").apply { mkdirs() }
                saved = File(directory, "ASTRA_RealSR_x${scale}_${System.currentTimeMillis()}.png")
                FileOutputStream(saved).use { stream ->
                    check(output.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Не удалось записать PNG." }
                    stream.flush()
                }
                val report = "Готово · RealSR x$scale\nВход: ${input.width}×${input.height}\nВыход: ${outW}×${outH}\nVulkan GPU: $gpuCount\nФайл: ${saved.length()/1024} KB"
                runOnUiThread {
                    resultFile = saved
                    resultPreview.setImageBitmap(output)
                    saveButton.isEnabled = true
                    status.text = report
                    setBusy(false, report)
                }
                // Bitmap stays displayed by ImageView until replaced.
                output = null
            } catch (error: Throwable) {
                saved?.delete()
                runOnUiThread { setBusy(false, "Ошибка RealSR x$scale: ${error.message}") }
            } finally {
                if (handle != 0L) try { RealSrNative.nativeDestroy(handle) } catch (_: Throwable) { }
                input?.recycle()
                output?.recycle()
            }
        }
    }

    private fun setBusy(busy: Boolean, message: String) {
        status.text = message
        x2Button.isEnabled = !busy && sourceUri != null
        x4Button.isEnabled = !busy && sourceUri != null
        saveButton.isEnabled = !busy && resultFile?.isFile == true
    }

    private fun saveResultToGallery() {
        val file = resultFile?.takeIf { it.isFile } ?: return
        executor.execute {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ASTRA")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Не удалось создать файл в галерее.")
                contentResolver.openOutputStream(uri).use { out ->
                    requireNotNull(out) { "Не удалось открыть файл галереи." }
                    file.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
                runOnUiThread { status.text = "Сохранено в Галерею → Pictures/ASTRA." }
            } catch (error: Throwable) {
                runOnUiThread { status.text = "Ошибка сохранения: ${error.message}" }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        sourceBitmap?.recycle()
        super.onDestroy()
    }
}
