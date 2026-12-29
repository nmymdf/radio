package app.xiaobao

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class St { OFF, IDLE, LISTEN, SPEAK }

class Msg(val mine: Boolean, var text: String)

/** Shared state between the listening service and the screen. */
object Core {
    @Volatile var st = St.IDLE
    val msgs = ArrayList<Msg>()          // main thread only; memory only, never saved
    val logs = ArrayDeque<String>()
    @Volatile var note = ""              // short error shown in big letters
    @Volatile var doing = ""             // shown while something is being looked up or done
    @Volatile var level = 0f             // 0..1, how loud he is speaking
    @Volatile var thinking = false
    /** 地點的三張大卡（或沒網路時的四顆大按鈕） */
    class Card(val top: String, val main: String, val sub: String, val run: () -> Unit)
    @Volatile var cards: List<Card> = emptyList()
    var onChange: (() -> Unit)? = null
    /** The user closed the screen: everything goes on by voice alone until they open it. */
    @Volatile var dark = false
    /** 設定頁開著：圓球先收起來，才不會蓋住按鈕 */
    @Volatile var page = false
    /** 測試麥克風的進度；null＝沒有在測 */
    class Test(val title: String, val lines: List<Pair<Boolean?, String>>, val done: Boolean)
    @Volatile var test: Test? = null
    @Volatile var earLoad = -1
    /** Called as BoBo: this conversation is in English. */
    @Volatile var en = false
    @Volatile var onDark: ((Boolean) -> Unit)? = null
    val main = Handler(Looper.getMainLooper())

    fun changed() = main.post { onChange?.invoke() }

    /** The same lines in a file on the tablet, because the system soon washes its own log away. Only the installer copies it. */
    @Volatile var book: File? = null
    private val pen = java.util.concurrent.Executors.newSingleThreadExecutor()
    fun log(s: String) {
        Log.i("xiaobao", s)
        book?.let { f -> pen.execute { try {
            if (f.length() > 300_000) { val old = File(f.path + ".old"); old.delete(); f.renameTo(old) }
            f.appendText(SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date()) + "  " + s + "\n") } catch (e: Throwable) {} } }
        synchronized(logs) {
            logs.addLast(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + "  " + s)
            while (logs.size > 200) logs.removeFirst()
        }
        changed()
    }

    private var newTurn = true
    fun endTurn() = main.post { newTurn = true }
    fun say(mine: Boolean, t: String) = main.post {
        val last = msgs.lastOrNull()
        if (last != null && last.mine == mine && !newTurn) last.text += t
        else msgs.add(Msg(mine, t.trimStart()))
        newTurn = false
        while (msgs.size > 30) msgs.removeAt(0)
        onChange?.invoke()
    }
    /** The previous talk, kept in memory for a few minutes so that "tell me more" works after calling again. */
    @Volatile var recent = ""; private set
    @Volatile var endedAt = 0L
    fun carry() { endedAt = System.currentTimeMillis(); main.post { gather() } }
    private fun gather() { recent = msgs.takeLast(8).joinToString("\n") { (if (it.mine) "他：" else "你：") + it.text.take(300) } }
    fun clearMsgs() = main.post {
        gather()
        msgs.clear(); newTurn = true; onChange?.invoke() }

    @Volatile private var client: OkHttpClient? = null

    /** Old Android lacks Google's newer root certificates, so they are bundled. */
    fun http(c: Context): OkHttpClient = client ?: synchronized(this) {
        client ?: run {
            val certs = HandshakeCertificates.Builder().addPlatformTrustedCertificates()
            c.resources.openRawResource(R.raw.roots).use { s ->
                CertificateFactory.getInstance("X.509").generateCertificates(s)
                    .forEach { certs.addTrustedCertificate(it as X509Certificate) }
            }
            val h = certs.build()
            OkHttpClient.Builder()
                .sslSocketFactory(h.sslSocketFactory(), h.trustManager)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build().also { client = it }
        }
    }
}

