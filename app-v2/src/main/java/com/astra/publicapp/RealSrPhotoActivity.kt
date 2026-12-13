package com.astra.publicapp

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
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

/** Local still-photo upscaler. Originals are read-only; results are separate PNG files. */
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
    private var processing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        setBusy(true, "Проверяю встроенные модели RealSR…")
        executor.execute {
            try {
                RealSrModelInstaller.install(this)
                runOnUiThread {
                    setBusy(false, "Модели RealSR x2/x4 установлены и проверены. Выбери фотографию.")
                    intent.getStringExtra("source_uri")?.let { value ->
                        try {
                            loadSourceUri(Uri.parse(value))
                        } catch (error: Throwable) {
                            setBusy(false, "Не удалось открыть фото из чата: ${error.message}")
                        }
                    }
                }
            } catch (error: Throwable) {
                runOnUiThread {
                    setBusy(false, "Не удалось подготовить модели: ${error.message}")
                }
            }
        }
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 20)
            setBackgroundColor(Color.rgb(9, 11, 19))
        }
        page.addView(TextView(this).apply {
            text = "RealSR · Photo Enhancer"; textSize = 23f; setTextColor(Color.WHITE)
        })
        page.addView(TextView(this).apply {
            text = "Локальное увеличение фотографий на GPU телефона. Оригинал не изменяется; результат сохраняется отдельным PNG."
            textSize = 14f; setTextColor(0xFF9BA3BB.toInt()); setPadding(0, 12, 0, 14)
        })
        page.addView(Button(this).apply { text = "Выбрать фотографию"; setOnClickListener { openImagePicker() } })
        sourcePreview = previewView()
        resultPreview = previewView()
        x2Button = Button(this).apply { text = "УВЕЛИЧИТЬ x2"; isEnabled = false; setOnClickListener { runUpscale(2) } }
        x4Button = Button(this).apply { text = "УВЕЛИЧИТЬ x4"; isEnabled = false; setOnClickListener { runUpscale(4) } }
        saveButton = Button(this).apply { text = "СОХРАНИТЬ В ГАЛЕРЕЮ"; isEnabled = false; setOnClickListener { saveResultToGallery() } }
        status = TextView(this).apply {
            textSize = 13f; setTextColor(0xFFB9C5DD.toInt()); setPadding(0, 14, 0, 14); setTextIsSelectable(true)
        }
        page.addView(section("ОРИГИНАЛ"))
        page.addView(sourcePreview, LinearLayout.LayoutParams(-1, dp(210)))
        page.addView(x2Button); page.addView(x4Button)
        page.addView(section("РЕЗУЛЬТАТ"))
        page.addView(resultPreview, LinearLayout.LayoutParams(-1, dp(260)))
        page.addView(saveButton); page.addView(status)
        setContentView(ScrollView(this).apply { addView(page) })
    }

    private fun section(value: String) = TextView(this).apply {
        text = value; textSize = 12f; setTextColor(0xFF64E0A5.toInt()); setPadding(0, dp(14), 0, dp(6))
    }
    private fun previewView() = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(0xFF080A11.toInt())
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun modelsReady() = RealSrModelInstaller.isInstalled(this)

    private fun openImagePicker() {
        if (!modelsReady()) { status.text = "Модели ещё не готовы."; return }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickImage)
    }

    @Deprecated("Deprecated callback retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickImage || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        loadSourceUri(uri)
    }

    private fun loadSourceUri(uri: Uri) {
        sourceUri = uri
        setBusy(true, "Открываю фотографию…")
        executor.execute {
            try {
                val bitmap = decodeForPreview(uri)
                runOnUiThread {
                    sourceBitmap?.recycle(); sourceBitmap = bitmap
                    sourcePreview.setImageBitmap(bitmap); resultPreview.setImageDrawable(null)
                    resultFile = null; saveButton.isEnabled = false
                    setBusy(false, "Фото загружено: ${bitmap.width}×${bitmap.height}. Выбери x2 или x4.")
                }
            } catch (error: Throwable) {
                runOnUiThread { setBusy(false, "Не удалось открыть изображение: ${error.message}") }
            }
        }
    }

    private fun decodeForPreview(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream); BitmapFactory.decodeStream(stream, null, bounds)
        }
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 1, 1_500_000L)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream)
            requireNotNull(BitmapFactory.decodeStream(stream, null, options))
        }
    }

    private fun sampleSize(width: Int, height: Int, scale: Int, maxPixels: Long): Int {
        val ratio = sqrt(width.toDouble() * height * scale * scale / maxPixels.toDouble())
        var sample = 1
        while (sample < ceil(ratio).toInt().coerceAtLeast(1)) sample *= 2
        return sample
    }

    private fun runUpscale(scale: Int) {
        val uri = sourceUri ?: return
        val root = RealSrModelInstaller.modelRoot(this)
        val modelDir = File(root, "models-Real-x${scale}")
        val param = File(modelDir, "x${scale}.param")
        val weights = File(modelDir, "x${scale}.bin")
        if (!modelsReady()) { setBusy(false, "Модели RealSR не установлены или повреждены."); return }
        processing = true
        setBusy(true, "Обрабатываю фото RealSR x${scale}…")
        executor.execute {
            var input: Bitmap? = null
            var output: Bitmap? = null
            var handle = 0L
            var saved: File? = null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri).use { stream ->
                    requireNotNull(stream); BitmapFactory.decodeStream(stream, null, bounds)
                }
                require(bounds.outWidth > 0 && bounds.outHeight > 0)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, scale, 12_000_000L)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                input = contentResolver.openInputStream(uri).use { stream ->
                    requireNotNull(stream); requireNotNull(BitmapFactory.decodeStream(stream, null, options))
                }
                val outW = input.width * scale
                val outH = input.height * scale
                require(outW.toLong() * outH <= 12_000_000L) { "Итог ограничен 12 Мп для защиты памяти телефона." }
                output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val gpuCount = RealSrNative.nativeGpuCount()
                check(gpuCount > 0) { "Vulkan GPU не обнаружен." }
                handle = RealSrNative.nativeCreate(param.absolutePath, weights.absolutePath, scale, 128, false)
                check(handle != 0L) { "RealSR не создал сессию." }
                check(RealSrNative.nativeUpscale(handle, input, output)) { "RealSR inference завершился ошибкой." }
                val directory = File(filesDir, "realsr-results").apply { mkdirs() }
                saved = File(directory, "ASTRA_RealSR_x${scale}_${System.currentTimeMillis()}.png")
                FileOutputStream(saved).use { out ->
                    check(output.compress(Bitmap.CompressFormat.PNG, 100, out)); out.flush()
                }
                val report = "Готово · RealSR x${scale}\nВход: ${input.width}×${input.height}\nВыход: ${outW}×${outH}\nVulkan GPU: $gpuCount"
                runOnUiThread {
                    resultFile = saved; resultPreview.setImageBitmap(output)
                    saveButton.isEnabled = true; processing = false
                    setBusy(false, report)
                }
                output = null
            } catch (error: Throwable) {
                saved?.delete()
                runOnUiThread { processing = false; setBusy(false, "Ошибка RealSR x${scale}: ${error.message}") }
            } finally {
                if (handle != 0L) try { RealSrNative.nativeDestroy(handle) } catch (_: Throwable) {}
                input?.recycle(); output?.recycle()
            }
        }
    }

    private fun setBusy(busy: Boolean, message: String) {
        status.text = message
        val ready = !busy && modelsReady()
        x2Button.isEnabled = ready && sourceUri != null
        x4Button.isEnabled = ready && sourceUri != null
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
                    ?: error("Не удалось создать файл в галерее.")
                contentResolver.openOutputStream(uri).use { out ->
                    requireNotNull(out); file.inputStream().use { it.copyTo(out) }
                }
                values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
                runOnUiThread { status.text = "Сохранено: Галерея → Pictures/ASTRA." }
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
