package app.xiaobao

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Plays 24 kHz mono speech. */
class Player {
    companion object {
        /** 小寶自己的六段音量；車機的音量不動 */
        val STEPS = floatArrayOf(0.25f, 0.45f, 0.7f, 1f, 1.6f, 2.4f)
        @Volatile var gain = 1f
        /** 放大時把尖峰壓圓，才不會破音 */
        fun loudness(b: ByteArray): ByteArray {
            val g = gain; if (g == 1f || b.size < 2) return b
            val o = b.copyOf(); var i = 0
            while (i + 1 < b.size) {
                var v = ((b[i].toInt() and 255) or (b[i + 1].toInt() shl 8)).toShort() * g / 32768f
                val a = kotlin.math.abs(v); if (a > 0.7f) v = kotlin.math.sign(v) * (0.7f + 0.29f * (1f - kotlin.math.exp(-(a - 0.7f) / 0.29f)))
                val s = (v * 32767).toInt(); o[i] = s.toByte(); o[i + 1] = (s shr 8).toByte(); i += 2
            }
            return o
        }
    }
    private val q = LinkedBlockingQueue<ByteArray>()
    private val rate = 24000
    @Volatile private var closed = false
    // for the moving bars: how loud each piece is, and when it will be heard
    private val loud = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, Float>>()
    fun level(): Float { val now = System.currentTimeMillis(); var v = 0f
        while (true) { val h = loud.peek() ?: return 0f; if (h.first < now) loud.poll() else { if (h.first - now < 100) v = h.second; return v } } }
    private fun measure(b: ByteArray, from: Long) {
        if (BuildConfig.HOOKS && Mic.echo > 0) Mic.speaker(b, from)
        val n = 4800; var i = 0
        while (i + n <= b.size) { var s = 0.0; var k = i; while (k < i + n) { val x = ((b[k].toInt() and 255) or (b[k + 1].toInt() shl 8)).toShort().toDouble(); s += x * x; k += 16 }
            loud.add((from + (i + n) * 1000L / (rate * 2)) to (kotlin.math.sqrt(s / (n / 16)) / 6000).toFloat().coerceIn(0f, 1f)); i += n }
    }
    @Volatile private var endAt = 0L      // when everything written so far will have been heard
    @Volatile private var flush = false
    // a second and a half: with the screen off the tablet runs slowly and the network comes in gusts
    private val size: Int get() = maxOf(rate * 3,
        AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT))
    private var why = ""
    private var deaf = false
    private var rested = true
    @Volatile private var warm = false
    private var carry: Byte? = null
    @Volatile private var track: AudioTrack? = null     // only open while there is something to say

    /** 喇叭正開著 */
    val on get() = track != null
    private fun open(): AudioTrack? {
        track?.let { return it }
        val t = try { AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM) } catch (e: Throwable) { why = "${e.message}"; return null }
        if (t.state != AudioTrack.STATE_INITIALIZED) { why = "state ${t.state} size $size"; t.release(); return null }
        t.play(); track = t
        t.write(ByteArray(rate / 10), 0, rate / 10)             // lets the loudspeaker wake up quietly
        return t
    }
    private fun shut() { try { track?.release() } catch (e: Throwable) {}; track = null }

    private val t = Thread {
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) } catch (e: Throwable) {}
        while (!closed) {
            try {
                if (flush) { flush = false; endAt = 0L; voiceEnd = 0L; carry = null; try { track?.setStereoVolume(0f, 0f); if (track != null) Thread.sleep(25); track?.pause(); track?.flush() } catch (e: Throwable) {}; shut() }
                if (warm) { warm = false; if (!deaf) open() }
                var x = q.poll(100, TimeUnit.MILLISECONDS)
                if (x == null) {
                    if (!rested && !deaf) { rested = true; track?.write(ByteArray(rate / 5), 0, rate / 5) }      // ends in silence, not in a crackle
                    if (track != null && System.currentTimeMillis() > endAt + 4000) shut(); continue }
                carry?.let { h -> x = byteArrayOf(h) + x!!; carry = null }        // half a sample left over would turn everything after it into noise
                if (x!!.size % 2 == 1) { carry = x!!.last(); x = x!!.copyOf(x!!.size - 1) }
                val b: ByteArray = x!!; rested = false
                if (deaf) {                       // the emulator's loudspeaker got stuck: only keep the time
                    val from = maxOf(endAt, System.currentTimeMillis()); measure(b, from); endAt = from + b.size * 1000L / (rate * 2); if (b !== pad) voiceEnd = endAt
                    while (System.currentTimeMillis() < endAt - 300 && !flush && !closed) Thread.sleep(20)
                    continue
                }
                var tries = 0
                var k = open()
                while (k == null && tries++ < (if (BuildConfig.HOOKS) 3 else 20) && !flush && !closed) { Thread.sleep(250); k = open() }
                if (k == null && BuildConfig.HOOKS) { deaf = true; Core.log("模擬器喇叭卡住"); continue }
                if (k == null) { if (!flush && !closed) { q.clear(); Core.log("喇叭打不開（$why）") }; continue }     // do not wait again for every piece
                val from = maxOf(endAt, System.currentTimeMillis()); measure(b, from); endAt = from + b.size * 1000L / (rate * 2); if (b !== pad) voiceEnd = endAt
                val z = loudness(b); var off = 0; var broken = 0
                while (off < b.size && !flush && !closed) {
                    val n = k!!.write(z, off, minOf(4800, b.size - off))
                    if (n < 0) {                                      // the loudspeaker went away: open it again and go on from here
                        Core.log("喇叭中斷 $n，接著播"); shut(); Thread.sleep(100); k = open()
                        if (k == null || broken++ > 3) throw IllegalStateException("write $n")
                        continue
                    }
                    off += n
                }
            } catch (e: Throwable) { Core.log("播放出錯，重新開啟喇叭：${e.message}"); shut() }
        }
        shut()
    }.also { it.isDaemon = true; it.start() }

    fun play(b: ByteArray) { tail = 350; add(b) }
    private fun add(b: ByteArray) { if (b.isNotEmpty()) q.offer(b) }
    /** Opens the loudspeaker beforehand. */
    fun warmUp() { warm = true }
    /** A short sentence; padded so that it always fills the speaker buffer and starts. */
    /** A short sentence of its own. The silence after it only fills the loudspeaker's store: it is not speaking then, and must listen. */
    fun clip(b: ByteArray) { pad = null; add(b); val s = ByteArray((size - b.size).coerceAtLeast(0) / 2 * 2); pad = s; tail = 300; add(s) }
    /** Sound of an answer. */
    @Volatile private var pad: ByteArray? = null
    @Volatile private var voiceEnd = 0L; @Volatile private var tail = 600
    val busy: Boolean get() = q.any { it !== pad } || System.currentTimeMillis() < voiceEnd + tail
    fun stop() { q.clear(); loud.clear(); flush = true; endAt = 0L; voiceEnd = 0L }
    fun close() { closed = true }
}