class Prefs(c: Context) {
    private val p = c.applicationContext.getSharedPreferences("x", Context.MODE_PRIVATE)
    var key: String get() = p.getString("key", "")!!; set(v) { p.edit().putString("key", v.trim()).commit() }
    private fun s(k: String, v: String) { p.edit().putString(k, v).commit() }
    private fun g(k: String) = p.getString(k, "")!!
    var voice: String get() = p.getString("voice13", if (p.getString("voice", "") == "Charon") "Charon" else "Achernar")!!; set(v) = s("voice13", v)
    var ttsModel: String get() = g("tts"); set(v) = s("tts", v)
    /** English keeps the voice that Archie liked from the start. */
    var voiceEn: String get() = p.getString("voiceEn", if (p.getString("voice", "") == "Charon") "Charon" else "Aoede")!!; set(v) = s("voiceEn", v)
    var quit: Boolean get() = p.getBoolean("quit", false); set(v) { p.edit().putBoolean("quit", v).commit() }
    /** The model that refused the finer settings. */
    var plain: String get() = g("plain"); set(v) = s("plain", v)
    /** 圓球的位置：在右邊嗎、高度（0..1） */
    var ballRight: Boolean get() = p.getBoolean("ballRight", true); set(v) { p.edit().putBoolean("ballRight", v).apply() }
    var ballY: Float get() = p.getFloat("ballY", 0.45f); set(v) { p.edit().putFloat("ballY", v).apply() }
    /** 他常講的人名：Gemini 沒聽過的名字容易聽成別的東西 */
    var names: String get() = p.getString("names", "楊乃一")!!; set(v) { p.edit().putString("names", v.trim()).apply() }
    var place: String get() = p.getString("place", "新店")!!; set(v) { p.edit().putString("place", v.trim()).apply() }
    /** 叫名字就會聽 */
    var ear: Boolean get() = p.getBoolean("ear", true); set(v) { p.edit().putBoolean("ear", v).commit() }
    /** 聽名字的靈敏度 low、mid、high。車上吵，量過以後預設用高 */
    var sens: String get() = p.getString("sens", "high")!!; set(v) { p.edit().putString("sens", v).commit() }
    /** 小寶自己說話的大小聲，1 到 6，4 是原來的聲音 */
    var say: Int get() = p.getInt("say", 4); set(v) { p.edit().putInt("say", v.coerceIn(1, 6)).commit(); Player.gain = Player.STEPS[v.coerceIn(1, 6) - 1] }
    /** 叫名字後說「我在」 */
    var greet: Boolean get() = p.getBoolean("greet", true); set(v) { p.edit().putBoolean("greet", v).commit() }
    /** 回答完等幾秒才離開：8、15、30 */
    var stay: Int get() = p.getInt("stay", 15); set(v) { p.edit().putInt("stay", v).commit() }
    var skipAds: Boolean get() = p.getBoolean("skipAds", false); set(v) { p.edit().putBoolean("skipAds", v).commit() }
    /** 這台是哪輛車：auto 自動認、small 小車、big 大車。小車的收音和聊天照 v3.3，不跟著大車的修正改 */
    var car: String get() = p.getString("car", "auto")!!; set(v) { p.edit().putString("car", v).commit() }
    /** 小車是 Android 9、大車是 8.1 */
    val small: Boolean get() = when (car) { "small" -> true; "big" -> false; else -> android.os.Build.VERSION.SDK_INT >= 28 }
    /** v3.5 到 v3.7 可能在小車上自己把靈敏度調低，第一次開 v3.8 時調回來 */
    fun back38() { if (!p.getBoolean("v38", false)) { p.edit().putBoolean("v38", true).commit(); if (small) { sens = "high"; falseWake = 0; Core.log("小車：收音和靈敏度恢復成 v3.3 的樣子") } } }
    /** 這台車機能用的收音方式、有沒有確定聽得到、要放大幾倍 */
    var micKind: Int get() = if (small) p.getInt("smallKind", 0).coerceIn(0, 1) else p.getInt("micKind", 0); set(v) { p.edit().putInt(if (small) "smallKind" else "micKind", v).commit() }
    var micOk: Boolean get() = p.getBoolean("micOk", false); set(v) { p.edit().putBoolean("micOk", v).commit() }
    /** 用這種收音方式，Gemini 真的聽懂過他說的話 */
    var micWords: Boolean get() = p.getBoolean("micWords", false); set(v) { p.edit().putBoolean("micWords", v).commit() }
    /** 自己醒來、結果沒人說話，連續幾次 */
    var falseWake: Int get() = p.getInt("falseWake", 0); set(v) { p.edit().putInt("falseWake", v).commit() }
    /** 正在聊；下次啟動時還是 true，表示上次聊到一半整個程式被關掉 */
    var talking: Boolean get() = p.getBoolean("talking", false); set(v) { p.edit().putBoolean("talking", v).commit() }
    /** 上次當機的原因 */
    var crash: String get() = p.getString("crash", "") ?: ""; set(v) { p.edit().putString("crash", v).commit() }
    private var gain = -1f
    var boost: Float
        get() { if (small) return 1f; if (gain < 0) gain = p.getFloat("boost", 1f); return gain }
        set(v) { gain = v.coerceIn(1f, 10f); p.edit().putFloat("boost", gain).commit() }
    /** 正在載入認名字的程式；如果每次載入都害小寶關掉，就不要再載 */
    var loading: Int get() = p.getInt("loading", 0); set(v) { p.edit().putInt("loading", v).commit() }
    var mic: Boolean get() = p.getBoolean("mic", true); set(v) { p.edit().putBoolean("mic", v).apply() }
    var model: String get() = p.getString("model", "")!!; set(v) { p.edit().putString("model", v).apply() }
    /** Used by the emulator test only. */
    var ws: String get() = p.getString("ws", "")!!; set(v) { p.edit().putString("ws", v).commit() }
}
