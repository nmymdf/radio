package app.xiaobao

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/** 測試麥克風：每一種收音方式聽 1.5 秒，挑最好的記住，再錄一句放給他聽，最後看連不連得到 Gemini。 */
class MicTest(private val c: Context, private val prefs: Prefs, private val mic: Mic, private val beat: () -> Unit, private val stop: () -> Boolean) {
    private var said: List<ShortArray> = emptyList()
    private val lines = ArrayList<Pair<Boolean?, String>>()
    private fun show(title: String, done: Boolean = false) { Core.test = Core.Test(title, lines.toList(), done); Core.log("測試麥克風：$title") }
    private fun add(ok: Boolean?, s: String) { lines += ok to s; Core.log("測試麥克風　${when (ok) { true -> "可以"; false -> "不行"; null -> "－" }}　$s") }

    @Suppress("DEPRECATION")
    fun run() {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager; val f = AudioManager.OnAudioFocusChangeListener { }
        am.requestAudioFocus(f, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        try { test() } finally { am.abandonAudioFocus(f); mic.close(); Core.level = 0f; if (Core.test?.done != true) Core.test = null }
    }

    private fun test() {
        lines.clear(); prefs.boost = 1f
        show("請一直唸「一、二、三、四、五」，不要停")
        Thread.sleep(800)
        val b = ShortArray(Mic.FRAME); val peaks = DoubleArray(Mic.KINDS.size); val res = Array(Mic.KINDS.size) { "" }
        for (k in Mic.KINDS.indices) {
            if (stop()) return
            beat()
            if (!mic.open(k)) { res[k] = "打不開"; continue }
            val all = ArrayList<Double>(); var ok = true
            for (i in 0 until 16) { beat(); if (!mic.read(b)) { ok = false; break }; val r = Mic.rms(b); if (i > 2) all += r; Core.level = (r / 4000).toFloat() }
            res[k] = if (!ok) "沒反應" else if (!mic.alive) "完全沒聲音" else "大小 ${(all.maxOrNull() ?: 0.0).toInt()}"
            if (ok && mic.alive) peaks[k] = all.maxOrNull() ?: 0.0
            mic.close()
        }
        val best = peaks.maxOrNull() ?: 0.0
        res.forEachIndexed { k, r -> Core.log("收音方式 $k「${Mic.KINDS[k].name}」$r") }
        val all = Mic.KINDS.indices.joinToString("　") { "${it + 1}:${res[it].removePrefix("大小 ")}" }
        if (best < 12) {
            add(false, "麥克風：每一種方式都沒有聲音"); add(null, "可能被別的 App 佔住。請重開車機，先不要開別的，再測一次"); add(null, all)
            net(); show("聽不到，請拍這一頁給 Claude", true); return
        }
        // 夠大聲的裡面，挑排在最前面的（前面的比較會濾雜音）
        val use = peaks.indices.first { peaks[it] >= best * 0.4 }
        prefs.micKind = use; prefs.micOk = true; prefs.micWords = false
        val g = (1800 / peaks[use]).toFloat(); prefs.boost = if (g > 1.8f) g else 1f
        add(true, "麥克風：好的，用第 ${use + 1} 種「${Mic.KINDS[use].name}」" + if (prefs.boost > 1f) "，放大 ${"%.1f".format(prefs.boost)} 倍" else "")
        show("現在說一句話，等一下播給你聽")
        if (mic.open(use)) {
            val rec = ArrayList<ShortArray>()
            for (i in 0 until 35) { if (stop()) return; beat(); if (!mic.read(b)) break; rec += b.copyOf(); Core.level = (Mic.rms(b) / 4000).toFloat() }
            mic.close(); Core.level = 0f
            said = rec; show("這是剛才錄到的聲音"); play(rec); add(null, "剛才播出來的，就是小寶聽到的聲音")
        }
        add(null, all); show("正在連 Gemini…"); val ok = net()
        show(if (!ok) "麥克風好了，但連不到 Gemini" else if (text.isBlank()) "有聲音，但 Gemini 聽不懂" else "好了，可以跟小寶說話了", true)
    }

    private fun play(r: List<ShortArray>) {
        val x = ShortArray(r.size * Mic.FRAME); r.forEachIndexed { i, s -> s.copyInto(x, i * Mic.FRAME) }
        if (x.isEmpty()) return
        try {
            @Suppress("DEPRECATION") val t = AudioTrack(AudioManager.STREAM_MUSIC, 16000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, x.size * 2, AudioTrack.MODE_STATIC)
            t.write(x, 0, x.size); t.play()
            val n = r.size + 3; for (i in 0 until n) { if (stop()) break; beat(); Thread.sleep(100) }
            t.release()
        } catch (e: Throwable) { Core.log("播不出來：$e") }
    }

    private var text = ""
    private fun net(): Boolean {
        if (prefs.key.isBlank()) { add(false, "Gemini：還沒有金鑰"); return false }
        var bad: String? = null; val p = Player(); val l = Live(c, p) { bad = it }
        l.start(); val t = System.currentTimeMillis()
        while (!l.ready && bad == null && !stop() && System.currentTimeMillis() - t < 25_000) { beat(); Thread.sleep(100) }
        val ok = l.ready; val sec = (System.currentTimeMillis() - t) / 1000.0
        add(ok, if (ok) "Gemini：連得到（${"%.1f".format(sec)} 秒）" else "Gemini：${bad ?: "連不到，等太久"}")
        // 把剛才錄的那句給 Gemini 聽，看它聽成什麼
        if (ok && said.isNotEmpty()) {
            show("Gemini 正在聽剛才那句…")
            for (s in said + List(15) { ShortArray(Mic.FRAME) }) { beat(); l.audio(ByteArray(s.size * 2) { (s[it / 2].toInt() shr (8 * (it and 1))).toByte() }); Thread.sleep(40) }
            val w = System.currentTimeMillis()
            while (l.allHeard.isBlank() && bad == null && !stop() && System.currentTimeMillis() - w < 9_000) { beat(); Thread.sleep(100) }
            if (l.allHeard.isNotBlank()) Thread.sleep(600)
            text = l.allHeard.trim(); if (text.isNotEmpty()) prefs.micWords = true
            add(text.isNotEmpty(), if (text.isEmpty()) "Gemini 聽到：沒有聽懂任何字" else "Gemini 聽到：「${text.take(40)}」")
        }
        l.close(); p.close()
        return ok
    }
}
