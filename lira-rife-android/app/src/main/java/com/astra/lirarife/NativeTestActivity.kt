package com.astra.lirarife

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class NativeTestActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var paramState: TextView
    private lateinit var binState: TextView
    private lateinit var startState: TextView
    private lateinit var endState: TextView
    private lateinit var runButton: Button
    private lateinit var resultPreview: ImageView

    private var paramReady = false
    private var binReady = false
    private var startUri: Uri? = null
    private var endUri: Uri? = null
    private val modelDir by lazy { File(filesDir, "rife-v4.6").apply { mkdirs() } }

    private val pickParam = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) copyModel(uri, "flownet.param", paramState) { paramReady = it }
    }
    private val pickBin = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) copyModel(uri, "flownet.bin", binState) { binReady = it }
    }
    private val pickStart = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { startUri = uri; startState.text = "START: изображение выбрано"; refresh() }
    }
    private val pickEnd = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { endUri = uri; endState.text = "END: изображение выбрано"; refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 17, 24)
        window.navigationBarColor = Color.rgb(9, 17, 24)
        setContentView(buildScreen())
        status.text = NativeRife.backendInfo() + "\nВыбери два файла модели RIFE v4.6 и два изображения."
        refresh()
    }

    private fun buildScreen(): ScrollView {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(28))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF091118.toInt(), 0xFF10242D.toInt(), 0xFF091118.toInt()))
        }
        page.addView(label("NATIVE RIFE TEST", 22f, MINT, true))
        page.addView(label("Проверка настоящей интерполяции на GPU телефона. Основной Termux-генератор не затрагивается.", 14f, MUTED, false), top(8))
        page.addView(label("01 · МОДЕЛЬ RIFE v4.6", 13f, WHITE, true), top(24))
        val paramButton = button("ВЫБРАТЬ flownet.param") { pickParam.launch(arrayOf("*/*")) }
        page.addView(paramButton, top(10))
        paramState = label("PARAM: не выбран", 12f, MUTED, false)
        page.addView(paramState, top(5))
        val binButton = button("ВЫБРАТЬ flownet.bin") { pickBin.launch(arrayOf("*/*")) }
        page.addView(binButton, top(12))
        binState = label("BIN: не выбран", 12f, MUTED, false)
        page.addView(binState, top(5))

        page.addView(label("02 · ДВА КЛЮЧЕВЫХ КАДРА", 13f, WHITE, true), top(25))
        page.addView(button("ВЫБРАТЬ START") { pickStart.launch("image/*") }, top(10))
        startState = label("START: не выбран", 12f, MUTED, false)
        page.addView(startState, top(5))
        page.addView(button("ВЫБРАТЬ END") { pickEnd.launch("image/*") }, top(12))
        endState = label("END: не выбран", 12f, MUTED, false)
        page.addView(endState, top(5))

        runButton = button("ЗАПУСТИТЬ NATIVE MIDPOINT") { runNativeTest() }
        page.addView(runButton, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(24) })
        status = label("Ожидание файлов модели и изображений.", 13f, MUTED, false).apply {
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(15), dp(5), dp(12))
        }
        page.addView(status)
        page.addView(label("РЕЗУЛЬТАТ · КАДР НА 0.5", 13f, MINT, true), top(12))
        resultPreview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = rounded(0xFF14262F.toInt(), 16)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        page.addView(resultPreview, LinearLayout.LayoutParams(-1, dp(390)).apply { topMargin = dp(10) })
        page.addView(button("НАЗАД") { finish() }, top(20))
        return ScrollView(this).apply { isFillViewport = true; addView(page) }
    }

    private fun copyModel(uri: Uri, name: String, view: TextView, done: (Boolean) -> Unit) {
        view.text = "$name: копирование…"
        worker.execute {
            try {
                val target = File(modelDir, name)
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Не удалось открыть выбранный файл" }
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
                check(target.isFile && target.length() > 0L) { "Файл пустой" }
                runOnUiThread {
                    done(true)
                    view.text = "$name: готов · ${target.length() / 1024} KB"
                    refresh()
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    done(false)
                    view.text = "$name: ошибка · ${t.message}"
                    refresh()
                }
            }
        }
    }

    private fun runNativeTest() {
        val s = startUri
        val e = endUri
        if (!paramReady || !binReady || s == null || e == null) {
            status.text = "Сначала выбери оба файла модели и оба изображения."
            return
        }
        runButton.isEnabled = false
        status.text = "Подготовка изображений 360×640…"
        resultPreview.setImageDrawable(null)
        worker.execute {
            try {
                val start = decodePortrait(s)
                val end = decodePortrait(e)
                val output = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
                runOnUiThread { status.text = "RIFE выполняет интерполяцию на Adreno… Это может занять время." }
                val started = System.currentTimeMillis()
                val code = NativeRife.interpolateMidpoint(start, end, output, modelDir.absolutePath)
                val elapsed = System.currentTimeMillis() - started
                runOnUiThread {
                    runButton.isEnabled = true
                    if (code == 0) {
                        resultPreview.setImageBitmap(output)
                        status.text = "УСПЕХ: нативный RIFE рассчитал кадр t=0.5 за ${elapsed} мс."
                    } else {
                        status.text = "Нативный тест завершился с кодом $code. ${errorText(code)}"
                    }
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    runButton.isEnabled = true
                    status.text = "Ошибка подготовки/запуска: ${t.javaClass.simpleName}: ${t.message}"
                }
            }
        }
    }

    private fun decodePortrait(uri: Uri): Bitmap {
        val source = contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть изображение" }
            BitmapFactory.decodeStream(input) ?: error("Android не смог декодировать изображение")
        }
        val targetRatio = 360f / 640f
        val sourceRatio = source.width.toFloat() / source.height.toFloat()
        val cropWidth: Int
        val cropHeight: Int
        if (sourceRatio > targetRatio) {
            cropHeight = source.height
            cropWidth = (cropHeight * targetRatio).toInt()
        } else {
            cropWidth = source.width
            cropHeight = (cropWidth / targetRatio).toInt()
        }
        val left = ((source.width - cropWidth) / 2).coerceAtLeast(0)
        val top = ((source.height - cropHeight) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
        val scaled = Bitmap.createScaledBitmap(cropped, 360, 640, true)
        if (source !== cropped && source !== scaled) source.recycle()
        if (cropped !== scaled) cropped.recycle()
        return scaled.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun errorText(code: Int): String = when (code) {
        -100 -> "Не переданы входные данные."
        -101 -> "Не удалось преобразовать изображения в RGB."
        -102 -> "Размеры START и END различаются."
        -103 -> "Неверный формат или размер выходного Bitmap."
        -104 -> "Не удалось прочитать путь модели."
        -105 -> "Vulkan/ncnn не обнаружил доступный GPU."
        -106 -> "Не удалось завершить загрузку/обработку модели."
        -107 -> "RIFE сообщил об ошибке загрузки модели."
        -108 -> "Не удалось записать выходной кадр в Bitmap."
        -109 -> "Нативная библиотека не загружена."
        -110 -> "Не найдены flownet.param и/или flownet.bin в папке модели."
        else -> "Проверь файлы модели и журнал Android."
    }

    private fun refresh() {
        val ready = paramReady && binReady && startUri != null && endUri != null
        runButton.isEnabled = ready
        runButton.alpha = if (ready) 1f else 0.55f
    }

    private fun button(title: String, action: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 13f
        setTextColor(MINT)
        background = rounded(0xFF1D4146.toInt(), 13)
        setOnClickListener { action() }
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun top(value: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(value) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val WHITE = Color.WHITE
        private const val MUTED = 0xFF9FB3BA.toInt()
        private const val MINT = 0xFF7CFFE3.toInt()
    }
}
