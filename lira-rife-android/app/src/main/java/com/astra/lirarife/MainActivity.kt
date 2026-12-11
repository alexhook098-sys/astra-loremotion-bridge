package com.astra.lirarife

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {
    private var startUri: Uri? = null
    private var endUri: Uri? = null
    private lateinit var status: TextView
    private lateinit var startLabel: TextView
    private lateinit var endLabel: TextView
    private val pickStart = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { startUri = uri; startLabel.text = "START: выбрано"; updateReady() }
    }
    private val pickEnd = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { endUri = uri; endLabel.text = "END: выбрано"; updateReady() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(22))
            setBackgroundColor(0xFF101820.toInt())
        }
        fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(text("LIRA RIFE", 28f, 0xFF65E6D2.toInt(), true))
        root.addView(text("Два ключевых кадра → плавное видео", 15f, 0xFFCFD8DC.toInt()))
        startLabel = text("START: не выбран", 16f, -1, true); root.addView(startLabel)
        root.addView(Button(this).apply { text = "Выбрать START"; setOnClickListener { pickStart.launch("image/*") } })
        endLabel = text("END: не выбран", 16f, -1, true); root.addView(endLabel)
        root.addView(Button(this).apply { text = "Выбрать END"; setOnClickListener { pickEnd.launch("image/*") } })
        root.addView(text("Режим: Balanced · 360 px · 24 FPS · 20 промежуточных кадров", 13f, 0xFFB0BEC5.toInt()))
        root.addView(Button(this).apply {
            text = "СОЗДАТЬ ВИДЕО"
            setOnClickListener { startGeneration() }
        })
        status = text("Сначала выбери START и END. Для обработки используется установленный Termux и проверенный RIFE v4.6.", 14f, 0xFFCFD8DC.toInt())
        root.addView(status)
        root.addView(text("Первый прототип. ASTRA не затрагивается.", 12f, 0xFF78909C.toInt()))
        setContentView(root)
        checkPermissions()
    }

    private fun updateReady() {
        if (startUri != null && endUri != null) status.text = "Оба кадра выбраны. Можно запускать обработку."
    }

    private fun checkPermissions() {
        if (Build.VERSION.SDK_INT <= 32 && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 41)
        }
    }

    private fun startGeneration() {
        val s = startUri ?: run { toast("Выбери START"); return }
        val e = endUri ?: run { toast("Выбери END"); return }
        try {
            val base = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LiraRife")
            val input = File(base, "input").apply { mkdirs() }
            val output = File(base, "output_balanced_20")
            copyUri(s, File(input, "start.png"))
            copyUri(e, File(input, "target.png"))
            val script = "cd ~/lira-rife-generator && RIFE_BIN=\"\$HOME/rife-v4.6-adreno-no-precision/rife-v4.6/rife-ncnn-vulkan\" RIFE_MODEL=\"\$HOME/rife-v4.6-adreno-no-precision/rife-v4.6/model\" GPU_ID=0 ./generate.sh \"${input.absolutePath}/start.png\" \"${input.absolutePath}/target.png\" \"${output.absolutePath}\" 20 balanced && ./make_video.sh \"${output.absolutePath}\" \"${base.absolutePath}/lira_output.mp4\" 24"
            val intent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                putExtra(" com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            }
            startService(intent)
            status.text = "Команда отправлена в Termux. Результат появится в Download/LiraRife/lira_output.mp4."
            toast("Обработка запущена в Termux")
        } catch (t: Throwable) {
            status.text = "Ошибка запуска: ${t.message}"
            toast("Не удалось запустить обработку")
        }
    }

    private fun copyUri(uri: Uri, destination: File) {
        contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть выбранное изображение" }
            FileOutputStream(destination).use { output -> input.copyTo(output) }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
