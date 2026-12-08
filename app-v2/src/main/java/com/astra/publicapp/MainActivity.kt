package com.astra.publicapp

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val bg = Color.rgb(10, 12, 22)
    private val panel = Color.rgb(24, 28, 46)
    private val panel2 = Color.rgb(32, 35, 59)
    private val accent = Color.rgb(164, 112, 255)
    private val accent2 = Color.rgb(104, 119, 255)
    private val fg = Color.rgb(244, 244, 255)
    private val muted = Color.rgb(164, 169, 196)

    private lateinit var root: LinearLayout
    private lateinit var transcript: LinearLayout
    private lateinit var composer: EditText
    private var draft = ""
    private var activeTool = ""
    private var flowSection = "prompt"
    private var flowPrompt = ""
    private var currentTab = "chat"
    private val messages = mutableListOf<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (messages.isEmpty()) {
            messages += "ASTRA" to "Привет! Я ASTRA. Давай вместе развивать идеи. Попроси меня открыть инструмент — и его рабочая панель появится прямо здесь, в чате."
        }
        render()
    }

    private fun render() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(page)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        when (currentTab) {
            "chat" -> buildChat(page)
            "tools" -> buildTools(page)
            "results" -> buildResults(page)
            else -> buildMore(page)
        }
        root.addView(buildBottomBar(), LinearLayout.LayoutParams(-1, dp(68)))
        setContentView(root)
    }

    private fun buildChat(page: LinearLayout) {
        page.addView(label("ASTRA  /  V2", 12, accent, true))
        page.addView(label("Творческая мастерская", 27, fg, true, 6))
        page.addView(label("Обсуждаем идеи и работаем с инструментами в одном диалоге", 13, muted, false, 3))

        page.addView(label("ДИАЛОГ", 11, accent, true, 22))
        messages.forEach { (who, body) -> addMessage(page, who, body) }

        if (activeTool == "google-flow") buildFlowPanel(page)

        composer = EditText(this).apply {
            setText(draft)
            setTextColor(fg)
            setHintTextColor(muted)
            hint = "Напиши Лире, что будем делать…"
            textSize = 15f
            minLines = 2
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = round(panel, 16)
        }
        page.addView(composer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        page.addView(action("Отправить сообщение  ↗", true) {
            sendMessage(composer.text.toString())
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(9) })
        page.addView(label("Инструменты открываются прямо в переписке. Браузер не является главным экраном ASTRA.", 11, muted, false, 14))
    }

    private fun addMessage(page: LinearLayout, who: String, body: String) {
        val mine = who == "Ты"
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = round(if (mine) panel2 else panel, 18)
        }
        bubble.addView(label(who, 11, if (mine) accent else Color.rgb(126, 190, 255), true))
        bubble.addView(label(body, 14, fg, false, 4))
        page.addView(bubble, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
            leftMargin = if (mine) dp(30) else 0
            rightMargin = if (mine) 0 else dp(30)
        })
    }

    private fun sendMessage(raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) {
            Toast.makeText(this, "Напиши сообщение для ASTRA", Toast.LENGTH_SHORT).show()
            return
        }
        draft = ""
        messages += "Ты" to value
        val normalized = value.lowercase()
        when {
            normalized.contains("flow") || normalized.contains("флоу") -> {
                activeTool = "google-flow"
                flowSection = "prompt"
                messages += "ASTRA" to "Открываю Google Flow здесь, в нашем чате. Давай подготовим запрос и посмотрим доступные действия."
            }
            normalized.contains("закрой инструмент") || normalized.contains("сверни панель") -> {
                activeTool = ""
                messages += "ASTRA" to "Хорошо, убрала рабочую панель. Разговор остаётся здесь."
            }
            normalized.contains("мои видео") || normalized.contains("готовое видео") -> {
                activeTool = "google-flow"
                flowSection = "videos"
                messages += "ASTRA" to "Открываю раздел результатов Flow. Когда появится подключение к сервису, здесь будут отображаться полученные видео."
            }
            else -> {
                messages += "ASTRA" to "Я сохранила твоё сообщение в этом прототипе. Настоящий ИИ-диалог и память подключим отдельным следующим этапом. Можешь попросить открыть Flow, чтобы проверить встроенную панель."
            }
        }
        hideKeyboard()
        render()
    }

    private fun buildFlowPanel(page: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(19, 20, 32), 20)
        }
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label("✧  ASTRA — GOOGLE FLOW", 16, fg, true), LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(label("ИНСТРУМЕНТ", 9, Color.rgb(112, 224, 160), true))
        card.addView(heading)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val sections = listOf("prompt" to "Промпт", "generation" to "Генерация", "videos" to "Мои видео")
        sections.forEach { (key, title) ->
            val selected = flowSection == key
            val tab = action(title, selected) {
                flowSection = key
                draft = composer.text.toString()
                render()
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                if (key != "videos") rightMargin = dp(6)
            })
        }
        card.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })

        when (flowSection) {
            "prompt" -> {
                card.addView(label("Подготовим запрос", 18, fg, true, 17))
                card.addView(label("Опиши сцену, движение камеры, стиль и атмосферу. Здесь мы будем вместе редактировать промпт.", 12, muted, false, 5))
                val input = EditText(this).apply {
                    setText(flowPrompt)
                    setTextColor(fg)
                    setHintTextColor(muted)
                    hint = "Например: королева пробуждает древнюю магию…"
                    textSize = 14f
                    minLines = 4
                    maxLines = 8
                    gravity = Gravity.TOP or Gravity.START
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = round(panel2, 14)
                }
                card.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
                card.addView(action("Сохранить промпт", true) {
                    flowPrompt = input.text.toString().trim()
                    if (flowPrompt.isEmpty()) {
                        Toast.makeText(this, "Сначала напиши промпт", Toast.LENGTH_SHORT).show()
                    } else {
                        messages += "ASTRA" to "Промпт сохранён в рабочей панели Flow. Можем продолжить его редактировать или перейти к настройкам генерации."
                        flowSection = "generation"
                        render()
                    }
                }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(10) })
            }
            "generation" -> {
                card.addView(label("Подготовка генерации", 18, fg, true, 17))
                card.addView(label(if (flowPrompt.isBlank()) "Промпт пока не подготовлен. Сначала открой раздел «Промпт»." else flowPrompt, 13, muted, false, 6))
                card.addView(action("Настройки видео", false) { showFlowSettings() },
                    LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(12) })
                card.addView(action("Создать видео", true) {
                    messages += "ASTRA" to "Панель готова, но реальный запуск Google Flow пока не подключён. Я не отправляла запрос и не создавала видео. Следующий технический этап — интеграция исполнителя и возврат статуса/файла в этот чат."
                    render()
                }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(9) })
                card.addView(label("Статус: интеграция генерации ещё не подключена", 11, muted, false, 10))
            }
            else -> {
                card.addView(label("Мои видео", 18, fg, true, 17))
                card.addView(label("Готовые ролики будут появляться здесь после подключения получения результатов из Flow.", 13, muted, false, 6))
                val empty = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(24), dp(12), dp(24))
                    background = round(panel, 14)
                }
                empty.addView(label("▣", 30, muted, true))
                empty.addView(label("Пока нет полученных видео", 13, muted, false, 5))
                card.addView(empty, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            }
        }
        card.addView(action("Закрыть панель", false) {
            activeTool = ""
            render()
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(12) })
        page.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
    }

    private fun showFlowSettings() {
        val options = arrayOf("360p · 3 секунды", "720p · 5 секунд", "1080p · 8 секунд")
        AlertDialog.Builder(this)
            .setTitle("Параметры проекта")
            .setItems(options) { _, which ->
                Toast.makeText(this, "Выбран профиль: ${options[which]}. Он пока хранится только в интерфейсе.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun buildTools(page: LinearLayout) {
        page.addView(label("РАБОЧИЕ ИНСТРУМЕНТЫ", 12, accent, true))
        page.addView(label("Мастерские ASTRA", 26, fg, true, 6))
        page.addView(label("Открой мини-панель нужного инструмента прямо в чате.", 13, muted, false, 4))
        page.addView(action("✧  Google Flow", true) {
            currentTab = "chat"; activeTool = "google-flow"; flowSection = "prompt"; render()
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(18) })
        listOf("PixVerse", "Perchance", "LoreMotion").forEach { name ->
            page.addView(action(name, false) {
                Toast.makeText(this, "$name добавим как отдельную встроенную панель после Flow.", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(9) })
        }
        page.addView(label("Новые инструменты будут добавляться как панели чата, а не как переходы на сайты.", 11, muted, false, 16))
    }

    private fun buildResults(page: LinearLayout) {
        page.addView(label("БИБЛИОТЕКА", 12, accent, true))
        page.addView(label("Результаты", 26, fg, true, 6))
        page.addView(label("Здесь соберутся изображения, видео и другие файлы, которые ASTRA получит от подключённых инструментов.", 13, muted, false, 10))
        infoCard(page, "Видео", "Готовые ролики и варианты генерации")
        infoCard(page, "Изображения", "Созданные и обработанные изображения")
        infoCard(page, "Проекты", "Промпты и сохранённые творческие задачи")
    }

    private fun buildMore(page: LinearLayout) {
        page.addView(label("ASTRA", 12, accent, true))
        page.addView(label("О приложении", 26, fg, true, 6))
        infoCard(page, "Диалоговый интерфейс", "Главное рабочее пространство — чат с ASTRA.")
        infoCard(page, "Инструменты", "Мини-панели открываются прямо в переписке.")
        infoCard(page, "Подключения", "ИИ-модель, генераторы и получение результатов подключаются отдельными безопасными интеграциями.")
        infoCard(page, "Версия", "ASTRA V2 · alpha 03 · chat workspace")
    }

    private fun infoCard(page: LinearLayout, title: String, body: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = round(panel, 16)
        }
        card.addView(label(title, 15, fg, true))
        card.addView(label(body, 12, muted, false, 5))
        page.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun buildBottomBar(): View {
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = round(0xff15182a.toInt(), 20)
        }
        listOf(
            Triple("chat", "◉", "Чат"),
            Triple("tools", "✧", "Инструменты"),
            Triple("results", "▣", "Результаты"),
            Triple("more", "☰", "Ещё")
        ).forEach { (key, glyph, title) ->
            val selected = currentTab == key
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(3), dp(5), dp(3), dp(4))
                background = if (selected) round(0xff302452.toInt(), 14) else null
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (::composer.isInitialized && currentTab == "chat") draft = composer.text.toString()
                    currentTab = key
                    render()
                }
            }
            item.addView(label(glyph, 19, if (selected) accent else muted, true))
            item.addView(label(title, 10, if (selected) fg else muted, selected, 1))
            bar.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return bar
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun action(title: String, primary: Boolean, click: () -> Unit): TextView =
        TextView(this).apply {
            text = title
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(fg)
            typeface = Typeface.DEFAULT_BOLD
            background = if (primary) gradient(accent, accent2, 14) else round(panel2, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
        }

    private fun label(value: String, size: Int, color: Int, bold: Boolean, top: Int = 0): TextView =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            if (top > 0) setPadding(0, dp(top), 0, 0)
        }

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun gradient(start: Int, end: Int, radius: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply {
            cornerRadius = dp(radius).toFloat()
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
