package app.xiaobao

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** 小寶的設定：打勾的都好了，就只要按圓球說話 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private var u = 1f
    private var desk = "…"
    private var tip = ""
    private var typing = false
    private var skipNote = ""

    private fun px(v: Int) = (v * u).toInt()
    private fun text(t: String, size: Int, bold: Boolean = false, col: Int = Color.WHITE) = TextView(this).apply { text = t; setTextSize(0, size * u); setTextColor(col); if (bold) typeface = Typeface.DEFAULT_BOLD }
    private fun round(fill: Int, line: Int = 0, r: Int = 22) = GradientDrawable().apply { setColor(fill); cornerRadius = r * u; if (line != 0) setStroke(px(3), line) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this); prefs.quit = false
        @Suppress("DEPRECATION") val pt = android.graphics.Point().also { windowManager.defaultDisplay.getSize(it) }
        u = minOf(maxOf(pt.x, 1) / 1280f, maxOf(pt.y, 1) / 720f).coerceAtLeast(0.4f)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(40), px(20), px(40), px(12)); setBackgroundColor(Color.rgb(0x0D, 0x08, 0x26)) }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(object : View(this@MainActivity) { override fun onDraw(cv: Canvas) { BallUi.ball(cv, width / 2f, height / 2f, width / 2f - 2, 0f) } }, LinearLayout.LayoutParams(px(84), px(84)))
            addView(text("小寶車機版", 44, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = px(22) })
            addView(text("作者：ArchieKUO　v${BuildConfig.VERSION_NAME}", 26, true, Color.rgb(0xF5, 0xC7, 0x6B)).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD_ITALIC) })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(12) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        hook(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); hook(i) }

    override fun onPause() { super.onPause(); Core.page = false; Core.changed() }

    override fun onResume() {
        super.onResume(); Core.page = true; Core.changed()
        if (prefs.quit) return
        CarService.send(this, CarService.SHOW)
        Thread {
            if (prefs.key.isBlank()) KeyFinder.find(this)?.let { prefs.key = it.first; tip = "已從「${it.second}」讀到金鑰"; Core.log("從 ${it.second} 讀到金鑰"); Voice.prepare(this) }
            desk = Desk.version(this)
            runOnUiThread { draw() }
        }.start()
        draw()
    }

    /** 一列：左邊說明、右邊按鈕；ok：true 打勾、false 要處理、null 一般設定 */
    private fun row(title: String, sub: String, ok: Boolean?, button: String?, act: () -> Unit) {
        list.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = round(Color.rgb(0x1B, 0x13, 0x45), if (ok == false) BallUi.PINK else 0); setPadding(px(26), px(14), px(20), px(14))
            addView(text(when (ok) { true -> "✓"; false -> "！"; null -> "・" }, 40, true, when (ok) { true -> BallUi.CYAN; false -> BallUi.PINK; null -> Color.WHITE }).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(px(56), WRAP_CONTENT))
            addView(LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL
                addView(text(title, 32, true)); if (sub.isNotEmpty()) addView(text(sub, 25, false, Color.rgb(0xCF, 0xC9, 0xEE))) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = px(10) })
            if (button != null) addView(text(button, 30, true).apply { gravity = Gravity.CENTER; background = round(Color.rgb(0x5A, 0x3F, 0xD6), 0, 18); setPadding(px(26), px(12), px(26), px(12)); minWidth = px(210); setOnClickListener { act() } })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(12) })
    }

    private fun draw() {
        if (typing) return
        list.removeAllViews()
        if (picking) { voices(); return }
        if (testing) { tests(); return }
        if (reading) { story(); return }
        val ball = BallUi.allowed(this)
        row("Gemini 金鑰", tip.ifBlank { if (prefs.key.isBlank()) "把金鑰存成文字檔（.txt）放進 USB，插上後按「讀取」" else "已經有了" }, prefs.key.isNotBlank(), "讀取 USB") { readUsb() }
        row("浮在其他畫面上", if (ball) "已允許" else "要允許，高德和 YouTube 上面才看得到圓球", ball, if (ball) null else "去允許") {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (e: Throwable) { tip = ""; startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } }
        row("車機桌面", if (desk.isBlank()) "連不到。請安裝車機桌面 2.2 以上，才能控制音樂和導航" else if (desk == "…") "檢查中…" else "已連上（v$desk）", if (desk == "…") null else desk.isNotBlank(), null) {}
        row("最近發生什麼事", "小寶自己不見、聽不到時，按這裡拍一張給 Claude", null, "看紀錄") { reading = true; draw() }
        row("叫名字就會聽", if (prefs.ear && CarService.tooSlow) "車機現在太忙，休息一下會自己恢復；先按圓球說話" else if (prefs.ear) "現在開著：叫「小寶小寶」說中文，叫「Hi BoBo」說英文" else "現在關著：只有按圓球才會聽", if (prefs.ear) !CarService.tooSlow else null, if (prefs.ear) "按我關掉" else "按我打開") { prefs.ear = !prefs.ear; CarService.send(this, CarService.EAR); draw() }
        if (prefs.ear) row("叫名字後說「我在」", if (prefs.greet) "現在開著：小寶說「我在」，BoBo 說 I'm here" else "現在關著：只有「嗶」一聲", if (prefs.greet) true else null, if (prefs.greet) "按我關掉" else "按我打開") { prefs.greet = !prefs.greet; draw() }
        row("聊天時等多久才離開", "" + when (prefs.stay) { 8 -> "短，等 8 秒"; 30 -> "長，等 30 秒"; else -> "中，等 15 秒" } + "；叫它做事會早點離開", null, "換一種") { prefs.stay = when (prefs.stay) { 8 -> 15; 15 -> 30; else -> 8 }; draw() }
        val skip = SkipAd.allowed(this)
        row("自動略過 YouTube 廣告", skipNote.ifBlank { if (!prefs.skipAds) "現在關著" else if (skip) "現在開著：出現「略過」就幫您按" else "還差一步：在協助工具裡把「小寶」打開" }, if (!prefs.skipAds) null else skip, if (prefs.skipAds && skip) "按我關掉" else if (prefs.skipAds) "去打開" else "按我打開") {
            skipNote = ""
            if (prefs.skipAds && skip) prefs.skipAds = false
            else { prefs.skipAds = true
                if (!skip) try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Throwable) { prefs.skipAds = false; skipNote = "這台車機沒有「協助工具」這一頁，不能用" } }
            draw() }
        row("小寶說話的音量", "現在是：${prefs.say} 格（最大 6 格），音樂不受影響", null, "換一種") { prefs.say = if (prefs.say >= 6) 1 else prefs.say + 1; draw(); if (Core.st == St.IDLE) { sample?.close(); sample = Player().also { s -> Voice.play(this, s, "here", false); Core.main.postDelayed({ s.close() }, 7000) } } }
        if (prefs.ear) row("聽名字的靈敏度", when (prefs.sens) { "high" -> "現在是：高（車上建議用這個）"; "mid" -> "現在是：中（比較不會自己醒來）"; else -> "現在是：低（要叫得很清楚）" }, null, "換一種") {
            prefs.sens = when (prefs.sens) { "high" -> "mid"; "mid" -> "low"; else -> "high" }; CarService.send(this, CarService.EAR); draw() }
        row("測試麥克風", if (prefs.micOk) "這台用的是「${Mic.KINDS[prefs.micKind.coerceIn(0, Mic.KINDS.size - 1)].name}」收音" else "小寶聽不到您說話時，按這裡", if (prefs.micOk) true else null, "測試") { testing = true; Core.test = Core.Test("準備中…", emptyList(), false); CarService.send(this, CarService.TEST); draw(); watch() }
        row("跟小寶說話", "也可以隨時按畫面旁邊的圓球；再按一下就停", null, "開始說") { CarService.send(this, CarService.TAP) }
        row("說話的聲音", "小寶：${Voice.name(prefs.voice)}　　BoBo：${Voice.name(prefs.voiceEn)}", null, "挑聲音") { picking = true; voiceNote = ""; draw() }
        row("這台車", (if (prefs.small) "小車：收音和聊天照 v3.3" else "大車：用測試挑到的收音方式") + (if (prefs.car == "auto") "（自動認的）" else "（您選的）"), null, if (prefs.small) "換成大車" else "換成小車") { prefs.car = if (prefs.small) "big" else "small"; CarService.send(this, CarService.EAR); draw() }
        row("常講的人名", prefs.names.ifBlank { "怕小寶聽錯的名字，寫在這裡" }, null, "修改") { ask("常講的人名（用、隔開）", prefs.names, InputType.TYPE_CLASS_TEXT) { prefs.names = it } }
        row("住的地方", "現在是：${prefs.place}（問天氣時用）", null, "修改") { ask("住的地方", prefs.place, InputType.TYPE_CLASS_TEXT) { prefs.place = it } }
        row("手動輸入金鑰", "沒有 USB 時才用", null, "輸入") { ask("Gemini 金鑰", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) { if (it.length > 20) { prefs.key = it; prefs.model = ""; tip = "已經有了"; Voice.prepare(this) } else tip = "金鑰太短，請再看一次" } }
        row("關閉小寶", "圓球會收起來；再打開小寶就會回來", null, "關閉") { prefs.quit = true; stopService(Intent(this, CarService::class.java)); finish() }
    }

    // ---- 挑聲音：和平板一樣，小寶、BoBo 分開選，點一個就唸給他聽 ----
    private var picking = false; private var pickEn = false; private var voiceNote = ""; private var sample: Player? = null
    private fun key(t: String, on: Boolean, act: () -> Unit) = text(t, 34, true).apply { gravity = Gravity.CENTER; background = round(if (on) Color.rgb(0x5A, 0x3F, 0xD6) else Color.rgb(0x1B, 0x13, 0x45), if (on) BallUi.CYAN else 0, 18); setOnClickListener { act() } }
    private fun line(keys: List<View>, h: Int) = list.addView(LinearLayout(this).apply { keys.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = px(16) }) } }, LinearLayout.LayoutParams(MATCH_PARENT, px(h)).apply { bottomMargin = px(14) })
    private fun voices() {
        line(listOf(key("小寶（中文）", !pickEn) { pickEn = false; voiceNote = ""; draw() }, key("BoBo（英文）", pickEn) { pickEn = true; voiceNote = ""; draw() }, key("回設定", false) { picking = false; sample?.close(); sample = null; draw() }), 92)
        list.addView(text(voiceNote.ifBlank { "點一個，就唸給你聽" }, 30, false, if (voiceNote.isBlank()) Color.rgb(0xCF, 0xC9, 0xEE) else BallUi.CYAN).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH_PARENT, px(48)).apply { bottomMargin = px(10) })
        val now = if (pickEn) prefs.voiceEn else prefs.voice
        Voice.voices.chunked(3).forEach { r -> line(r.map { (t, v) -> key(t, v == now) { if (pickEn) prefs.voiceEn = v else prefs.voice = v; Core.log("挑聲音：${if (pickEn) "BoBo" else "小寶"} $t"); hear(t) } }, 112) }
    }
    private fun hear(name: String) {
        if (prefs.key.isBlank()) { voiceNote = "已選「$name」。有了金鑰才能試聽"; draw(); return }
        val en = pickEn; voiceNote = "「$name」準備中，大約十秒後唸給你聽"; draw()
        Voice.prepare(this) { ok -> Core.main.post {
            sample?.close(); sample = null; voiceNote = if (ok) "" else "已選「$name」，現在沒辦法試聽，聊天時會用這個聲音"
            if (picking) { draw(); if (ok && Core.st == St.IDLE) sample = Player().also { s -> Voice.play(this, s, "here", en); Core.main.postDelayed({ s.close() }, 7000) } }
        } }
    }

    // ---- 測試麥克風：自動試每一種，結果用大字寫，拍照就看得懂 ----
    private var testing = false; private var shown: Core.Test? = null; private var meter: View? = null
    private fun tests() {
        val t = Core.test; shown = t
        list.addView(text(t?.title ?: "測試停了，請再按一次「測試」", 40, true, BallUi.CYAN).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(14) })
        meter = object : View(this) {
            private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(cv: Canvas) { val r = height / 2f
                p.color = Color.rgb(0x1B, 0x13, 0x45); cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
                p.color = BallUi.CYAN; val w = height + (width - height) * Core.level.coerceIn(0f, 1f); cv.drawRoundRect(0f, 0f, w, height.toFloat(), r, r, p) }
        }
        if (t?.done != true) list.addView(meter, LinearLayout.LayoutParams(MATCH_PARENT, px(44)).apply { bottomMargin = px(16) })
        else line(listOf(key("再測一次", true) { Core.test = Core.Test("準備中…", emptyList(), false); CarService.send(this, CarService.TEST); draw(); watch() }, key("回設定", false) { testing = false; draw() }), 92)
        t?.lines?.forEach { (ok, x) -> list.addView(text((when (ok) { true -> "✓　"; false -> "✕　"; null -> "・　" }) + x, 30, true, when (ok) { true -> Color.WHITE; false -> BallUi.PINK; null -> Color.rgb(0xCF, 0xC9, 0xEE) }), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(8) }) }
    }
    // ---- 最近的紀錄：最新的在最上面，拍照就看得懂 ----
    private var reading = false
    private fun story() {
        line(listOf(key("重新整理", true) { draw() }, key("回設定", false) { reading = false; draw() }), 92)
        val all = try { Core.book?.readLines() ?: emptyList() } catch (e: Throwable) { emptyList() }.ifEmpty { synchronized(Core.logs) { Core.logs.toList() } }
        all.takeLast(60).reversed().forEach { x -> list.addView(text(x.take(110), 27, true, if (listOf("當機", "關掉", "出錯", "中斷", "停了", "會停", "重新開始").any { it in x }) BallUi.PINK else Color.WHITE), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(4) }) }
    }
    private fun watch() { Core.main.postDelayed(object : Runnable { override fun run() {
        if (!testing || isFinishing) return
        if (Core.test !== shown) draw() else meter?.invalidate()
        if (Core.test?.done != true && Core.test != null) Core.main.postDelayed(this, 80)
    } }, 80) }

    private fun readUsb() {
        tip = "正在找…"; draw()
        Thread {
            val k = KeyFinder.find(this)
            if (k == null) tip = "找不到。請看 USB 有沒有插好，文字檔要是 .txt" else { prefs.key = k.first; prefs.model = ""; tip = "已從「${k.second}」讀到金鑰"; Voice.prepare(this) }
            runOnUiThread { draw() }
        }.start()
    }

    /** 直接在列表裡改，不跳大視窗 */
    private fun ask(title: String, old: String, type: Int, save: (String) -> Unit) {
        typing = true; list.removeAllViews()
        val e = EditText(this).apply { setText(old); inputType = type; setTextSize(0, 36 * u); setTextColor(Color.WHITE); setSingleLine(); setSelection(length()) }
        list.addView(text(title, 34, true))
        list.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        fun close() { typing = false; (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(e.windowToken, 0); draw() }
        fun ok() { save(e.text.toString().trim()); close() }
        e.setOnEditorActionListener { _, _, _ -> ok(); true }
        typing = false
        row("改好了按「確定」", "", null, "確定") { ok() }
        row("不改了", "", null, "返回") { close() }
        typing = true
        e.requestFocus(); e.post { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(e, 0) }
    }

    @Deprecated("") override fun onBackPressed() { if (typing) { typing = false; draw() } else if (picking) { picking = false; draw() } else if (reading) { reading = false; draw() } else if (testing) { testing = false; if (Core.test?.done != true) CarService.send(this, CarService.STOP); draw() } else super.onBackPressed() }

    /** 只給雲端模擬車機測試用；正式版不會動 */
    private fun hook(i: Intent) {
        if (!BuildConfig.HOOKS) return
        i.getStringExtra("ws")?.let { prefs.ws = it }
        i.getStringExtra("key")?.let { prefs.key = it }
        i.getStringExtra("wav")?.let { CarService.testWav = it }
        i.getStringExtra("broken")?.let { Mic.broken = it }
        if (i.hasExtra("duplex")) Mic.duplex = i.getBooleanExtra("duplex", false)
        i.getStringExtra("slow")?.let { CarService.slowTest = it.toLong() }
        i.getStringExtra("quiet")?.let { Mic.quiet = it.toFloat() }
        if (i.hasExtra("realmic")) CarService.realMic = i.getBooleanExtra("realmic", false)
        i.getStringExtra("tool")?.let { n -> val a = i.getStringExtra("args") ?: "{}"
            Thread { val r = Tools.run(this, n, org.json.JSONObject(a)); Core.log("TOOL $n → " + r.toString().take(900)) }.start() }
        i.getStringExtra("echo")?.let { Mic.echo = it.toInt() }
        i.getStringExtra("slowturn")?.let { Turn.slowTest = it.toLong() }
        i.getStringExtra("mockway")?.let { Live.way = it.toInt() }
        i.getStringExtra("cmd")?.let { CarService.send(this, it) }
        if (i.getBooleanExtra("bg", false)) moveTaskToBack(true)
    }
}
