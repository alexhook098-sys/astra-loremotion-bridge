package com.astra.publicapp

import android.Manifest
import android.net.Uri
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.PopupMenu
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.VideoView
import android.widget.MediaController
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import android.util.Base64
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.concurrent.Executors
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

// Build trigger: updated chat auto-scroll and composer sizing.
class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private val ink = Color.rgb(7, 11, 19)
    private val surface = Color.rgb(17, 27, 43)
    private val surface2 = Color.rgb(28, 43, 61)
    private val surface3 = Color.rgb(37, 57, 76)
    private val violet = Color.rgb(93, 218, 202)
    private val cyan = Color.rgb(91, 218, 202)
    private val white = Color.rgb(245, 246, 255)
    private val muted = Color.rgb(155, 163, 187)
    private val green = Color.rgb(100, 224, 165)
    private val prefs by lazy { getSharedPreferences("astra_v2", Context.MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val history = mutableListOf<JSONObject>()
    private lateinit var tts: TextToSpeech
    private lateinit var transcript: LinearLayout
    private lateinit var composer: EditText
    private var ttsReady = false
    private var speakReplies = false
    private var currentTab = "chat"
    private var activeTool = ""
    private var flowSection = "prompt"
    private var flowPrompt = ""
    private var flowInFlightPrompt = ""
    private var flowPromptInput: EditText? = null
    private var google2Panel: Google2BrowserPanel? = null
    private var google3Panel: Google3BrowserPanel? = null
    private var googleMusicPanel: GoogleMusicBrowserPanel? = null
    private var googleMusicPrompt = ""
    private var googleMusicLyrics = ""
    private var googleMusicPromptInput: EditText? = null
    private var googleMusicLyricsInput: EditText? = null
    private var galleryMusicPlayer: android.media.MediaPlayer? = null
    private var galleryMusicUri: Uri? = null
    private var google2Section = "prompt"
    private var google2Prompt = ""
    private var google2PromptInput: EditText? = null
    private var google3Section = "prompt"
    private var google3Prompt = ""
    private var google3PromptInput: EditText? = null
    private var zskySection = "prompt"
    private var zskyPrompt = ""
    private var zskyPromptInput: EditText? = null
    private var zskyLastStatus = "ZSky ещё не запускался."
    private var loreMotionPrompt = ""
    private var loreMotionPromptInput: EditText? = null
    private var loreMotionLastStatus = "LoreMotion ещё не запускался."
    private var selectedModel = "openai/gpt-4o-mini"
    private var busy = false
    private val REQUEST_PICK_VIDEO = 502
    private val REQUEST_PICK_IMAGE = 503
    private val REQUEST_PICK_ALICE_IMAGE = 505
    private var aliceSelectedImageUri: Uri? = null
    private var alicePromptInput: EditText? = null
    private val REQUEST_PICK_VIDEO_STUDIO = 504
    private var videoStudioUri: Uri? = null
    private var videoStudioInfo = "Выбери видео для просмотра и извлечения кадров."
    private var videoStudioPlayer: VideoView? = null
    private var videoStudioPositionMs = 0
    private var videoStudioInfoView: TextView? = null
    private var videoStudioCaptureButton: TextView? = null
    private var videoTrimStart = "0"
    private var videoTrimEnd = ""
    private var videoAspectMode = "9:16 · кадрировать"
    private var videoExportSize = "720p"
    private var videoExportFps = "30 FPS"
    private var videoExportStatus = "Выбери ролик и параметры экспорта."
    private var videoTrimStartInput: EditText? = null
    private var videoTrimEndInput: EditText? = null
    private var videoExportStatusView: TextView? = null
    private var videoExportBusy = false
    private var videoBatchInterval = "1"
    private var videoBatchBusy = false
    private var videoBatchStatus = "Интервал 1 сек · максимум 30 кадров за запуск."
    private var videoBatchIntervalInput: EditText? = null
    private var videoBatchStatusView: TextView? = null
    private val videoBatchFrameUris = mutableListOf<Uri>()
    private var videoContactSheetColumns = 3
    private var videoContactSheetTileWidth = 240
    private var videoContactSheetQuality = 92
    private var videoContactSheetBusy = false
    private var videoContactSheetStatus = "Сначала извлеки серию кадров."
    private var videoContactSheetStatusView: TextView? = null
    private var videoDiagStatus = "Диагностика готова. Ошибок пока не зарегистрировано."
    private var videoDiagStatusView: TextView? = null
    private var videoLastContactSheetUri: Uri? = null
    private var pillowSourceUri: Uri? = null
    private var pillowResultFile: java.io.File? = null
    private var pillowStatus = "Выбери изображение, чтобы начать."
    private var pillowBusy = false
    private var pillowMaxWidth = 1280
    private var pillowBrightness = 100
    private var pillowContrast = 100
    private var pillowSaturation = 100
    private var pillowSharpness = 100
    private var pillowFilter = "Original"
    private var pillowRotate = 0
    private var pillowCrop = "none"
    private var pillowMetrics = ""
    private var pillowAutoEnhance = true
    private var pillowResultPreview: ImageView? = null
    private var pillowStatusView: TextView? = null
    private var pillowMetricsView: TextView? = null
    private var pillowResultTitle: TextView? = null
    private var pillowApplyButton: TextView? = null
    private lateinit var workerHost: FrameLayout
    private var flowPanel: FlowBrowserPanel? = null
    private var zskyPanel: ZSkyBrowserPanel? = null
    private var loreMotionPanel: LoreMotionBrowserPanel? = null
    private var visibleRoot: View? = null
    private var chatScrollY = 0
    private var scrollChatToBottom = true
    private var chatWasAtBottom = true;
    private var chatScrollView: ScrollView? = null
    private var perchancePanel: PerchanceBrowserPanel? = null
    private var bingPanel: BingBrowserPanel? = null
    private var alicePanel: AliceBrowserPanel? = null
    private var appShell: FrameLayout? = null
    private var contentRoot: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = ink
        window.navigationBarColor = ink
        window.decorView.systemUiVisibility = 0
        selectedModel = prefs.getString("model", selectedModel) ?: selectedModel
        loadHistory()
        workerHost = FrameLayout(this).apply { alpha = 0f; isClickable = false; isFocusable = false }
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        tts = TextToSpeech(this, this)
        val pendingGoogle2Prompt = prefs.getString("google2_inflight_prompt", null)
        val pendingGoogle3Prompt = prefs.getString("google3_inflight_prompt", null)
        val pendingGoogleMusicPrompt = prefs.getString("google_music_inflight_prompt", null)
        val googleMusicWasSubmitted = prefs.getLong("google_music_submitted_at", 0L) > 0L
        render()
        if (!pendingGoogle2Prompt.isNullOrBlank()) {
            google2Prompt = pendingGoogle2Prompt
            // Attach the worker host to the Activity window before creating/resuming
            // the isolated WebView. A restore observer must not start against a
            // detached WebView during cold Activity creation.
            main.post {
                if (isFinishing || isDestroyed) return@post
                ensureGoogle2Panel()
                google2Panel?.resumePendingGeneration()
                android.util.Log.i("ASTRA-GOOGLE2-RESTORE",
                    "Restored pending Google 2 after workerHost attachment")
            }
        }
        if (!pendingGoogle3Prompt.isNullOrBlank()) {
            google3Prompt = pendingGoogle3Prompt
            main.post {
                if (isFinishing || isDestroyed) return@post
                ensureGoogle3Panel()
                google3Panel?.resumePendingGeneration()
                android.util.Log.i("ASTRA-GOOGLE3-RESTORE",
                    "Restored pending Google 3 observation without resubmitting prompt")
            }
        }
        if (!pendingGoogleMusicPrompt.isNullOrBlank() && googleMusicWasSubmitted) {
            googleMusicPrompt = pendingGoogleMusicPrompt
            // Recreate the authenticated Producer WebView after process death.
            // The JS observer restores its persisted baseline/armed flag and
            // scans the existing result; this path must never submit the prompt again.
            main.post {
                if (isFinishing || isDestroyed) return@post
                ensureGoogleMusicPanel()
                googleMusicPanel?.resumePendingGeneration(pendingGoogleMusicPrompt)
                android.util.Log.i("ASTRA-GOOGLE-MUSIC-RESTORE",
                    "Restored pending Music observation without resubmitting prompt")
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentTab = "chat"
        render()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) tts.language = Locale("ru", "RU")
    }

    override fun onPause() {
        videoStudioPlayer?.let { player ->
            videoStudioPositionMs = player.currentPosition.coerceAtLeast(0)
            try { player.pause() } catch (_: Exception) { }
        }
        alicePanel?.onHostPause()
        bingPanel?.onHostPause()
        // Google 2 owns a separate WebView profile and must receive Activity
        // lifecycle events just like its explicit panel hide/show transitions.
        google2Panel?.onHostPause()
        google3Panel?.onHostPause()
        googleMusicPanel?.onHostPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        alicePanel?.onHostResume()
        bingPanel?.onHostResume()
        google2Panel?.onHostResume()
        google3Panel?.onHostResume()
        googleMusicPanel?.onHostResume()
    }

    override fun onDestroy() {
        videoStudioPlayer?.let { try { it.stopPlayback() } catch (_: Exception) { } }
        videoStudioPlayer = null
        try { galleryMusicPlayer?.release() } catch (_: Exception) { }; galleryMusicPlayer = null
        if (::tts.isInitialized) tts.shutdown()
        flowPanel?.dispose(); flowPanel = null
        google2Panel?.dispose(); google2Panel = null
        googleMusicPanel?.dispose(); googleMusicPanel = null
        zskyPanel?.dispose(); zskyPanel = null
        loreMotionPanel?.dispose(); loreMotionPanel = null
        perchancePanel?.dispose(); perchancePanel = null
        bingPanel?.dispose(); bingPanel = null
        alicePanel?.dispose(); alicePanel = null
        worker.shutdownNow()
        super.onDestroy()
    }

    fun visibleRootView(): View? = visibleRoot

    private fun render() {
        if (!scrollChatToBottom) chatScrollView?.let { currentScroll ->
            val childHeight = currentScroll.getChildAt(0)?.height ?: 0
            val maxScroll = (childHeight - currentScroll.height).coerceAtLeast(0)
            chatWasAtBottom = currentScroll.scrollY >= (maxScroll - dp(48)).coerceAtLeast(0)
            chatScrollY = currentScroll.scrollY.coerceAtLeast(0)
        }
        // For chat-to-chat updates, keep the Activity root, navigation and composer
        // window stable. Replace only the chat content subtree to avoid a full-screen flash.
        val existingRoot = contentRoot as? LinearLayout
        if (currentTab == "chat" && existingRoot?.tag == "chat" && existingRoot.childCount >= 2) {
            val updatedChat = buildChat()
            existingRoot.addView(updatedChat, 0, LinearLayout.LayoutParams(-1, 0, 1f))
            existingRoot.removeViewAt(1)
            scrollChatToBottom = false
            return
        }
        videoStudioPlayer?.let { oldPlayer ->
            videoStudioPositionMs = oldPlayer.currentPosition.coerceAtLeast(0)
            try { oldPlayer.pause() } catch (_: Exception) { }
        }
        val root = LinearLayout(this).apply {
            tag = currentTab
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ink)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        if (currentTab != "chat") root.addView(buildTopBar(), LinearLayout.LayoutParams(-1, dp(46)))
        when (currentTab) {
            "chat" -> root.addView(buildChat(), LinearLayout.LayoutParams(-1, 0, 1f))
            "gallery" -> root.addView(buildGallery(), LinearLayout.LayoutParams(-1, 0, 1f))
            "memory" -> root.addView(buildMemory(), LinearLayout.LayoutParams(-1, 0, 1f))
            "studio" -> root.addView(buildStudio(), LinearLayout.LayoutParams(-1, 0, 1f))
            "lab" -> root.addView(buildLab(), LinearLayout.LayoutParams(-1, 0, 1f))
            else -> root.addView(buildChat(), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(buildNavigation(), LinearLayout.LayoutParams(-1, dp(68)))
        visibleRoot = root
        // Keep one window content hierarchy for the lifetime of the Activity.
        // Add the replacement UI before removing the previous root so there is
        // no empty frame during chat/tool/tab refreshes.
        val shell = appShell ?: FrameLayout(this).also { container ->
            (workerHost.parent as? android.view.ViewGroup)?.removeView(workerHost)
            // The transparent automation host stays behind the visible UI.
            container.addView(workerHost, FrameLayout.LayoutParams(-1, -1))
            appShell = container
            setContentView(container)
        }
        val previousRoot = contentRoot
        shell.addView(root, FrameLayout.LayoutParams(-1, -1))
        contentRoot = root
        previousRoot?.let { shell.removeView(it) }
    }

    private fun buildTopBar(): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), 0)
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brand.addView(label("Лира · АСТРА", 18, white, true))
        brand.addView(label(if (busy) "● думаю…" else "● личный ИИ-ассистент", 10, if (busy) violet else green, false, 1))
        row.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    private fun buildChat(): View {
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val control = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(8), dp(6))
            background = round(Color.rgb(17, 30, 45), 22)
        }
        val mark = TextView(this).apply {
            text = "◉"; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(cyan); background = round(Color.rgb(22, 68, 72), 14)
        }
        control.addView(mark, LinearLayout.LayoutParams(dp(43), dp(43)))
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        brand.addView(label("ASTRA", 16, white, true))
        brand.addView(label(if (busy) "● Лира думает…" else "● Creative Intelligence", 10, if (busy) cyan else green, false, 1))
        control.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        control.addView(iconButton("☷") { showHistory() })
        control.addView(iconButton("+") { newChat() })
        control.addView(iconButton("⚙") { showSettings() })
        control.addView(iconButton("♫") { startActivity(Intent(this, RadioActivity::class.java)) })
        outer.addView(control, LinearLayout.LayoutParams(-1, dp(56)))

        val shouldFollowTail = scrollChatToBottom || chatWasAtBottom
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            isFocusableInTouchMode = true
            visibility = View.INVISIBLE
            setPadding(dp(2), dp(12), dp(2), dp(12))
        }
        chatScrollView = scroll
        transcript = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (history.isEmpty()) { history.add(JSONObject().put("role", "assistant").put("content", "Привет! Я АСТРА. 💜 Давай создавать вместе. Можешь просто рассказать, что задумала, или попросить открыть инструмент — я покажу его прямо здесь.")); saveHistory() }
        history.forEach { msg ->
            val role = msg.optString("role")
            val content = msg.optString("content")
            if (role == "user") addUserBubble(content)
            else if (role == "assistant" && msg.optString("mediaUri").isNotBlank()) {
                addMediaCard(transcript, Uri.parse(msg.optString("mediaUri")), msg.optString("mediaType", "video"), msg.optLong("created"), true, msg.optString("prompt"), msg.optString("mediaSource", "flow"))
            } else if (role == "assistant") addAssistantBubble(content)
        }
        if (activeTool == "flow") addFlowPanel(transcript)
        if (activeTool == "google2") addGoogle2Panel(transcript)
        if (activeTool == "google3") addGoogle3Panel(transcript)
        if (activeTool == "google_music") addGoogleMusicPanel(transcript)
        // Flow-only V2: ZSky and LoreMotion panels are intentionally not exposed.
        if (activeTool == "perchance") addPerchancePanel(transcript)
        if (activeTool == "bing") addBingPanel(transcript)
        if (activeTool == "alice") addAlicePanel(transcript)
        if (activeTool == "pillow") addPillowPanel(transcript)
        if (activeTool == "video") addVideoStudioPanel(transcript)
        scroll.addView(transcript)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        // Preserve the reader's position when a tool control rebuilds the chat.
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> chatScrollY = y }
        scroll.post {
            val contentHeight = scroll.getChildAt(0)?.height ?: 0
            val maxScroll = (contentHeight - scroll.height).coerceAtLeast(0)
            val targetY = if (shouldFollowTail) maxScroll else chatScrollY.coerceIn(0, maxScroll)
            scroll.scrollTo(0, targetY)
            chatScrollY = targetY
            chatWasAtBottom = shouldFollowTail
            scrollChatToBottom = false
            scroll.visibility = View.VISIBLE
        }

        val composerRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(6), dp(7), dp(6))
            background = round(Color.rgb(20, 42, 54), 22)
        }
        composer = EditText(this).apply {
            setTextColor(white)
            setHintTextColor(muted)
            hint = "Создать что-нибудь необычное…"
            textSize = 14f
            minLines = 1
            maxLines = 4
            background = null
            setPadding(dp(6), dp(10), dp(5), dp(10))
            isEnabled = !busy
        }
        val plusButton = actionButton("＋", false, 48) { showComposerActions(composerRow.getChildAt(0)) }.apply {
            textSize = 24f; setTextColor(cyan); background = round(Color.rgb(28, 61, 70), 15)
        }
        composerRow.addView(plusButton, LinearLayout.LayoutParams(dp(46), dp(48)))
        composerRow.addView(composer, LinearLayout.LayoutParams(0, -2, 1f).apply {
            leftMargin = dp(7); rightMargin = dp(5)
        })
        composerRow.addView(actionButton("↑", true, 54) { sendChat() }.apply {
            textSize = 23f; setTextColor(Color.rgb(7, 30, 35))
            background = gradient(Color.rgb(91, 218, 202), Color.rgb(48, 184, 179), 15)
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(50))
        })
        outer.addView(composerRow, LinearLayout.LayoutParams(-1, -2))

        val voice = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        voice.addView(chip("🎙  Голос", true) { startVoiceInput() },
            LinearLayout.LayoutParams(0, dp(30), 1f).apply { rightMargin = dp(4) })
        voice.addView(chip(if (speakReplies) "◖))  Озвучка" else "◖))  Тихо") {
            speakReplies = !speakReplies
            Toast.makeText(this@MainActivity, if (speakReplies) "Озвучивание включено" else "Озвучивание выключено", Toast.LENGTH_SHORT).show()
            render()
        }, LinearLayout.LayoutParams(0, dp(30), 1f).apply { rightMargin = dp(4) })
        voice.addView(chip("■  Стоп") {
            if (::tts.isInitialized) tts.stop()
        }, LinearLayout.LayoutParams(0, dp(30), 1f))
        outer.addView(voice, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(0); bottomMargin = dp(4) })
        return outer
    }

    private fun addAssistantMessage(text: String) {
        addAssistantBubble(text)
    }

    private fun addAssistantBubble(text: String) {
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(11))
            background = round(Color.rgb(19, 32, 48), 19)
        }
        val identity = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val avatar = TextView(this).apply {
            this.text = "✧"; textSize = 17f; gravity = Gravity.CENTER
            setTextColor(cyan); background = round(Color.rgb(23, 69, 72), 11)
        }
        identity.addView(avatar, LinearLayout.LayoutParams(dp(30), dp(30)))
        val who = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0)
            addView(label("ЛИРА", 11, cyan, true))
            addView(label("ASTRA assistant", 9, muted, false, 1))
        }
        identity.addView(who, LinearLayout.LayoutParams(0, -2, 1f))
        identity.addView(label("●", 10, green, true))
        bubble.addView(identity)
        bubble.addView(label(text, 15, white, false, 10))
        val actions = LinearLayout(this).apply { gravity = Gravity.END }
        actions.addView(chip("Копировать") {
            val clip = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clip.setPrimaryClip(android.content.ClipData.newPlainText("ASTRA", text))
            Toast.makeText(this@MainActivity, "Скопировано", Toast.LENGTH_SHORT).show()
        })
        if (speakReplies) actions.addView(chip("Озвучить") { speak(text) })
        bubble.addView(actions, LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(7) })
        transcript.addView(bubble, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(7); rightMargin = dp(28)
        })
    }

    private fun addUserBubble(text: String) {
        val bubble = TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(white)
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = gradient(Color.rgb(25, 105, 105), Color.rgb(29, 75, 100), 18)
        }
        transcript.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.END
            topMargin = dp(9)
            leftMargin = dp(42)
            rightMargin = dp(3)
        })
    }

    /** Persist a generation intent before the provider receives its prompt. */
    private fun beginSiteTask(siteId: String, prompt: String): String {
        val task = SiteTask.create(siteId, prompt)
        // Synchronous commit is intentional: the durable intent must exist before
        // submitPrompt can trigger any provider-side action.
        val persisted = SiteTaskStore(this).save(task)
        if (!persisted) throw IllegalStateException("Не удалось сохранить задачу ASTRA перед отправкой")
        prefs.edit().putString("active_site_task_$siteId", task.id).commit()
        SiteGenerationService.track(this, task)
        SiteGenerationService.update(this, task.id, SiteTask.State.SUBMITTING,
            "Промпт передаётся сайту")
        return task.id
    }

    private fun recordProviderTaskId(siteId: String, providerTaskId: String) {
        val taskId = prefs.getString("active_site_task_$siteId", null) ?: return
        // Commit the provider identity synchronously before relying on the service
        // intent, so process death cannot lose the only safe reconciliation key.
        val store = SiteTaskStore(this)
        val task = store.get(taskId) ?: return
        if (!store.update(taskId, task.withProviderTaskId(providerTaskId))) {
            android.util.Log.e("ASTRA-TASK", "Could not persist provider task ID for $siteId")
            return
        }
        SiteGenerationService.providerTaskId(this, taskId, providerTaskId)
        SiteGenerationService.update(this, taskId, SiteTask.State.GENERATING,
            "ID задания сайта сохранён; ожидаю готовый файл")
    }

    /** Close the durable task only after the media has been saved into ASTRA. */
    private fun completeSiteTask(siteId: String, uri: Uri) {
        val key = "active_site_task_$siteId"
        val taskId = prefs.getString(key, null) ?: return
        SiteGenerationService.complete(this, taskId, uri.toString())
        prefs.edit().remove(key).apply()
    }

    private fun ensureFlowPanel(prompt: String = flowPrompt) {
        if (flowPanel == null) {
            flowPanel = SiteAdapterRegistry.create("google_flow", this, prompt, generatorListener) as FlowBrowserPanel
            workerHost.addView(flowPanel, FrameLayout.LayoutParams(-1, -1))
        }
        flowPanel?.onHostResume()
    }

    private fun ensureGoogle2Panel(prompt: String = google2Prompt) {
        if (google2Panel == null) {
            // Opening the browser panel must never replay a saved editor draft.
            google2Panel = SiteAdapterRegistry.create("google_2", this, "", google2Listener) as Google2BrowserPanel
            workerHost.addView(google2Panel, FrameLayout.LayoutParams(-1, -1))
        }
        google2Panel?.onHostResume()
    }

    private fun ensureGoogle3Panel(prompt: String = google3Prompt) {
        if (google3Panel == null) {
            google3Panel = SiteAdapterRegistry.create("google_3", this, "", google3Listener) as Google3BrowserPanel
            workerHost.addView(google3Panel, FrameLayout.LayoutParams(-1, -1))
        }
        google3Panel?.onHostResume()
    }

    private val google3Listener = object : GeneratorResultListener {
        override fun onFlowProgress(message: String) {
            prefs.edit().putString("google3_last_status", message).apply()
            main.post { if (!isFinishing && !isDestroyed) toast("Google Flow 3: $message") }
        }
        override fun onFlowVideoReady(uri: Uri) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                val completedPrompt = prefs.getString("google3_inflight_prompt", google3Prompt).orEmpty()
                if (saveGeneratedMedia(uri, "video", completedPrompt, "google3")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Видео Google Flow 3 готово")
                        .put("mediaUri", uri.toString()).put("mediaType", "video")
                        .put("mediaSource", "google3").put("prompt", completedPrompt)
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    toast("Google Flow 3: видео готово · результат добавлен в чат")
                    if (currentTab == "chat") { scrollChatToBottom = true; render() }
                }
                prefs.edit().remove("google3_inflight_prompt").apply()
            }
        }
        override fun onPerchanceImageReady(uri: Uri) { }
    }

    private val google2Listener = object : GeneratorResultListener {
        override fun onFlowProgress(message: String) {
            prefs.edit().putString("google2_last_status", message).apply()
            main.post { if (!isFinishing && !isDestroyed) toast("Google 2: $message") }
        }
        override fun onFlowVideoReady(uri: Uri) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                val completedPrompt = prefs.getString("google2_inflight_prompt", google2Prompt).orEmpty()
                if (saveGeneratedMedia(uri, "video", completedPrompt, "google2")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Видео Google 2 готово")
                        .put("mediaUri", uri.toString()).put("mediaType", "video")
                        .put("mediaSource", "google2").put("prompt", completedPrompt)
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    toast("Google 2: видео готово · результат добавлен в чат")
                    if (currentTab == "chat") { scrollChatToBottom = true; render() }
                }
                prefs.edit().remove("google2_inflight_prompt").apply()
            }
        }
        override fun onPerchanceImageReady(uri: Uri) { }
    }

    private fun ensureBingPanel(prompt: String = "") {
        if (bingPanel == null) {
            bingPanel = SiteAdapterRegistry.create("bing", this, prompt, generatorListener) as BingBrowserPanel
            workerHost.addView(bingPanel, FrameLayout.LayoutParams(-1, -1))
            SitePanelVisibility.hideForChat(this, bingPanel)
        } else if (prompt.isNotBlank()) bingPanel?.submitPrompt(prompt)
        bingPanel?.onHostResume()
    }

    private fun ensureAlicePanel() {
        if (alicePanel == null) {
            alicePanel = SiteAdapterRegistry.create("alice", this, "", generatorListener) as AliceBrowserPanel
            workerHost.addView(alicePanel, FrameLayout.LayoutParams(-1, -1))
            SitePanelVisibility.hideForChat(this, alicePanel)
        }
        alicePanel?.onHostResume()
    }

    private fun ensurePerchancePanel(prompt: String = "") {
        if (perchancePanel == null) {
            perchancePanel = SiteAdapterRegistry.create("perchance", this, prompt, generatorListener) as PerchanceBrowserPanel
            workerHost.addView(perchancePanel, FrameLayout.LayoutParams(-1, -1))
        } else if (prompt.isNotBlank()) perchancePanel?.submitPrompt(prompt)
        perchancePanel?.onHostResume()
    }

    private fun ensureLoreMotionPanel() {
        if (loreMotionPanel == null) {
            loreMotionPanel = SiteAdapterRegistry.create("loremotion", this, "", generatorListener) as LoreMotionBrowserPanel
            workerHost.addView(loreMotionPanel, FrameLayout.LayoutParams(-1, -1))
        }
        loreMotionPanel?.onHostResume()
    }

    private fun ensureZSkyPanel(prompt: String = zskyPrompt) {
        if (zskyPanel == null) {
            zskyPanel = SiteAdapterRegistry.create("zsky", this, "", generatorListener) as ZSkyBrowserPanel
            workerHost.addView(zskyPanel, FrameLayout.LayoutParams(-1, -1))
        } else if (prompt.isNotBlank()) zskyPanel?.submitPrompt(prompt)
        zskyPanel?.onHostResume()
    }

    private val generatorListener = object : GeneratorResultListener {
        override fun onGoogleMusicTrackReady(uri: Uri, title: String, artworkPath: String) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                val prompt = prefs.getString("google_music_inflight_prompt", googleMusicPrompt).orEmpty()
                if (saveGeneratedMedia(uri, "audio", title, "google_music")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Песня Google Music готова: $title")
                        .put("mediaUri", uri.toString()).put("mediaType", "audio")
                        .put("mediaSource", "google_music").put("prompt", prompt)
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    prefs.edit().remove("google_music_inflight_prompt").apply()
                    toast("Google Music: MP3 добавлен в чат")
                    if (currentTab == "chat" || currentTab == "gallery") { if (currentTab == "chat") scrollChatToBottom = true; render() }
                    googleMusicPanel?.onTrackDelivered()
                } else {
                    toast("Google Music: файл не добавлен в чат — очередь остановлена, проверь сохранение")
                }
            }
        }
        override fun onLoreMotionTaskId(providerTaskId: String) {
            main.post { if (!isFinishing && !isDestroyed) recordProviderTaskId("loremotion", providerTaskId) }
        }
        override fun onAliceProgress(message: String) {
            prefs.edit().putString("alice_last_status", message).apply()
            main.post { if (!isFinishing) toast("Alice: $message") }
        }
        override fun onAliceVideoReady(uri: Uri) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (saveGeneratedMedia(uri, "video", prefs.getString("alice_last_prompt", "").orEmpty(), "alice")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Видео Alice готово")
                         .put("mediaUri", uri.toString()).put("mediaType", "video").put("mediaSource", "alice")
                        .put("prompt", prefs.getString("alice_last_prompt", "").orEmpty())
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    toast("Alice: видео сохранено и добавлено в чат")
                }
                if (currentTab == "chat" || currentTab == "gallery") { if (currentTab == "chat") scrollChatToBottom = true; render() }
            }
        }
        override fun onFlowProgress(message: String) {
            prefs.edit().putString("flow_last_status", message).apply()
            main.post { if (!isFinishing) toast("Flow: $message") }
        }
        override fun onFlowVideoReady(uri: Uri) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                val completedPrompt = prefs.getString("flow_inflight_prompt", flowInFlightPrompt).orEmpty()
                if (saveGeneratedMedia(uri, "video", completedPrompt, "flow")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Видео Google Flow готово")
                        .put("mediaUri", uri.toString())
                        .put("mediaType", "video")
                        .put("prompt", completedPrompt)
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    toast("Flow: видео готово · результат добавлен в чат")
                }
                prefs.edit().remove("flow_inflight_prompt").apply()
                flowInFlightPrompt = ""
                if (currentTab == "chat" || currentTab == "gallery") {
                    if (currentTab == "chat") scrollChatToBottom = true
                    render()
                }
            }
        }
        override fun onZSkyProgress(message: String) {
            zskyLastStatus = message
            prefs.edit().putString("zsky_last_status", message).apply()
            main.post { if (!isFinishing && activeTool == "zsky") toast("ZSky: $message") }
        }
        override fun onZSkyVideoReady(uri: Uri) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (saveGeneratedMedia(uri, "video", "", "zsky")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Видео ZSky готово")
                        .put("mediaUri", uri.toString())
                        .put("mediaType", "video")
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    toast("ZSky: видео сохранено и добавлено в чат")
                }
                if (currentTab == "chat" || currentTab == "gallery") {
                    if (currentTab == "chat") scrollChatToBottom = true
                    render()
                }
            }
        }
        override fun onLoreMotionProgress(message: String) {
            loreMotionLastStatus = message
            prefs.edit().putString("loremotion_last_status", message).apply()
            main.post { if (!isFinishing && activeTool == "loremotion") toast("LoreMotion: $message") }
        }
        override fun onLoreMotionVideoReady(uri: Uri) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (saveGeneratedMedia(uri, "video", "", "loremotion")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Видео LoreMotion готово")
                        .put("mediaUri", uri.toString())
                        .put("mediaType", "video")
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    completeSiteTask("loremotion", uri)
                    toast("LoreMotion: видео сохранено и добавлено в чат")
                }
                if (currentTab == "chat" || currentTab == "gallery") {
                    if (currentTab == "chat") scrollChatToBottom = true
                    render()
                }
            }
        }
        override fun onBingProgress(message: String) {
            prefs.edit().putString("bing_last_status", message).apply()
        }
        override fun onBingError(message: String) {
            main.post {
                if (isFinishing || isDestroyed) return@post
                history.add(JSONObject().put("role", "assistant")
                    .put("content", "⚠️ Bing Image Creator: $message")
                    .put("created", System.currentTimeMillis()))
                saveHistory()
                toast("Bing: $message")
                render()
            }
        }
        override fun onBingImageReady(uri: Uri) {
            val completedPrompt = prefs.getString("bing_active_prompt", prefs.getString("bing_prompt", "")).orEmpty()
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (saveGeneratedMedia(uri, "image", completedPrompt, "bing")) {
                    history.add(JSONObject().put("role", "assistant").put("content", "Изображение Bing Image Creator готово")
                        .put("mediaUri", uri.toString()).put("mediaType", "image").put("mediaSource", "bing")
                        .put("prompt", completedPrompt).put("created", System.currentTimeMillis()))
                    saveHistory()
                    toast("Bing Image Creator: изображение сохранено и добавлено в чат")
                }
                if (currentTab == "chat" || currentTab == "gallery") {
                    if (currentTab == "chat") scrollChatToBottom = true
                    render()
                }
            }
        }
        override fun onPerchanceImageReady(uri: Uri) {
            val completedPrompt = prefs.getString("perchance_active_prompt", prefs.getString("perchance_prompt", "")).orEmpty()
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (saveGeneratedMedia(uri, "image", completedPrompt, "perchance")) {
                    history.add(JSONObject().put("role", "assistant")
                        .put("content", "Изображение Perchance готово")
                        .put("mediaUri", uri.toString())
                        .put("mediaType", "image")
                        .put("prompt", completedPrompt)
                        .put("created", System.currentTimeMillis()))
                    saveHistory()
                    toast("Perchance: изображение сохранено и добавлено в чат")
                }
                if (currentTab == "chat" || currentTab == "gallery") {
                    if (currentTab == "chat") scrollChatToBottom = true
                    render()
                }
            }
        }
    }

    private fun saveGeneratedMedia(uri: Uri, type: String, prompt: String = "", source: String = "flow"): Boolean {
        val key = "generated_media"
        val arr = JSONArray(prefs.getString(key, "[]") ?: "[]")
        for (i in 0 until arr.length()) if (arr.optJSONObject(i)?.optString("uri") == uri.toString()) return false
        arr.put(JSONObject().put("uri", uri.toString()).put("type", type).put("source", source).put("prompt", prompt).put("created", System.currentTimeMillis()))
        prefs.edit().putString(key, arr.toString()).apply()
        return true
    }

    private fun addPerchancePanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        card.addView(label("✧  PERCHANCE", 15, white, true))
        card.addView(label("Войди в Perchance один раз. После входа ASTRA отправит запрос в фоновую вкладку и сохранит готовую картинку.", 12, muted, false, 8))
        card.addView(actionButton("Открыть Perchance и войти", false, 44) {
            openGeneratorWebsite("https://perchance.org/aigen-rus-edit", "Perchance", "")
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        val prompt = EditText(this).apply {
            setTextColor(white); setHintTextColor(muted)
            hint = "Опиши изображение…"; minLines = 3; maxLines = 6
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = round(surface2, 14)
        }
        card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        card.addView(actionButton("Создать изображение", true, 46) {
            val value = prompt.text.toString().trim()
            if (value.isBlank()) toast("Сначала введи описание изображения.")
            else {
                prefs.edit().putString("perchance_prompt", value).apply()
                prefs.edit().putString("perchance_active_prompt", value).commit()
            ensurePerchancePanel(value)
            toast("Perchance: передаю промпт в генератор…")
            }
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(9) })
        card.addView(chip("Свернуть инструмент") { activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun addBingPanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        card.addView(label("✧  BING IMAGE CREATOR", 15, white, true))
        card.addView(label("Используется прежний Bing Image Creator: тот же сайт, та же последовательность автоматизации, ожидание результата и сохранение в Pictures/ASTRA/Bing. Войди в Microsoft один раз.", 12, muted, false, 8))
        card.addView(actionButton("Открыть Bing Image Creator и войти", false, 44) {
            ensureBingPanel()
            bingPanel?.showForLogin()
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        val prompt = EditText(this).apply {
            setTextColor(white); setHintTextColor(muted)
            hint = "Опиши изображение для Bing…"; minLines = 3; maxLines = 6
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = round(surface2, 14)
            setText(prefs.getString("bing_prompt", "").orEmpty())
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) { }
                override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
                    prefs.edit().putString("bing_prompt", text?.toString().orEmpty()).apply()
                }
                override fun afterTextChanged(editable: android.text.Editable?) { }
            })
        }
        card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        card.addView(actionButton("Создать изображение", true, 46) {
            val value = prompt.text.toString().trim()
            if (value.isBlank()) toast("Сначала введи описание изображения.")
            else {
                prefs.edit().putString("bing_prompt", value).putString("bing_active_prompt", value).commit()
                ensureBingPanel(value)
                toast("Bing Image Creator: передаю промпт в фоновую вкладку…")
            }
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(9) })
        card.addView(chip("Свернуть инструмент") { activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun addFlowPanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(label("✧  GOOGLE FLOW", 15, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(label("ВСТРОЕННЫЙ ИНСТРУМЕНТ", 8, green, true))
        card.addView(title)
        val tabs = LinearLayout(this).apply { gravity = Gravity.CENTER }
        listOf("prompt" to "Промпт", "generation" to "Генерация", "videos" to "Мои видео").forEach { (key, name) ->
            tabs.addView(chip(name, flowSection == key) {
                if (flowSection == "prompt") flowPrompt = flowPromptInput?.text?.toString().orEmpty()
                flowSection = key
                render()
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(4) })
        }
        card.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        when (flowSection) {
            "prompt" -> {
                card.addView(label("Соберём сильный запрос", 17, white, true, 15))
                card.addView(actionButton("Открыть Google Flow внутри ASTRA", false, 44) {
                    // Use the same in-app WebView and CookieManager as generation.
                    // Never hand authentication off to an external browser.
                    ensureFlowPanel("")
                    flowPanel?.showForLogin()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
                val prompt = EditText(this).apply {
                    setText(flowPrompt)
                    setTextColor(white); setHintTextColor(muted)
                    hint = "Опиши сцену, движение камеры, стиль и атмосферу…"
                    minLines = 4; maxLines = 7; textSize = 14f
                    gravity = Gravity.TOP
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = round(surface2, 14)
                }
                flowPromptInput = prompt
                card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                card.addView(actionButton("Сохранить промпт", true, 44) {
                    flowPrompt = prompt.text.toString().trim()
                    prefs.edit().putString("flow_prompt", flowPrompt).apply()
                    flowSection = "generation"
                    render()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(9) })
            }
            "generation" -> {
                card.addView(label(if (flowPrompt.isBlank()) "Сначала подготовим промпт." else flowPrompt, 13, muted, false, 15))
                card.addView(actionButton("Параметры проекта", false, 42) { showFlowSettings() },
                    LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
                card.addView(actionButton("Создать видео", true, 46) {
                    flowPrompt = flowPromptInput?.text?.toString()?.trim().orEmpty().ifBlank { flowPrompt }
                    prefs.edit().putString("flow_prompt", flowPrompt).apply()
                    if (flowPrompt.isBlank()) toast("Сначала введи промпт.")
                    else {
                        ensureFlowPanel()
                        flowInFlightPrompt = flowPrompt
                        prefs.edit().putString("flow_inflight_prompt", flowPrompt).commit()
                        flowPanel?.submitPrompt(flowPrompt)
                        toast("Передаю запрос Google Flow…")
                    }
                }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
            }
            else -> {
                val media = try { JSONArray(prefs.getString("generated_media", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
                val videos = (0 until media.length()).mapNotNull { media.optJSONObject(it) }.filter { it.optString("type") == "video" }
                if (videos.isEmpty()) {
                    card.addView(label("Готовые видео Flow будут собираться здесь автоматически.", 13, muted, false, 14))
                    card.addView(label("▣  Пока видео нет", 14, muted, true, 16))
                } else {
                    card.addView(label("Сохранённые видео · ${videos.size}", 13, muted, false, 12))
                    // Keep the video shelf independently scrollable. This prevents the
                    // chat ScrollView from swallowing gestures over tall video cards.
                    val videoList = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                    }
                    videos.asReversed().forEach { item ->
                        addMediaCard(videoList, Uri.parse(item.optString("uri")), "video", item.optLong("created"), false, item.optString("prompt"), item.optString("source", "flow"))
                    }
                    val videoScroll = ScrollView(this).apply {
                        isFillViewport = false
                        isNestedScrollingEnabled = true
                        clipToPadding = false
                        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                        setVerticalScrollBarEnabled(true)
                        addView(videoList, FrameLayout.LayoutParams(-1, -2))
                        setOnTouchListener { view, event ->
                            when (event.actionMasked) {
                                android.view.MotionEvent.ACTION_DOWN,
                                android.view.MotionEvent.ACTION_MOVE ->
                                    view.parent?.requestDisallowInterceptTouchEvent(true)
                                android.view.MotionEvent.ACTION_UP,
                                android.view.MotionEvent.ACTION_CANCEL ->
                                    view.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                            false
                        }
                    }
                    card.addView(videoScroll, LinearLayout.LayoutParams(-1, dp(440)).apply {
                        topMargin = dp(2)
                    })
                }
                card.addView(actionButton("Вернуться в чат", true, 42) {
                    flowSection = "prompt"; currentTab = "chat"; activeTool = ""; render()
                }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
            }
        }
        card.addView(chip("Свернуть инструмент") { activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }



    private fun ensureGoogleMusicPanel() {
        if (googleMusicPanel == null) {
            googleMusicPanel = GoogleMusicBrowserPanel(this, "", generatorListener)
            workerHost.addView(googleMusicPanel, FrameLayout.LayoutParams(-1, -1))
            SitePanelVisibility.hideForBackgroundAutomation(this, googleMusicPanel)
        }
        googleMusicPanel?.onHostResume()
    }

    private fun addGoogleMusicPanel(parent: LinearLayout) {
        googleMusicPrompt = prefs.getString("google_music_prompt", googleMusicPrompt).orEmpty()
        googleMusicLyrics = prefs.getString("google_music_lyrics", googleMusicLyrics).orEmpty()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(16), dp(14), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label("♫  GOOGLE MUSIC", 16, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(label("МУЗЫКА В ЧАТЕ", 9, green, true))
        card.addView(heading)
        card.addView(label("Создавай песни, не покидая чат ASTRA. Отдельная сессия Producer сохраняет вход и задание.", 13, muted, false, 12))
        val musicSessionExists = googleMusicPanel != null
        card.addView(actionButton(
            if (musicSessionExists) "Продолжить в Google Music" else "Открыть Google Music и войти",
            false, 44
        ) {
            // Reuse the existing WebView instance; do not recreate or reload the authenticated Producer page.
            ensureGoogleMusicPanel()
            googleMusicPanel?.showForLogin()
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        val prompt = EditText(this).apply {
            setText(googleMusicPrompt); setTextColor(white); setHintTextColor(muted)
            hint = "Промпт + стиль: идея, жанр, настроение, темп, инструменты, вокал…"
            minLines = 4; maxLines = 8; textSize = 14f; gravity = Gravity.TOP
            setPadding(dp(13), dp(12), dp(13), dp(12)); background = round(surface2, 14)
        }
        googleMusicPromptInput = prompt
        prompt.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                googleMusicPrompt = s?.toString().orEmpty()
                prefs.edit().putString("google_music_prompt", googleMusicPrompt).apply()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val lyrics = EditText(this).apply {
            setText(googleMusicLyrics); setTextColor(white); setHintTextColor(muted)
            hint = "Текст песни целиком (необязательно)…"
            minLines = 4; maxLines = 10; textSize = 14f; gravity = Gravity.TOP
            setPadding(dp(13), dp(12), dp(13), dp(12)); background = round(surface2, 14)
        }
        googleMusicLyricsInput = lyrics
        lyrics.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                googleMusicLyrics = s?.toString().orEmpty()
                prefs.edit().putString("google_music_lyrics", googleMusicLyrics).apply()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        card.addView(lyrics, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        card.addView(actionButton("Создать песню", true, 48) {
            googleMusicPrompt = googleMusicPromptInput?.text?.toString()?.trim().orEmpty()
            googleMusicLyrics = googleMusicLyricsInput?.text?.toString()?.trim().orEmpty()
            if (googleMusicPrompt.isBlank()) {
                toast("Введи идею и стиль песни.")
            } else {
                val combined = if (googleMusicLyrics.isBlank()) googleMusicPrompt
                    else googleMusicPrompt + "\\n\\nLyrics:\\n" + googleMusicLyrics
                prefs.edit().putString("google_music_prompt", googleMusicPrompt)
                    .putString("google_music_lyrics", googleMusicLyrics)
                    .putString("google_music_inflight_prompt", combined)
                    .remove("google_music_submitted_at").commit()
                ensureGoogleMusicPanel()
                googleMusicPanel?.submitPrompt(combined)
                toast("Передаю песню в Google Music. Можно свернуть ASTRA.")
            }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
        card.addView(label(prefs.getString("google_music_last_status", "Задание будет отслеживаться в фоновой сессии.") ?: "", 11, muted, false, 8))
        card.addView(chip("Свернуть инструмент") { googleMusicPanel?.onHostPause(); activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun addGoogle2Panel(parent: LinearLayout) {
        google2Prompt = prefs.getString("google2_prompt", google2Prompt).orEmpty()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(label("✧  GOOGLE 2", 15, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(label("ВСТРОЕННЫЙ ИНСТРУМЕНТ", 8, green, true))
        card.addView(title)
        val tabs = LinearLayout(this).apply { gravity = Gravity.CENTER }
        listOf("prompt" to "Промпт", "generation" to "Генерация", "videos" to "Мои видео").forEach { (key, name) ->
            tabs.addView(chip(name, google2Section == key) {
                if (google2Section == "prompt") google2Prompt = google2PromptInput?.text?.toString().orEmpty()
                google2Section = key
                render()
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(4) })
        }
        card.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        when (google2Section) {
            "prompt" -> {
                card.addView(label("Тот же Google Flow · второй аккаунт", 17, white, true, 15))
                card.addView(actionButton("Открыть Google 2 внутри ASTRA", false, 44) {
                    ensureGoogle2Panel()
                    google2Panel?.showForLogin()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
                val prompt = EditText(this).apply {
                    setText(google2Prompt)
                    setTextColor(white); setHintTextColor(muted)
                    hint = "Опиши сцену, движение камеры, стиль и атмосферу…"
                    minLines = 4; maxLines = 7; textSize = 14f; gravity = Gravity.TOP
                    setPadding(dp(12), dp(12), dp(12), dp(12)); background = round(surface2, 14)
                }
                google2PromptInput = prompt
                // Keep the visible editor and persisted draft in sync, including deletion.
                prompt.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { }
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        google2Prompt = s?.toString().orEmpty()
                        prefs.edit().putString("google2_prompt", google2Prompt).apply()
                    }
                    override fun afterTextChanged(s: android.text.Editable?) { }
                })
                card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                card.addView(actionButton("Сохранить промпт", true, 44) {
                    google2Prompt = prompt.text.toString().trim()
                    prefs.edit().putString("google2_prompt", google2Prompt).apply()
                    google2Section = "generation"; render()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(9) })
            }
            "generation" -> {
                card.addView(label(if (google2Prompt.isBlank()) "Сначала подготовим промпт." else google2Prompt, 13, muted, false, 15))
                card.addView(actionButton("Открыть Google 2 / войти во второй аккаунт", false, 44) {
                    ensureGoogle2Panel(); google2Panel?.showForLogin()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
                card.addView(actionButton("Создать видео", true, 46) {
                    google2Prompt = google2PromptInput?.text?.toString()?.trim().orEmpty()
                    prefs.edit().putString("google2_prompt", google2Prompt).apply()
                    if (google2Prompt.isBlank()) toast("Сначала введи промпт.")
                    else {
                        ensureGoogle2Panel()
                        prefs.edit().putString("google2_inflight_prompt", google2Prompt).commit()
                        google2Panel?.submitPrompt(google2Prompt)
                        toast("Передаю запрос Google 2…")
                    }
                }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
            }
            else -> {
                val media = try { JSONArray(prefs.getString("generated_media", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
                val videos = (0 until media.length()).mapNotNull { media.optJSONObject(it) }.filter { it.optString("type") == "video" && it.optString("source") == "google2" }
                if (videos.isEmpty()) card.addView(label("Готовые видео Google 2 будут собираться здесь автоматически.", 13, muted, false, 14))
                else {
                    card.addView(label("Сохранённые видео · ${videos.size}", 13, muted, false, 12))
                    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    videos.asReversed().forEach { item ->
                        addMediaCard(list, Uri.parse(item.optString("uri")), "video", item.optLong("created"), false, item.optString("prompt"), "google2")
                    }
                    val scroll = ScrollView(this).apply {
                        isFillViewport = false; isNestedScrollingEnabled = true
                        addView(list, FrameLayout.LayoutParams(-1, -2))
                    }
                    card.addView(scroll, LinearLayout.LayoutParams(-1, dp(440)))
                }
                card.addView(actionButton("Вернуться в чат", true, 42) {
                    google2Section = "prompt"; currentTab = "chat"; activeTool = ""; render()
                }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
            }
        }
        card.addView(chip("Свернуть инструмент") { google2Panel?.onHostPause(); activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun addGoogle3Panel(parent: LinearLayout) {
        google3Prompt = prefs.getString("google3_prompt", google3Prompt).orEmpty()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(label("✧  GOOGLE 3", 15, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(label("ВСТРОЕННЫЙ ИНСТРУМЕНТ", 8, green, true))
        card.addView(title)
        val tabs = LinearLayout(this).apply { gravity = Gravity.CENTER }
        listOf("prompt" to "Промпт", "generation" to "Генерация", "videos" to "Мои видео").forEach { (key, name) ->
            tabs.addView(chip(name, google3Section == key) {
                if (google3Section == "prompt") google3Prompt = google3PromptInput?.text?.toString().orEmpty()
                google3Section = key
                render()
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(4) })
        }
        card.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        when (google3Section) {
            "prompt" -> {
                card.addView(label("Тот же Google Flow · третий аккаунт", 17, white, true, 15))
                card.addView(actionButton("Открыть Google 3 внутри ASTRA", false, 44) {
                    ensureGoogle3Panel()
                    google3Panel?.showForLogin()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
                val prompt = EditText(this).apply {
                    setText(google3Prompt)
                    setTextColor(white); setHintTextColor(muted)
                    hint = "Опиши сцену, движение камеры, стиль и атмосферу…"
                    minLines = 4; maxLines = 7; textSize = 14f; gravity = Gravity.TOP
                    setPadding(dp(12), dp(12), dp(12), dp(12)); background = round(surface2, 14)
                }
                google3PromptInput = prompt
                // Keep the visible editor and persisted draft in sync, including deletion.
                prompt.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { }
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        google3Prompt = s?.toString().orEmpty()
                        prefs.edit().putString("google3_prompt", google3Prompt).apply()
                    }
                    override fun afterTextChanged(s: android.text.Editable?) { }
                })
                card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                card.addView(actionButton("Сохранить промпт", true, 44) {
                    google3Prompt = prompt.text.toString().trim()
                    prefs.edit().putString("google3_prompt", google3Prompt).apply()
                    google3Section = "generation"; render()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(9) })
            }
            "generation" -> {
                card.addView(label(if (google3Prompt.isBlank()) "Сначала подготовим промпт." else google3Prompt, 13, muted, false, 15))
                card.addView(actionButton("Открыть Google 3 / войти в третий аккаунт", false, 44) {
                    ensureGoogle3Panel(); google3Panel?.showForLogin()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
                card.addView(actionButton("Создать видео", true, 46) {
                    google3Prompt = google3PromptInput?.text?.toString()?.trim().orEmpty()
                    prefs.edit().putString("google3_prompt", google3Prompt).apply()
                    if (google3Prompt.isBlank()) toast("Сначала введи промпт.")
                    else {
                        ensureGoogle3Panel()
                        prefs.edit().putString("google3_inflight_prompt", google3Prompt).commit()
                        google3Panel?.submitPrompt(google3Prompt)
                        toast("Передаю запрос Google 3…")
                    }
                }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
            }
            else -> {
                val media = try { JSONArray(prefs.getString("generated_media", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
                val videos = (0 until media.length()).mapNotNull { media.optJSONObject(it) }.filter { it.optString("type") == "video" && it.optString("source") == "google3" }
                if (videos.isEmpty()) card.addView(label("Готовые видео Google 3 будут собираться здесь автоматически.", 13, muted, false, 14))
                else {
                    card.addView(label("Сохранённые видео · ${videos.size}", 13, muted, false, 12))
                    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    videos.asReversed().forEach { item ->
                        addMediaCard(list, Uri.parse(item.optString("uri")), "video", item.optLong("created"), false, item.optString("prompt"), "google3")
                    }
                    val scroll = ScrollView(this).apply {
                        isFillViewport = false; isNestedScrollingEnabled = true
                        addView(list, FrameLayout.LayoutParams(-1, -2))
                    }
                    card.addView(scroll, LinearLayout.LayoutParams(-1, dp(440)))
                }
                card.addView(actionButton("Вернуться в чат", true, 42) {
                    google3Section = "prompt"; currentTab = "chat"; activeTool = ""; render()
                }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
            }
        }
        card.addView(chip("Свернуть инструмент") { google3Panel?.onHostPause(); activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun addAlicePanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        card.addView(label("✧  ALICE · ОЖИВЛЕНИЕ КАРТИН", 15, white, true))
        card.addView(label("Выбери фото прямо здесь и введи промпт. Alice будет работать в скрытом WebView, не открывая свою вкладку поверх чата.", 12, muted, false, 8))
        card.addView(actionButton("Открыть Alice и войти", false, 44) {
            ensureAlicePanel()
            alicePanel?.showForLogin()
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        val prompt = EditText(this).apply {
            setTextColor(white); setHintTextColor(muted)
            hint = "Опиши, как оживить картину…"
            setText(prefs.getString("alice_last_prompt", "").orEmpty())
            minLines = 3; maxLines = 6; textSize = 14f
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = round(surface2, 14)
        }
        alicePromptInput = prompt
        card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        card.addView(label(aliceSelectedImageUri?.let { "Фото выбрано · готово к отправке" } ?: "Фото ещё не выбрано", 11, if (aliceSelectedImageUri != null) green else muted, false, 6))
        card.addView(actionButton("Выбрать фото из галереи", false, 44) {
            prefs.edit().putString("alice_last_prompt", prompt.text.toString()).apply()
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            try { startActivityForResult(pick, REQUEST_PICK_ALICE_IMAGE) }
            catch (_: Exception) { toast("Не удалось открыть галерею.") }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        card.addView(actionButton("Оживить изображение", true, 46) {
            val value = prompt.text.toString().trim()
            val image = aliceSelectedImageUri
            if (image == null) toast("Сначала выбери фотографию в галерее.")
            else if (value.isBlank()) toast("Сначала опиши желаемое движение.")
            else {
                prefs.edit().putString("alice_last_prompt", value).commit()
                ensureAlicePanel()
                alicePanel?.submitImageAndPrompt(image, value)
                aliceSelectedImageUri = null
                currentTab = "chat"; activeTool = "alice"; scrollChatToBottom = true
                render()
                toast("Alice: отправляю фото и промпт в фоновом режиме…")
            }
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(9) })
        card.addView(chip("Свернуть инструмент") { alicePanel?.minimizeAlice(); activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun addZSkyPanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(label("✧  ZSKY", 15, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(label("ВСТРОЕННЫЙ ИНСТРУМЕНТ", 8, green, true))
        card.addView(title)
        val tabs = LinearLayout(this).apply { gravity = Gravity.CENTER }
        listOf("prompt" to "Промпт", "generation" to "Генерация", "videos" to "Мои видео").forEach { (key, name) ->
            tabs.addView(chip(name, zskySection == key) {
                if (zskySection == "prompt") zskyPrompt = zskyPromptInput?.text?.toString().orEmpty()
                zskySection = key
                render()
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(4) })
        }
        card.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        when (zskySection) {
            "prompt" -> {
                card.addView(label("Сохраняем прежний вход ZSky", 17, white, true, 15))
                card.addView(actionButton("Открыть ZSky внутри ASTRA", false, 44) {
                    ensureZSkyPanel()
                    zskyPanel?.showForLogin()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
                val prompt = EditText(this).apply {
                    setText(zskyPrompt)
                    setTextColor(white); setHintTextColor(muted)
                    hint = "Опиши сцену для ZSky…"
                    minLines = 4; maxLines = 7; textSize = 14f; gravity = Gravity.TOP
                    setPadding(dp(12), dp(12), dp(12), dp(12)); background = round(surface2, 14)
                }
                zskyPromptInput = prompt
                card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                card.addView(actionButton("Сохранить промпт", true, 44) {
                    zskyPrompt = prompt.text.toString().trim()
                    prefs.edit().putString("zsky_prompt", zskyPrompt).apply()
                    zskySection = "generation"; render()
                }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(9) })
            }
            "generation" -> {
                card.addView(label(if (zskyPrompt.isBlank()) "Сначала подготовим промпт." else zskyPrompt, 13, muted, false, 12))
                card.addView(label("Состояние: $zskyLastStatus", 12, green, false, 8))
                card.addView(actionButton("Открыть ZSky / войти", false, 42) {
                    ensureZSkyPanel()
                    zskyPanel?.showForLogin()
                }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
                card.addView(actionButton("Создать видео", true, 46) {
                    if (zskyPrompt.isBlank()) toast("Сначала введи промпт.")
                    else {
                        prefs.edit().putString("zsky_prompt", zskyPrompt).apply()
                        ensureZSkyPanel()
                        zskyPanel?.submitPrompt(zskyPrompt)
                        zskyLastStatus = "Промпт передан ZSky"
                        toast("Передаю запрос ZSky…")
                    }
                }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
            }
            else -> {
                val media = try { JSONArray(prefs.getString("generated_media", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
                val videos = (0 until media.length()).mapNotNull { media.optJSONObject(it) }.filter { it.optString("type") == "video" }
                if (videos.isEmpty()) card.addView(label("Готовые видео ZSky появятся здесь после загрузки.", 13, muted, false, 14))
                else {
                    card.addView(label("Сохранённые видео · ${videos.size}", 13, muted, false, 12))
                    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    videos.asReversed().forEach { item -> addMediaCard(list, Uri.parse(item.optString("uri")), "video", item.optLong("created"), false, item.optString("prompt"), item.optString("source", "flow")) }
                    val scroll = ScrollView(this).apply {
                        isFillViewport = false; isNestedScrollingEnabled = true
                        addView(list, FrameLayout.LayoutParams(-1, -2))
                    }
                    card.addView(scroll, LinearLayout.LayoutParams(-1, dp(440)))
                }
                card.addView(actionButton("Вернуться в чат", true, 42) {
                    zskySection = "prompt"; currentTab = "chat"; activeTool = ""; render()
                }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
            }
        }
        card.addView(chip("Свернуть инструмент") { zskyPanel?.hideForChat(); activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(10) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }


    private fun addLoreMotionPanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(14), dp(13), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(label("✧  LOREMOTION", 15, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(label("ВСТРОЕННЫЙ САЙТ", 8, green, true))
        card.addView(title)
        card.addView(label("Войди на сайте один раз и выбери модель, формат, качество и длительность. ASTRA не меняет эти параметры.", 13, muted, false, 12))
        card.addView(actionButton("Открыть LoreMotion / войти / настроить", false, 44) {
            ensureLoreMotionPanel()
            loreMotionPanel?.showForLogin()
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        val prompt = EditText(this).apply {
            setText(loreMotionPrompt)
            setTextColor(white); setHintTextColor(muted)
            hint = "Опиши видео для LoreMotion…"
            minLines = 3; maxLines = 6; textSize = 14f; gravity = Gravity.TOP
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = round(surface2, 14)
        }
        loreMotionPromptInput = prompt
        card.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        card.addView(label("Состояние: $loreMotionLastStatus", 12, green, false, 8))
        card.addView(actionButton("Создать видео в LoreMotion", true, 46) {
            loreMotionPrompt = prompt.text.toString().trim()
            if (loreMotionPrompt.isBlank()) toast("Сначала введи промпт.")
            else {
                prefs.edit().putString("loremotion_prompt", loreMotionPrompt).apply()
                beginSiteTask("loremotion", loreMotionPrompt)
                ensureLoreMotionPanel()
                loreMotionPanel?.submitPrompt(loreMotionPrompt)
                loreMotionLastStatus = "Промпт передан сайту"
                toast("Передаю промпт LoreMotion…")
            }
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        card.addView(actionButton("← Вернуться в чат", false, 42) {
            loreMotionPanel?.hideForChat()
            activeTool = ""
            render()
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        card.addView(label("После генерации ASTRA сохранит MP4 в Movies/ASTRA/LoreMotion, добавит его в чат и галерею. Автоматическое управление сайтом зависит от доступности его элементов.", 11, muted, false, 9))
        card.addView(chip("Свернуть инструмент") {
            loreMotionPanel?.hideForChat()
            activeTool = ""
            render()
        }, LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(8) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun addPillowPanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(15), dp(14), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        card.addView(label("✦  PILLOW STUDIO · PHOTO LAB", 15, white, true))
        card.addView(label("Полноценная локальная фотолаборатория. Обработка выполняется на телефоне.", 12, muted, false, 7))
        card.addView(actionButton("Выбрать изображение", false, 44) { pickImageForPillow() },
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(12) })
        pillowSourceUri?.let { source ->
            card.addView(label("Оригинал", 12, green, true, 10))
            val preview = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageURI(source)
                background = round(Color.rgb(8, 10, 17), 12)
            }
            card.addView(preview, LinearLayout.LayoutParams(-1, dp(180)).apply { topMargin = dp(6) })
        }

        card.addView(label("РЕЗУЛЬТАТ ОБРАБОТКИ", 12, green, true, 12))
        pillowResultPreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = round(Color.rgb(8, 10, 17), 12)
            pillowResultFile?.takeIf { it.exists() }?.let { setImageURI(Uri.fromFile(it)) }
        }
        card.addView(pillowResultPreview, LinearLayout.LayoutParams(-1, dp(190)).apply { topMargin = dp(6) })
        pillowResultTitle = label(pillowResultFile?.takeIf { it.exists() }?.let { "Результат · ${it.length()/1024} KB" } ?: "Здесь появится обработанное изображение", 11, muted, true, 5)
        card.addView(pillowResultTitle!!)
        card.addView(actionButton("Сохранить результат", false, 40) {
            pillowResultFile?.takeIf { it.exists() }?.let { saveMediaCopy(Uri.fromFile(it), "image") }
                ?: toast("Сначала обработай изображение.")
        }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })

        card.addView(label("АВТОУЛУЧШЕНИЕ", 11, cyan, true, 14))
        card.addView(actionButton(
            if (pillowAutoEnhance) "✦ Автоулучшение включено" else "Автоулучшение выключено",
            pillowAutoEnhance, 42
        ) {
            pillowAutoEnhance = !pillowAutoEnhance
            previewPillowSettings()
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
        card.addView(label("Автоматическая мягкая коррекция света, тонального диапазона, цвета и резкости. Ручные настройки применяются поверх неё.", 11, muted, false, 5))

        card.addView(label("ФИЛЬТРЫ", 11, cyan, true, 14))
        val filterNames = linkedMapOf(
            "Original" to "Оригинал", "Cinema" to "Кино", "Neon" to "Неон",
            "Warm Film" to "Тёплая плёнка", "Cold Noir" to "Холодный нуар",
            "Vintage" to "Винтаж", "Horror" to "Хоррор", "Mono" to "Ч/Б"
        )
        card.addView(actionButton("Фильтр: ${filterNames[pillowFilter] ?: "Оригинал"} · выбрать", false, 42) {
            val keys = filterNames.keys.toList()
            AlertDialog.Builder(this).setTitle("Стиль обработки")
                .setItems(filterNames.values.toTypedArray()) { _, which ->
                    pillowFilter = keys[which]
                    previewPillowSettings()
                }.setNegativeButton("Отмена", null).show().also { styleDialog(it) }
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })

        card.addView(label("УЛУЧШЕНИЕ ИЗОБРАЖЕНИЯ", 11, cyan, true, 14))
        card.addView(pillowSlider("Яркость", pillowBrightness) { pillowBrightness = it })
        card.addView(pillowSlider("Контраст", pillowContrast) { pillowContrast = it })
        card.addView(pillowSlider("Насыщенность", pillowSaturation) { pillowSaturation = it })
        card.addView(pillowSlider("Резкость", pillowSharpness) { pillowSharpness = it })

        card.addView(label("КАДРИРОВАНИЕ И ПОВОРОТ", 11, cyan, true, 14))
        val cropNames = linkedMapOf("none" to "Без обрезки", "square" to "Квадрат 1:1", "portrait" to "Портрет 4:5", "landscape" to "Широкий 16:9")
        card.addView(actionButton("Обрезка: ${cropNames[pillowCrop] ?: "Без обрезки"}", false, 40) {
            val keys = cropNames.keys.toList()
            AlertDialog.Builder(this).setTitle("Центральная обрезка")
                .setItems(cropNames.values.toTypedArray()) { _, which ->
                    pillowCrop = keys[which]
                    previewPillowSettings()
                }.setNegativeButton("Отмена", null).show().also { styleDialog(it) }
        }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        val transformRow = LinearLayout(this).apply { gravity = Gravity.CENTER }
        transformRow.addView(chip("↶ Поворот 90°") { pillowRotate = (pillowRotate + 90) % 360; previewPillowSettings() },
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(5) })
        transformRow.addView(chip("Сбросить настройки") {
            pillowBrightness = 100; pillowContrast = 100; pillowSaturation = 100
            pillowSharpness = 100; pillowFilter = "Original"; pillowRotate = 0; pillowCrop = "none"; pillowAutoEnhance = true
            previewPillowSettings()
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        card.addView(transformRow, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })

        val widthInput = EditText(this).apply {
            setTextColor(white); setHintTextColor(muted)
            hint = "Максимальная ширина"
            setText(pillowMaxWidth.toString())
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = round(surface2, 12)
        }
        card.addView(label("МАКСИМАЛЬНАЯ ШИРИНА · ПРОПОРЦИИ СОХРАНЯЮТСЯ", 10, muted, true, 14))
        card.addView(widthInput, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(5) })
        pillowApplyButton = actionButton(if (pillowBusy) "Обрабатываю…" else "Применить обработку", true, 46) {
            val uri = pillowSourceUri
            val maxWidth = widthInput.text.toString().toIntOrNull()
            if (uri == null) toast("Сначала выбери изображение.")
            else if (maxWidth == null || maxWidth !in 64..8192) toast("Ширина должна быть от 64 до 8192 пикселей.")
            else { pillowMaxWidth = maxWidth; runPillowProcess(uri, maxWidth) }
        }.apply { isEnabled = !pillowBusy }
        card.addView(pillowApplyButton, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(10) })
        pillowStatusView = label(pillowStatus, 12, if (pillowBusy) cyan else muted, false, 10)
        card.addView(pillowStatusView!!)
        pillowMetricsView = label(pillowMetrics, 11, green, true, 6)
        if (pillowMetrics.isNotBlank()) card.addView(pillowMetricsView!!)
        card.addView(chip("Свернуть инструмент") { activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(12) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
    }

    private fun previewPillowSettings() {
        val uri = pillowSourceUri ?: return
        if (pillowBusy) return
        runPillowProcess(uri, pillowMaxWidth)
    }

    private fun pillowSlider(title: String, initial: Int, changed: (Int) -> Unit): View {
        val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val valueLabel = label("$title · $initial%", 11, muted, false)
        block.addView(valueLabel)
        val seek = SeekBar(this).apply {
            max = 200
            progress = initial.coerceIn(0, 200)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    valueLabel.text = "$title · $value%"
                    if (fromUser) changed(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) { previewPillowSettings() }
            })
        }
        block.addView(seek, LinearLayout.LayoutParams(-1, dp(34)))
        return block
    }

    private fun pickImageForPillow() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent, REQUEST_PICK_IMAGE) }
        catch (_: Exception) { toast("Не удалось открыть выбор изображения.") }
    }

    private fun runPillowProcess(uri: Uri, maxWidth: Int) {
        if (pillowBusy) return
        pillowBusy = true
        pillowStatus = "Обработка фильтра, коррекции и размера…"
        pillowMetrics = ""
        pillowStatusView?.text = pillowStatus
        pillowStatusView?.setTextColor(cyan)
        pillowMetricsView?.text = ""
        pillowApplyButton?.text = "Обрабатываю…"
        pillowApplyButton?.isEnabled = false
        worker.execute {
            var output: java.io.File? = null
            var resultText = ""
            var metricsText = ""
            var failure: String? = null
            var input: java.io.File? = null
            try {
                input = java.io.File(cacheDir, "pillow_input_" + System.currentTimeMillis())
                val sourceFile = if (uri.scheme == "file") {
                    uri.path?.let { java.io.File(it) }?.takeIf { it.isFile && it.canRead() }
                        ?: throw Exception("Локальный файл кадра не найден или недоступен: ${uri.lastPathSegment ?: "unknown"}")
                } else null
                if (sourceFile != null) {
                    sourceFile.inputStream().use { stream ->
                        input.outputStream().use { out -> stream.copyTo(out) }
                    }
                } else {
                    contentResolver.openInputStream(uri).use { stream ->
                        if (stream == null) throw Exception("Не удалось прочитать исходное изображение из хранилища.")
                        input.outputStream().use { out -> stream.copyTo(out) }
                    }
                }
                val directory = java.io.File(filesDir, "pillow-studio").apply { mkdirs() }
                output = java.io.File(directory, "ASTRA_Pillow_" + System.currentTimeMillis() + ".jpg")
                val module = Python.getInstance().getModule("pillow_tools")
                val response = module.callAttr(
                    "process_image", input.absolutePath, output.absolutePath, maxWidth,
                    pillowBrightness, pillowContrast, pillowSaturation, pillowSharpness,
                    pillowFilter, pillowRotate, pillowCrop, pillowAutoEnhance
                ).toString()
                val details = JSONObject(response)
                if (!details.optBoolean("ok")) throw Exception(details.optString("error", "Pillow не смог обработать изображение."))
                resultText = "Готово: ${details.optInt("width")} × ${details.optInt("height")} px · JPEG"
                val before = details.optLong("original_bytes")
                val after = details.optLong("output_bytes")
                val saved = details.optLong("saved_bytes")
                val percent = details.optDouble("saved_percent")
                metricsText = "До: ${before / 1024} KB · После: ${after / 1024} KB · Экономия: ${saved / 1024} KB (${percent}%)"
            } catch (e: Exception) {
                failure = e.message ?: "Неизвестная ошибка обработки."
                output?.delete()
            } finally {
                input?.delete()
            }
            main.post {
                pillowBusy = false
                if (failure == null && output != null && output.exists()) {
                    pillowResultFile = output
                    pillowStatus = resultText
                    pillowMetrics = metricsText
                    toast("Pillow Studio: обработка завершена.")
                } else {
                    pillowStatus = "Ошибка: ${failure ?: "не удалось создать результат"}"
                    toast(pillowStatus)
                }
                pillowStatusView?.text = pillowStatus
                pillowStatusView?.setTextColor(if (failure == null) green else muted)
                pillowMetricsView?.text = pillowMetrics
                pillowResultFile?.takeIf { it.exists() }?.let { file ->
                    pillowResultPreview?.setImageURI(Uri.fromFile(file))
                    pillowResultTitle?.text = "Результат · ${file.length()/1024} KB"
                }
                pillowApplyButton?.text = "Применить обработку"
                pillowApplyButton?.isEnabled = true
            }
        }
    }

    private fun openGeneratorWebsite(url: String, title: String, prompt: String) {
        val intent = Intent(this, BrowserEngineActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            putExtra("url", url)
            putExtra("title", title)
            putExtra("prompt", prompt)
        }
        startActivity(intent)
    }

    private fun buildGallery(): View {
        val page = pageColumn()
        page.addView(label("ТВОЯ БИБЛИОТЕКА", 10, violet, true))
        page.addView(label("Галерея", 27, white, true, 5))
        page.addView(label("Результаты генерации Flow и Perchance.", 13, muted, false, 4))
        val items = try { JSONArray(prefs.getString("generated_media", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        page.addView(actionButton("＋  Добавить видео с телефона", true, 46) { pickVideoFromPhone() },
            LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(10); bottomMargin = dp(5) })
        page.addView(actionButton("Открыть «Мои видео» Flow", false, 42) {
            currentTab = "chat"; activeTool = "flow"; scrollChatToBottom = true; flowSection = "videos"; render()
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8); bottomMargin = dp(8) })
        if (items.length() == 0) page.addView(emptyCard("▧", "Здесь появятся готовые видео и изображения."))
        for (i in items.length() - 1 downTo 0) {
            val item = items.optJSONObject(i) ?: continue
            val uri = Uri.parse(item.optString("uri"))
            val type = item.optString("type")
            addMediaCard(page, uri, type, item.optLong("created"), false, item.optString("prompt"), item.optString("source", "flow"))
        }
        // The gallery content must scroll independently between the top bar and bottom navigation.
        return ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setVerticalScrollBarEnabled(false)
            addView(page, FrameLayout.LayoutParams(-1, -2))
        }
    }

    private fun addAudioCard(parent: LinearLayout, uri: Uri, created: Long, title: String, source: String) {
        val item = try { JSONArray(prefs.getString("generated_media", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        var artwork = ""
        for (i in 0 until item.length()) {
            val entry = item.optJSONObject(i) ?: continue
            if (entry.optString("uri") == uri.toString()) { artwork = entry.optString("artworkPath"); break }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = round(surface, 18)
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = round(surface2, 12)
            if (artwork.isNotBlank() && java.io.File(artwork).exists()) setImageURI(Uri.fromFile(java.io.File(artwork)))
            else setImageResource(android.R.drawable.ic_media_play)
        }
        row.addView(cover, LinearLayout.LayoutParams(dp(76), dp(76)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
        info.addView(label(title.ifBlank { "Новая песня" }, 15, white, true))
        info.addView(label("Google Music · аудиозапись", 11, muted, false, 4))
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        lateinit var play: TextView
        play = actionButton("▶", true, 44) { playGalleryTrack(uri, play) }
        row.addView(play, LinearLayout.LayoutParams(dp(58), dp(44)))
        card.addView(row)
        card.addView(label(if (created > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(created)) else "Сохранено в ASTRA", 10, muted, false, 8))
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        actions.addView(chip("Поделиться") { shareMedia(uri, "audio") }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(5) })
        actions.addView(chip("Убрать") { removeMediaFromLibrary(uri) }, LinearLayout.LayoutParams(0, dp(34), 1f))
        card.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun playGalleryTrack(uri: Uri, button: TextView) {
        try {
            if (galleryMusicUri == uri && galleryMusicPlayer?.isPlaying == true) {
                galleryMusicPlayer?.pause(); button.text = "▶"; return
            }
            galleryMusicPlayer?.release()
            galleryMusicPlayer = android.media.MediaPlayer().apply {
                setDataSource(this@MainActivity, uri)
                setOnPreparedListener { it.start(); button.text = "Ⅱ" }
                setOnCompletionListener { button.text = "▶"; it.seekTo(0) }
                setOnErrorListener { _, _, _ -> button.text = "▶"; toast("Не удалось воспроизвести аудио"); true }
                prepareAsync()
            }
            galleryMusicUri = uri
            button.text = "…"
        } catch (e: Exception) { toast("Ошибка воспроизведения: ${e.message}") }
    }

    private fun addMediaCard(parent: LinearLayout, uri: Uri, type: String, created: Long, compact: Boolean, prompt: String = "", source: String = "flow") {
        if (type == "audio") { addAudioCard(parent, uri, created, prompt, source); return }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(9), dp(9), dp(10))
            background = round(surface, 18)
            isClickable = true
            isFocusable = true
            setOnClickListener { openMediaViewer(uri, type) }
        }
        val preview = FrameLayout(this).apply {
            background = round(Color.rgb(8, 10, 17), 13)
            clipToOutline = true
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = if (type == "video") "Кадр видео Flow" else "Изображение Perchance"
        }
        var bitmap: Bitmap? = null
        var mediaWidth = 16
        var mediaHeight = 9
        try {
            if (type == "video") {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(this@MainActivity, uri)
                    mediaWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 16
                    mediaHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 9
                    val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (rotation == 90 || rotation == 270) {
                        val swap = mediaWidth; mediaWidth = mediaHeight; mediaHeight = swap
                    }
                    bitmap = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally { retriever.release() }
            } else {
                @Suppress("DEPRECATION")
                bitmap = android.provider.MediaStore.Images.Media.getBitmap(contentResolver, uri)
                bitmap?.let { mediaWidth = it.width; mediaHeight = it.height }
            }
        } catch (_: Exception) { }
        if (bitmap != null) thumb.setImageBitmap(bitmap)
        else {
            thumb.setBackgroundColor(Color.rgb(30, 34, 49))
            thumb.setImageResource(android.R.drawable.ic_media_play)
            thumb.scaleType = ImageView.ScaleType.CENTER
        }
        // Keep the source aspect ratio visible: portrait clips are no longer forced into a landscape frame.
        thumb.scaleType = if (type == "video") ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        preview.addView(thumb, FrameLayout.LayoutParams(-1, -1))
        if (type == "video") {
            val play = TextView(this).apply {
                text = "▶"
                textSize = 24f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = round(Color.argb(175, 18, 20, 30), 40)
            }
            preview.addView(play, FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))
        }
        val availableWidth = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - dp(58)
        val maxPreviewHeight = dp(if (compact) 330 else 390)
        val safeWidth = availableWidth.coerceAtLeast(dp(160))
        val ratio = (mediaWidth.toFloat() / mediaHeight.coerceAtLeast(1)).coerceIn(0.35f, 2.4f)
        val previewHeight: Int
        val previewWidth: Int
        if (ratio < 1f) {
            previewHeight = minOf(maxPreviewHeight, (safeWidth / ratio).toInt())
            previewWidth = minOf(safeWidth, (previewHeight * ratio).toInt())
        } else {
            previewWidth = safeWidth
            previewHeight = minOf(maxPreviewHeight, (safeWidth / ratio).toInt())
        }
        val previewParams = LinearLayout.LayoutParams(previewWidth, previewHeight).apply {
            gravity = Gravity.CENTER
        }
        card.addView(preview, previewParams)
        val date = if (created > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(created)) else "Сохранено в ASTRA"
        val sourceTitle = when (source) { "alice" -> "Видео Alice"; "phone" -> "Видео с телефона"; "perchance" -> "Изображение Perchance"; "loremotion" -> "Видео LoreMotion"; "zsky" -> "Видео ZSky"; else -> if (type == "video") "Видео Google Flow" else "Изображение" }
        card.addView(label(if (type == "video") "▶  $sourceTitle" else "▧  $sourceTitle", 14, white, true, 5))
        card.addView(label("$date  ·  Нажми, чтобы открыть", 11, muted, false, 2))
        if (prompt.isNotBlank()) {
            card.addView(label("Промпт", 11, cyan, true, 7))
            card.addView(label(prompt, 12, white, false, 4))
            card.addView(chip("Копировать промпт") {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Промпт генерации", prompt))
                toast("Промпт скопирован")
            }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(5) })
        }
        val actions = LinearLayout(this).apply { gravity = Gravity.END; setPadding(0, dp(8), 0, 0) }
        actions.addView(chip("Поделиться") { shareMedia(uri, type) }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(5) })
        actions.addView(chip("Сохранить копию") { saveMediaCopy(uri, type) }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(5) })
        actions.addView(chip("Убрать") { removeMediaFromLibrary(uri) }, LinearLayout.LayoutParams(0, dp(34), 1f))
        card.addView(actions)
        if (type == "image") {
            card.addView(chip("✨  Улучшить фото · RealSR x2 / x4") {
                try {
                    val intent = Intent(this, RealSrPhotoActivity::class.java).apply {
                        putExtra("source_uri", uri.toString())
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    toast("Не удалось открыть RealSR для этой фотографии.")
                }
            }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(7) })
        }
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
    }

    private fun pickVideoForStudio() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent, REQUEST_PICK_VIDEO_STUDIO) }
        catch (_: Exception) { toast("Не удалось открыть выбор видео.") }
    }

    private fun addVideoStudioPanel(parent: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(15), dp(14), dp(14))
            background = round(Color.rgb(21, 22, 37), 20)
        }
        card.addView(label("▶ VIDEO STUDIO PRO · LOCAL EDITOR", 15, white, true))
        card.addView(label("Монтаж выполняется на телефоне. Исходный ролик не отправляется в облако.", 12, muted, false, 6))
        card.addView(actionButton("Выбрать видео", false, 44) { pickVideoForStudio() },
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        videoStudioUri?.let { uri ->
            val player = VideoView(this).apply {
                isFocusable = false
                isFocusableInTouchMode = false
                clearFocus()
            }
            videoStudioPlayer = player
            val stage = FrameLayout(this).apply {
                background = round(Color.BLACK, 13)
                clipToOutline = true
                addView(player, FrameLayout.LayoutParams(-1, dp(220), Gravity.CENTER))
            }
            card.addView(stage, LinearLayout.LayoutParams(-1, dp(220)).apply { topMargin = dp(10) })
            player.setVideoURI(uri)
            player.setOnPreparedListener { mp ->
                mp.isLooping = false
                val restorePosition = videoStudioPositionMs
                if (restorePosition > 0) player.seekTo(restorePosition)
                player.clearFocus()
                chatScrollView?.requestFocus()
                videoStudioInfoView?.text = videoStudioInfo + " · Пауза"
                android.util.Log.i("ASTRA_VIDEO_DIAG", "player_prepared paused=true restore_ms=$restorePosition")
            }
            player.setOnErrorListener { _, _, _ ->
                videoStudioInfoView?.text = "Не удалось воспроизвести этот формат. Можно попробовать извлечь кадр."
                true
            }
            card.addView(actionButton("▶ Воспроизвести / Пауза", false, 38) {
                if (player.isPlaying) {
                    videoStudioPositionMs = player.currentPosition
                    player.pause()
                    videoStudioInfoView?.text = videoStudioInfo + " · Пауза"
                } else {
                    player.start()
                    videoStudioInfoView?.text = videoStudioInfo + " · Воспроизведение"
                }
            }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(7) })
            card.addView(actionButton("Извлечь текущий кадр", true, 44) { extractVideoStudioFrame(uri) },
                LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })

            card.addView(label("ПАКЕТНОЕ ИЗВЛЕЧЕНИЕ КАДРОВ", 12, cyan, true, 12))
            card.addView(label("Сохраняет кадры с заданным интервалом в Pictures/ASTRA. За один запуск — не более 30 кадров.", 11, muted, false, 4))
            videoBatchIntervalInput = EditText(this).apply {
                setText(videoBatchInterval); hint = "Интервал, сек"; setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                setTextColor(white); setHintTextColor(muted); textSize = 14f
                background = round(surface2, 12); setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            card.addView(videoBatchIntervalInput, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(5) })
            card.addView(actionButton(if (videoBatchBusy) "Извлекаю кадры…" else "Извлечь серию кадров", true, 44) {
                if (!videoBatchBusy) extractVideoStudioFrames(uri)
            }.apply { isEnabled = !videoBatchBusy }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })
            videoBatchStatusView = label(videoBatchStatus, 11, muted, false, 5)
            card.addView(videoBatchStatusView!!)

            card.addView(label("КОНТАКТНЫЙ ЛИСТ", 12, cyan, true, 12))
            card.addView(label("Собирает последние извлечённые кадры в одну JPG-сетку. Порядок кадров сохраняется.", 11, muted, false, 4))
            card.addView(actionButton("Сетка: ${videoContactSheetColumns} столбца", false, 40) {
                videoContactSheetColumns = when (videoContactSheetColumns) { 2 -> 3; 3 -> 4; else -> 2 }
                render()
            }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
            card.addView(actionButton("Размер ячейки: ${videoContactSheetTileWidth}px", false, 40) {
                videoContactSheetTileWidth = when (videoContactSheetTileWidth) { 180 -> 240; 240 -> 320; else -> 180 }
                render()
            }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
            card.addView(actionButton("Качество JPG: ${videoContactSheetQuality}%", false, 40) {
                videoContactSheetQuality = when (videoContactSheetQuality) { 80 -> 92; 92 -> 100; else -> 80 }
                render()
            }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
            card.addView(actionButton("Открыть последний контактный лист", false, 40) { openLatestContactSheet() }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
            card.addView(actionButton(if (videoContactSheetBusy) "Создаю контактный лист…" else "Создать контактный лист JPG", true, 44) {
                if (!videoContactSheetBusy) createVideoContactSheet()
            }.apply { isEnabled = !videoContactSheetBusy },
                LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(7) })
            videoContactSheetStatusView = label(videoContactSheetStatus, 11, muted, false, 5)
            card.addView(videoContactSheetStatusView!!)

            card.addView(label("ДИАГНОСТИКА VIDEO STUDIO", 12, cyan, true, 12))
            card.addView(label("Журнал этапов, проверка доступности сохранённых кадров и копируемый отчёт об ошибках.", 11, muted, false, 4))
            card.addView(actionButton("Проверить сохранённые кадры", false, 40) {
                refreshSavedVideoFrames()
            }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(5) })
            card.addView(actionButton("Скопировать диагностический отчёт", false, 40) {
                copyVideoDiagnostics()
            }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
            videoDiagStatusView = label(videoDiagStatus, 11, muted, false, 5)
            card.addView(videoDiagStatusView!!)

            card.addView(label("МОНТАЖ · ОБРЕЗКА", 12, cyan, true, 12))
            card.addView(label("Начало и конец фрагмента в секундах. Пустой конец — до конца ролика.", 11, muted, false, 4))
            val trimRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            videoTrimStartInput = EditText(this).apply {
                setText(videoTrimStart); hint = "Начало, сек"; setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                setTextColor(white); setHintTextColor(muted); textSize = 14f
                background = round(surface2, 12); setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            videoTrimEndInput = EditText(this).apply {
                setText(videoTrimEnd); hint = "Конец, сек"; setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                setTextColor(white); setHintTextColor(muted); textSize = 14f
                background = round(surface2, 12); setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            trimRow.addView(videoTrimStartInput, LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(6) })
            trimRow.addView(videoTrimEndInput, LinearLayout.LayoutParams(0, dp(46), 1f).apply { leftMargin = dp(6) })
            card.addView(trimRow)

            card.addView(label("ФОРМАТ КАДРА", 12, cyan, true, 12))
            card.addView(actionButton("Кадрирование: $videoAspectMode", false, 40) {
                videoTrimStart = videoTrimStartInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimStart }
                videoTrimEnd = videoTrimEndInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimEnd }
                videoAspectMode = when (videoAspectMode) {
                    "9:16 · кадрировать" -> "9:16 · вписать"
                    "9:16 · вписать" -> "1:1 · кадрировать"
                    "1:1 · кадрировать" -> "Оригинал"
                    else -> "9:16 · кадрировать"
                }
                render()
            }, LinearLayout.LayoutParams(-1, dp(40)))
            val exportOptions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            exportOptions.addView(actionButton("Размер: $videoExportSize", false, 38) {
                videoTrimStart = videoTrimStartInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimStart }
                videoTrimEnd = videoTrimEndInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimEnd }
                videoExportSize = if (videoExportSize == "720p") "1080p" else "720p"
                render()
            }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(5) })
            exportOptions.addView(actionButton("Частота: $videoExportFps", false, 38) {
                videoTrimStart = videoTrimStartInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimStart }
                videoTrimEnd = videoTrimEndInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimEnd }
                videoExportFps = if (videoExportFps == "30 FPS") "24 FPS" else "30 FPS"
                render()
            }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { leftMargin = dp(5) })
            card.addView(exportOptions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            card.addView(actionButton(if (videoExportBusy) "Выполняется экспорт…" else "Экспортировать MP4", true, 46) {
                if (!videoExportBusy) exportVideoWithFfmpeg(uri)
            }.apply { isEnabled = !videoExportBusy }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(10) })
            videoExportStatusView = label(videoExportStatus, 11, muted, false, 7)
            card.addView(videoExportStatusView!!)
        }
        videoStudioInfoView = label(videoStudioInfo, 12, muted, false, 10)
        card.addView(videoStudioInfoView!!)
        card.addView(label("FFmpeg: локальная обрезка, масштабирование, кадрирование и экспорт MP4.", 11, cyan, false, 8))
        card.addView(chip("Свернуть Video Studio") { activeTool = ""; render() },
            LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(12) })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun exportVideoWithFfmpeg(uri: Uri) {
        val startText = videoTrimStartInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimStart }
        val endText = videoTrimEndInput?.text?.toString()?.trim().orEmpty().ifBlank { videoTrimEnd }
        val startSeconds = startText.replace(',', '.').toDoubleOrNull() ?: 0.0
        val endSeconds = endText.replace(',', '.').toDoubleOrNull()
        if (startSeconds < 0 || (endSeconds != null && endSeconds <= startSeconds)) {
            toast("Проверь начало и конец фрагмента.")
            return
        }
        videoTrimStart = startText
        videoTrimEnd = endText
        val durationMs = try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally { retriever.release() }
        } catch (_: Exception) { 0L }
        val durationSeconds = durationMs / 1000.0
        val actualEnd = endSeconds ?: durationSeconds
        if (durationSeconds > 0 && (startSeconds >= durationSeconds || actualEnd > durationSeconds + 0.25)) {
            toast("Время выходит за длительность видео ($durationSeconds сек).")
            return
        }
        val clipDuration = actualEnd - startSeconds
        if (clipDuration <= 0.05) { toast("Слишком короткий фрагмент."); return }
        val size = if (videoExportSize == "1080p") 1080 else 720
        val fps = if (videoExportFps == "24 FPS") 24 else 30
        val portraitHeight = size * 16 / 9
        val filter = when (videoAspectMode) {
            "9:16 · кадрировать" -> "scale=$size:${portraitHeight}:force_original_aspect_ratio=increase,crop=$size:${portraitHeight}"
            "9:16 · вписать" -> "scale=$size:${portraitHeight}:force_original_aspect_ratio=decrease,pad=$size:${portraitHeight}:(ow-iw)/2:(oh-ih)/2:black"
            "1:1 · кадрировать" -> "scale=$size:$size:force_original_aspect_ratio=increase,crop=$size:$size"
            else -> ""
        }
        videoExportBusy = true
        videoExportStatus = "Подготовка видео…"
        videoExportStatusView?.text = videoExportStatus
        worker.execute {
            try {
                val workDir = java.io.File(filesDir, "video_workspace").apply { mkdirs() }
                val input = java.io.File(workDir, "source_video")
                contentResolver.openInputStream(uri).use { source ->
                    if (source == null) throw Exception("Не удалось открыть исходное видео")
                    input.outputStream().use { target -> source.copyTo(target) }
                }
                val output = java.io.File(workDir, "ASTRA_export_${System.currentTimeMillis()}.mp4")
                // Avoid a separate synchronous FFmpeg encoder-probe session. The packaged full
                // FFmpeg build includes the built-in MPEG-4 encoder; one async session is enough.
                // Optional audio mapping keeps silent source videos exportable.
                val vf = if (filter.isNotBlank()) " -vf \"$filter\" " else " "
                val command = "-hide_banner -y -ss $startSeconds -i \"${input.absolutePath}\" -t $clipDuration -map 0:v:0 -map 0:a? $vf-r $fps -c:v mpeg4 -q:v 3 -pix_fmt yuv420p -c:a aac -b:a 128k -movflags +faststart \"${output.absolutePath}\""
                com.arthenica.ffmpegkit.FFmpegKit.executeAsync(command) { session ->
                    val success = com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0L
                    main.post {
                        if (isFinishing || isDestroyed) return@post
                        videoExportBusy = false
                        if (success) {
                            videoExportStatus = "Готово: ${output.length() / 1024} КБ · $size · $fps FPS"
                            videoExportStatusView?.text = videoExportStatus
                            toast("Видео обработано. Сохраняю в Movies/ASTRA")
                            saveMediaCopy(Uri.fromFile(output), "video")
                        } else {
                            videoExportStatus = "Ошибка FFmpeg: ${session.failStackTrace ?: session.output.orEmpty().takeLast(500)}"
                            videoExportStatusView?.text = videoExportStatus
                            toast("Не удалось обработать видео. Подробности в статусе Video Studio.")
                        }
                        render()
                    }
                }
            } catch (t: Throwable) {
                // Native FFmpeg/JNI initialization can throw LinkageError or another Error,
                // not only Exception. Catch it at the worker boundary so it cannot terminate
                // the entire ASTRA process; expose the exact failure in Video Studio.
                android.util.Log.e("ASTRA_VIDEO_EXPORT", "Video export failed before completion", t)
                main.post {
                    if (isFinishing || isDestroyed) return@post
                    videoExportBusy = false
                    val reason = t.javaClass.simpleName + ": " + (t.message ?: "без подробностей")
                    videoExportStatus = "Ошибка запуска экспорта: $reason"
                    videoExportStatusView?.text = videoExportStatus
                    toast("Ошибка экспорта. Подробности показаны в Video Studio.")
                    render()
                }
            }
        }
    }

    private fun extractVideoStudioFrame(uri: Uri) {
        // Read the playhead synchronously on the UI thread before dispatching work.
        val positionMs = (videoStudioPlayer?.currentPosition ?: 0).coerceAtLeast(0)
        val positionUs = positionMs.toLong() * 1000L
        toast("Извлекаю кадр на позиции ${positionMs / 1000.0} с…")
        worker.execute {
            var output: java.io.File? = null
            var error: String? = null
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(this@MainActivity, uri)
                    // CLOSEST_SYNC can jump back to the first keyframe; CLOSEST targets the paused timestamp.
                    val bitmap = retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: throw Exception("Кадр на позиции ${positionMs} мс недоступен")
                    // Keep the source in filesDir: cacheDir may be reclaimed while Pillow Studio is open.
                    val dir = java.io.File(filesDir, "video_frames").apply { mkdirs() }
                    output = java.io.File(dir, "ASTRA_frame_${System.currentTimeMillis()}.jpg")
                    output!!.outputStream().use {
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it)) throw Exception("Не удалось записать JPEG кадр")
                    }
                    bitmap.recycle()
                } finally { retriever.release() }
            } catch (e: Exception) { error = e.message ?: "ошибка извлечения" }
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (output?.exists() == true && output!!.length() > 0L) {
                    pillowSourceUri = Uri.fromFile(output)
                    pillowResultFile = null
                    pillowStatus = "Кадр из видео на ${positionMs / 1000.0} с. Исходник сохранён в рабочей папке ASTRA."
                    videoStudioInfo = "Извлечён кадр на позиции ${positionMs / 1000.0} с."
                    toast("Кадр извлечён — открываю Pillow Studio")
                    activeTool = "pillow"; scrollChatToBottom = true;
                } else {
                    videoStudioInfo = "Не удалось извлечь кадр: ${error ?: "неизвестная ошибка"}"
                    toast(videoStudioInfo)
                }
                render()
            }
        }
    }

    private fun extractVideoStudioFrames(uri: Uri) {
        val intervalText = videoBatchIntervalInput?.text?.toString()?.trim().orEmpty().ifBlank { videoBatchInterval }
        val interval = intervalText.replace(',', '.').toDoubleOrNull()
        if (interval == null || interval < 0.25 || interval > 3600.0) {
            toast("Интервал должен быть от 0,25 до 3600 секунд.")
            return
        }
        videoBatchInterval = intervalText
        videoBatchBusy = true
        videoBatchFrameUris.clear()
        videoDiag("batch_frames", "start interval=$interval uri=$uri")
        videoBatchStatus = "Подготовка серии кадров…"
        videoContactSheetStatus = "Серия кадров обновляется. После завершения можно собрать сетку."
        videoBatchStatusView?.text = videoBatchStatus
        android.util.Log.i("ASTRA_VIDEO_DIAG", "batch_frames:start interval=$interval uri=$uri")
        render()

        worker.execute {
            var saved = 0
            var failed = 0
            var total = 0
            var firstError = ""
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(this@MainActivity, uri)
                    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        ?: throw Exception("Не удалось определить длительность видео")
                    val durationUs = durationMs * 1000L
                    total = minOf(30, kotlin.math.ceil((durationMs / 1000.0) / interval).toInt().coerceAtLeast(1))
                    for (index in 0 until total) {
                        val timeUs = (index * interval * 1_000_000.0).toLong().coerceAtMost((durationUs - 1).coerceAtLeast(0))
                        try {
                            android.util.Log.d("ASTRA_VIDEO_DIAG", "batch_frames:extract index=$index time_us=$timeUs")
                            val bitmap = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                                ?: throw Exception("Кадр недоступен на ${timeUs / 1_000_000.0} сек")
                            try {
                                val name = "ASTRA_frame_${System.currentTimeMillis()}_${index + 1}.jpg"
                                var savedFrameUri: Uri? = null
                                if (android.os.Build.VERSION.SDK_INT >= 29) {
                                    val values = android.content.ContentValues().apply {
                                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/ASTRA")
                                        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                                    }
                                    val target = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                        ?: throw Exception("MediaStore не создал файл кадра")
                                    try {
                                        contentResolver.openOutputStream(target).use { output ->
                                            if (output == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 94, output))
                                                throw Exception("Не удалось записать кадр")
                                        }
                                        val done = android.content.ContentValues().apply {
                                            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                                        }
                                        contentResolver.update(target, done, null, null)
                                        savedFrameUri = target
                                    } catch (t: Throwable) {
                                        contentResolver.delete(target, null, null)
                                        throw t
                                    }
                                } else {
                                    val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "ASTRA")
                                    if (!dir.exists() && !dir.mkdirs()) throw Exception("Не удалось создать Pictures/ASTRA")
                                    val frameFile = java.io.File(dir, name)
                                    frameFile.outputStream().use { output ->
                                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, output)) throw Exception("Не удалось записать кадр")
                                    }
                                    savedFrameUri = Uri.fromFile(frameFile)
                                }
                                savedFrameUri?.let { synchronized(videoBatchFrameUris) { videoBatchFrameUris.add(it) } }
                                saved++
                            } finally { bitmap.recycle() }
                        } catch (t: Throwable) {
                            failed++
                            if (firstError.isBlank()) firstError = "${t.javaClass.simpleName}: ${t.message ?: "ошибка"}"
                            android.util.Log.e("ASTRA_VIDEO_DIAG", "batch_frames:frame_failed index=$index", t)
                        }
                    }
                } finally { retriever.release() }
            } catch (t: Throwable) {
                failed = maxOf(failed, 1)
                firstError = "${t.javaClass.simpleName}: ${t.message ?: "ошибка"}"
                android.util.Log.e("ASTRA_VIDEO_DIAG", "batch_frames:fatal", t)
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                videoBatchBusy = false
                videoBatchStatus = if (saved > 0) {
                    "Готово: сохранено $saved из $total кадров" + if (failed > 0) " · ошибок: $failed" else ""
                } else {
                    "Не удалось извлечь кадры: ${firstError.ifBlank { "неизвестная ошибка"} }"
                }
                videoBatchStatusView?.text = videoBatchStatus
                videoDiag("batch_frames", "finished saved=$saved failed=$failed total=$total firstError=$firstError")
                android.util.Log.i("ASTRA_VIDEO_DIAG", "batch_frames:finished saved=$saved failed=$failed total=$total")
                toast(if (saved > 0) "Сохранено кадров: $saved · Pictures/ASTRA" else "Не удалось извлечь кадры.")
                render()
            }
        }
    }

    private fun createVideoContactSheet() {
        var sourceUris = synchronized(videoBatchFrameUris) { videoBatchFrameUris.toList() }
        if (sourceUris.isEmpty()) {
            videoContactSheetStatus = "Ищу ранее сохранённые кадры в Pictures/ASTRA…"
            videoContactSheetStatusView?.text = videoContactSheetStatus
            sourceUris = querySavedVideoFrameUris()
            synchronized(videoBatchFrameUris) {
                videoBatchFrameUris.clear()
                videoBatchFrameUris.addAll(sourceUris)
            }
            videoDiag("contact_sheet", "recovered_saved_frames=${sourceUris.size}")
        }
        if (sourceUris.isEmpty()) {
            videoContactSheetStatus = "Кадры не найдены. Сначала нажми «Извлечь серию кадров»."
            videoContactSheetStatusView?.text = videoContactSheetStatus
            videoDiagStatus = "Проверка: в Pictures/ASTRA нет файлов ASTRA_frame_*.jpg."
            videoDiagStatusView?.text = videoDiagStatus
            toast("Кадры не найдены. Сначала извлеки серию.")
            return
        }
        if (videoContactSheetBusy) return
        videoContactSheetBusy = true
        videoContactSheetStatus = "Подготовка сетки из ${sourceUris.size} кадров…"
        videoContactSheetStatusView?.text = videoContactSheetStatus
        android.util.Log.i("ASTRA_VIDEO_DIAG", "contact_sheet:start frames=${sourceUris.size} columns=$videoContactSheetColumns tileWidth=$videoContactSheetTileWidth quality=$videoContactSheetQuality")
        render()

        val columns = videoContactSheetColumns.coerceIn(2, 4)
        val tileWidth = videoContactSheetTileWidth.coerceIn(180, 320)
        val tileHeight = tileWidth * 4 / 3
        val jpegQuality = videoContactSheetQuality.coerceIn(70, 100)
        worker.execute {
            var outputUri: Uri? = null
            var error = ""
            try {
                val headerHeight = (tileWidth / 8).coerceAtLeast(24)
                val rows = kotlin.math.ceil(sourceUris.size / columns.toDouble()).toInt()
                val sheet = Bitmap.createBitmap(columns * tileWidth, rows * tileHeight, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(sheet)
                canvas.drawColor(Color.rgb(13, 17, 29))
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 18f
                    typeface = Typeface.DEFAULT_BOLD
                }
                try {
                    sourceUris.forEachIndexed { index, frameUri ->
                        val bitmap = if (frameUri.scheme == "file") {
                            android.graphics.BitmapFactory.decodeFile(frameUri.path)
                        } else {
                            contentResolver.openInputStream(frameUri).use { input ->
                                if (input == null) null else android.graphics.BitmapFactory.decodeStream(input)
                            }
                        } ?: throw Exception("Не удалось открыть кадр ${index + 1}")
                        try {
                            val col = index % columns
                            val row = index / columns
                            val left = col * tileWidth
                            val top = row * tileHeight
                            canvas.drawText("КАДР ${index + 1}", left + 10f, top + 21f, textPaint)
                            val maxW = tileWidth - 16
                            val maxH = tileHeight - headerHeight - 8
                            val scale = minOf(maxW.toFloat() / bitmap.width, maxH.toFloat() / bitmap.height)
                            val drawW = (bitmap.width * scale).toInt().coerceAtLeast(1)
                            val drawH = (bitmap.height * scale).toInt().coerceAtLeast(1)
                            val thumb = Bitmap.createScaledBitmap(bitmap, drawW, drawH, true)
                            try {
                                val dx = left + (tileWidth - drawW) / 2f
                                val dy = top + headerHeight + (maxH - drawH) / 2f
                                canvas.drawBitmap(thumb, dx, dy, paint)
                            } finally { if (thumb !== bitmap) thumb.recycle() }
                        } finally { bitmap.recycle() }
                    }

                    val name = "ASTRA_contact_sheet_${System.currentTimeMillis()}.jpg"
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        val values = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/ASTRA")
                            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                        val target = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            ?: throw Exception("MediaStore не создал контактный лист")
                        try {
                            contentResolver.openOutputStream(target).use { output ->
                                if (output == null || !sheet.compress(Bitmap.CompressFormat.JPEG, jpegQuality, output))
                                    throw Exception("Не удалось записать JPG")
                            }
                            val done = android.content.ContentValues().apply {
                                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                            }
                            contentResolver.update(target, done, null, null)
                            outputUri = target
                        } catch (t: Throwable) {
                            contentResolver.delete(target, null, null)
                            throw t
                        }
                    } else {
                        val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "ASTRA")
                        if (!dir.exists() && !dir.mkdirs()) throw Exception("Не удалось создать Pictures/ASTRA")
                        val file = java.io.File(dir, name)
                        file.outputStream().use { output ->
                            if (!sheet.compress(Bitmap.CompressFormat.JPEG, jpegQuality, output)) throw Exception("Не удалось записать JPG")
                        }
                        outputUri = Uri.fromFile(file)
                    }
                } finally { sheet.recycle() }
            } catch (t: Throwable) {
                error = "${t.javaClass.simpleName}: ${t.message ?: "ошибка"}"
                videoDiag("contact_sheet", "FAILED $error")
                android.util.Log.e("ASTRA_VIDEO_DIAG", "contact_sheet:failed", t)
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                videoContactSheetBusy = false
                videoContactSheetStatus = if (outputUri != null) {
                    "Готово: ${sourceUris.size} кадров · сетка ${columns}×${kotlin.math.ceil(sourceUris.size / columns.toDouble()).toInt()} · ячейка ${tileWidth}px · JPG ${jpegQuality}% · Pictures/ASTRA"
                } else "Ошибка создания сетки: ${error.ifBlank { "неизвестная ошибка" }}"
                videoContactSheetStatusView?.text = videoContactSheetStatus
                if (outputUri != null) videoLastContactSheetUri = outputUri
                videoDiag("contact_sheet", "finished success=${outputUri != null} frames=${sourceUris.size} output=$outputUri error=$error")
                android.util.Log.i("ASTRA_VIDEO_DIAG", "contact_sheet:finished success=${outputUri != null} frames=${sourceUris.size}")
                toast(if (outputUri != null) "Контактный лист сохранён в Pictures/ASTRA" else "Не удалось создать контактный лист.")
                render()
            }
        }
    }

    private fun videoDiag(stage: String, detail: String) {
        val line = "${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())} | $stage | $detail"
        android.util.Log.i("ASTRA_VIDEO_DIAG", line)
        try {
            val file = java.io.File(filesDir, "video_studio_diagnostics.log")
            file.appendText(line + "\n")
            videoDiagStatus = detail.take(220)
        } catch (t: Throwable) {
            android.util.Log.e("ASTRA_VIDEO_DIAG", "diagnostic_write_failed", t)
        }
    }

    private fun querySavedVideoFrameUris(): List<Uri> {
        val found = mutableListOf<Uri>()
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(android.provider.MediaStore.Images.Media._ID,
                android.provider.MediaStore.Images.Media.DISPLAY_NAME)
            val selection = "${android.provider.MediaStore.Images.Media.RELATIVE_PATH}=? AND ${android.provider.MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
            contentResolver.query(collection, projection, selection, arrayOf("Pictures/ASTRA/", "ASTRA_frame_%"),
                "${android.provider.MediaStore.Images.Media.DATE_ADDED} ASC")?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media._ID)
                while (cursor.moveToNext() && found.size < 30) {
                    found.add(Uri.withAppendedPath(collection, cursor.getLong(idColumn).toString()))
                }
            }
        } else {
            val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "ASTRA")
            dir.listFiles()?.filter { it.isFile && it.name.startsWith("ASTRA_frame_") && it.extension.equals("jpg", true) }
                ?.sortedBy { it.lastModified() }?.takeLast(30)?.forEach { found.add(Uri.fromFile(it)) }
        }
        return found
    }

    private fun openLatestContactSheet() {
        try {
            var target = videoLastContactSheetUri
            if (target == null) {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    val collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    val projection = arrayOf(android.provider.MediaStore.Images.Media._ID)
                    val selection = "${android.provider.MediaStore.Images.Media.RELATIVE_PATH}=? AND ${android.provider.MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
                    contentResolver.query(collection, projection, selection,
                        arrayOf("Pictures/ASTRA/", "ASTRA_contact_sheet_%"),
                        "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC")?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val id = cursor.getLong(cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media._ID))
                            target = Uri.withAppendedPath(collection, id.toString())
                        }
                    }
                } else {
                    val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "ASTRA")
                    val file = dir.listFiles()?.filter { it.isFile && it.name.startsWith("ASTRA_contact_sheet_") && it.extension.equals("jpg", true) }?.maxByOrNull { it.lastModified() }
                    if (file != null) target = Uri.fromFile(file)
                }
            }
            if (target == null) {
                toast("Контактный лист пока не найден")
                videoDiag("open_contact_sheet", "not_found")
                return
            }
            videoLastContactSheetUri = target
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(target, "image/jpeg")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(viewIntent, "Открыть контактный лист"))
            videoDiag("open_contact_sheet", "opened uri=$target")
        } catch (t: Throwable) {
            videoDiag("open_contact_sheet", "FAILED ${t.javaClass.simpleName}: ${t.message}")
            toast("Не удалось открыть контактный лист: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun refreshSavedVideoFrames() {
        try {
            val found = querySavedVideoFrameUris()
            synchronized(videoBatchFrameUris) {
                videoBatchFrameUris.clear()
                videoBatchFrameUris.addAll(found)
            }
            videoContactSheetStatus = if (found.isEmpty()) "Сохранённые кадры не найдены в Pictures/ASTRA."
                else "Найдено сохранённых кадров: ${found.size}. Можно собирать JPG-сетку."
            videoContactSheetStatusView?.text = videoContactSheetStatus
            videoDiagStatus = "Проверка хранилища: найдено кадров — ${found.size}."
            videoDiagStatusView?.text = videoDiagStatus
            videoDiag("storage_check", "saved_frames=${found.size}")
            toast(if (found.isEmpty()) "Кадры не найдены" else "Найдено кадров: ${found.size}")
        } catch (t: Throwable) {
            videoDiagStatus = "Ошибка проверки: ${t.javaClass.simpleName}: ${t.message}"
            videoDiagStatusView?.text = videoDiagStatus
            videoDiag("storage_check", "FAILED ${t.javaClass.simpleName}: ${t.message}")
            toast("Ошибка проверки хранилища")
        }
    }

    private fun copyVideoDiagnostics() {
        val file = java.io.File(filesDir, "video_studio_diagnostics.log")
        val report = buildString {
            append("ASTRA VIDEO STUDIO DIAGNOSTICS\n")
            append("Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})\n")
            append("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n")
            append("Selected video: ${videoStudioUri ?: "none"}\n")
            append("In-memory frames: ${synchronized(videoBatchFrameUris) { videoBatchFrameUris.size }}\n")
            append("Saved frames: ${runCatching { querySavedVideoFrameUris().size }.getOrDefault(-1)}\n")
            append("Batch status: $videoBatchStatus\n")
            append("Contact sheet status: $videoContactSheetStatus\n")
            append("Last diagnostic: $videoDiagStatus\n\n")
            append(if (file.exists()) file.readText() else "No diagnostic events recorded.")
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ASTRA Video Studio diagnostics", report))
        toast("Диагностический отчёт скопирован")
    }

    private fun readVideoStudioInfo(uri: Uri): String {
        return try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, uri)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val w = if (rotation == 90 || rotation == 270) height else width
                val h = if (rotation == 90 || rotation == 270) width else height
                "Видео: ${w}×${h} · ${duration / 1000}s · ${if (h > w) "вертикальное" else "горизонтальное"}"
            } finally { retriever.release() }
        } catch (e: Exception) { "Видео выбрано. Метаданные недоступны: ${e.message ?: "ошибка"}" }
    }

    private fun pickVideoFromPhone() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent, REQUEST_PICK_VIDEO) }
        catch (_: Exception) { toast("Не удалось открыть выбор видео.") }
    }

    private fun addImportedVideo(uri: Uri) {
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        val uriValue = uri.toString()
        val addedToLibrary = saveGeneratedMedia(uri, "video", "", "phone")
        val alreadyInChat = history.any { it.optString("mediaUri") == uriValue }
        if (!alreadyInChat) {
            history.add(JSONObject().put("role", "assistant").put("content", "Добавлено видео с телефона")
                 .put("mediaUri", uriValue).put("mediaType", "video").put("mediaSource", "phone").put("created", System.currentTimeMillis()))
        }
        if (addedToLibrary || !alreadyInChat) {
            saveHistory()
            toast("Видео добавлено в библиотеку ASTRA")
        } else toast("Это видео уже добавлено в ASTRA")
        currentTab = "gallery"
        render()
    }

    private fun shareMedia(uri: Uri, type: String) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                this.type = when (type) { "video" -> "video/*"; "audio" -> "audio/*"; else -> "image/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, "ASTRA media", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Поделиться из ASTRA"))
        } catch (_: Exception) { toast("Не удалось поделиться файлом.") }
    }

    private fun saveMediaCopy(uri: Uri, type: String) {
        if (android.os.Build.VERSION.SDK_INT < 29) { toast("Копирование в общую галерею доступно на Android 10 и новее."); return }
        val video = type == "video"
        val collection = if (video) android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "ASTRA_" + System.currentTimeMillis() + if (video) ".mp4" else ".jpg")
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/ASTRA" else "Pictures/ASTRA")
            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
        }
        try {
            val target = contentResolver.insert(collection, values) ?: throw Exception("Не удалось создать файл")
            contentResolver.openInputStream(uri).use { input -> contentResolver.openOutputStream(target).use { output ->
                if (input == null || output == null) throw Exception("Не удалось открыть файл")
                input.copyTo(output)
            } }
            val done = android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }
            contentResolver.update(target, done, null, null)
            toast(if (video) "Копия сохранена в Movies/ASTRA" else "Копия сохранена в Pictures/ASTRA")
        } catch (e: Exception) { toast("Не удалось сохранить копию: " + (e.message ?: "ошибка")) }
    }

    private fun removeMediaFromLibrary(uri: Uri) {
        val uriValue = uri.toString()
        val old = JSONArray(prefs.getString("generated_media", "[]") ?: "[]")
        val updated = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("uri") != uriValue) updated.put(item)
        }
        prefs.edit().putString("generated_media", updated.toString()).apply()

        // Keep chat and gallery as two views of the same media item.
        val iterator = history.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().optString("mediaUri") == uriValue) iterator.remove()
        }
        saveHistory()
        toast("Видео убрано из ASTRA и чата. Исходный файл не удалён.")
        render()
    }
    private fun openMediaViewer(uri: Uri, type: String) {
        if (type != "video") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: Exception) { toast("Не удалось открыть изображение.") }
            return
        }

        // Full-screen ASTRA player. VideoView preserves the source aspect ratio,
        // so portrait Flow clips remain portrait instead of being stretched to 16:9.
        val dialog = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(7, 9, 16))
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(12))
        }
        val titleBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(label("ASTRA VIDEO", 11, violet, true))
        titleBlock.addView(label("Google Flow · оригинал", 14, white, true, 3))
        header.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(chip("Закрыть") { dialog.dismiss() }, LinearLayout.LayoutParams(dp(78), dp(38)))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val stage = FrameLayout(this).apply {
            background = round(Color.BLACK, 18)
            clipToOutline = true
        }
        val video = VideoView(this)
        stage.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))

        val timeRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(10), dp(2), 0)
        }
        val currentTime = label("00:00", 11, white, true)
        val totalTime = label("00:00", 11, muted, false)
        timeRow.addView(currentTime)
        timeRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        timeRow.addView(totalTime)
        root.addView(timeRow, LinearLayout.LayoutParams(-1, -2))

        val seek = android.widget.SeekBar(this).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(violet)
            thumbTintList = android.content.res.ColorStateList.valueOf(white)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(surface3)
        }
        root.addView(seek, LinearLayout.LayoutParams(-1, dp(34)))

        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(8))
        }
        val rewind = actionButton("−10 сек", false, 48) { video.seekTo((video.currentPosition - 10000).coerceAtLeast(0)) }
        lateinit var play: TextView
        play = actionButton("Ⅱ  Пауза", true, 52) {
            if (video.isPlaying) { video.pause(); playButtonText(play, "▶  Продолжить") }
            else { video.start(); playButtonText(play, "Ⅱ  Пауза") }
        }
        val forward = actionButton("+10 сек", false, 48) { if (video.duration > 0) video.seekTo((video.currentPosition + 10000).coerceAtMost(video.duration)) else video.seekTo(video.currentPosition + 10000) }
        controls.addView(rewind, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        controls.addView(play, LinearLayout.LayoutParams(0, dp(52), 1.25f).apply { rightMargin = dp(6) })
        controls.addView(forward, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(controls, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.setOnDismissListener { video.stopPlayback() }
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        dialog.window?.statusBarColor = Color.rgb(7, 9, 16)
        dialog.window?.navigationBarColor = Color.rgb(7, 9, 16)

        val clock = Handler(Looper.getMainLooper())
        fun formatTime(ms: Int): String {
            val seconds = (ms / 1000).coerceAtLeast(0)
            return String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
        }
        var dragging = false
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: android.widget.SeekBar?) { dragging = true }
            override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {
                dragging = false
                if (video.duration > 0) video.seekTo(video.duration * (bar?.progress ?: 0) / 1000)
            }
            override fun onProgressChanged(bar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && video.duration > 0) currentTime.text = formatTime(video.duration * progress / 1000)
            }
        })
        val ticker = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                if (video.duration > 0) {
                    if (!dragging) seek.progress = (video.currentPosition * 1000 / video.duration).coerceIn(0, 1000)
                    currentTime.text = formatTime(video.currentPosition)
                }
                clock.postDelayed(this, 500)
            }
        }
        video.setOnPreparedListener { player ->
            totalTime.text = formatTime(player.duration)
            video.start()
            playButtonText(play, "Ⅱ  Пауза")
            clock.post(ticker)
        }
        video.setOnCompletionListener { playButtonText(play, "↻  Повторить") }
        play.setOnClickListener {
            if (video.isPlaying) {
                video.pause()
                playButtonText(play, "▶  Продолжить")
            } else {
                if (video.duration > 0 && video.currentPosition >= video.duration) video.seekTo(0)
                video.start()
                playButtonText(play, "Ⅱ  Пауза")
            }
        }
        video.setVideoURI(uri)
    }

    private fun playButtonText(button: TextView, text: String) {
        button.text = text
    }

    private fun buildMemory(): View {
        val page = pageColumn()
        page.addView(label("КОНТЕКСТ", 10, violet, true))
        page.addView(label("Память ASTRA", 27, white, true, 5))
        page.addView(label("Сохраняй важные идеи, предпочтения и детали проектов.", 13, muted, false, 4))
        page.addView(emptyCard("◇", "Память диалогов подключим к постоянному хранилищу. Сейчас история текущего чата сохраняется на устройстве."))
        return page
    }

    private fun buildStudio(): View {
        // Studio opens directly into the same complete tool catalogue.
        // No duplicate onboarding, empty canvas, or second set of launch actions.
        return buildLab()
    }

    private fun buildLab(): View {
        // A focused tool workspace: no duplicate brand header or decorative READY tiles.
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
        }
        val page = pageColumn()
        page.setPadding(dp(4), dp(12), dp(4), dp(16))

        page.addView(label("ГЕНЕРАЦИЯ", 11, cyan, true, 4))
        val generators = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        generators.addView(toolTile("Google 1 · Flow", "Основная сессия · генерация видео") {
            currentTab = "chat"; activeTool = "flow"; scrollChatToBottom = true; flowSection = "prompt"; render()
        })
        generators.addView(toolTile("Google Music", "Создание песен · отдельная фоновая сессия") {
            currentTab = "chat"; activeTool = "google_music"; scrollChatToBottom = true; render()
        })
        generators.addView(toolTile("Google 2 · Flow", "Вторая независимая сессия и аккаунт") {
            currentTab = "chat"; activeTool = "google2"; scrollChatToBottom = true; google2Section = "prompt"; render()
        })
        generators.addView(toolTile("Google Flow 3", "Третья независимая сессия · отдельный профиль") {
            currentTab = "chat"; activeTool = "google3"; scrollChatToBottom = true; google3Section = "prompt"; render()
        })
        generators.addView(toolTile("Bing Image Creator", "Генерация изображений") {
            currentTab = "chat"; activeTool = "bing"; scrollChatToBottom = true; render()
        })
        generators.addView(toolTile("Perchance", "Генерация изображений") {
            currentTab = "chat"; activeTool = "perchance"; scrollChatToBottom = true; render()
        })
        generators.addView(toolTile("Alice", "Оживление фотографий") {
            currentTab = "chat"; activeTool = "alice"; scrollChatToBottom = true; render()
        })
        page.addView(generators, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        page.addView(label("ОБРАБОТКА И МОНТАЖ", 11, cyan, true, 4))
        val editing = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        editing.addView(toolTile("Upscale · RealSR", "Увеличение и улучшение фотографий") {
            startActivity(Intent(this, RealSrPhotoActivity::class.java))
        })
        editing.addView(toolTile("Pillow Studio", "Размер · кадрирование · цвет · миниатюры") {
            currentTab = "chat"; activeTool = "pillow"; scrollChatToBottom = true; render()
        })
        editing.addView(toolTile("ASTRA VIDEO", "Плеер · камера · эффекты · монтаж · MP4") {
            startActivity(Intent(this, VideoStudioActivity::class.java))
        })
        page.addView(editing)
        scroll.addView(page, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return scroll
    }

    private fun openCreativeLaunchDialog() {
        val choices = arrayOf("Изображение", "Видео", "Музыка", "Оживить фото", "Обработка изображения")
        android.app.AlertDialog.Builder(this)
            .setTitle("Что будем создавать?")
            .setMessage("Выбери направление. ASTRA откроет соответствующий инструмент, а не пустой чат.")
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> { currentTab = "chat"; activeTool = "bing"; scrollChatToBottom = true; render() }
                    1 -> startActivity(Intent(this, VideoStudioActivity::class.java))
                    2 -> { currentTab = "chat"; activeTool = "google_music"; scrollChatToBottom = true; render() }
                    3 -> { currentTab = "chat"; activeTool = "alice"; scrollChatToBottom = true; render() }
                    4 -> { currentTab = "chat"; activeTool = "pillow"; scrollChatToBottom = true; render() }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun buildNavigation(): View {
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = round(surface, 21)
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        listOf(Triple("chat", "◉", "Чат"), Triple("gallery", "▧", "Проекты"),
            Triple("memory", "◇", "Память"), Triple("studio", "✦", "Студия")).forEach { (key, glyph, title) ->
            val selected = currentTab == key
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = if (selected) round(Color.rgb(25, 68, 73), 16) else null
            }
            item.setOnClickListener {
                if (currentTab != key) {
                    currentTab = key
                    render()
                }
            }
            item.addView(label(glyph, 19, if (selected) violet else muted, true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-1, dp(27))
            })
            item.addView(label(title, 10, if (selected) white else muted, selected, 2).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-1, dp(20))
            })
            bar.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return bar
    }

    private fun pageColumn() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(3), dp(18), dp(3), dp(10))
    }

    private fun emptyCard(icon: String, text: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(30), dp(20), dp(30))
            background = round(surface, 20)
        }
        box.addView(label(icon, 32, muted, true))
        val caption = label(text, 13, muted, false, 8)
        caption.gravity = Gravity.CENTER
        box.addView(caption)
        return box
    }

    private fun toolTile(title: String, subtitle: String, click: () -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(13), dp(13), dp(13))
            background = round(Color.rgb(20, 26, 40), 16)
            setOnClickListener { click() }
        }
        val accent = View(this).apply { setBackgroundColor(cyan) }
        box.addView(accent, LinearLayout.LayoutParams(dp(3), dp(38)))
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(6), 0) }
        copy.addView(label(title, 15, white, true))
        copy.addView(label(subtitle, 11, muted, false, 3))
        box.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(label("›", 25, cyan, true))
        return box.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) } }
    }

    private fun sendChat() {
        val text = composer.text.toString().trim()
        if (text.isEmpty() || busy) return
        composer.setText("")
        hideKeyboard()
        addUserBubble(text)
        history.add(JSONObject().put("role", "user").put("content", text))
        saveHistory()
        val lower = text.lowercase()
        if (lower.contains("google 3") || lower.contains("google3") || lower.contains("гугл 3") || lower.contains("третий flow") || lower.contains("третий флоу")) {
            activeTool = "google3"; scrollChatToBottom = true; google3Section = "prompt"
            google3Prompt = prefs.getString("google3_prompt", google3Prompt).orEmpty()
            ensureGoogle3Panel()
            history.add(JSONObject().put("role", "assistant").put("content", "Открываю Google Flow 3 — третью независимую сессию Google Flow. 💜"))
            saveHistory(); render(); return
        }
        if (lower.contains("google 2") || lower.contains("google2") || lower.contains("гугл 2") || lower.contains("второй flow") || lower.contains("второй флоу")) {
            activeTool = "google2"; scrollChatToBottom = true; google2Section = "prompt"
            google2Prompt = prefs.getString("google2_prompt", google2Prompt).orEmpty()
            ensureGoogle2Panel()
            history.add(JSONObject().put("role", "assistant").put("content", "Открываю Google 2 — отдельную сессию второго аккаунта Google Flow. 💜"))
            saveHistory(); render(); return
        }
        if (lower.contains("google music") || lower.contains("гугл музыка") || lower.contains("создать песню")) {
            activeTool = "google_music"; currentTab = "chat"; scrollChatToBottom = true
            ensureGoogleMusicPanel()
            history.add(JSONObject().put("role", "assistant").put("content", "Открываю Google Music Producer. 💚"))
            saveHistory(); render(); return
        }
        if (lower.contains("flow") || lower.contains("флоу")) {
            activeTool = "flow"; scrollChatToBottom = true; flowSection = "prompt"; ensureFlowPanel()
            history.add(JSONObject().put("role", "assistant").put("content", "Открываю Google Flow прямо здесь. Давай подготовим запрос вместе. 💜")); saveHistory()
            render()
            return
        }
        if (lower.contains("закрой инструмент") || lower.contains("сверни панель")) {
            activeTool = ""
            history.add(JSONObject().put("role", "assistant").put("content", "Готово, свернула панель. Мы остаёмся в нашем разговоре.")); saveHistory()
            render()
            return
        }
        val key = readApiKey()
        if (key.isBlank()) {
            history.add(JSONObject().put("role", "assistant").put("content", "Сообщение принято. Чтобы я могла отвечать как полноценный ИИ-собеседник, добавь свой ключ OpenRouter в настройках (⚙). Ключ будет зашифрован Android Keystore на устройстве.")); saveHistory()
            render()
            return
        }
        callOpenRouter(key, text)
    }

    private fun callOpenRouter(key: String, userText: String) {
        busy = true
        render()
        worker.execute {
            var answer = ""
            var error: String? = null
            try {
                val url = URL("https://openrouter.ai/api/v1/chat/completions")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 60000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $key")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("HTTP-Referer", "https://astra.app")
                    setRequestProperty("X-Title", "ASTRA V2")
                }
                val msgs = JSONArray()
                msgs.put(JSONObject().put("role", "system").put("content", "Ты — ASTRA, дружелюбный и вдумчивый творческий ИИ-ассистент. Отвечай на языке пользователя, обычно по-русски. Помогай развивать идеи и пользоваться инструментами. Не утверждай, что запускаешь внешние сервисы, если интеграция не подключена."))
                history.takeLast(24).forEach { msgs.put(JSONObject().put("role", it.optString("role")).put("content", it.optString("content"))) }
                val body = JSONObject().put("model", selectedModel).put("messages", msgs).put("temperature", 0.8)
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val response = stream.bufferedReader().use { it.readText() }
                if (conn.responseCode !in 200..299) throw Exception(JSONObject(response).optJSONObject("error")?.optString("message") ?: "HTTP ${conn.responseCode}")
                answer = JSONObject(response).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
                conn.disconnect()
            } catch (e: Exception) { error = e.message ?: "Ошибка соединения" }
            main.post {
                busy = false
                val finalText = answer.ifBlank { "Не удалось получить ответ: ${error ?: "неизвестная ошибка"}. Проверь ключ и подключение." }
                history.add(JSONObject().put("role", "assistant").put("content", finalText))
                saveHistory()
                if (speakReplies && answer.isNotBlank()) speak(finalText)
                render()
            }
        }
    }


    private fun writeApiKey(value: String) {
        if (value.isBlank()) { clearApiKey(); return }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val packed = cipher.iv + encrypted
            prefs.edit().putString("api_key_enc", Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
        } catch (e: Exception) { toast("Не удалось защитить ключ: " + e.message) }
    }

    private fun readApiKey(): String {
        return try {
            val packed = Base64.decode(prefs.getString("api_key_enc", "") ?: "", Base64.NO_WRAP)
            if (packed.size < 13) return ""
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, packed.copyOfRange(0, 12)))
            String(cipher.doFinal(packed.copyOfRange(12, packed.size)), Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }

    private fun clearApiKey() { prefs.edit().remove("api_key_enc").apply() }

    private fun getOrCreateSecretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey("astra_openrouter_key", null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder("astra_openrouter_key", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private fun styleDialog(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawable(round(surface, 22))
        dialog.window?.setDimAmount(0.68f)
        dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(muted)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(violet)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(cyan)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(green)
        dialog.listView?.let { list ->
            list.setBackgroundColor(surface)
            list.setSelector(round(surface2, 12))
        }
    }

    private fun showSettings() {
        val keyInput = EditText(this).apply {
            hint = "sk-or-v1-…"
            setText(readApiKey())
            setTextColor(white); setHintTextColor(muted)
            inputType = 0x00000081
        }
        val modelInput = EditText(this).apply {
            hint = "openai/gpt-4o-mini"
            setText(selectedModel)
            setTextColor(white); setHintTextColor(muted)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(label("Ключ OpenRouter", 12, muted, true))
            addView(keyInput, LinearLayout.LayoutParams(-1, dp(52)))
            addView(label("Модель", 12, muted, true, 10))
            addView(modelInput, LinearLayout.LayoutParams(-1, dp(52)))
            addView(label("Ключ хранится в локальных настройках приложения и не встраивается в APK. Используй собственный ключ.", 10, muted, false, 8))
        }
        AlertDialog.Builder(this)
            .setTitle("Настройки ASTRA")
            .setView(content)
            .setPositiveButton("Сохранить") { _, _ ->
                writeApiKey(keyInput.text.toString().trim())
                selectedModel = modelInput.text.toString().trim().ifBlank { "openai/gpt-4o-mini" }
                prefs.edit().putString("model", selectedModel).apply()
                toast("Настройки сохранены")
                render()
            }
            .setNeutralButton("Очистить ключ") { _, _ ->
                clearApiKey()
                toast("Ключ удалён с устройства")
                render()
            }
            .setNegativeButton("Отмена", null)
            .show().also { styleDialog(it) }
    }

    private fun showFlowSettings() {
        val options = arrayOf("360p · 3 секунды", "720p · 5 секунд", "1080p · 8 секунд")
        AlertDialog.Builder(this).setTitle("Параметры проекта").setItems(options) { _, which ->
            toast("Профиль выбран: ${options[which]}. Реальный запуск появится после интеграции Flow.")
        }.setNegativeButton("Закрыть", null).show().also { styleDialog(it) }
    }

    private fun showHistory() {
        val names = arrayOf("Текущий диалог", "Новая беседа")
        AlertDialog.Builder(this).setTitle("Диалоги").setItems(names) { _, which ->
            if (which == 1) newChat()
        }.show().also { styleDialog(it) }
    }

    private fun newChat() {
        history.clear()
        prefs.edit().remove("chat_history").apply()
        activeTool = ""
        render()
    }

    private fun loadHistory() {
        val raw = prefs.getString("chat_history", "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            val seenMedia = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val mediaUri = item.optString("mediaUri")
                if (mediaUri.isNotBlank() && !seenMedia.add(mediaUri)) continue
                history.add(item)
            }
        } catch (_: Exception) { history.clear() }
        flowPrompt = prefs.getString("flow_prompt", "") ?: ""
    }

    private fun saveHistory() {
        val arr = JSONArray()
        history.takeLast(100).forEach { arr.put(it) }
        prefs.edit().putString("chat_history", arr.toString()).apply()
    }

    private fun showComposerActions(anchor: View) {
        val menu = PopupMenu(this, anchor)
        listOf("Добавить видео с телефона", "Сократить", "Объясни проще", "Сделай список", "Продолжи").forEachIndexed { index, title ->
            menu.menu.add(0, index, index, title)
        }
        menu.setOnMenuItemClickListener { item ->
            if (item.title.toString() == "Добавить видео с телефона") pickVideoFromPhone() else applyQuick(item.title.toString())
            true
        }
        menu.show()
    }

    private fun applyQuick(action: String) {
        val instruction = when (action) {
            "Объясни проще" -> "Объясни предыдущий ответ проще."
            "Сократи", "Сократить" -> "Сократи предыдущий ответ, сохранив главное."
            "Сделай список" -> "Преобразуй предыдущий ответ в понятный список."
            else -> "Продолжи мысль с того места, где остановилась."
        }
        composer.setText(instruction)
        sendChat()
    }

    private fun startVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Говори, я слушаю")
            }
            startActivityForResult(intent, 501)
        } catch (_: Exception) { toast("На устройстве не найден сервис распознавания речи Android.") }
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == AliceBrowserPanel.FILE_CHOOSER_REQUEST) {
            alicePanel?.handleActivityResult(requestCode, resultCode, data)
            return
        }
        if (requestCode == REQUEST_PICK_VIDEO_STUDIO && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                videoStudioUri = uri
                videoStudioPositionMs = 0
                videoStudioInfo = readVideoStudioInfo(uri)
                currentTab = "chat"
                activeTool = "video"; scrollChatToBottom = true;
                render()
            } ?: toast("Видео не выбрано.")
            return
        }
        if (requestCode == REQUEST_PICK_VIDEO && resultCode == RESULT_OK) {
            data?.data?.let { addImportedVideo(it) } ?: toast("Видео не выбрано.")
            return
        }
        if (requestCode == REQUEST_PICK_ALICE_IMAGE) {
            if (resultCode == RESULT_OK) {
                val uri = data?.data
                if (uri != null) {
                    try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                    aliceSelectedImageUri = uri
                    currentTab = "chat"; activeTool = "alice"; scrollChatToBottom = false
                    render()
                    toast("Фото выбрано для Alice. Теперь добавь промпт и запусти.")
                } else toast("Фото не выбрано.")
            }
            return
        }
        if (requestCode == REQUEST_PICK_IMAGE && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                pillowSourceUri = uri
                pillowResultFile = null
                pillowStatus = "Изображение выбрано. Укажи максимальную ширину и нажми «Обработать»."
                currentTab = "chat"
                activeTool = "pillow"; scrollChatToBottom = true;
                render()
            } ?: toast("Изображение не выбрано.")
            return
        }
        if (requestCode == 501 && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                composer.setText(spoken)
                composer.setSelection(spoken.length)
            }
        }
    }

    private fun speak(text: String) {
        if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "astra_reply")
        else toast("Синтез речи Android ещё запускается.")
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    private fun iconButton(text: String, click: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 18f; gravity = Gravity.CENTER; setTextColor(cyan)
        background = round(surface2, 13)
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { leftMargin = dp(5) }
    }

    private fun actionButton(text: String, primary: Boolean, height: Int, click: () -> Unit) =
        TextView(this).apply {
            this.text = text; textSize = 13f; gravity = Gravity.CENTER
            setTextColor(white); typeface = Typeface.DEFAULT_BOLD
            background = if (primary) gradient(Color.rgb(91, 218, 202), Color.rgb(48, 184, 179), 14) else round(surface3, 14)
            setOnClickListener { click() }
        }

    private fun chip(text: String, selected: Boolean = false, click: () -> Unit = {}) =
        TextView(this).apply {
            this.text = text; textSize = 10f; gravity = Gravity.CENTER
            setTextColor(if (selected) white else muted)
            setPadding(dp(7), 0, dp(7), 0)
            background = round(if (selected) Color.rgb(25, 68, 73) else surface2, 30)
            setOnClickListener { click() }
        }

    private fun label(text: String, size: Int, color: Int, bold: Boolean, top: Int = 0) =
        TextView(this).apply {
            this.text = text; textSize = size.toFloat(); setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            if (top > 0) setPadding(0, dp(top), 0, 0)
        }

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), Color.argb(28, 190, 198, 230))
    }

    private fun gradient(start: Int, end: Int, radius: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply {
            cornerRadius = dp(radius).toFloat()
        }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}

// LIRA Motion Studio is wired to the local MotionRemixActivity.
