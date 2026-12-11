package com.astra.lirarife

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File

class GalleryActivity : ComponentActivity() {
    private var albumFilter: String? = null
    private var selectedForExport: File? = null
    private lateinit var content: LinearLayout
    private lateinit var count: TextView
    private var albumMode = false
    private var selectionMode = false
    private val selectedFiles = linkedSetOf<String>()

    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val file = selectedForExport ?: return@registerForActivityResult
        if (uri != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Toast.makeText(this, "Не удалось сохранить: " + t.message, Toast.LENGTH_LONG).show()
            }
        }
        selectedForExport = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        setContentView(buildScreen())
        render()
    }

    override fun onResume() { super.onResume(); if (::content.isInitialized) render() }

    private fun buildScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(14), dp(14), dp(14), dp(10))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(button("‹", 0xFF18343B.toInt(), WHITE).apply {
            textSize = 28f
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(46)))
        val titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        titleBox.addView(label("LIRA RIFE", 19f, WHITE, true))
        titleBox.addView(label("ТВОЯ БИБЛИОТЕКА КАДРОВ", 9f, MUTED, true))
        top.addView(titleBox, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(button("Выбрать", 0xFF18343B.toInt(), MINT).apply { setOnClickListener { selectionMode = !selectionMode; selectedFiles.clear(); render() } }, LinearLayout.LayoutParams(-2, dp(42)))
        root.addView(top)

        val tabs = LinearLayout(this).apply {
            background = rounded(0xFF14262F.toInt(), 16)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        tabs.addView(button("Фото", 0xFF24464B.toInt(), MINT).apply {
            setOnClickListener { albumMode = false; albumFilter = null; render() }
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        tabs.addView(button("Альбомы", 0xFF14262F.toInt(), MUTED).apply {
            setOnClickListener { albumMode = true; albumFilter = null; render() }
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(button("Удалить выбранное", 0xFF4B2930.toInt(), 0xFFFFA8AE.toInt()).apply { setOnClickListener { confirmDeleteSelected() } }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions.addView(button("Очистить галерею", 0xFF4B2930.toInt(), 0xFFFFA8AE.toInt()).apply { setOnClickListener { confirmClearAll() } }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(8) })
        root.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        count = label("", 12f, MUTED, false).apply { setPadding(dp(4), dp(17), 0, dp(9)) }
        root.addView(count)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    private fun render() {
        content.removeAllViews()
        val all = GalleryStore.allItems(this)
        if (albumMode && albumFilter == null) {
            val folders = all.groupBy { it.parentFile?.name ?: "Без альбома" }
            count.text = "АЛЬБОМЫ  ·  " + folders.size
            folders.entries.sortedByDescending { e -> e.value.maxOfOrNull { it.lastModified() } ?: 0L }.forEach { entry ->
                val files = entry.value
                val cover = files.firstOrNull { it.extension.lowercase() != "mp4" } ?: files.first()
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(CARD, 16)
                    setPadding(dp(10), dp(10), dp(12), dp(10))
                    setOnClickListener { albumFilter = entry.key; render() }
                }
                row.addView(thumbnail(cover, dp(82)), LinearLayout.LayoutParams(dp(82), dp(82)))
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
                info.addView(label(entry.key, 14f, WHITE, true))
                info.addView(label(files.size.toString() + " файлов", 11f, MUTED, false))
                row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(label("›", 26f, MINT, true))
                content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            }
            if (folders.isEmpty()) emptyState()
        } else {
            val files = if (albumFilter == null) all else all.filter { it.parentFile?.name == albumFilter }
            count.text = (if (albumFilter == null) "ВСЕ РЕЗУЛЬТАТЫ  ·  " else "‹  " + albumFilter + "  ·  ") + files.size
            count.setOnClickListener { if (albumFilter != null) { albumFilter = null; render() } }
            files.chunked(3).forEach { group ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                group.forEach { file ->
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(2), dp(2), dp(2), dp(2))
                        setOnClickListener { if (selectionMode) { if (selectedFiles.contains(file.absolutePath)) selectedFiles.remove(file.absolutePath) else selectedFiles.add(file.absolutePath); render() } else openItem(file) }
                    }
                    val thumb = thumbnail(file, dp(112)); if (selectedFiles.contains(file.absolutePath)) thumb.alpha = 0.45f
                    cell.addView(thumb, LinearLayout.LayoutParams(-1, dp(112)))
                    cell.addView(label(if (file.extension.lowercase() == "mp4") "▶  ВИДЕО" else file.nameWithoutExtension, 9f, MUTED, false).apply {
                        maxLines = 1; setPadding(dp(3), dp(4), dp(2), dp(5))
                    })
                    row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
                }
                repeat(3 - group.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
                content.addView(row)
            }
            if (files.isEmpty()) emptyState()
        }
    }

    private fun confirmDeleteSelected() {
        val files = selectedFiles.map { File(it) }.filter { it.exists() }
        if (files.isEmpty()) { Toast.makeText(this, "Сначала выбери кадры", Toast.LENGTH_SHORT).show(); return }
        android.app.AlertDialog.Builder(this).setTitle("Удалить выбранное?")
            .setMessage("Будет удалено файлов: " + files.size)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ ->
                val failed = files.count { !it.delete() }
                selectedFiles.clear(); selectionMode = false; render()
                Toast.makeText(this, "Удалено: " + (files.size - failed), Toast.LENGTH_LONG).show()
            }.show()
    }
    private fun confirmClearAll() {
        val rootDir = GalleryStore.root(this)
        val files = GalleryStore.allItems(this)
        if (files.isEmpty()) { Toast.makeText(this, "Галерея уже пуста", Toast.LENGTH_SHORT).show(); return }
        android.app.AlertDialog.Builder(this).setTitle("Очистить всю галерею?")
            .setMessage("Удалить все кадры и видео LIRA RIFE? Исходные фото телефона не затрагиваются.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Очистить") { _, _ ->
                files.forEach { it.delete() }
                rootDir.walkBottomUp().filter { it.isDirectory && it != rootDir }.forEach { it.delete() }
                selectedFiles.clear(); selectionMode = false; albumFilter = null; render()
                Toast.makeText(this, "Галерея очищена", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun emptyState() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(24), dp(70), dp(24), dp(70))
        }
        box.addView(label("▧", 48f, MINT, true).apply { gravity = Gravity.CENTER })
        box.addView(label("Здесь появятся твои кадры", 16f, WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(7))
        })
        box.addView(label("После генерации LIRA сохранит каждый кадр сюда по порядку.", 12f, MUTED, false).apply {
            gravity = Gravity.CENTER
        })
        content.addView(box)
    }

    private fun thumbnail(file: File, size: Int): ImageView = ImageView(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, size)
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = rounded(0xFF20343B.toInt(), 8)
        if (file.extension.lowercase() == "mp4") {
            setImageResource(android.R.drawable.ic_media_play)
            setColorFilter(MINT)
        } else {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            setImageBitmap(BitmapFactory.decodeFile(file.absolutePath, opts))
        }
    }

    private fun openItem(file: File) {
        if (file.extension.lowercase() == "mp4") {
            Toast.makeText(this, "Видео сохранено в альбоме LIRA RIFE", Toast.LENGTH_SHORT).show()
            return
        }
        val dialog = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
        }
        page.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(20))
            setBackgroundColor(0xFF101B20.toInt())
        }
        actions.addView(button("Скачать кадр", 0xFF24464B.toInt(), MINT).apply {
            setOnClickListener { selectedForExport = file; exportFile.launch(file.name) }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(button("Закрыть", 0xFF26343A.toInt(), WHITE).apply {
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(8) })
        page.addView(actions)
        dialog.setContentView(page)
        dialog.show()
    }

    private fun button(text: String, bg: Int, fg: Int) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 12f
        typeface = Typeface.DEFAULT_BOLD; setTextColor(fg); background = rounded(bg, 13)
    }
    private fun label(text: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val BG = 0xFF091118.toInt()
        private const val CARD = 0xFF14262F.toInt()
        private const val WHITE = Color.WHITE
        private const val MUTED = 0xFF9FB3BA.toInt()
        private const val MINT = 0xFF7CFFE3.toInt()
    }
}
