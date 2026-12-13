package com.astra.publicapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/**
 * Isolated, opt-in diagnostic for the user-provided RealSR Termux package.
 * The archive is extracted only to app-private filesDir; no model/binary is
 * embedded in the APK or repository. This stage runs -h only (no inference).
 */
class RealSrDiagnosticActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var output: TextView
    private lateinit var runButton: Button
    private var runtimeDir: File? = null
    private val pickArchive = 7301

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 32, 36, 24)
            setBackgroundColor(0xFF090B13.toInt())
        }
        val title = TextView(this).apply {
            text = "RealSR · диагностика"
            textSize = 22f
            setTextColor(0xFFF5F6FF.toInt())
        }
        val description = TextView(this).apply {
            text = "Выбери astra_esrgan_package.zip. Архив будет распакован только в приватную папку ASTRA. На этом этапе запускается безопасная справка движка (-h), без обработки изображений."
            textSize = 14f
            setTextColor(0xFF9BA3BB.toInt())
            setPadding(0, 18, 0, 18)
        }
        val pickButton = Button(this).apply {
            text = "Выбрать ZIP-архив"
            setOnClickListener { openArchivePicker() }
        }
        runButton = Button(this).apply {
            text = "Проверить запуск движка"
            isEnabled = false
            setOnClickListener { runHelpProbe() }
        }
        output = TextView(this).apply {
            text = "Ожидаю архив."
            textSize = 12f
            setTextColor(0xFFB9C5DD.toInt())
            setTextIsSelectable(true)
            setPadding(0, 18, 0, 18)
        }
        val scroll = ScrollView(this).apply { addView(output) }
        root.addView(title)
        root.addView(description)
        root.addView(pickButton)
        root.addView(runButton)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun openArchivePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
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
        runButton.isEnabled = false
        executor.execute {
            try {
                val base = File(filesDir, "realsr-diagnostic").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val archive = File(cacheDir, "realsr-diagnostic.zip")
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Не удалось открыть выбранный архив." }
                    archive.outputStream().use { out -> input.copyTo(out) }
                }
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
                val packageRoot = File(base, "astra_esrgan_package")
                val binary = File(packageRoot, "realsr-ncnn")
                val library = File(packageRoot, "libncnn.so")
                val x2 = File(packageRoot, "models/models-Real-x2/x2.param")
                val x2bin = File(packageRoot, "models/models-Real-x2/x2.bin")
                val x4 = File(packageRoot, "models/models-Real-x4/x4.param")
                val x4bin = File(packageRoot, "models/models-Real-x4/x4.bin")
                val missing = listOf(binary, library, x2, x2bin, x4, x4bin).filterNot { it.isFile }
                require(missing.isEmpty()) { "В архиве отсутствуют файлы: ${missing.joinToString { it.relativeTo(base).path }}" }
                val executable = binary.setExecutable(true, true)
                require(executable && binary.canExecute()) { "Не удалось выставить executable для realsr-ncnn." }
                archive.delete()
                runtimeDir = packageRoot
                runOnUiThread {
                    output.text = "Архив распакован в приватный каталог ASTRA.\n" +
                        "Проверены: realsr-ncnn, libncnn.so, модели x2/x4.\n" +
                        "Размер распакованных данных: $total байт.\n" +
                        "Исполняемый флаг: $executable.\n" +
                        "Следующий шаг: проверить запуск -h."
                    runButton.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    output.text = "Ошибка подготовки архива:\n${e.javaClass.simpleName}: ${e.message}"
                    runButton.isEnabled = false
                }
            }
        }
    }

    private fun runHelpProbe() {
        val dir = runtimeDir ?: return
        val binary = File(dir, "realsr-ncnn")
        runButton.isEnabled = false
        output.text = "Запускаю realsr-ncnn -h из app-private каталога…"
        executor.execute {
            val log = StringBuilder()
            try {
                val process = ProcessBuilder(binary.absolutePath, "-h")
                    .directory(dir)
                    .redirectErrorStream(true)
                    .apply {
                        environment()["LD_LIBRARY_PATH"] = dir.absolutePath
                    }
                    .start()
                val reader = Thread {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line -> synchronized(log) { log.append(line).append('\n') } }
                    }
                }
                reader.start()
                val finished = process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) {
                    process.destroy()
                    if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly()
                    throw IllegalStateException("Тайм-аут запуска (20 секунд).")
                }
                reader.join(2000)
                val exit = process.exitValue()
                val pm = packageManager
                val vkLevel = pm.hasSystemFeature("android.hardware.vulkan.level")
                val vkVersion = pm.hasSystemFeature("android.hardware.vulkan.version")
                val report = "Процесс завершён.\nКод выхода: $exit\n" +
                    "Vulkan feature level объявлен Android: $vkLevel\n" +
                    "Vulkan version feature объявлен Android: $vkVersion\n\n" +
                    "Вывод движка:\n" + synchronized(log) { log.toString() } +
                    if (exit == 0) "\nИТОГ: CLI запускается из app-private каталога. Это ещё не тест Vulkan/inference." else
                        "\nИТОГ: CLI стартовал, но вернул ошибку. Нужен разбор вывода."
                runOnUiThread {
                    output.text = report
                    runButton.isEnabled = true
                }
            } catch (e: Exception) {
                val report = "Не удалось запустить CLI из app-private каталога.\n" +
                    "${e.javaClass.name}: ${e.message}\n\n" +
                    synchronized(log) { log.toString() } +
                    "\nЭто диагностический результат; оригиналы и рабочая генерация не затронуты."
                runOnUiThread {
                    output.text = report
                    runButton.isEnabled = true
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
