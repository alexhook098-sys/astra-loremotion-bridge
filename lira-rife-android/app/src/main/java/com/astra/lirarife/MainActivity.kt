package com.astra.lirarife

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {
    private var startUri: Uri? = null
    private var endUri: Uri? = null
    private lateinit var status: TextView
    private lateinit var startStatus: TextView
    private lateinit var endStatus: TextView
    private lateinit var generate: Button
    private var pendingScript: String? = null

    private val pickStart = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { startUri = uri; startStatus.text = "Изображение выбрано"; refresh() }
    }
    private val pickEnd = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { endUri = uri; endStatus.text = "Изображение выбрано"; refresh() }
    }

    private val storagePermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.WRITE_EXTERNAL_STORAGE] == true) {
            launchGeneration()
        } else {
            status.text = "Нужно разрешение на запись в Download, чтобы передать кадры Termux."
            toast("Разреши доступ к файлам и повтори запуск")
        }
    }

    private val termuxPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            launchTermux()
        } else {
            status.text = "Android не разрешил запуск Termux. Разреши LIRA RIFE доступ RUN_COMMAND в настройках приложений."
            toast("Не выдано разрешение Termux RUN_COMMAND")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 17, 24)
        window.navigationBarColor = Color.rgb(9, 17, 24)
        setContentView(screen())
        status.text = NativeRife.backendInfo()
    }

    private fun screen(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF091118.toInt(), 0xFF10242D.toInt(), 0xFF091118.toInt()))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = TextView(this).apply {
            text = "L"; textSize = 28f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(0xFF08191D.toInt())
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF7CFFE3.toInt(), 0xFF27BEB6.toInt())).apply { cornerRadius = dp(18).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }
        val name = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(13),0,0,0) }
        name.addView(txt("LIRA MOTION", 19f, WHITE, true))
        name.addView(txt("RIFE  •  MOTION STUDIO", 10f, MUTED, true))
        header.addView(logo); header.addView(name, LinearLayout.LayoutParams(0,-2,1f))
        header.addView(txt("STUDIO", 10f, MINT, true).apply {
            background = round(0xFF183A3F.toInt(), 30); setPadding(dp(12),dp(8),dp(12),dp(8))
        })
        page.addView(header)
        val galleryButton = Button(this).apply {
            text = "ОТКРЫТЬ ГАЛЕРЕЮ  →"; isAllCaps = false; textSize = 12f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(MINT)
            background = round(0xFF1D4146.toInt(), 14)
            setOnClickListener { startActivity(Intent(this@MainActivity, GalleryActivity::class.java)) }
        }
        page.addView(galleryButton, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(16) })

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(0xFF142B34.toInt(), 23)
            setPadding(dp(19),dp(20),dp(19),dp(18))
        }
        hero.addView(txt("Оживи движение\nмежду кадрами", 25f, WHITE, true))
        hero.addView(txt("Два ключевых изображения — плавная последовательность и готовое видео.", 14f, MUTED, false).apply {
            setPadding(0,dp(10),0,dp(16))
        })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chips.addView(chip("20 КАДРОВ")); chips.addView(gap(7)); chips.addView(chip("24 FPS")); chips.addView(gap(7)); chips.addView(chip("9:16"))
        hero.addView(chips)
        page.addView(hero, params(top=dp(24)))

        page.addView(section("01", "КЛЮЧЕВЫЕ КАДРЫ"), params(top=dp(25),bottom=dp(12)))
        page.addView(frameCard("START", "Начало движения", true))
        page.addView(frameCard("END", "Конец движения", false), params(top=dp(10)))

        page.addView(section("02", "ПАРАМЕТРЫ ВИДЕО"), params(top=dp(25),bottom=dp(12)))
        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(0xFF14262F.toInt(), 19)
            setPadding(dp(16),dp(5),dp(16),dp(5))
        }
        settings.addView(setting("Качество", "BALANCED · 360 PX"))
        settings.addView(line())
        settings.addView(setting("Промежуточные кадры", "20"))
        settings.addView(line())
        settings.addView(setting("Частота кадров", "24 FPS"))
        page.addView(settings)

        val nativeTest = Button(this).apply {
            text = "ПРОВЕРИТЬ НАТИВНЫЙ RIFE  →"; isAllCaps = false; textSize = 13f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(MINT)
            background = round(0xFF1D4146.toInt(), 15)
            setOnClickListener { startActivity(Intent(this@MainActivity, NativeTestActivity::class.java)) }
        }
        page.addView(nativeTest, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(18) })

        generate = Button(this).apply {
            text = "ТЕСТОВАЯ ГЕНЕРАЦИЯ     →"; isAllCaps = false; textSize = 15f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(0xFF071A1D.toInt())
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF7CFFE3.toInt(),0xFF35C9BD.toInt())).apply { cornerRadius = dp(17).toFloat() }
            setOnClickListener { startGeneration() }
        }
        page.addView(generate, LinearLayout.LayoutParams(-1,dp(58)).apply { topMargin=dp(22) })
        status = txt("Выбери START и END, чтобы подготовить генерацию.",13f,MUTED,false).apply {
            gravity=Gravity.CENTER; setPadding(dp(8),dp(13),dp(8),0)
        }
        page.addView(status)
        page.addView(txt("LIRA RIFE 0.2  •  JNI / VULKAN PORT IN PROGRESS",10f,0xFF66818A.toInt(),true).apply {
            gravity=Gravity.CENTER; setPadding(0,dp(22),0,0)
        })
        return scroll
    }

    private fun frameCard(tag:String, subtitle:String, first:Boolean):View {
        val card=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            background=round(0xFF14262F.toInt(),19); setPadding(dp(13),dp(13),dp(12),dp(13))
        }
        card.addView(txt(if(first) "Ⅰ" else "Ⅱ",23f,MINT,true).apply {
            gravity=Gravity.CENTER; background=round(0xFF1C4147.toInt(),13)
            layoutParams=LinearLayout.LayoutParams(dp(50),dp(58))
        })
        val info=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(13),0,dp(5),0) }
        info.addView(txt(tag,11f,MINT,true))
        info.addView(txt(subtitle,14f,WHITE,true))
        val state=txt("Пока не выбран",11f,MUTED,false)
        info.addView(state)
        card.addView(info,LinearLayout.LayoutParams(0,-2,1f))
        if(first) startStatus=state else endStatus=state
        card.addView(txt("ВЫБРАТЬ",10f,MINT,true).apply {
            gravity=Gravity.CENTER; background=round(0xFF1D4146.toInt(),11)
            setPadding(dp(12),dp(13),dp(12),dp(13))
            setOnClickListener { if(first) pickStart.launch("image/*") else pickEnd.launch("image/*") }
        })
        return card
    }

    private fun section(no:String,title:String)=LinearLayout(this).apply {
        orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
        addView(txt(no,11f,MINT,true).apply { background=round(0xFF1D4146.toInt(),8); setPadding(dp(9),dp(6),dp(9),dp(6)) })
        addView(txt(title,11f,MUTED,true).apply { setPadding(dp(10),0,0,0) })
    }
    private fun setting(k:String,v:String)=LinearLayout(this).apply {
        orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
        setPadding(0,dp(14),0,dp(14))
        addView(txt(k,13f,WHITE,false),LinearLayout.LayoutParams(0,-2,1f))
        addView(txt(v,11f,MINT,true))
    }
    private fun chip(s:String)=txt(s,10f,MINT,true).apply { background=round(0xFF1D4146.toInt(),30); setPadding(dp(10),dp(7),dp(10),dp(7)) }
    private fun line()=View(this).apply { setBackgroundColor(0xFF29434A.toInt()); layoutParams=LinearLayout.LayoutParams(-1,dp(1)) }
    private fun gap(w:Int)=View(this).apply { layoutParams=LinearLayout.LayoutParams(dp(w),1) }
    private fun txt(s:String,size:Float,color:Int,bold:Boolean)=TextView(this).apply {
        text=s; textSize=size; setTextColor(color); if(bold) typeface=Typeface.create("sans-serif",Typeface.BOLD)
    }
    private fun round(color:Int,r:Int)=GradientDrawable().apply { setColor(color); cornerRadius=dp(r).toFloat() }
    private fun params(top:Int=0,bottom:Int=0)=LinearLayout.LayoutParams(-1,-2).apply { topMargin=top; bottomMargin=bottom }
    private fun refresh() {
        val ready=startUri!=null && endUri!=null
        status.text=if(ready) "Оба кадра выбраны. Можно запускать обработку." else "Нужно выбрать оба ключевых кадра."
        generate.alpha=if(ready) 1f else 0.82f
    }
    private fun startGeneration() {
        if (android.os.Build.VERSION.SDK_INT <= 29 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            storagePermission.launch(arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ))
            return
        }
        launchGeneration()
    }

    private fun launchGeneration() {
        val s=startUri ?: run { toast("Сначала выбери START"); return }
        val e=endUri ?: run { toast("Теперь выбери END"); return }
        try {
            val base=File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"LiraRife")
            val input=File(base,"input")
            if (!input.exists() && !input.mkdirs()) error("Не удалось создать папку: " + input.absolutePath)
            check(input.isDirectory && input.canWrite()) { "Нет доступа на запись: " + input.absolutePath }
            val startFile=File(input,"start.png")
            val endFile=File(input,"target.png")
            copyUri(s,startFile); copyUri(e,endFile)
            check(startFile.isFile && startFile.length() > 0L) { "START не записан: " + startFile.absolutePath }
            check(endFile.isFile && endFile.length() > 0L) { "END не записан: " + endFile.absolutePath }
            val output=File(base,"output_balanced_20")
            val script="cd ~/lira-rife-generator && RIFE_BIN=\"\$HOME/rife-v4.6-adreno-no-precision/rife-v4.6/rife-ncnn-vulkan\" RIFE_MODEL=\"\$HOME/rife-v4.6-adreno-no-precision/rife-v4.6/model\" GPU_ID=0 ./generate.sh \""+input.absolutePath+"/start.png\" \""+input.absolutePath+"/target.png\" \""+output.absolutePath+"\" 20 balanced && ./make_video.sh \""+output.absolutePath+"\" \""+base.absolutePath+"/lira_output.mp4\" 24"
            pendingScript = script
            if (checkSelfPermission("com.termux.permission.RUN_COMMAND") != PackageManager.PERMISSION_GRANTED) {
                termuxPermission.launch("com.termux.permission.RUN_COMMAND")
                return
            }
            launchTermux()
        } catch(t:Throwable) { status.text="Ошибка: "+t.message; toast("Не удалось запустить обработку") }
    }
    private fun launchTermux() {
        val script = pendingScript ?: run { status.text = "Команда генерации не подготовлена."; return }
        try {
            val intent=Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux","com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH","/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS",arrayOf("-lc",script))
                putExtra("com.termux.RUN_COMMAND_WORKDIR","/data/data/com.termux/files/home")
                putExtra("com.termux.RUN_COMMAND_BACKGROUND",true)
            }
            startService(intent)
            pendingScript = null
            status.text="Тестовая генерация передана старому Termux-движку. Нативный RIFE пока проверяется отдельно."
            toast("Запущен контрольный Termux-прототип")
        } catch(t:Throwable) {
            status.text="Ошибка запуска Termux: "+t.message
            toast("Не удалось запустить обработку")
        }
    }

    private fun copyUri(uri:Uri,dest:File) {
        contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть изображение" }
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
    }
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    companion object { private const val WHITE=Color.WHITE; private const val MUTED=0xFF9FB3BA.toInt(); private const val MINT=0xFF7CFFE3.toInt() }
}
