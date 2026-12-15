package com.astra.publicapp

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.FrameLayout
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.MediaController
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
    private lateinit var playerFrame: FrameLayout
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
        window.statusBarColor = ink
        window.navigationBarColor = ink
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(22))
            setBackgroundColor(ink)
        }
        page.addView(text("ASTRA  /  CREATIVE LAB", 11, cyan, true))
        page.addView(text("LIRA Motion Studio", 29, white, true).padTop(5))
        page.addView(text("Локальная обработка движения и монтаж видео без облачной генерации.", 14, muted).padTop(4))
        val intro = panel()
        intro.addView(text("01  ·  SOURCE VIDEO", 11, cyan, true))
        intro.addView(text("Твоя сцена — основа нового монтажа.", 14, white, true).padTop(5))
        chooseButton = button("＋   ВЫБРАТЬ ВИДЕО") { pickVideo() }
        intro.addView(chooseButton, match(dp(48), dp(13)))
        playerFrame = FrameLayout(this).apply {
            setBackgroundColor(0xFF05070C.toInt())
        }
        player = VideoView(this).apply {
            setBackgroundColor(0xFF05070C.toInt())
            setOnErrorListener { _, what, extra ->
                runOnUiThread { status.text = "Не удалось открыть предпросмотр видео ($what/$extra). Попробуй другой MP4." }
                true
            }
        }
        val mediaController = MediaController(this).apply { setAnchorView(playerFrame) }
        player.setMediaController(mediaController)
        playerFrame.addView(player, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER
        ))
        intro.addView(playerFrame, match(dp(230), dp(12)))
        page.addView(intro, match(-2, dp(18)))

        addSection(page, "02  ·  CAMERA MOVE", "Задай характер движения камеры.")
        page.addView(choiceRow(listOf("Статика" to "none", "Наезд" to "push", "Отъезд" to "pull"), camera) { camera = it })
        addSection(page, "03  ·  RHYTHM", "Управляй темпом сцены.")
        page.addView(choiceRow(listOf("0.75×" to "0.75", "1×" to "1.0", "1.25×" to "1.25"), speed.toString()) { speed = it.toDouble() })
        addSection(page, "04  ·  COLOR MOOD", "Выбери цветовое настроение.")
        page.addView(choiceRow(listOf("Original" to "normal", "Cinema" to "cinema", "Warm" to "warm", "Cool" to "cool"), color) { color = it })
        addSection(page, "05  ·  FRAME", "Подготовь кадр для нужной площадки.")
        page.addView(choiceRow(listOf("Исходный" to "original", "Вертикаль 9:16" to "9:16"), aspect) { aspect = it })

        val exportPanel = panel()
        exportPanel.addView(text("ГОТОВА СОЗДАТЬ НОВУЮ ВЕРСИЮ?", 12, cyan, true))
        exportPanel.addView(text("Оригинал останется нетронутым. Результат появится в Movies/ASTRA.", 13, muted).padTop(5))
        exportButton = button("СОЗДАТЬ ВЕРСИЮ  →") { export() }.apply { isEnabled = false }
        exportPanel.addView(exportButton, match(dp(52), dp(13)))
        status = text("Выбери ролик, затем настрой движение, темп и цвет.", 12, muted).padTop(10)
        exportPanel.addView(status)
        page.addView(exportPanel, match(-2, dp(18)))
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(ink)
            addView(page)
        })
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15), dp(15), dp(15), dp(15))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(surface); cornerRadius = dp(19).toFloat()
            setStroke(dp(1), 0xFF29364A.toInt())
        }
    }

    private fun addSection(parent: LinearLayout, title: String, subtitle: String) {
        parent.addView(text(title, 11, cyan, true).padTop(18))
        parent.addView(text(subtitle, 13, muted).padTop(3))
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
        player.stopPlayback()
        player.setOnErrorListener { _, what, extra ->
            runOnUiThread {
                status.text = "Ошибка предпросмотра ($what/$extra). Файл выбран, экспорт всё ещё доступен."
            }
            true
        }
        player.setOnPreparedListener { media ->
            media.isLooping = true
            media.setVolume(1f, 1f)
            playerFrame.post {
                val vw = media.videoWidth.coerceAtLeast(1)
                val vh = media.videoHeight.coerceAtLeast(1)
                val scale = minOf(
                    playerFrame.width.toFloat() / vw.toFloat(),
                    playerFrame.height.toFloat() / vh.toFloat()
                )
                val fittedWidth = (vw * scale).toInt().coerceAtLeast(1)
                val fittedHeight = (vh * scale).toInt().coerceAtLeast(1)
                player.layoutParams = FrameLayout.LayoutParams(
                    fittedWidth, fittedHeight, Gravity.CENTER
                )
                player.requestLayout()
                player.seekTo(1)
                player.start()
            }
            status.text = "Предпросмотр запущен. Настрой параметры и создай новую версию."
        }
        player.setVideoURI(uri)
        player.requestFocus()
        exportButton.isEnabled = true
        status.text = "Открываю видео…"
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
                    "cinema" -> filters.add("hue=s=0.88")
                    "warm" -> filters.add("hue=h=8:s=1.05")
                    "cool" -> filters.add("hue=h=-8:s=0.95")
                }
                if (speed != 1.0) filters.add("setpts=${String.format(Locale.US, "%.4f", 1.0 / speed)}*PTS")
                val vf = if (filters.isEmpty()) "null" else filters.joinToString(",")
                val audioFilter = if (speed != 1.0) "-af atempo=${String.format(Locale.US, "%.2f", speed)}" else ""
                val output = File(work, "ASTRA_Motion_Remix.mp4")
                val command = "-y -i \"${input.absolutePath}\" -vf \"$vf\" $audioFilter -c:v mpeg4 -q:v 3 -pix_fmt yuv420p -c:a aac -b:a 128k -movflags +faststart \"${output.absolutePath}\""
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

    private fun choiceRow(
        options: List<Pair<String, String>>,
        initialValue: String,
        select: (String) -> Unit
    ): LinearLayout {
        var selectedValue = initialValue
        val optionViews = mutableListOf<Pair<TextView, String>>()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun refreshSelection() {
            optionViews.forEach { (item, value) ->
                val active = value == selectedValue
                item.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (active) 0xFF214A5B.toInt() else 0xFF222A3B.toInt())
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), if (active) cyan else 0xFF34445B.toInt())
                }
                item.setTextColor(if (active) 0xFFB8F0FF.toInt() else white)
            }
        }

        options.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            pair.forEach { (title, value) ->
                val item = TextView(this).apply {
                    text = title
                    textSize = 12f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 1
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener {
                        selectedValue = value
                        select(value)
                        refreshSelection()
                        status.text = "Выбрано · $title"
                    }
                }
                optionViews.add(item to value)
                row.addView(item, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    marginEnd = dp(5)
                    topMargin = dp(6)
                })
            }
            if (pair.size == 1) {
                row.addView(View(this), LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    marginEnd = dp(5)
                    topMargin = dp(6)
                })
            }
            container.addView(row)
        }
        refreshSelection()
        return container
    }

    private fun button(title: String, action: () -> Unit) = Button(this).apply {
        text = title; textSize = 13f; isAllCaps = false
        setTextColor(0xFF07121B.toInt())
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(cyan, 0xFF7FE7D3.toInt())
        ).apply { cornerRadius = dp(14).toFloat() }
        setOnClickListener { action() }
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
