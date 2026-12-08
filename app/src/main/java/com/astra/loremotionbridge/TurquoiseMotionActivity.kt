package com.astra.loremotionbridge

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Standalone turquoise Motion generator shell.
 * It reuses the existing ASTRA contact-sheet splitter and FFmpeg motion engine.
 * The three existing ASTRA motion engines are reused without changing their processing logic.
 * Prompt-to-generation semantics can be connected in the next design step.
 */
class TurquoiseMotionActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var promptInput: EditText
    private lateinit var status: TextView
    private lateinit var generateButton: Button
    private var selectedReference: Uri? = null
    private var selectedPreset = 0

    private val presets = listOf(
        "One Click Motion · стандартный",
        "Cinematic Motion · 2,3 секунды · 5×4",
        "Cinematic Motion 1.5 · 1,5 секунды · 6×2",
        "Flow Flipbook · 2,3 секунды · 5×4 · 20 кадров"
    )

    private val bg = Color.rgb(4, 9, 17)
    private val panel = Color.rgb(10, 22, 34)
    private val cyan = Color.rgb(75, 225, 235)
    private val cyanBright = Color.rgb(116, 247, 244)
    private val white = Color.rgb(230, 247, 250)
    private val muted = Color.rgb(130, 165, 177)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = this
        buildScreen()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(26))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "✦  ASTRA / MOTION LAB"
            setTextColor(cyan)
            textSize = 12f
            letterSpacing = .16f
            typeface = Typeface.DEFAULT_BOLD
        }, match())

        root.addView(TextView(this).apply {
            text = "ONE CLICK\nMOTION"
            setTextColor(white)
            textSize = 32f
            setLineSpacing(0f, .96f)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = .015f
        }, match().apply { topMargin = dp(14) })

        root.addView(TextView(this).apply {
            text = "ПРЕВРАТИ РЕФЕРЕНС В ДВИЖЕНИЕ"
            setTextColor(muted)
            textSize = 11f
            letterSpacing = .10f
        }, match().apply { topMargin = dp(8); bottomMargin = dp(24) })

        val promptCard = card()
        promptCard.addView(sectionTitle("01  /  PROMPT"))
        promptInput = EditText(this).apply {
            hint = "Опиши движение, атмосферу и камеру…"
            setHintTextColor(Color.rgb(91, 125, 139))
            setTextColor(white)
            textSize = 15f
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            maxLines = 5
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = rounded(Color.rgb(7, 17, 28), cyan, 14)
        }
        promptCard.addView(promptInput, match().apply { topMargin = dp(12) })
        promptCard.addView(TextView(this).apply {
            text = "Поле промпта подготовлено. Сейчас выбранный режим обрабатывает контактный лист локальным движком ASTRA."
            setTextColor(muted)
            textSize = 11f
        }, match().apply { topMargin = dp(8) })
        root.addView(promptCard, match().apply { bottomMargin = dp(16) })

        val presetCard = card()
        presetCard.addView(sectionTitle("02  /  MOTION PRESET"))
        presets.forEachIndexed { index, name ->
            val item = TextView(this).apply {
                text = (if (selectedPreset == index) "✦  " else "◇  ") + name
                textSize = 14f
                setTextColor(if (selectedPreset == index) cyanBright else white)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(15), dp(17), dp(12), dp(17))
                background = rounded(
                    if (selectedPreset == index) Color.rgb(15, 49, 61) else Color.rgb(13, 28, 43),
                    if (selectedPreset == index) cyan else Color.rgb(70, 105, 125), 16
                )
                setOnClickListener {
                    selectedPreset = index
                    refreshPresetCards(presetCard)
                }
            }
            item.tag = "preset_$index"
            presetCard.addView(item, match().apply { topMargin = dp(10) })
        }
        root.addView(presetCard, match().apply { bottomMargin = dp(16) })

        val sourceCard = card()
        sourceCard.addView(sectionTitle("03  /  GOOGLE FLOW"))
        sourceCard.addView(TextView(this).apply {
            text = "ASTRA сама добавит скрытую инструкцию для контактного листа, откроет Google Flow и отправит запрос. При первом запуске можно будет войти в Google; после авторизации Flow будет запускаться в фоне."
            setTextColor(muted)
            textSize = 12f
            setLineSpacing(dp(3).toFloat(), 1f)
        }, match().apply { topMargin = dp(12) })
        root.addView(sourceCard, match().apply { bottomMargin = dp(16) })

        status = TextView(this).apply {
            text = "СИСТЕМА ГОТОВА  ·  ОЖИДАЕТ РЕФЕРЕНС"
            setTextColor(muted)
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(12))
        }
        root.addView(status, match())

        generateButton = actionButton("✦   ЗАПУСТИТЬ ГЕНЕРАЦИЮ", true)
        generateButton.setOnClickListener { startGeneration() }
        root.addView(generateButton, match().apply { topMargin = dp(8) })

        root.addView(TextView(this).apply {
            text = "ASTRA MOTION ENGINE  /  EXPERIMENTAL"
            setTextColor(Color.rgb(67, 104, 119))
            textSize = 10f
            gravity = Gravity.CENTER
            letterSpacing = .08f
        }, match().apply { topMargin = dp(22) })
    }

    private fun refreshPresetCards(container: LinearLayout) {
        for (i in presets.indices) {
            val item = container.findViewWithTag<TextView>("preset_$i") ?: continue
            item.text = (if (selectedPreset == i) "✦  " else "◇  ") + presets[i]
            item.setTextColor(if (selectedPreset == i) cyanBright else white)
            item.background = rounded(
                if (selectedPreset == i) Color.rgb(15, 49, 61) else Color.rgb(13, 28, 43),
                if (selectedPreset == i) cyan else Color.rgb(70, 105, 125), 16
            )
        }
    }

    private fun pickReference() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_IMAGE)
    }

    @Deprecated("Legacy activity result retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMAGE && resultCode == RESULT_OK) {
            selectedReference = data?.data
            status.text = if (selectedReference != null) "РЕФЕРЕНС ВЫБРАН  ·  ГОТОВ К ОБРАБОТКЕ" else "РЕФЕРЕНС НЕ ВЫБРАН"
            status.setTextColor(if (selectedReference != null) cyanBright else muted)
        }
    }

    private fun buildFlowPrompt(userPrompt: String): String {
        val gridInstruction = when (selectedPreset) {
            2 -> """
                Create one clean storyboard contact sheet with exactly 6 columns and 2 rows (12 frames total).
                Every cell is a distinct vertical portrait frame. Read the sequence strictly left to right,
                top row first, then bottom row. Show continuous motion with consistent character identity,
                clothing, environment, lighting and camera geography across adjacent frames.
                No gutters, grid lines, borders, cell numbers, captions, labels, logos or text.
                Keep every frame fully inside its own cell. The entire image must be one evenly aligned contact sheet.
            """.trimIndent()
            3 -> """
                Create one clean cinematic flipbook reference contact sheet for Google Flow.
                Use exactly 5 columns and 4 rows: 20 frames total.
                Every frame must be a separate vertical portrait composition.
                Preserve the same character identity, face, costume, proportions, location and lighting.
                Show one continuous, physically coherent action progressing frame by frame.
                Sequence strictly from left to right, top row first, then continue row by row.
                Include deliberate camera movement and cinematic 3D depth.
                No grid lines, gutters, borders, frames, numbers, captions, labels, logos or text.
                Keep all 20 vertical frames evenly aligned and fully visible in one contact sheet.
            """.trimIndent()
            else -> """
                Create one clean storyboard contact sheet with exactly 5 columns and 4 rows (20 frames total).
                Every cell is a distinct vertical portrait frame. Read the sequence strictly left to right,
                top row first, then continue on the next row. Show continuous motion with consistent character
                identity, clothing, environment, lighting and camera geography across adjacent frames.
                No gutters, grid lines, borders, cell numbers, captions, labels, logos or text.
                Keep every frame fully inside its own cell. The entire image must be one evenly aligned contact sheet.
            """.trimIndent()
        }
        return "STORYBOARD CONTACT SHEET INSTRUCTIONS:\n$gridInstruction\n\nSCENE AND MOTION PROMPT:\n${userPrompt.trim()}"
    }

    private fun startGeneration() {
        val userPrompt = promptInput.text?.toString()?.trim().orEmpty()
        if (userPrompt.isEmpty()) {
            status.text = "СНАЧАЛА ВВЕДИ ТВОРЧЕСКИЙ ПРОМПТ"
            status.setTextColor(Color.rgb(255, 190, 120))
            promptInput.requestFocus()
            return
        }

        generateButton.isEnabled = false
        generateButton.alpha = .55f
        status.text = "ПОДГОТАВЛИВАЮ КОНТАКТНЫЙ ЛИСТ ДЛЯ GOOGLE FLOW…"
        status.setTextColor(cyanBright)

        val prompt = buildFlowPrompt(userPrompt)
        val result = FlowWebViewController.startImageGeneration(this, prompt, true)
        if (result.contains("\"ok\":true")) {
            status.text = "GOOGLE FLOW ЗАПУЩЕН  ·  ОЖИДАЮ ГЕНЕРАЦИЮ ИЗОБРАЖЕНИЯ"
            status.setTextColor(cyanBright)
            generateButton.isEnabled = true
            generateButton.alpha = 1f
        } else {
            status.text = "НЕ УДАЛОСЬ ЗАПУСТИТЬ FLOW  ·  $result"
            status.setTextColor(Color.rgb(255, 150, 150))
            generateButton.isEnabled = true
            generateButton.alpha = 1f
        }
    }

    private fun processFlowImage(uri: Uri) {
        generateButton.isEnabled = false
        generateButton.alpha = .55f
        status.text = "КОНТАКТНЫЙ ЛИСТ ПОЛУЧЕН  ·  СОБИРАЮ FLIPBOOK…"
        status.setTextColor(cyanBright)
        val preset = selectedPreset
        worker.execute {
            try {
                val video = when (preset) {
                    1, 3 -> AstraCinematicMotionEngine.createVideo(this, uri)
                    2 -> AstraCinematicMotion15Engine.createVideo(this, uri)
                    else -> AstraMotionEngine.createVideo(this, uri)
                }
                ChatActivity.onFlowVideoReady(this, video)
                runOnUiThread {
                    status.text = "ГОТОВО  ·  FLIPBOOK ОТПРАВЛЕН В ЧАТ ASTRA"
                    status.setTextColor(cyanBright)
                    generateButton.isEnabled = true
                    generateButton.alpha = 1f
                    status.setOnClickListener {
                        val view = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(video, "video/mp4")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(view)
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    status.text = "ОШИБКА СБОРКИ: ${error.message ?: error.javaClass.simpleName}"
                    status.setTextColor(Color.rgb(255, 150, 150))
                    generateButton.isEnabled = true
                    generateButton.alpha = 1f
                }
            }
        }
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(17), dp(16), dp(17))
        background = rounded(panel, Color.rgb(44, 117, 139), 20)
        elevation = dp(3).toFloat()
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        setTextColor(cyan)
        textSize = 11f
        letterSpacing = .12f
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun actionButton(label: String, primary: Boolean) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (primary) Color.rgb(2, 22, 30) else white)
        background = rounded(
            if (primary) Color.rgb(83, 225, 228) else Color.rgb(13, 39, 53),
            if (primary) cyanBright else cyan, 16
        )
        minHeight = dp(54)
        stateListAnimator = null
    }

    private fun rounded(fill: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun match() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_IMAGE = 24061
        @Volatile private var activeInstance: TurquoiseMotionActivity? = null

        @JvmStatic
        fun onFlowImageReady(uriString: String?) {
            val activity = activeInstance ?: return
            if (uriString.isNullOrBlank()) return
            activity.runOnUiThread {
                activity.processFlowImage(Uri.parse(uriString))
            }
        }
    }
}
