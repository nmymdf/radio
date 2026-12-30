package app.xiaobao

import android.content.Context
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/**
 * 小寶自己判斷他開始說、說完了沒。全部在車機裡面做，不上網。
 * 兩個門檻一起聽：高的判斷「開始說話」，低的判斷「還在說」。參數是量出來的（docs/聽話研究/vad4.py 第二組），不要憑感覺改。
 */
class Turn(c: Context) {
    companion object { @Volatile var slowTest = 0L }      // 只給模擬車機測試：假裝這台很慢
    enum class Is { QUIET, START, TALK, END }
    private fun vad(c: Context, th: Float) = Vad(c.assets, VadModelConfig(SileroVadModelConfig("vad/silero_vad.onnx", th, 0.1f, 0.1f, 512, 60f), 16000, 1, "cpu", false))
    private var a: Vad? = null; private var b: Vad? = null
    private val app = c.applicationContext
    private var fails = 0                             // 開不起來、或太慢，幾次了；三次就不再試
    private var slow = 0
    private fun load() { try { a = vad(app, 0.5f); b = vad(app, 0.35f); Core.log("判斷說話的程式準備好了") } catch (e: Throwable) { Core.log("判斷說話的程式開不起來，改看音量：$e"); drop() } }
    init { load() }

    /** 他正在說話 */
    var on = false; private set
    /** 這一格之後要送出去的聲音 */
    var out: List<ShortArray> = emptyList(); private set
    /** 這一句說了多久（秒） */
    var sec = 0.0; private set
    private var peak = 0.0; private var floor = -1.0
    private var r = 0; private var q = 0.0; private var n = 0
    private val pre = ArrayDeque<ShortArray>(); private val held = ArrayList<ShortArray>()
    private var used = 0L; private var count = 0

    private fun drop() { fails++; slow = 0; free() }
    private fun free() { try { a?.release(); b?.release() } catch (e: Throwable) {}; a = null; b = null }
    fun release() = free()
    /** 從頭聽起。小寶自己說話時的聲音不能算 */
    fun reset() { on = false; r = 0; q = 0.0; n = 0; pre.clear(); held.clear(); out = emptyList(); clean() }
    /** 換一次對話：底噪也重新量 */
    fun fresh() { if (a == null && fails < 3) load(); slow = 0; count = 0; used = 0; reset(); peak = 0.0; floor = -1.0 }
    private fun clean() { try { a?.reset(); b?.reset() } catch (e: Throwable) {} }
    private fun ask(v: Vad, f: FloatArray): Boolean { v.acceptWaveform(f); while (!v.empty()) v.pop(); return v.isSpeechDetected() }

    /** need：連續幾格像說話才算開始；block：車上別的語音正在響，不要當成他開口 */
    fun feed(x: ShortArray, need: Int = 2, block: Boolean = false): Is {
        val l = Mic.rms(x) / 32768.0
        peak = maxOf(l, peak * 0.98)
        val g = (0.05 / maxOf(peak, 1e-6)).coerceIn(1.0, 12.0)
        floor = (if (floor < 0) l else if (l < floor) floor * 0.7 + l * 0.3 else floor * (if (on) 1.004 else 1.02)).coerceAtLeast(5e-5)
        val hi: Boolean; val lo: Boolean; val va = a; val vb = b
        if (va != null && vb != null) {
            val f = FloatArray(x.size) { (x[it] / 32768.0 * g).coerceIn(-1.0, 1.0).toFloat() }
            val t = SystemClock.elapsedRealtime(); hi = ask(va, f); lo = ask(vb, f)
            if (BuildConfig.HOOKS && slowTest > 0) Thread.sleep(slowTest)
            used += SystemClock.elapsedRealtime() - t
            if (++count == 50) { if (used > 50 * 70) { Core.log("判斷說話太慢（每格 ${used / 50} 毫秒）"); if (++slow >= 2 || used > 50 * 100) { Core.log("這次聊天改看音量"); drop() } } else { slow = 0; if (used > 50 * 30) Core.log("判斷說話每格 ${used / 50} 毫秒") }; count = 0; used = 0 }
        } else { hi = l > floor * 2.5 + 0.003; lo = l > floor * 1.6 + 0.0015 }
        val y = x.copyOf(); out = emptyList()
        if (!on) {
            pre.addLast(y); while (pre.size > 6 + need) pre.removeFirst()
            if (block) { r = 0; return Is.QUIET }
            r = if (hi) r + 1 else maxOf(0, r - 1)
            if (r < need) return Is.QUIET
            on = true; q = 0.0; n = pre.size; out = pre.toList(); pre.clear(); held.clear()
            return Is.START
        }
        n++
        q = if (lo) { if (l <= floor * 1.25) q + 0.7 else 0.0 } else q + 1
        if (q >= 15 || n > 600) { sec = (n - q) / 10; reset(); return Is.END }
        // 停頓時先扣著，接著說才一起送：網路慢的時候少送很多
        if (q > 3) held.add(y) else { out = held + listOf(y); held.clear() }
        return Is.TALK
    }
}
