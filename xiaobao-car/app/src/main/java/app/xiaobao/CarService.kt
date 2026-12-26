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
 * 圓球一直在；按了圓球才打開麥克風，聊完就關掉。
 * 對話的步調（等他說完、不搶話、不聽自己的聲音）照平板的小寶 2.8。
 */
class CarService : Service() {
    companion object {
        const val SHOW = "show"; const val TAP = "tap"; const val TALK = "talk"; const val STOP = "stop"; const val QUIT = "quit"
        fun send(c: Context, cmd: String) { try { c.startService(Intent(c, CarService::class.java).setAction(cmd)) } catch (e: Throwable) { Core.log("服務叫不起來：${e.message}") } }
        const val QUIET_FIRST = 10_000L          // 按了之後一直沒說話
        const val QUIET_END = 8_000L             // 回答完，等他接著說
        const val QUIET_DONE = 5_000L            // 做完一件事
        const val MAX_WAIT_REPLY = 20_000L
        const val NOISE_ONLY = 20_000L           // 一直有聲音卻沒有半個字：是車子和路上的聲音
        @Volatile var testWav: String? = null    // 只給模擬車機測試用
        @Volatile var realMic = false
        @Volatile var up = false
    }

    private lateinit var prefs: Prefs
    private lateinit var player: Player
    private lateinit var ui: BallUi
    @Volatile private var run = false
    @Volatile private var want: String? = null
    @Volatile private var live: Live? = null
    @Volatile private var failText: String? = null
    private val bell = Object()

