package app.xiaobao

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import java.io.File
import kotlin.math.sqrt

/**
 * 圓球一直在。按圓球、或叫「小寶小寶」「Hi BoBo」就開始聊；等名字的時候只在車機裡面聽，不上網。
 * 說完了沒由 Turn 判斷，連線和重送由 Live 負責，這裡只管麥克風、什麼時候聽、什麼時候離開。
 */
class CarService : Service() {
    companion object {
        const val SHOW = "show"; const val TAP = "tap"; const val TALK = "talk"; const val STOP = "stop"; const val QUIT = "quit"
        const val HUSH = "hush"; const val EAR = "ear"; const val TEST = "test"
        fun send(c: Context, cmd: String) { try { c.startService(Intent(c, CarService::class.java).setAction(cmd)) } catch (e: Throwable) { Core.log("服務叫不起來：${e.message}") } }
        const val QUIET_FIRST = 10_000L          // 按了之後一直沒說話
        const val QUIET_DONE = 8_000L            // 叫它做事，做完就早點走；聊天才等久一點
        @Volatile var testWav: String? = null    // 只給模擬車機測試用
        @Volatile var realMic = false
        @Volatile var up = false
        private var caught = false
        /** 這台車機跟不上叫名字 */
        @Volatile var tooSlow = false
        @Volatile var slowTest = 0L              // 只給模擬車機測試用
    }

    private lateinit var prefs: Prefs
    private lateinit var player: Player
    private lateinit var ui: BallUi
    @Volatile private var run = false
    @Volatile private var want: String? = null
    @Volatile private var live: Live? = null
    @Volatile private var failText: String? = null
    private val bell = Object()
    @Volatile private var hushUntil = 0L          // 別的 App 要用麥克風，先讓開

