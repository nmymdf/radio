package app.xiaobao

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 麥克風。每台車機肯給聲音的方式不同，所以準備好幾種，沒聲音就換下一種，找到能用的就記住。
 * 絕對不會一直等：0.1 秒的聲音超過 1.5 秒還沒來，就當作這種方式不能用。
 */
class Mic(private val prefs: Prefs) {
    /** side：雙聲道時用哪一邊。-1 兩邊平均、0 只用左、1 只用右 */
    class Kind(val name: String, val src: Int, val rate: Int, val ch: Int, val fx: Boolean, val side: Int = -1)
    companion object {
        const val FRAME = 1600                    // 16000 Hz 的 0.1 秒
        const val LATE = 1500L
        @Volatile var duplex = false              // 模擬：喇叭出聲時麥克風就停，要重開才有聲音
        private val S = MediaRecorder.AudioSource.MIC
        val KINDS = listOf(
            Kind("語音辨識", MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, 1, true),
            Kind("一般", S, 16000, 1, false),
            Kind("通話", MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, 1, false),
            Kind("一般 48K", S, 48000, 1, false),
            Kind("一般 44K 雙聲道", S, 44100, 2, false),
            Kind("攝影", MediaRecorder.AudioSource.CAMCORDER, 48000, 1, false),
            Kind("語音辨識 8K", MediaRecorder.AudioSource.VOICE_RECOGNITION, 8000, 1, false),
            Kind("只用左聲道", S, 16000, 2, false, 0),
            Kind("只用右聲道", S, 16000, 2, false, 1))
        // 只給模擬車機測試：哪幾種假裝卡住（b）、假裝全是安靜（z）、假裝打不開（x），例如 "0b,1z"
        @Volatile var broken = ""
        @Volatile var quiet = 1f
        // 只給模擬車機測試：喇叭的聲音晚幾毫秒傳回麥克風
        @Volatile var echo = 0
        private val spoken = java.util.concurrent.ConcurrentLinkedDeque<Pair<Long, ByteArray>>()
        fun speaker(b: ByteArray, from: Long) { spoken.add(from to b.copyOf()); while (spoken.size > 400) spoken.poll() }
        /** 那個時刻喇叭播到的聲音（24000 Hz） */
        private fun back(ms: Double): Int { for ((s, b) in spoken) { val i = ((ms - s) * 24).toInt() * 2; if (i >= 0 && i + 1 < b.size) return ((b[i].toInt() and 255) or (b[i + 1].toInt() shl 8)).toShort().toInt() }; return 0 }
        fun rms(b: ShortArray): Double { var s = 0.0; for (x in b) s += x.toDouble() * x; return sqrt(s / b.size) }
    }

    private var rec: AudioRecord? = null
    /** 這次開機找到能用的收音方式；不存起來，存起來的只有「測試麥克風」挑的 */
    private var best = -1
    val first get() = if (best >= 0 && !prefs.small) best else prefs.micKind.coerceIn(0, KINDS.size - 1)
    /** 確定聽得到他說話的收音方式 */
    val sure get() = prefs.micWords || best >= 0 && heard
    private var heard = false
    private var kind = first
    private var raw = ShortArray(0)
    private var fakeOn = false; private var file: ShortArray? = null; private var filePos = 0; private var fileNext = 0L
    private val fake get() = BuildConfig.HOOKS && !CarService.realMic
    private fun bad(c: Char) = broken.split(",").contains("$kind$c")

    val isOpen get() = rec != null || fakeOn
    val now get() = kind
    /** 有真的聲音進來過（不是全部 0） */
    @Volatile var alive = false; private set
    private var zeros = 0                         // 連續幾格是完全的 0
    /** 開了超過兩秒，一直是完全的 0：這種方式其實沒接到麥克風 */
    val dead get() = !alive && zeros >= 20

    /** 麥克風中途停了：同一種再開一次 */
    fun reopen(): Boolean { close(); Thread.sleep(120); return open(kind) }
    /** 本來有聲音，忽然變成完全的 0 */
    val gone get() = alive && zeros >= 60
    private var jam = false

