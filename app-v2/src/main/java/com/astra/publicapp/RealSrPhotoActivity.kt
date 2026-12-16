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
        window.statusBarColor = Color.rgb(9, 11, 19)
        window.navigationBarColor = Color.rgb(9, 11, 19)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(16))
            setBackgroundColor(Color.rgb(9, 11, 19))
        }
        page.addView(TextView(this).apply {
            text = "ASTRA  /  IMAGE LAB"; textSize = 11f
            setTextColor(0xFF68CCFF.toInt()); setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        page.addView(TextView(this).apply {
            text = "Photo Enhance"; textSize = 26f; setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, dp(5), 0, 0)
        })
        page.addView(TextView(this).apply {
            text = "Локальное восстановление и увеличение деталей на устройстве."
            textSize = 13f; setTextColor(0xFF9BA3BB.toInt()); setPadding(0, dp(4), 0, dp(15))
        })
        sourcePreview = previewView()
        resultPreview = previewView()
        val sourceCard = panel()
        sourceCard.addView(section("01  ·  ORIGINAL"))
        sourceCard.addView(sourcePreview, LinearLayout.LayoutParams(-1, dp(170)))
        sourceCard.addView(accentButton("＋   ВЫБРАТЬ ФОТОГРАФИЮ") { openImagePicker() },
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(12) })
        page.addView(sourceCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val modeCard = panel()
        modeCard.addView(section("02  ·  ENHANCEMENT"))
        modeCard.addView(TextView(this).apply {
            text = "Выбери степень увеличения"; textSize = 14f; setTextColor(Color.WHITE)
            setPadding(0, dp(3), 0, dp(10))
        })
        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        x2Button = secondaryButton("2×  ·  БАЛАНС") { runUpscale(2) }
        x4Button = secondaryButton("4×  ·  ДЕТАЛИ") { runUpscale(4) }
        modes.addView(x2Button, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
        modes.addView(x4Button, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(6) })
        modeCard.addView(modes)
        modeCard.addView(TextView(this).apply {
            text = "RealSR · локальная обработка через Vulkan GPU. Оригинал не изменяется."
            textSize = 11f; setTextColor(0xFF9BA3BB.toInt()); setPadding(0, dp(9), 0, 0)
        })
        page.addView(modeCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val resultCard = panel()
        resultCard.addView(section("03  ·  RESULT"))
        resultCard.addView(resultPreview, LinearLayout.LayoutParams(-1, dp(190)))
        saveButton = accentButton("↓   СОХРАНИТЬ В ГАЛЕРЕЮ") { saveResultToGallery() }
        resultCard.addView(saveButton, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
        status = TextView(this).apply {
            textSize = 12f; setTextColor(0xFFB9C5DD.toInt())
            setPadding(0, dp(12), 0, dp(3)); setTextIsSelectable(true)
        }
        resultCard.addView(status)
        page.addView(resultCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        setContentView(ScrollView(this).apply {
            isFillViewport = true; clipToPadding = false
            setBackgroundColor(Color.rgb(9, 11, 19)); addView(page)
        })
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(13), dp(11), dp(13), dp(12))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFF171E2D.toInt()); cornerRadius = dp(19).toFloat()
            setStroke(dp(1), 0xFF29364A.toInt())
        }
    }

    private fun accentButton(title: String, action: () -> Unit) = Button(this).apply {
        text = title; textSize = 12f; isAllCaps = false
        setTextColor(0xFF07121B.toInt())
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF68CCFF.toInt(), 0xFF7FE7D3.toInt())
        ).apply { cornerRadius = dp(14).toFloat() }
        setOnClickListener { action() }
    }

    private fun secondaryButton(title: String, action: () -> Unit) = Button(this).apply {
        text = title; textSize = 11f; isAllCaps = false; setTextColor(Color.WHITE)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFF263247.toInt()); cornerRadius = dp(13).toFloat()
            setStroke(dp(1), 0xFF3A5870.toInt())
        }
        setOnClickListener { action() }
    }

    private fun section(value: String) = TextView(this).apply {
        text = value; textSize = 11f; setTextColor(0xFF68CCFF.toInt())
        typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(0, dp(2), 0, dp(9))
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