    override fun onBind(i: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        Core.book = getExternalFilesDir(null)?.let { File(it, "log.txt") }
        Core.log("小寶車機版 ${BuildConfig.VERSION_NAME} 開始")
        if (prefs.crash.isNotBlank()) Core.log("上次當機：${prefs.crash}") else if (prefs.talking) Core.log("上次聊到一半，整個程式被車機關掉")
        prefs.crash = ""; prefs.talking = false
        // 當機時把原因留下來，下次啟動寫進紀錄
        val old = Thread.getDefaultUncaughtExceptionHandler()
        if (!caught) { caught = true; Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { val at = e.stackTrace.firstOrNull { it.className.startsWith("app.xiaobao") }; prefs.crash = "$e（${at?.fileName}:${at?.lineNumber}）".take(300) } catch (x: Throwable) {}
            old?.uncaughtException(t, e) } }
        prefs.back40(); Core.log("這台車：${if (prefs.small) "小車，收音照 v3.3" else "大車"}（Android ${android.os.Build.VERSION.RELEASE}）")
        player = Player(); prefs.say = prefs.say
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this).setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("小寶").setContentText("叫「小寶小寶」或按圓球").setContentIntent(open).build())
        ui = BallUi(this, player)
        ui.show()
        run = true; up = true
        if (!prefs.quit) Voice.prepare(this)
        Thread({ main() }, "ear").start()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        when (i?.action) {
            QUIT -> { prefs.quit = true; stopSelf(); return START_NOT_STICKY }
            SHOW, null -> { ui.show(); hushUntil = 0; synchronized(bell) { bell.notifyAll() } }
            HUSH -> { hushUntil = System.currentTimeMillis() + 30_000; synchronized(bell) { bell.notifyAll() } }
            else -> { want = i.action; synchronized(bell) { bell.notifyAll() }
                // 按了四秒還沒人理：卡住了，整個重來
                val a = i.action
                Core.main.postDelayed({ if (run && want == a && !loadingNow && SystemClock.elapsedRealtime() - beat > 12_000) { Core.log("小寶卡住了，重新開始"); Process.killProcess(Process.myPid()) } }, 13_000) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        run = false; up = false; synchronized(bell) { bell.notifyAll() }
        live?.close(); player.close(); ui.hide()
        super.onDestroy()
    }

    // ---- 說話時請音樂讓一下 ----
    private val am by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val focus = AudioManager.OnAudioFocusChangeListener { }
    /** 有些 YouTube 不理「請讓一下」，就直接按它的暫停；聊完再幫它按播放 */
    @Volatile private var pressed = false
    /** 正在出聲的影音（導航說話不算） */
    private fun sounding(): Boolean {
        if (!am.isMusicActive) return false
        if (android.os.Build.VERSION.SDK_INT < 26) return true
        return try { am.activePlaybackConfigurations.any { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_MEDIA || it.audioAttributes.usage == android.media.AudioAttributes.USAGE_UNKNOWN } } catch (e: Throwable) { true }
    }
    @Suppress("DEPRECATION") private fun hushMusic() {
        pressed = false; Tube.again = true
        val was = sounding()
        val r = am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        Core.log(if (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) "音樂先讓開" else "音樂沒有讓開")
        if (!was) return
        // 照做的都是馬上停；還在響的就是不理的
        var n = 0; while (n++ < 5 && sounding()) Thread.sleep(100)
        if (!sounding()) return
        Tube.key(this, true); pressed = true
        n = 0; while (n++ < 5 && sounding()) Thread.sleep(100)
        Core.log(if (sounding()) "按了暫停，還是有聲音" else "它沒有讓開，直接按了暫停")
    }
    @Suppress("DEPRECATION") private fun musicBack() {
        am.abandonAudioFocus(focus); Core.log("音樂可以回來了")
        if (Tube.hold) { Tube.hold = false; Core.main.postDelayed({ Tube.key(this, true) }, 700) }
        else if (pressed && Tube.again) Core.main.postDelayed({ if (Core.st == St.IDLE) { Tube.key(this, false); Core.log("幫它接著播") } }, 700)
        pressed = false
    }

    // ---- 麥克風 ----
    private val frame = Mic.FRAME
    private val mic by lazy { Mic(prefs) }
    @Volatile private var loadingNow = false                         // 比較慢的車機載入要好幾秒，不算卡住
    @Volatile private var beat = SystemClock.elapsedRealtime()       // 主迴圈還活著
    private fun openMic() = mic.openAny()
    private fun closeMic() = mic.close()
    private fun read(b: ShortArray, late: Long = Mic.LATE, speaking: Boolean = false): Boolean { beat = SystemClock.elapsedRealtime(); return mic.read(b, late, speaking) }
    private fun rms(b: ShortArray) = Mic.rms(b)
    private fun bytes(b: ShortArray) = ByteArray(b.size * 2) { (b[it / 2].toInt() shr (8 * (it and 1))).toByte() }

    // ---- 對話 ----
    @Suppress("DEPRECATION")
    private fun online() = try { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo?.isConnected == true } catch (e: Throwable) { true }

    /** 沒有網路時不能聊天，給四顆大按鈕，至少最常用的還能按 */
    private fun offlineCards() {
        fun act(cmd: String, vararg p: Pair<String, Any>): () -> Unit = { Thread { try { Desk.run(this, cmd, *p); Core.note = "" } catch (e: Throwable) { Core.note = e.message ?: ""; Core.changed() } }.start(); Core.cards = emptyList(); Core.note = ""; Core.changed() }
        Core.cards = listOf(Core.Card("", "下一首", "", act("music", "action" to "next")), Core.Card("", "暫停", "", act("music", "action" to "pause")),
            Core.Card("", "回家", "", act("nav", "action" to "home")), Core.Card("", "去公司", "", act("nav", "action" to "work")))
    }

    private fun main() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        while (run) {
            beat = SystemClock.elapsedRealtime()
            var w = want; want = null
            if (w == null) {
                val ok = try { ear() } catch (e: Throwable) { Core.log("聽名字出錯：$e"); closeMic(); false }
                if (!ok) synchronized(bell) { if (want == null && run) bell.wait(2_000) }
                continue
            }
            if (w == EAR) { closeMic(); ww?.release(); ww = null; bad = false; tooSlow = false; pause = 0; toldSlow = 0; prefs.loading = 0; rounds = 0; idleWake = 0; continue }
            if (w == TEST) { try { MicTest(this, prefs, mic, { beat = SystemClock.elapsedRealtime() }, { want != null || !run }).run() } catch (e: Throwable) { Core.log("測試麥克風出錯：$e"); Core.test = null }; closeMic(); continue }
            if (w == TAP) { if (Core.cards.isNotEmpty() || Core.note.isNotBlank()) { Core.cards = emptyList(); Core.note = "" }; w = TALK }
            if (w == TALK) chat(false)
        }
        closeMic(); ww?.release(); ww = null; turn?.release(); turn = null
    }
    private fun chat(byName: Boolean) { try { talk(byName) } catch (e: Throwable) { Core.log("對話出錯：$e"); prefs.talking = false; try { live?.close() } catch (x: Throwable) {}; live = null; closeMic(); musicBack(); Core.st = St.IDLE; Core.changed() } }

    // ---- 等他叫名字 ----
    private var ww: WakeWord? = null
    private var bad = false                       // 這台車機跑不動認名字的程式
    private var earFloor = 100.0
    private var micMiss = false
    private var pause = 0L
    private var toldSlow = 0L
    private var rounds = 0                        // 試過幾種還是沒聲音；全試過就慢慢來
    @Volatile private var slow = false            // 這台比較慢：聲音要明顯一點才去認
    /** 正在講電話、或別的 App 要用麥克風時，不聽 */
    private fun away() = System.currentTimeMillis() < hushUntil || calling()
    /** 有些車機一開麥克風，就自己變成「通話中」：那不是電話 */
    @Volatile private var selfMode = false
    private fun calling(): Boolean { val m = am.mode; return m == AudioManager.MODE_RINGTONE || m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION && !selfMode }
    private fun floats(b: ShortArray) = FloatArray(b.size) { b[it] / 32768f }

    /** 一直聽，直到有人叫名字、按了圓球，或麥克風要讓出去。回傳 false：等一下再試 */
    private fun ear(): Boolean {
        if (!prefs.ear || bad || away() || SystemClock.elapsedRealtime() < pause) return false
        if (ww == null) {
            val t = SystemClock.elapsedRealtime()
            if (prefs.loading >= 2) { bad = true; Core.log("認名字的程式在這台車機開不起來，先不用；按圓球照樣可以"); return false }
            prefs.loading = prefs.loading + 1; loadingNow = true
            try { ww = WakeWord(this, prefs.sens); prefs.loading = 0; loadingNow = false; Core.log("認名字的程式準備好了（${prefs.sens}，${SystemClock.elapsedRealtime() - t} 毫秒）") }
            catch (e: Throwable) { loadingNow = false; bad = true; prefs.loading = 0; Core.log("認名字的程式無法啟動：$e"); return false }
        }
        val k = ww!!
        if (!openMic()) { if (!micMiss) Core.log("等名字：麥克風打不開，等一下再試"); micMiss = true; return false }
        micMiss = false; k.restart()
        Core.log(if (tooSlow) "開始等名字（休息過了，恢復）" else "開始等名字"); tooSlow = false
        val buf = ShortArray(frame); val pre = ArrayDeque<ShortArray>(); var open = 0; var n = 0; var used = 0L; var heard = 0; var late = 0; var good = 0
        while (run && want == null) {
            if (n++ % 3 == 0 && (away() || !prefs.ear)) { closeMic(); Core.log("麥克風先讓出來"); return false }
            // 小車照 v3.3：斷了就等一下，同一種再開，不換來換去
            if (prefs.small) { if (!read(buf)) { closeMic(); Core.log("等名字：麥克風中斷"); return want != null } } else {
            if (n == 1) { good = 0 } else if (++good == 100) rounds = 0
            if (!read(buf) || mic.dead) {
                if (want != null) { closeMic(); return true }
                good = 0; rounds++
                if (mic.sure && rounds <= 3) { Core.log("麥克風停了，重開"); if (mic.reopen()) continue }
                if (rounds % Mic.KINDS.size == 0) { Core.log("每一種收音方式都沒有聲音，三十秒後再試"); closeMic(); synchronized(bell) { if (want == null && run) bell.wait(4_000) }; pause = SystemClock.elapsedRealtime() + 30_000; return false }
                if (!mic.next()) return false
                continue
            } }
            val level = rms(buf)
            earFloor = (if (level < earFloor) earFloor * 0.8 + level * 0.2 else earFloor * 0.995 + level * 0.005).coerceIn(5.0, 4000.0)
            val was = open; var hit = false
            if (level > earFloor * (if (slow) 2.0 else 1.4) + 15) open = 15 else if (open > 0) open--
            val t = SystemClock.elapsedRealtime()
            if (open > 0) { if (was == 0) while (pre.isNotEmpty()) hit = k.feed(floats(pre.removeFirst())) || hit; hit = k.feed(floats(buf)) || hit }
            else { pre.addLast(buf.copyOf()); while (pre.size > 10) pre.removeFirst() }
            val took = SystemClock.elapsedRealtime() - t + slowTest
            if (slowTest > 0 && open > 0) Thread.sleep(slowTest)
            if (open > 0) { heard++; used += took }
            if (heard == 30) {                     // 每聽滿三秒算一次，跟不跟得上
                val pct = (used / 30).toInt(); Core.earLoad = pct; heard = 0; used = 0
                if (pct >= 90) { slow = true; if (++late >= 2) {
                    // 正在播影片時常常這樣：休息一下再自己恢復，不要就此關掉
                    val sec = if (slowTest > 0) 15 else 60
                    tooSlow = true; closeMic(); pause = SystemClock.elapsedRealtime() + sec * 1000L; Core.log("這台車機現在跟不上叫名字（$pct%），休息 $sec 秒再試；按圓球照樣可以")
                    if (System.currentTimeMillis() - toldSlow > 10 * 60_000) { toldSlow = System.currentTimeMillis(); tellShort("車機正在忙，先按圓球叫我", 5) }
                    return false } }
                else { late = 0; if (pct < 35) slow = false; if (pct > 50 && !slow) { slow = true; Core.log("這台比較慢（$pct%），改用省力的方式") } }
            }
            if (took > 400) mic.flush()
            // 他剛關掉、或按了圓球：剛才聽到的不算
            if (hit && (!prefs.ear || want != null)) hit = false
            if (hit) {
                rounds = 0
                Core.log(if (k.word == "BoBo") "聽到「Hi BoBo」，用英文" else "聽到「小寶小寶」")
                chat(true); return true
            }
        }
        return true
    }

    /** 說一句提示，幾秒後自己收起來 */
    private fun tellShort(m: String, sec: Int) {
        Core.note = m; Core.st = St.IDLE; Core.changed()
        Core.main.postDelayed({ if (Core.note == m && Core.st == St.IDLE) { Core.note = ""; Core.cards = emptyList(); Core.changed() } }, sec * 1000L)
    }

    /** 連續幾次被叫醒、卻沒有人說話 */
    private var idleWake = 0
    private var turn: Turn? = null
    /** 車上別的 App 正在出聲的有幾個（小寶自己的不算） */
    private fun others(): Int = if (android.os.Build.VERSION.SDK_INT < 26) 0 else try { am.activePlaybackConfigurations.size - (if (player.on) 1 else 0) } catch (e: Throwable) { 0 }

    private fun talk(byName: Boolean) {
        Core.note = ""; Core.cards = emptyList(); Core.clearMsgs(); Core.thinking = false; Core.en = byName && ww?.word == "BoBo"
        if (prefs.key.isBlank()) { KeyFinder.find(this)?.let { prefs.key = it.first; Core.log("從 ${it.second} 讀到金鑰") } }
        if (prefs.key.isBlank()) { Core.log("沒有金鑰"); tellShort("還沒有 Gemini 金鑰，請長按圓球設定", 8); return }
        if (!online()) { Core.log("沒有網路"); offlineCards(); tellShort("沒有網路，先用按的", 12); return }
        prefs.talking = true; val before = am.mode
        hushMusic()                                // 先請音樂停，再開麥克風。反過來的話，有些車機切換聲音時會把剛開的麥克風弄斷
        if (!openMic()) { prefs.talking = false; musicBack(); Core.log("麥克風打不開"); tellShort("麥克風打不開，可能有別的 App 在用", 8); return }
        val hello = byName && prefs.greet
        if (!hello) try { ToneGenerator(AudioManager.STREAM_MUSIC, 55).let { t -> t.startTone(ToneGenerator.TONE_PROP_BEEP, 90); Core.main.postDelayed({ t.release() }, 400) } } catch (e: Throwable) {}
        val woke = System.currentTimeMillis(); failText = null
        Live.fresh(); Core.st = St.LISTEN; Core.log("開始聽"); Core.changed(); val small = prefs.small
        player.warmUp()
        var l = Live(this, player) { m -> failText = m }.also { it.start() }; live = l
        val hear = turn ?: Turn(this).also { turn = it }; hear.fresh()
        var why = ""; var shown = false
        val buf = ShortArray(frame); val lead = ArrayList<ShortArray>()
        var floor = if (byName) earFloor else 0.0; var n = if (byName) 3 else 0
        var heardAt = woke; var wasBusy = false; var said = false; var spoke = 0
        var stall = false; var stalls = 0; var again = 0; var swaps = 0
        var peak = 0.0; var words = false; var gain = 1.0; var mouthAt = 0L
        var usual = -1; var extra = 0L             // 平常有幾個 App 在出聲；多出來的從什麼時候開始
        // 叫完名字先聽半秒：他接著說就不插話，沒說才回「我在」
        var decide = if (hello) 6 else 0; var loud = 0; var greet = false
        while (run && why.isEmpty()) {
            val w = want; want = null
            if (w == STOP) { why = "結束對話"; break }
            if (w == TAP || w == TALK) {
                if (player.busy || l.answering || l.working) {     // 正在說：先閉嘴，聽他說
                    Core.log("按了圓球，先停下來聽"); l.hush(); hear.reset(); heardAt = System.currentTimeMillis(); Core.cards = emptyList()
                    Core.st = St.LISTEN; Core.thinking = false; Core.changed(); continue
                }
                why = "按圓球結束"; break
            }
            if (n == 4 && before == AudioManager.MODE_NORMAL && am.mode == AudioManager.MODE_IN_COMMUNICATION && !selfMode) { selfMode = true; Core.log("開麥克風時車機自己變成通話模式，不當作電話") }
            if (n > 4 && calling()) { why = "有電話，先讓開"; break }
            // ---- 收音。有些車機出聲時麥克風就停：那不是壞掉，說完再把同一種打開
            val mouth = player.busy; var ok: Boolean
            if (small) {                           // 小車照 v3.3：中斷了就把同一種重新打開
                ok = read(buf)
                if (!ok) { if (++swaps > 5) { closeMic(); why = "麥克風沒有聲音"; Core.note = "麥克風沒有聲音，請長按圓球按「測試」"; break }
                    Core.log("麥克風中斷，重新打開"); closeMic(); Thread.sleep(200); openMic(); l.tick(); continue }
            } else if (stall && mouth) { Thread.sleep(100); beat = SystemClock.elapsedRealtime(); buf.fill(0); ok = true }
            else {
                if (stall) { stall = false; again = 0; ok = mic.reopen() && read(buf) }
                else ok = read(buf, if (mouth) 800 else Mic.LATE, mouth) && !mic.dead && !(mic.gone && !mouth && (words || mic.sure))
                if (!ok && mouth) { if (stalls++ == 0) Core.log("出聲時麥克風會停，說完再打開"); stall = true; buf.fill(0); ok = true }
                else if (!ok && (words || mic.sure) && again < 3) { again++; Core.log("麥克風停了，重開同一種"); if (mic.isOpen && (mic.dead || mic.gone)) again = 3; if (mic.reopen()) { l.tick(); continue } }
                else if (!ok && (words || mic.sure) && mic.isOpen && (mic.dead || mic.gone)) ok = true      // 一直是安靜的，照樣等他說
            }
            if (!ok) {
                // 沒有聲音來：換一種收音方式。每一種都不行才放棄，而且一定說清楚
                if (++swaps > Mic.KINDS.size || !mic.next()) { closeMic(); why = "麥克風沒有聲音"; Core.note = "麥克風沒有聲音，請長按圓球按「測試」"; break }
                n = 0; heardAt = maxOf(heardAt, System.currentTimeMillis()); l.tick(); continue
            }
            // ---- 連線
            l.tick()
            failText?.let { m -> failText = null; Voice.play(this, player, "sorry"); why = "對話中止：$m"; Core.note = m }
            if (why.isNotEmpty()) break
            if (l.shaky != shown) { shown = !shown; Core.doing = if (shown) "網路不穩，重新連線" else ""; Core.changed() }
            if (!words && l.understood) { words = true; mic.good(); idleWake = 0 }
            val now = System.currentTimeMillis()
            if (l.newVoice.isNotEmpty()) {
                val v = l.newVoice; l.close(); Core.carry()
                l = Live(this, player, "（你剛換成「$v」的聲音。用一句很短的話說換好了，問他喜不喜歡。）") { m -> failText = m }.also { it.start() }; live = l; hear.reset()
                heardAt = now; continue
            }
            l.flip?.let { t ->                     // 他改說另一種語言：換另一個聲音來接，把他剛才那句話的聲音交給它
                val sound = l.flipSound; words = true; Core.en = !Core.en; player.stop(); l.close(); Core.carry()
                Core.log(if (Core.en) "他說英文，換 BoBo 接：$t" else "他說中文，換小寶接：$t")
                l = Live(this, player, "", sound) { m -> failText = m }.also { it.start() }; live = l; hear.reset(); heardAt = now
            }
            if (l.unclear) { l.unclear = false; Core.log("請他再說一次"); Core.endTurn(); Core.say(false, if (Core.en) "Sorry, please say that again." else "沒聽清楚，請再說一次。"); Core.endTurn(); Voice.play(this, player, "again") }

            // ---- 聽
            val level = rms(buf)
            val talking = player.busy || l.answering
            if (!talking) { floor = if (n++ < 3) (if (n == 1) level else minOf(floor, level)) else if (level < floor) floor * 0.8 + level * 0.2 else floor * 0.995 + level * 0.005; peak = maxOf(peak, if (n > 6) level else 0.0) }
            floor = floor.coerceIn(5.0, 4000.0)
            if (n % 3 == 0) { val k = others(); if (usual < 0 || k <= usual || n < 10) { usual = k; extra = 0 } else if (extra == 0L) extra = now else if (now - extra > 10_000) { usual = k; extra = 0 } }
            if (decide > 0) {
                lead.add(buf.copyOf()); if (level > maxOf(floor * 2.5, 250.0)) loud++
                if (--decide == 0) { if (loud < 3) { Core.log("說「我在」"); greet = true; Voice.play(this, player, "here") } }
            } else lead.add(buf)
            if (greet && !player.busy) { greet = false; heardAt = now }
            if (talking || greet) mouthAt = now
            if (talking || greet) { if (hear.on) { l.end() }; hear.reset(); lead.clear() }       // 自己出聲時不聽，才不會聽到自己
            else if (decide == 0) {
                for (x in lead) when (hear.feed(x, if (now - mouthAt < 900) 5 else if (l.waiting || l.working) 4 else 2, extra > 0)) {
                    Turn.Is.START -> { spoke++; Core.log("他開始說話"); gain = if (small) 1.0 else (900.0 / maxOf(hear.out.maxOf { rms(it) }, 1.0)).coerceIn(1.0, 4.0); l.begin(); for (y in hear.out) l.audio(sound(y, gain)) }
                    Turn.Is.TALK -> for (y in hear.out) l.audio(sound(y, gain))
                    Turn.Is.END -> { Core.log("他說完了（${"%.1f".format(hear.sec)} 秒）"); l.end() }
                    Turn.Is.QUIET -> {}
                }
                lead.clear()
            }

            // ---- 畫面和離開
            val busy = talking || l.working || l.waiting || hear.on || l.lost
            Core.level = if (talking) 0f else ((level - floor) / 3000).toFloat().coerceIn(0f, 1f)
            val st = if (player.busy) St.SPEAK else St.LISTEN; val th = !talking && !hear.on && (l.working || l.waiting)
            if (Core.st != st || Core.thinking != th) { Core.st = st; Core.thinking = th; Core.changed() }
            if (busy) heardAt = now
            if (talking && !greet) said = true
            if (wasBusy && !talking) Core.log("說完了，接著聽"); wasBusy = talking
            val limit = if (Core.cards.isNotEmpty()) 15_000L else if (!said && spoke == 0) QUIET_FIRST else if (l.tvMode && l.lastTool > l.lastUser) QUIET_DONE else prefs.stay * 1000L
            if (!talking && !l.working && !hear.on && l.wantsEnd) why = "做好了"
            else if (!busy && now - heardAt > limit) why = "沒人說話，收起來"
            else if (now - woke > 30 * 60_000 && now - heardAt > 3_000) why = "聊了半小時，先休息"
        }
        l.close(); live = null; closeMic(); Core.carry()
        if (!words && why.startsWith("沒人說話")) {
            Core.log("沒聽到人說話（最大 ${peak.toInt()}，底噪 ${floor.toInt()}）")
            // 一直被路上的聲音叫醒：休息一下，不改他的設定
            if (byName && spoke == 0 && ++idleWake >= 2) { idleWake = 0; pause = SystemClock.elapsedRealtime() + 180_000; Core.note = "一直自己醒來，叫名字先休息三分鐘，請按圓球"; Core.log("連續兩次叫醒都沒人說話，叫名字休息 3 分鐘") }
            // 有夠大的聲音，卻從來沒有一個字聽得懂：這種收音方式的聲音可能是變形的，這次開機先換下一種
            else if (!small && !byName && !mic.sure && spoke > 0 && peak > 200 && peak > floor * 2.5) { mic.skip(); Core.log("有聲音但聽不懂（${peak.toInt()}），下次換「${Mic.KINDS[mic.first].name}」收音（只有這次開機）") }
        }
        if (why.startsWith("按圓球") || why == "結束對話") player.stop()
        else { val t = System.currentTimeMillis(); while (player.busy && run && System.currentTimeMillis() - t < 6_000 && want == null) Thread.sleep(50) }
        musicBack()
        Core.doing = ""; Core.thinking = false; Core.level = 0f; Core.st = St.IDLE; Core.cards = emptyList(); Core.log(why)
        prefs.talking = false
        // 他沒有叫它走，就寫一下為什麼收起來
        val m = if (why.startsWith("沒人說話")) "沒聽到您說話，先收起來" else if (why.startsWith("有電話")) "有電話，先讓開" else if (why.startsWith("聊了半小時")) "聊了半小時，先休息" else ""
        if (Core.note.isNotBlank()) tellShort(Core.note, 8) else if (m.isNotEmpty() && want == null) tellShort(m, 4) else Core.changed()
    }
    /** 太小聲的放大一點再送（整句用同一個倍數） */
    private fun sound(b: ShortArray, g: Double) = if (g <= 1.05) bytes(b) else bytes(ShortArray(b.size) { (b[it] * g).toInt().coerceIn(-32000, 32000).toShort() })
}
