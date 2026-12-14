package com.astra.publicapp

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.VideoView
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/** Lightweight local video remix: crop, camera motion, speed and color via FFmpeg. */
class MotionRemixActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val pickRequest = 7610
    private var source: Uri? = null
    private var busy = false
    private var camera = "none"
    private var speed = 1.0
    private var color = "normal"
    private var aspect = "original"
    private lateinit var player: VideoView
    private lateinit var status: TextView
    private lateinit var exportButton: Button
    private lateinit var chooseButton: Button

    private val ink = 0xFF090B13.toInt()
    private val surface = 0xFF1B2031.toInt()
    private val white = 0xFFF5F6FF.toInt()
    private val muted = 0xFF9BA3BB.toInt()
    private val cyan = 0xFF68CCFF.toInt()
    private val violet = 0xFFA370FF.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(18))
            setBackgroundColor(ink)
        }
        page.addView(text("ASTRA · MOTION REMIX", 23, white, true))
        page.addView(text("Локальная мастерская видео · монтаж выполняется на телефоне", 13, muted).apply {
            setPadding(0, dp(5), 0, dp(12))
        })
        chooseButton = button("ВЫБРАТЬ ВИДЕО") { pickVideo() }
        page.addView(chooseButton, match(dp(48), dp(8)))
        player = VideoView(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        page.addView(player, match(dp(210), dp(10)))
        page.addView(text("ДВИЖЕНИЕ КАМЕРЫ", 12, cyan, true).padTop(14))
        page.addView(choiceRow(listOf("Без движения" to "none", "Плавный наезд" to "push", "Отъезд" to "pull")) { camera = it })
        page.addView(text("СКОРОСТЬ", 12, cyan, true).padTop(12))
        page.addView(choiceRow(listOf("0.75×" to "0.75", "1×" to "1.0", "1.25×" to "1.25")) { speed = it.toDouble() })
        page.addView(text("ЦВЕТОВОЙ ОБРАЗ", 12, cyan, true).padTop(12))
        page.addView(choiceRow(listOf("Оригинал" to "normal", "Кино" to "cinema", "Тёплый" to "warm", "Холодный" to "cool")) { color = it })
        page.addView(text("ФОРМАТ", 12, cyan, true).padTop(12))
        page.addView(choiceRow(listOf("Оригинал" to "original", "Вертикальный 9:16" to "9:16")) { aspect = it })
        exportButton = button("СОЗДАТЬ ВЕРСИЮ") { export() }.apply { isEnabled = false }
        page.addView(exportButton, match(dp(50), dp(14)))
        status = text("Выбери ролик. Можно комбинировать движение, скорость, цвет и формат.", 13, muted).apply {
            setPadding(0, dp(12), 0, 0); setTextIsSelectable(true)
        }
        page.addView(status)
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(page) })
    }

    private fun pickVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickRequest)
    }

    @Deprecated("Deprecated callback retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickRequest || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        source = uri
        player.setVideoURI(uri)
        player.setOnPreparedListener { it.isLooping = false; player.seekTo(1) }
        exportButton.isEnabled = true
        status.text = "Видео загружено. Выбери эффект и создай новую версию — оригинал останется нетронутым."
    }

    private fun export() {
        val uri = source ?: return
        if (busy) return
        busy = true
        chooseButton.isEnabled = false; exportButton.isEnabled = false
        status.text = "Подготавливаю проект…"
        worker.execute {
            var work: File? = null
            try {
                work = File(cacheDir, "motion-remix-${System.currentTimeMillis()}").apply { mkdirs() }
                val input = File(work, "source.mp4")
                contentResolver.openInputStream(uri).use { src ->
                    requireNotNull(src); input.outputStream().use { dst -> src.copyTo(dst) }
                }
                val retriever = MediaMetadataRetriever()
                val sourceWidth: Int
                val sourceHeight: Int
                val durationMs = try {
                    retriever.setDataSource(input.absolutePath)
                    sourceWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    sourceHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally { retriever.release() }
                require(durationMs > 0L && sourceWidth > 0 && sourceHeight > 0) { "Не удалось определить параметры видео." }
                require(durationMs <= 180_000L) { "Для первого мобильного режима ограничение — 3 минуты." }

                val filters = mutableListOf<String>()
                if (aspect == "9:16") {
                    filters.add("scale=720:1280:force_original_aspect_ratio=increase")
                    filters.add("crop=720:1280")
                }
                val sourceLongSide = maxOf(sourceWidth, sourceHeight).toFloat()
                val motionScale = minOf(1f, 1280f / sourceLongSide)
                val outWidth = if (aspect == "9:16") 720 else ((sourceWidth * motionScale).toInt() / 2 * 2).coerceAtLeast(2)
                val outHeight = if (aspect == "9:16") 1280 else ((sourceHeight * motionScale).toInt() / 2 * 2).coerceAtLeast(2)
                if (camera != "none" && aspect != "9:16") filters.add("scale=${outWidth}:${outHeight}")
                when (camera) {
                    "push" -> filters.add("zoompan=z='min(zoom+0.0008,1.08)':d=1:s=${outWidth}x${outHeight}:fps=30")
                    "pull" -> filters.add("zoompan=z='if(lte(zoom,1.0),1.08,max(1.0,zoom-0.0008))':d=1:s=${outWidth}x${outHeight}:fps=30")
                }
                when (color) {
                    "cinema" -> filters.add("eq=contrast=1.10:saturation=0.88:brightness=-0.02")
                    "warm" -> filters.add("colorbalance=rs=0.06:gs=0.015:bs=-0.04")
                    "cool" -> filters.add("colorbalance=rs=-0.04:gs=0.01:bs=0.06")
                }
                if (speed != 1.0) filters.add("setpts=${String.format(Locale.US, "%.4f", 1.0 / speed)}*PTS")
                val vf = if (filters.isEmpty()) "null" else filters.joinToString(",")
                val audioFilter = if (speed != 1.0) "-af atempo=${String.format(Locale.US, "%.2f", speed)}" else ""
                val output = File(work, "ASTRA_Motion_Remix.mp4")
                val command = "-y -i \"${input.absolutePath}\" -vf \"$vf\" $audioFilter -c:v libx264 -preset ultrafast -crf 20 -pix_fmt yuv420p -c:a aac -b:a 128k -movflags +faststart \"${output.absolutePath}\""
                val session = FFmpegKit.execute(command)
                check(ReturnCode.isSuccess(session.returnCode) && output.isFile && output.length() > 0L) {
                    val detail = (session.failStackTrace ?: session.allLogsAsString).takeLast(700)
                    "Экспорт не завершился. $detail"
                }
                runOnUiThread { status.text = "Экспорт готов. Сохраняю в Movies/ASTRA…" }
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "ASTRA_Motion_Remix_${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ASTRA")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val destination = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Не удалось создать видео в галерее.")
                contentResolver.openOutputStream(destination).use { out ->
                    requireNotNull(out); output.inputStream().use { it.copyTo(out) }
                }
                values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
                contentResolver.update(destination, values, null, null)
                work.deleteRecursively()
                runOnUiThread { status.text = "Готово! Новая версия сохранена в Галерея → Movies/ASTRA. Исходник не изменён." }
            } catch (t: Throwable) {
                runOnUiThread { status.text = "Ошибка Motion Remix: ${t.message}" }
            } finally {
                work?.deleteRecursively()
                busy = false
                runOnUiThread { chooseButton.isEnabled = true; exportButton.isEnabled = source != null }
            }
        }
    }

    private fun choiceRow(options: List<Pair<String, String>>, select: (String) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        options.forEach { (title, value) ->
            val item = TextView(this).apply {
                text = title; textSize = 11f; gravity = Gravity.CENTER
                setTextColor(white); setPadding(dp(9), dp(10), dp(9), dp(10))
                setBackgroundColor(surface)
                setOnClickListener { select(value); status.text = "Выбрано: $title" }
            }
            row.addView(item, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(4); topMargin = dp(4)
            })
        }
        return row
    }

    private fun button(title: String, action: () -> Unit) = Button(this).apply {
        text = title; setOnClickListener { action() }
    }
    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private fun TextView.padTop(value: Int) = apply { setPadding(0, dp(value), 0, 0) }
    private fun match(height: Int, top: Int) = LinearLayout.LayoutParams(-1, height).apply { topMargin = dp(top) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        try { player.stopPlayback() } catch (_: Exception) {}
        worker.shutdownNow()
        super.onDestroy()
    }
}
