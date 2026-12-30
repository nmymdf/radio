package app.xiaobao

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/** 測試麥克風：他數一二三四五，每一種收音方式都錄一段，一段一段交給 Gemini 聽，挑真的聽得懂的那一種記住，再播給他聽。 */
class MicTest(private val c: Context, private val prefs: Prefs, private val mic: Mic, private val beat: () -> Unit, private val stop: () -> Boolean) {
    private val lines = ArrayList<Pair<Boolean?, String>>()
    private fun show(title: String, done: Boolean = false) { Core.test = Core.Test(title, lines.toList(), done); Core.log("測試麥克風：$title") }
    private fun add(ok: Boolean?, s: String) { lines += ok to s; Core.log("測試麥克風　${when (ok) { true -> "可以"; false -> "不行"; null -> "－" }}　$s") }

    @Suppress("DEPRECATION")
    fun run() {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager; val f = AudioManager.OnAudioFocusChangeListener { }
        am.requestAudioFocus(f, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        try { test() } finally { am.abandonAudioFocus(f); mic.close(); Core.level = 0f; if (Core.test?.done != true) Core.test = null }
    }

    /** 數到五，聽對了幾個 */
    private fun score(t: String) = listOf("一1", "二2兩", "三3", "四4", "五5").count { g -> t.any { it in g } }

    private fun test() {
        lines.clear(); prefs.boost = 1f; mic.forget()
        val n = if (prefs.small) 2 else Mic.KINDS.size; val tip = "請一直大聲唸「一、二、三、四、五」"
        show(tip); Thread.sleep(800)
        val b = ShortArray(Mic.FRAME); val peaks = DoubleArray(n); val res = Array(n) { "" }; val clips = arrayOfNulls<List<ShortArray>>(n)
        for (k in 0 until n) {
            if (stop()) return
            beat(); if (k > 0) show("$tip（${k + 1}／$n）")
            if (!mic.open(k)) { res[k] = "打不開"; continue }
            val all = ArrayList<ShortArray>(); var ok = true; var t = 0L
            for (i in 0 until 26) { beat(); if (!mic.read(b)) { ok = false; break }; if (i == 5) t = System.currentTimeMillis(); if (i > 1) all += b.copyOf(); Core.level = (Mic.rms(b) / 4000).toFloat() }
            t = System.currentTimeMillis() - t                       // 20 格應該剛好兩秒；差很多就是這種方式的速度不對
            if (ok && mic.alive) { peaks[k] = all.map { Mic.rms(it) }.maxOrNull() ?: 0.0; clips[k] = all }
            res[k] = if (!ok) "沒反應" else if (!mic.alive) "沒聲音" else "${peaks[k].toInt()}" + if (t !in 1500..2700) "（速度不對 ${t / 20}%）" else ""
            mic.close()
        }
        Core.level = 0f
        val best = peaks.maxOrNull() ?: 0.0
        res.forEachIndexed { k, r -> Core.log("收音方式 $k「${Mic.KINDS[k].name}」$r") }
        fun table() = (0 until n).joinToString("　") { "${it + 1}:${res[it]}" }
        if (best < 12) {
            add(false, "麥克風：每一種方式都沒有聲音"); add(null, "可能被別的 App 佔住。請重開車機，先不要開別的，再測一次"); add(null, table())
            ask(null); show("聽不到，請拍這一頁給 Claude", true); return
        }
        // 一段一段給 Gemini 聽。聽對四個以上就是它了；都不好就用聽對最多的
        var use = -1; var top = 0; var text = ""; var link: Boolean? = null; val t0 = System.currentTimeMillis()
        val can = (0 until n).filter { peaks[it] >= 12 }
        for ((i, k) in can.withIndex()) {
            if (stop()) return
            if (System.currentTimeMillis() - t0 > 75_000) break
            show("可以停了。Gemini 正在聽（${i + 1}／${can.size}）")
            val h = ask(clips[k]!!.map { louder(it, peaks[k]) })
            if (h == null) { link = false; break }
            link = true; val s = score(h); res[k] += if (h.isBlank()) " 聽不懂" else " 聽對 $s 個"; Core.log("收音方式 $k，Gemini 聽到：$h")
            if (s > top || use < 0) { if (s > top) { use = k; top = s; text = h } else if (h.isNotBlank() && text.isBlank()) text = h }
            if (s >= 4) break
        }
        val sure = use >= 0 && top >= 3
        // Gemini 都聽不懂，或連不上：先用夠大聲、排在最前面的
        if (use < 0) use = peaks.indices.first { peaks[it] >= best * 0.4 }
        // 小車本來就好好的：沒有真的聽懂，就維持 v3.3 那一種
        if (prefs.small && !sure) use = 0
        prefs.micKind = use; prefs.micOk = true; prefs.micWords = sure; mic.forget()
        val g = (1800 / maxOf(peaks[use], 1.0)).toFloat(); prefs.boost = if (g > 1.8f) g else 1f
        add(link != true || sure, "麥克風：用第 ${use + 1} 種「${Mic.KINDS[use].name}」" + if (prefs.boost > 1f) "，放大 ${"%.1f".format(prefs.boost)} 倍" else "")
        if (link == true) add(sure, if (text.isBlank()) "Gemini 聽到：沒有聽懂任何字" else "Gemini 聽到：「${text.take(30)}」")
        clips[use]?.let { q -> show("這是小寶聽到的聲音"); play(q.map { louder(it, maxOf(peaks[use], 1.0)) }) }
        add(null, table())
        show(if (link != true) "麥克風有聲音，但連不到 Gemini" else if (sure) "好了，可以跟小寶說話了" else "聽不清楚，請拍這一頁給 Claude", true)
    }
    private fun louder(s: ShortArray, peak: Double): ShortArray { val g = 1800 / peak; return if (g <= 1.8) s else ShortArray(s.size) { (s[it] * g).toInt().coerceIn(-32000, 32000).toShort() } }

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

    private var linked = false
    /** 給 Gemini 聽這一段，回傳它聽到的字；連不上回傳 null。不給聲音就只試連線 */
    private fun ask(clip: List<ShortArray>?): String? {
        if (prefs.key.isBlank()) { add(false, "Gemini：還沒有金鑰"); return null }
        var bad: String? = null; val p = Player(); val l = Live(c, p) { bad = it }; l.onlyHear = true
        try {
            l.start(); val t = System.currentTimeMillis()
            while (!l.ready && bad == null && !stop() && System.currentTimeMillis() - t < 25_000) { beat(); l.tick(); Thread.sleep(50) }
            if (!l.ready) { add(false, "Gemini：${bad ?: "連不到，等太久"}"); return null }
            if (!linked) { linked = true; add(true, "Gemini：連得到（${"%.1f".format((System.currentTimeMillis() - t) / 1000.0)} 秒）") }
            if (clip == null) return ""
            l.begin()
            for (s in clip) { if (stop()) break; beat(); l.audio(ByteArray(s.size * 2) { (s[it / 2].toInt() shr (8 * (it and 1))).toByte() }); Thread.sleep(50) }
            l.end()
            val w = System.currentTimeMillis(); var len = -1; var at = w
            // 字會一點一點來：一秒沒有新的字就算完
            while (bad == null && !stop()) { beat(); Thread.sleep(100); val now = System.currentTimeMillis()
                if (l.allHeard.length != len) { len = l.allHeard.length; at = now }
                if (now - w > 7_000 || len > 0 && now - at > 1_000) break }
            return l.allHeard.trim()
        } finally { l.close(); p.close() }
    }
}
