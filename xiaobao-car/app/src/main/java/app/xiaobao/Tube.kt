package app.xiaobao

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent

/** 車機上的 YouTube：先找到影片，再叫 YouTube 直接播那一部，不用動手點 */
object Tube {
    class Clip(val id: String, val name: String)
    @Volatile private var list: List<Clip> = emptyList()
    @Volatile private var at = 0
    /** 現在輪到 YouTube 出聲（說「暫停」「下一個」時是指它） */
    @Volatile var on = false

    /** 他說「暫停」：等小寶把聲音還給 YouTube 以後，要再按一次暫停，不然它會自己接著播 */
    @Volatile var hold = false
    /** 聊完要不要幫被我們按暫停的那個接著播；他自己換了別的就不要 */
    @Volatile var again = true
    /** 這次開機後有用過 YouTube：說「暫停」時順便也請它停（有些版本會在背景繼續播） */
    @Volatile var used = false

    private fun pkg(c: Context): String {
        val pm = c.packageManager
        listOf("com.google.android.youtube", "app.revanced.android.youtube", "com.vanced.android.youtube").firstOrNull { try { pm.getPackageInfo(it, 0); true } catch (e: Throwable) { false } }?.let { return it }
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).firstOrNull { it.loadLabel(pm).toString().contains("YouTube", true) }?.activityInfo?.packageName
            ?: throw IllegalStateException("車機上找不到 YouTube App")
    }

    private fun norm(s: String) = s.lowercase().replace('臺', '台').filter { it.isLetterOrDigit() }

    /** 找影片並播第一部；names 是同一個意思的幾種寫法（繁體|簡體|原文） */
    fun play(c: Context, names: String): String {
        val p = pkg(c); val words = names.split("|").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val info = Info(c); val got = LinkedHashMap<String, Clip>()
        // 先用 YouTube 自己的搜尋（和他在 YouTube 打字找的一樣準），不行才用 Yahoo
        for (x in page(c, words.first())) got.getOrPut(x.id) { x }
        val own = got.isNotEmpty()
        if (!own) for (w in words.take(3)) {
            val a = info.videos(w); for (i in 0 until a.length()) a.getJSONObject(i).let { got.getOrPut(it.getString("影片代號")) { Clip(it.getString("影片代號"), it.getString("名稱")) } }
            if (got.size >= 4) break
        }
        // Yahoo 的順序不太準：片名真的有提到的排前面
        fun score(x: Clip): Int { val t = norm(x.name); return words.maxOf { w -> val parts = w.split(" ", "　").map(::norm).filter { it.isNotEmpty() }; if (parts.isEmpty()) 0 else parts.count { t.contains(it) } * 100 / parts.size } }
        val l = got.values.toList().let { if (own) it else it.sortedByDescending { x -> score(x) } }
        Core.log("YouTube 找「$names」（${if (own) "YouTube" else "Yahoo"}）：" + l.take(4).joinToString { it.name.take(24) })
        if (l.isEmpty()) { Desk.run(c, "youtube", "query" to words.first()); on = true; list = emptyList(); return "找不到可以直接播的，已在 YouTube 打開搜尋" }
        list = l; at = 0
        return go(c, p, 0)
    }

    /** 1 下一部、-1 上一部；或直接第幾部 */
    fun step(c: Context, by: Int): String { if (list.isEmpty()) throw IllegalStateException("還沒有找過影片"); return go(c, pkg(c), (at + by + list.size) % list.size) }
    fun number(c: Context, n: Int): String { if (n !in 1..list.size) throw IllegalStateException(if (list.isEmpty()) "還沒有找過影片" else "清單只有 ${list.size} 部"); return go(c, pkg(c), n - 1) }

    private fun go(c: Context, p: String, i: Int): String {
        try { Desk.run(c, "music", "action" to "pause") } catch (e: Throwable) { Core.log("請音樂停：${e.message}") }
        try { Desk.run(c, "leave_fm") } catch (e: Throwable) {}
        val x = list[i]; at = i; on = true; used = true; hold = false
        // vnd.youtube 會直接進播放畫面；用網址的話，有些舊版 YouTube 會轉去開瀏覽器
        fun open(u: String) = c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try { open("vnd.youtube:${x.id}") } catch (e: android.content.ActivityNotFoundException) { open("https://www.youtube.com/watch?v=${x.id}") }
        Core.log("YouTube 播放：${x.name}")
        return "正在播《${x.name}》"
    }

    /** 暫停、繼續：送出跟方向盤按鍵一樣的媒體按鍵 */
    fun key(c: Context, pause: Boolean) {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager; val k = if (pause) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY; val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0)); am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0))
    }

    /** 讀 YouTube 的搜尋頁 */
    private fun page(c: Context, q: String): List<Clip> = try {
        val h = Core.http(c).newBuilder().readTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build().newCall(okhttp3.Request.Builder()
            .url("https://www.youtube.com/results?hl=zh-TW&search_query=" + Uri.encode(q)).header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0 Safari/537.36").header("Accept-Language", "zh-TW").header("Cookie", "SOCS=CAI").build())
            .execute().use { it.body?.string() ?: "" }
        Regex("(?s)\"videoRenderer\":\\{\"videoId\":\"([\\w-]{11})\".*?\"title\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(h).take(8).map { Clip(it.groupValues[1], it.groupValues[2].replace("\\u0026", "&").replace("\\\"", "\"")) }.toList()
    } catch (e: Throwable) { Core.log("YouTube 搜尋頁：${e.message}"); emptyList() }
}
