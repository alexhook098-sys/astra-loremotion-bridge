package com.astra.publicapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/**
 * Isolated, opt-in RealSR JNI/Vulkan diagnostic.
 * Uses only model weights selected by the user; no model is downloaded or bundled.
 */
class RealSrDiagnosticActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var output: TextView
    private lateinit var runX2Button: Button
    private lateinit var runX4Button: Button
    private var packageRoot: File? = null
    private val pickArchive = 7301

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 32, 36, 24)
            setBackgroundColor(0xFF090B13.toInt())
        }
        val title = TextView(this).apply {
            text = "RealSR · аппаратный тест"
            textSize = 22f
            setTextColor(0xFFF5F6FF.toInt())
        }
        val description = TextView(this).apply {
            text = "Выбери ZIP с моделями RealSR. ASTRA распакует его в приватную папку и запустит короткую проверку JNI + NCNN + Vulkan на GPU. Исходные фотографии не используются и не изменяются."
            textSize = 14f
            setTextColor(0xFF9BA3BB.toInt())
            setPadding(0, 18, 0, 18)
        }
        val pickButton = Button(this).apply {
            text = "Выбрать ZIP с моделями"
            setOnClickListener { openArchivePicker() }
        }
        runX2Button = Button(this).apply {
            text = "Проверить RealSR x2"
            isEnabled = false
            setOnClickListener { runNativeProbe(2) }
        }
        runX4Button = Button(this).apply {
            text = "Проверить RealSR x4"
            isEnabled = false
            setOnClickListener { runNativeProbe(4) }
        }
        output = TextView(this).apply {
            text = "Ожидаю архив с моделями."
            textSize = 12f
            setTextColor(0xFFB9C5DD.toInt())
            setTextIsSelectable(true)
            setPadding(0, 18, 0, 18)
        }
        val scroll = ScrollView(this).apply { addView(output) }
        root.addView(title)
        root.addView(description)
        root.addView(pickButton)
        root.addView(runX2Button)
        root.addView(runX4Button)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun openArchivePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, pickArchive)
    }

    @Deprecated("Deprecated Android callback retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickArchive || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        output.text = "Копирую и проверяю архив в приватном каталоге ASTRA…"
        setTestButtonsEnabled(false)
        executor.execute {
            try {
                val base = File(filesDir, "realsr-diagnostic").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val archive = File(cacheDir, "realsr-diagnostic.zip")
                val source = requireNotNull(contentResolver.openInputStream(uri)) { "Не удалось открыть выбранный архив." }
                source.use { input -> archive.outputStream().use { out -> input.copyTo(out) } }
                require(archive.length() in 1..(80L * 1024L * 1024L)) {
                    "Неожиданный размер ZIP: ${archive.length()} байт."
                }
                var total = 0L
                ZipInputStream(archive.inputStream().buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name.replace('\\\\', '/')
                        require(!name.startsWith("/") && name.split('/').none { it == ".." }) {
                            "Небезопасный путь в ZIP: $name"
                        }
                        if (!entry.isDirectory) {
                            val target = File(base, name)
                            require(target.canonicalPath.startsWith(base.canonicalPath + File.separator)) {
                                "Путь выходит за каталог диагностики."
                            }
                            target.parentFile?.mkdirs()
                            target.outputStream().use { out ->
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    total += n
                                    require(total <= 120L * 1024L * 1024L) { "Распакованный архив превышает лимит 120 МБ." }
                                    out.write(buffer, 0, n)
                                }
                            }
                        }
                        zip.closeEntry()
                    }
                }
                val packageDir = File(base, "astra_esrgan_package")
                val x2 = File(packageDir, "models/models-Real-x2/x2.param")
                val x2bin = File(packageDir, "models/models-Real-x2/x2.bin")
                val x4 = File(packageDir, "models/models-Real-x4/x4.param")
                val x4bin = File(packageDir, "models/models-Real-x4/x4.bin")
                val missing = listOf(x2, x2bin, x4, x4bin).filterNot { it.isFile && it.canRead() && it.length() > 0L }
                require(missing.isEmpty()) { "В архиве отсутствуют или недоступны модели: ${missing.joinToString { it.relativeTo(base).path }}" }
                archive.delete()
                packageRoot = packageDir
                runOnUiThread {
                    output.text = "Модели x2/x4 найдены и доступны для чтения.\n" +
                        "Размер распакованных данных: $total байт.\n" +
                        "Готово к аппаратному тесту JNI + Vulkan."
                    setTestButtonsEnabled(true)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    output.text = "Ошибка подготовки моделей:\n${e.javaClass.simpleName}: ${e.message}"
                    setTestButtonsEnabled(false)
                }
            }
        }
    }

    private fun setTestButtonsEnabled(enabled: Boolean) {
        runX2Button.isEnabled = enabled
        runX4Button.isEnabled = enabled
    }

    private fun runNativeProbe(scale: Int) {
        val dir = packageRoot ?: return
        val modelDir = File(dir, "models/models-Real-x$scale")
        val param = File(modelDir, "x$scale.param")
        val weights = File(modelDir, "x$scale.bin")
        setTestButtonsEnabled(false)
        output.text = "Запускаю RealSR x$scale на Vulkan GPU…\nПервый запуск может занять немного времени."
        executor.execute {
            val result = RealSrDiagnostics.run(this, param, weights, scale, 96, false)
            val report = buildString {
                append(if (result.success) "УСПЕХ: JNI + NCNN + Vulkan inference завершились.\n" else "ОШИБКА аппаратного теста.\n")
                append("GPU count: ${result.gpuCount}\n")
                append("Вход: ${result.inputWidth}×${result.inputHeight}\n")
                append("Выход: ${result.outputWidth}×${result.outputHeight}\n")
                append("Сообщение: ${result.message}\n")
                result.outputFile?.let { append("Файл результата: $it\n") }
                append("\nЭто тестовый градиент, а не фотография. Исходные медиа ASTRA не затрагиваются.")
            }
            runOnUiThread {
                output.text = report
                setTestButtonsEnabled(true)
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