    override fun onBind(i: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        Core.book = getExternalFilesDir(null)?.let { File(it, "log.txt") }
        Core.log("小寶車機版 ${BuildConfig.VERSION_NAME} 開始")
        player = Player()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this).setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("小寶").setContentText("按圓球就可以說話").setContentIntent(open).build())
        ui = BallUi(this, player)
        ui.show()
        run = true; up = true
        if (!prefs.quit) Voice.prepare(this)
        Thread({ main() }, "ear").start()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        when (i?.action) {
            QUIT -> { prefs.quit = true; stopSelf(); return START_NOT_STICKY }
            SHOW, null -> ui.show()
            else -> { want = i.action; synchronized(bell) { bell.notifyAll() } }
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
    @Suppress("DEPRECATION") private fun hushMusic() { val r = am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT); Core.log(if (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) "音樂先讓開" else "音樂沒有讓開") }
    @Suppress("DEPRECATION") private fun musicBack() { am.abandonAudioFocus(focus); Core.log("音樂可以回來了"); if (Tube.hold) { Tube.hold = false; Core.main.postDelayed({ Tube.key(this, true) }, 700) } }

    // ---- 麥克風 ----
    private val frame = 1600                      // 0.1 秒
    private var rec: AudioRecord? = null
    private var file: ShortArray? = null
    private var filePos = 0
    private var fileNext = 0L
    private val fake get() = BuildConfig.HOOKS && !realMic

    private fun openMic(): Boolean {
        if (fake) { fileNext = 0; return true }
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        for (src in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val r = try { AudioRecord(src, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 16000 * 2 * 4)) } catch (e: Throwable) { Core.log("麥克風 $src：${e.message}"); continue }
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); continue }
            r.startRecording()
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); continue }
            rec = r
            try { if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) android.media.audiofx.AcousticEchoCanceler.create(r.audioSessionId)?.let { it.enabled = true; Core.log("回音消除：${it.enabled}") } } catch (e: Throwable) {}
            try { if (android.media.audiofx.NoiseSuppressor.isAvailable()) android.media.audiofx.NoiseSuppressor.create(r.audioSessionId)?.let { it.enabled = true; Core.log("降噪：${it.enabled}") } } catch (e: Throwable) {}
            return true
        }
        return false
    }
    private fun closeMic() { try { rec?.stop() } catch (e: Throwable) {}; try { rec?.release() } catch (e: Throwable) {}; rec = null }

    private fun read(b: ShortArray): Boolean {
        if (fake) {
            testWav?.let { f -> testWav = null; file = wav(File(f).readBytes()); filePos = 0 }
            val now = SystemClock.elapsedRealtime()
            if (fileNext < now - 2000) fileNext = now
            if (fileNext > now) Thread.sleep(fileNext - now)
            fileNext += 100
            for (i in b.indices) b[i] = file?.getOrNull(filePos++) ?: 0
            return true
        }
        var n = 0
        while (n < b.size) { val g = rec?.read(b, n, b.size - n) ?: return false; if (g <= 0) return false; n += g }
        return true
    }
    private fun wav(b: ByteArray) = ShortArray((b.size - 44) / 2) { ((b[44 + it * 2].toInt() and 255) or (b[45 + it * 2].toInt() shl 8)).toShort() }
    private fun rms(b: ShortArray): Double { var s = 0.0; for (x in b) s += x.toDouble() * x; return sqrt(s / b.size) }
    /**
     * 車噪過濾：引擎和路上一直有的聲音換成安靜，Gemini 才知道他說完了。
     * 晚 0.3 秒送出，所以每句話的開頭不會被切掉；話跟話中間 0.7 秒內照樣送。
     */
    private inner class Gate {
        private val wait = ArrayDeque<ShortArray>(); private var open = 0
        fun reset() { wait.clear(); open = 0 }
        fun pass(b: ShortArray, level: Double, floor: Double): ByteArray {
            if (level > floor * 1.7 + 45) open = 10 else if (open > 0) open--
            wait.addLast(b.copyOf())
            if (wait.size <= 3) return ByteArray(0)
            val x = wait.removeFirst()
            return if (open > 0) bytes(x) else ByteArray(frame * 2)
        }
    }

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
            var w = want; want = null
            if (w == null) { synchronized(bell) { if (want == null && run) bell.wait(60_000) }; continue }
            if (w == TAP) { if (Core.cards.isNotEmpty() || Core.note.isNotBlank()) { Core.cards = emptyList(); Core.note = "" }; w = TALK }
            if (w == TALK) try { talk() } catch (e: Throwable) { Core.log("對話出錯：$e"); try { live?.close() } catch (x: Throwable) {}; live = null; closeMic(); musicBack(); Core.st = St.IDLE; Core.changed() }
        }
    }

    /** 說一句提示，幾秒後自己收起來 */
    private fun tellShort(m: String, sec: Int) {
        Core.note = m; Core.st = St.IDLE; Core.changed()
        Core.main.postDelayed({ if (Core.note == m && Core.st == St.IDLE) { Core.note = ""; Core.cards = emptyList(); Core.changed() } }, sec * 1000L)
    }

    private fun talk() {
        Core.note = ""; Core.cards = emptyList(); Core.clearMsgs(); Core.thinking = false; Core.en = false
        if (prefs.key.isBlank()) { KeyFinder.find(this)?.let { prefs.key = it.first; Core.log("從 ${it.second} 讀到金鑰") } }
        if (prefs.key.isBlank()) { Core.log("沒有金鑰"); tellShort("還沒有 Gemini 金鑰，請長按圓球設定", 8); return }
        if (!online()) { Core.log("沒有網路"); offlineCards(); tellShort("沒有網路，先用按的", 12); return }
        hushMusic()
        if (!openMic()) { musicBack(); Core.log("麥克風打不開"); tellShort("麥克風打不開，可能有別的 App 在用", 8); return }
        try { ToneGenerator(AudioManager.STREAM_MUSIC, 55).let { t -> t.startTone(ToneGenerator.TONE_PROP_BEEP, 90); Core.main.postDelayed({ t.release() }, 400) } } catch (e: Throwable) {}
        val woke = System.currentTimeMillis(); failText = null
        Core.st = St.LISTEN; Core.log("開始聽"); Core.changed()
        player.warmUp()
        var l = Live(this, player) { m -> failText = m }.also { it.start() }; live = l
        var why = ""
        val buf = ShortArray(frame); val silent = ByteArray(frame * 2)
        var floor = 0.0; var n = 0; val gate = Gate()
        var heardAt = woke; var wasBusy = false; var said = false; var hushed = 0L
        while (run && why.isEmpty()) {
            val w = want; want = null
            if (w == STOP) { why = "結束對話"; break }
            if (w == TAP || w == TALK) {
                if (player.busy || l.working) {                    // 正在說：先閉嘴，聽他說
                    Core.log("按了圓球，先停下來聽"); l.hush(); hushed = System.currentTimeMillis(); heardAt = hushed; Core.cards = emptyList()
                    Core.st = St.LISTEN; Core.thinking = false; Core.changed(); continue
                }
                why = "按圓球結束"; break
            }
            if (!read(buf)) { Core.log("麥克風中斷，重新打開"); closeMic(); Thread.sleep(200); if (!openMic()) { failText = "麥克風被別的 App 拿走了"; } }
            val level = rms(buf)
            // 車子本身的聲音：先抓最小的，之後安靜時快快下降、吵的時候慢慢上升
            floor = if (n++ < 3) (if (n == 1) level else minOf(floor, level)) else if (level < floor) floor * 0.8 + level * 0.2 else floor * 0.995 + level * 0.005
            floor = floor.coerceIn(5.0, 4000.0)

            failText?.let { m -> failText = null; Voice.play(this, player, "sorry"); why = "對話中止：$m"; Core.note = m }
            if (why.isNotEmpty()) break
            if (l.newVoice.isNotEmpty()) {
                val v = l.newVoice; l.close(); Core.carry()
                l = Live(this, player, "（你剛換成「$v」的聲音。用一句很短的話說換好了，問他喜不喜歡。）") { m -> failText = m }.also { it.start() }; live = l
                heardAt = System.currentTimeMillis() + 5_000; continue
            }
            val now = System.currentTimeMillis()
            val talking = player.busy; val busy = talking || l.working
            // 自己說話時送安靜的，才不會聽到自己
            if (busy) { gate.reset(); l.audio(silent) } else gate.pass(buf, level, floor).let { if (it.isNotEmpty()) l.audio(it) }
            val asked = maxOf(l.lastUser, l.lastTool)
            val waiting = asked > l.lastModel && now - asked < MAX_WAIT_REPLY
            Core.level = if (talking) 0f else ((level - floor) / 3000).toFloat().coerceIn(0f, 1f)
            val st = if (talking) St.SPEAK else St.LISTEN; val th = !talking && (l.working || (waiting && now - l.lastUser > 1200))
            if (Core.st != st || Core.thinking != th) { Core.st = st; Core.thinking = th; Core.changed() }
            if (busy) { heardAt = now; said = true }
            if (wasBusy && !busy) Core.log("說完了，接著聽"); wasBusy = busy
            // 還在說、字還沒回來：等他。車子的聲音只能撐一下子
            if (!busy && level > floor * 2.2 + 60 && now - maxOf(l.lastUser, l.lastModel, l.lastTool, woke, hushed) < NOISE_ONLY) heardAt = maxOf(heardAt, now)
            val last = maxOf(heardAt, l.lastUser)
            val limit = if (Core.cards.isNotEmpty()) 15_000L else if (!said) QUIET_FIRST else if (l.tvMode) QUIET_DONE else QUIET_END
            if (!busy && l.wantsEnd) why = "做好了"
            else if (!busy && !waiting && now - last > limit) why = "沒人說話，收起來"
            else if (now - woke > 10 * 60_000 && now - heardAt > 3_000) why = "聊了十分鐘，先休息"
        }
        l.close(); live = null; closeMic(); Core.carry()
        if (why.startsWith("按圓球") || why == "結束對話") player.stop()
        else { val t = System.currentTimeMillis(); while (player.busy && run && System.currentTimeMillis() - t < 6_000 && want == null) Thread.sleep(50) }
        musicBack()
        Core.doing = ""; Core.thinking = false; Core.level = 0f; Core.st = St.IDLE; Core.cards = emptyList(); Core.log(why)
        if (Core.note.isNotBlank()) tellShort(Core.note, 8) else Core.changed()
    }
}