    fun open(k: Int = kind): Boolean {
        if (isOpen && k == kind) return true
        close(); kind = k; alive = false; zeros = 0; jam = false
        if (fake) { if (bad('x')) return false; fakeOn = true; fileNext = 0; return true }
        val d = KINDS[k]
        val conf = if (d.ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val min = AudioRecord.getMinBufferSize(d.rate, conf, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val r = try { AudioRecord(d.src, d.rate, conf, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, d.rate * d.ch * 2 * 4)) } catch (e: Throwable) { Core.log("麥克風 $k：${e.message}"); return false }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        try { r.startRecording() } catch (e: Throwable) { r.release(); return false }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); return false }
        rec = r; raw = ShortArray(d.rate / 10 * d.ch)
        if (d.fx || prefs.small) {
            try { if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) android.media.audiofx.AcousticEchoCanceler.create(r.audioSessionId)?.let { it.enabled = true } } catch (e: Throwable) {}
            try { if (android.media.audiofx.NoiseSuppressor.isAvailable()) android.media.audiofx.NoiseSuppressor.create(r.audioSessionId)?.let { it.enabled = true } } catch (e: Throwable) {}
        }
        return true
    }

    /** 從記住的那種開始，找一種打得開的 */
    fun openAny(): Boolean {
        if (isOpen) return true
        val from = first
        val many = if (prefs.small) 2 else KINDS.size      // 小車照 v3.3：只有兩種，打不開才用第二種
        for (i in 0 until many) if (open((from + i) % many)) return true
        kind = from; return false
    }
    /** 這種沒聲音，換下一種打得開的 */
    fun next(): Boolean {
        val from = kind; close()
        for (i in 1..KINDS.size) { val k = (from + i) % KINDS.size; if (open(k)) { Core.log("收音方式換成「${KINDS[k].name}」"); return true } }
        return false
    }
    /** 這種確定聽得到人說話：這次開機都用它 */
    fun good() { if (prefs.small) return; heard = true; if (best != kind) { best = kind; Core.log("這次開機用「${KINDS[kind].name}」收音") } }
    /** 這種聽不懂：下次從下一種開始 */
    fun skip() { best = (kind + 1) % KINDS.size; heard = false }
    /** 測試麥克風重新挑過了 */
    fun forget() { best = -1; heard = false }

    /** 有些車機連關麥克風都會卡住，所以另外找人關，最多等一秒 */
    fun close() {
        fakeOn = false
        val r = rec ?: return; rec = null
        Thread { try { r.stop() } catch (e: Throwable) {}; try { r.release() } catch (e: Throwable) {} }.also { it.isDaemon = true; it.start(); it.join(1000) }
    }

    /** 讀 0.1 秒，換成 16000 Hz 單聲道。false：太久沒有聲音來，或中斷了 */
    fun read(b: ShortArray, late: Long = LATE, speaking: Boolean = false): Boolean {
        if (fake) { if (duplex && speaking) jam = true; if (jam) { Thread.sleep(late); return false }; return fakeRead(b) }
        val r = rec ?: return false; val d = KINDS[kind]
        var n = 0; var last = SystemClock.elapsedRealtime()
        while (n < raw.size) {
            val g = if (Build.VERSION.SDK_INT >= 23) r.read(raw, n, raw.size - n, AudioRecord.READ_NON_BLOCKING) else r.read(raw, n, raw.size - n)
            if (g < 0) return false
            if (g == 0) { if (SystemClock.elapsedRealtime() - last > late) { if (late == LATE) Core.log("「${d.name}」一直沒有聲音來"); return false }; Thread.sleep(10) }
            else { n += g; last = SystemClock.elapsedRealtime() }
        }
        if (d.side >= 0) { for (i in b.indices) b[i] = raw[i * 2 + d.side]; return done(b) }
        // 換成 16000 Hz：高的取平均、低的補中間
        val per = raw.size.toDouble() / d.ch / b.size
        for (i in b.indices) {
            val p = i * per
            b[i] = if (per <= 1.0) { val j = p.toInt(); val f = p - j; val x = raw[j * d.ch].toDouble(); val y = raw[minOf(j + 1, raw.size / d.ch - 1) * d.ch].toDouble(); (x + (y - x) * f).toInt().toShort() }
            else { val a = p.toInt(); val z = maxOf(a + 1, minOf((p + per).toInt(), raw.size / d.ch)); var s = 0; for (j in a until z) for (c in 0 until d.ch) s += raw[j * d.ch + c]; (s / ((z - a) * d.ch)).toShort() }
        }
        return done(b)
    }
    /** 處理不及時：已經積著的舊聲音丟掉，不要隔很久才反應 */
    fun flush() {
        val r = rec ?: return
        if (Build.VERSION.SDK_INT >= 23) { var i = 0; while (i++ < 60 && r.read(raw, 0, raw.size, AudioRecord.READ_NON_BLOCKING) > 0) {} }
    }
    private fun done(b: ShortArray): Boolean {
        if (b.any { abs(it.toInt()) > 1 }) { alive = true; zeros = 0 } else zeros++
        val g = prefs.boost
        if (g > 1f) for (i in b.indices) b[i] = (b[i] * g).toInt().coerceIn(-32000, 32000).toShort()
        return true
    }

    private fun fakeRead(b: ShortArray): Boolean {
        if (bad('b')) { Thread.sleep(LATE); Core.log("「${KINDS[kind].name}」一直沒有聲音來"); return false }
        CarService.testWav?.let { f -> CarService.testWav = null; val x = File(f).readBytes(); file = ShortArray((x.size - 44) / 2) { ((x[44 + it * 2].toInt() and 255) or (x[45 + it * 2].toInt() shl 8)).toShort() }; filePos = 0 }
        val t = SystemClock.elapsedRealtime()
        if (fileNext < t - 2000) fileNext = t
        if (fileNext > t) Thread.sleep(fileNext - t)
        fileNext += 100
        val z = bad('z')
        // 真的麥克風安靜時也會有一點點底噪，不會是完全的 0
        for (i in b.indices) { val v = file?.getOrNull(filePos++) ?: 0; b[i] = if (z) 0 else (v * quiet + (if (i % 2 == 0) 3 else -3)).toInt().toShort() }
        if (echo > 0) { val from = System.currentTimeMillis() - 100 - echo; for (i in b.indices) b[i] = (b[i] + back(from + i / 16.0) * 0.4).toInt().coerceIn(-32000, 32000).toShort() }
        return done(b)
    }
}
