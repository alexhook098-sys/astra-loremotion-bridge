package com.astra.publicapp

import android.app.Activity
import android.content.Context
import android.content.Intent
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
    private lateinit var promptInput: EditText
    private var currentTab = "chat"
    private var draft = ""
    private val messages = mutableListOf<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        messages += "ASTRA" to "Привет! Я ASTRA. Помогу подготовить идею и передать её в творческий сервис."
        render()
    }

    private fun render() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val content = ScrollView(this).apply { isFillViewport = true; clipToPadding = false; setPadding(dp(18), dp(18), dp(18), dp(12)) }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(page)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        when (currentTab) {
            "chat" -> buildChat(page)
            "services" -> buildServices(page)
            "browser" -> buildBrowserIntro(page)
            else -> buildProfile(page)
        }
        root.addView(buildBottomBar(), LinearLayout.LayoutParams(-1, dp(70)))
        setContentView(root)
    }

    private fun buildChat(page: LinearLayout) {
        page.addView(label("ASTRA  /  V2", 12, accent, true))
        page.addView(label("Творческое пространство", 27, fg, true, 7))
        page.addView(label("Идея начинается здесь", 14, muted, false, 3))
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = gradient(0xff30245d.toInt(), 0xff171d3b.toInt(), 24)
        }
        hero.addView(label("✦  Давай создадим что-нибудь необычное", 18, fg, true))
        hero.addView(label("Подготовь запрос, выбери сервис и продолжи работу в браузере. Управление генерацией остаётся у тебя.", 13, Color.rgb(211, 210, 235), false, 8))
        page.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        page.addView(label("РАБОЧИЙ ЧАТ", 11, accent, true, 24))
        messages.forEach { (who, body) ->
            val bubble = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = round(if (who == "Ты") panel2 else panel, 18)
            }
            bubble.addView(label(who, 11, if (who == "Ты") accent else Color.rgb(126, 190, 255), true))
            bubble.addView(label(body, 14, fg, false, 4))
            page.addView(bubble, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(8); leftMargin = if (who == "Ты") dp(28) else 0; rightMargin = if (who == "Ты") 0 else dp(28)
            })
        }
        page.addView(label("ТВОЯ ИДЕЯ", 11, accent, true, 20))
        promptInput = EditText(this).apply {
            setText(draft); setTextColor(fg); setHintTextColor(muted)
            hint = "Опиши сцену, изображение или движение…"
            textSize = 15f; minLines = 3; maxLines = 6; gravity = Gravity.TOP or Gravity.START
            setPadding(dp(15), dp(14), dp(15), dp(14)); background = round(panel, 16)
        }
        page.addView(promptInput, LinearLayout.LayoutParams(-1, -2))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val choose = action("Выбрать сервис", false) {
            draft = promptInput.text.toString(); currentTab = "services"; render()
        }
        val send = action("Сохранить идею  ↗", true) {
            val value = promptInput.text.toString().trim()
            if (value.isEmpty()) Toast.makeText(this, "Сначала опиши свою идею", Toast.LENGTH_SHORT).show()
            else {
                draft = value
                messages += "Ты" to value
                messages += "ASTRA" to "Промпт сохранён. Теперь выбери сервис — я открою его в браузере, где ты сможешь продолжить работу."
                draft = ""; hideKeyboard(); render()
            }
        }
        actions.addView(choose, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(8) })
        actions.addView(send, LinearLayout.LayoutParams(0, dp(48), 1f))
        page.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        page.addView(label("ASTRA V2 · публичная версия · управление сайтами у пользователя", 11, muted, false, 18))
    }

    private fun buildServices(page: LinearLayout) {
        page.addView(label("ТВОЯ МАСТЕРСКАЯ", 12, accent, true))
        page.addView(label("Сервисы", 29, fg, true, 6))
        page.addView(label("Выбери инструмент и открой его в браузере ASTRA.", 14, muted, false, 4))
        ServiceRegistry.all().forEachIndexed { index, service ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(15), dp(16), dp(15)); background = round(panel, 18)
            }
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val icon = TextView(this).apply {
                text = when (service.id) { "google-flow" -> "G"; "pixverse" -> "P"; "perchance" -> "✧"; else -> "〰" }
                textSize = 22f; gravity = Gravity.CENTER; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD
                background = round(if (index % 2 == 0) 0xff4b3b83.toInt() else 0xff303e78.toInt(), 14)
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
            val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
            names.addView(label(service.name, 17, fg, true))
            names.addView(label(service.description, 12, muted, false, 3))
            row.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label("›", 27, accent, true))
            card.addView(row)
            card.addView(label(service.category.replace("_", " "), 10, accent, true, 12))
            card.setOnClickListener { openService(service) }
            page.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(11) })
        }
        page.addView(label("Новые сервисы можно добавлять в каталог отдельно, не меняя браузер.", 12, muted, false, 18))
    }

    private fun buildBrowserIntro(page: LinearLayout) {
        page.addView(label("РАБОЧЕЕ ПРОСТРАНСТВО", 12, accent, true))
        page.addView(label("Браузер ASTRA", 28, fg, true, 7))
        page.addView(label("Открой творческий сервис. Вкладки, вход на сайты, загрузки и действия на страницах остаются под твоим контролем.", 14, muted, false, 18))
        page.addView(label("БЫСТРЫЙ ЗАПУСК", 11, accent, true, 10))
        ServiceRegistry.all().forEach { service ->
            page.addView(action("${service.name}     ↗", false) { openService(service) },
                LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(9) })
        }
        page.addView(label("Браузер использует WebView Android. Некоторые сайты могут ограничивать вход или отдельные функции во встроенном браузере.", 12, muted, false, 22))
    }

    private fun buildProfile(page: LinearLayout) {
        page.addView(label("ASTRA", 12, accent, true))
        page.addView(label("Настройки и информация", 27, fg, true, 8))
        infoCard(page, "Браузерное пространство", "Вкладки, cookies, переходы и загрузки")
        infoCard(page, "Каталог сервисов", "${ServiceRegistry.all().size} подключённых веб-сервиса")
        infoCard(page, "Приватность", "Сайты открываются по твоей команде. Скрытых действий и автоматического управления страницами нет.")
        infoCard(page, "Версия", "ASTRA V2 · alpha 02")
    }

    private fun infoCard(page: LinearLayout, title: String, body: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); background = round(panel, 16)
        }
        card.addView(label(title, 15, fg, true)); card.addView(label(body, 12, muted, false, 5))
        page.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun buildBottomBar(): View {
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(dp(7), dp(7), dp(7), dp(7)); background = round(0xff15182a.toInt(), 20) }
        listOf(Triple("chat", "◉", "Чат"), Triple("services", "✧", "Сервисы"), Triple("browser", "◎", "Браузер"), Triple("profile", "☰", "Ещё")).forEach { (key, glyph, title) ->
            val active = currentTab == key
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(4), dp(4), dp(4), dp(3))
                background = if (active) round(0xff302452.toInt(), 14) else null
                isClickable = true; isFocusable = true
                setOnClickListener {
                    if (key == "browser") { currentTab = "browser"; render() }
                    else {
                        if (::promptInput.isInitialized && currentTab == "chat") draft = promptInput.text.toString()
                        currentTab = key; render()
                    }
                }
            }
            item.addView(label(glyph, 19, if (active) accent else muted, true))
            item.addView(label(title, 10, if (active) fg else muted, active, 1))
            bar.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return bar
    }

    private fun openService(service: ServiceRegistry.Service) {
        val intent = Intent(this, BrowserEngineActivity::class.java).apply {
            putExtra("url", service.startUrl); putExtra("service_id", service.id)
            putExtra("title", service.name); putExtra("prompt", draft.ifBlank { messages.lastOrNull { it.first == "Ты" }?.second.orEmpty() })
        }
        startActivity(intent)
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun action(title: String, primary: Boolean, click: () -> Unit): TextView =
        TextView(this).apply {
            text = title; textSize = 13f; gravity = Gravity.CENTER; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD
            background = if (primary) gradient(accent, accent2, 15) else round(panel2, 15)
            isClickable = true; isFocusable = true; setOnClickListener { click() }
        }

    private fun label(value: String, size: Int, color: Int, bold: Boolean, top: Int = 0): TextView =
        TextView(this).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            if (top > 0) setPadding(0, dp(top), 0, 0)
        }

    private fun round(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun gradient(start: Int, end: Int, radius: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply { cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
