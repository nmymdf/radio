package com.archiekuo.carhome.voice

import com.archiekuo.carhome.CarApp
import com.archiekuo.carhome.media.Song
import com.archiekuo.carhome.media.Stations
import com.archiekuo.carhome.media.TagBook
import com.archiekuo.carhome.pigeon.Engine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

class Reply(val ok: Boolean, val text: String)

/** 把小寶的指令變成車機桌面的動作。全部在主執行緒執行。 */
class Commander(private val app: CarApp) {
    private val p = app.prefs
    private fun ok(t: String = "好了") = Reply(true, t)
    private fun no(t: String) = Reply(false, t)

    suspend fun run(cmd: String, a: JSONObject): Reply = when (cmd) {
        "hello" -> ok(app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "")
        "state" -> ok(state().toString())
        "music_play" -> musicPlay(a.optString("title"), a.optString("artist"))
        "music" -> music(a.optString("action"))
        "radio_play" -> radioPlay(a.optString("station"))
        "source" -> when (val m = a.optString("name")) {
            "radio", "local" -> { app.switchMode(m); ok() }
            "fm" -> { app.switchMode("fm"); val f = app.fmPackage(); if (f != null && app.apps.launch(f)) ok("FM 打開了") else no("找不到 FM 收音機 App，請在車機桌面設定裡選") }
            else -> no("沒有這個音樂來源")
        }
        "leave_fm" -> { app.sound.leaveFm("YouTube"); ok() }
        "sound_fix" -> { page("sound"); ok("沒有聲音的畫面打開了，正在自動處理") }
        "nav" -> nav(a)
        "youtube" -> {
            val q = a.optString("query").trim()
            if (app.youtubePackage() == null) no("車機上找不到 YouTube App")
            else { app.local.pause(); app.radio.pause(); if (q.isEmpty()) app.openYouTube() else app.searchYouTube(q); ok(if (q.isEmpty()) "YouTube 打開了" else "已在 YouTube 搜尋，請他從畫面上點一個") }
        }
        "shield" -> shield(a.optString("state") != "off")
        "circle" -> {
            val n = when (a.optString("mode")) { "compass" -> 2; "clock" -> 1; "both" -> 0; else -> (p.circleMode.value + 1) % 3 }
            p.circleMode.set(n); page("home"); ok(listOf("時鐘和指南針一起顯示了", "換成大時鐘了", "換成指南針了")[n])
        }
        "setting" -> setting(a.optString("name"), a.optString("value"))
        "page" -> { page(a.optString("name")); ok() }
        "pigeon" -> pigeon(a.optString("action"))
        "open_app" -> openApp(a.optString("name"))
        else -> no("車機桌面不認得這個指令，可能要更新")
    }

    /** 打開桌面的某一頁；home 是回到桌面 */
    private fun page(name: String) { app.pageRequest.value = name; app.bringHome() }

    // ---- 狀態 ----
    private fun state() = JSONObject().apply {
        val r = app.radio.state.value; val l = app.local.state.value
        put("音樂來源", when (p.mode.value) { "radio" -> "網路收音機"; "local" -> "內部音樂"; else -> "FM" })
        // 小寶在聽的時候音樂會先讓開，所以不說「有沒有在播」，只說是哪一首
        put("目前的歌或電台", when (p.mode.value) { "radio" -> r.title ?: "還沒選電台"; "local" -> "${l.title ?: "還沒選歌"} ${l.artist ?: ""}".trim(); else -> "FM 收音機" })
        put("車機裡的歌", if (l.scanned) "${l.count} 首" else "還沒整理")
        app.location.road.value?.takeIf { it.isNotBlank() }?.let { put("現在的路", it) }
        app.location.district.value?.takeIf { it.isNotBlank() }?.let { put("現在的地區", it) }
        app.location.fix.value?.let { put("緯度", it.lat); put("經度", it.lon); put("時速", it.speedKmh.toInt()) }
        app.location.heading.value?.let { put("車頭方向", listOf("北", "東北", "東", "東南", "南", "西南", "西", "西北")[(((it.toInt() % 360) + 360) % 360 + 22) / 45 % 8]) }
        val t = app.trip.trip.value; put("這一趟", "開了 ${t.minutes} 分鐘，${"%.1f".format(java.util.Locale.US, t.km)} 公里")
        app.nav.guide.value?.let { put("導航", com.archiekuo.carhome.nav.remainText(it)) }
        app.shieldOn.value?.let { put("神盾", if (it) "開著" else "關著") }
        put("飛鴿傳書", if (!Engine.isOn) "關著" else "開著，連到 ${Engine.ui.value.peers.count { it.online }} 台")
    }

    // ---- 內部音樂 ----
    private suspend fun library(): List<Song> {
        if (!app.local.state.value.scanned) {
            app.local.rescan()
            withTimeoutOrNull(15_000) { app.local.state.first { it.scanned } }
        }
        return app.local.library.value
    }

    private suspend fun musicPlay(title: String, artist: String): Reply {
        val all = library()
        if (all.isEmpty()) return no("車機裡找不到任何歌，請看 USB 有沒有插好")
        if (title.isBlank() && artist.isBlank()) { app.switchMode("local"); return ok("開始放車機裡的歌，共 ${all.size} 首") }
        val hit = SongFinder.find(all, title, artist)
        if (hit.isEmpty()) return no("車機裡沒有這首歌，可以改到 YouTube 找")
        app.playLocalList(hit.map { it.id }, title.isNotBlank())
        val s = hit.first()
        val tag = TagBook.of(s.path)
        return ok("正在放《${tag.substringBefore('\n').ifBlank { s.title }}》${tag.substringAfter('\n').ifBlank { s.artist }}" + if (title.isBlank() && hit.size > 1) "，共找到 ${hit.size} 首" else "")
    }

    private fun music(action: String): Reply {
        val radio = p.mode.value == "radio" || app.radio.isPlaying
        when (action) {
            "pause" -> { app.local.pause(); app.radio.pause(); if (p.mode.value == "fm") app.sound.leaveFm("安靜") }
            "play" -> if (p.mode.value == "local") app.local.play() else if (p.mode.value == "radio") app.radio.resumeLast() else return no("FM 要在 FM 的畫面操作")
            "next" -> if (radio) app.radio.step(1) else app.local.next()
            "previous" -> if (radio) app.radio.step(-1) else app.local.previous()
            "shuffle_on" -> { if (!p.localShuffle) app.local.toggleShuffle(); if (p.mode.value != "local") app.switchMode("local") else app.local.play() }
            "shuffle_off" -> if (p.localShuffle) app.local.toggleShuffle()
            else -> return no("沒有這個動作")
        }
        return ok()
    }

    private suspend fun radioPlay(name: String): Reply {
        if (!app.radio.isInstalled()) return no("車機上沒有安裝網路收音機")
        if (name.isBlank()) { app.switchMode("radio"); return ok("繼續播上次的電台") }
        val list = Stations.find(app, name)
        if (list.isEmpty()) return no("找不到「$name」這個電台")
        app.local.pause(); p.mode.set("radio")
        app.radio.playStations(list)
        return ok("正在播電台 ${list.first().name}")
    }

    // ---- 導航 ----
    private suspend fun nav(a: JSONObject): Reply {
        if (app.navPackage() == null) return no("車機上找不到導航 App")
        return when (a.optString("action")) {
            "search" -> { app.navSearch(a.getString("query")); ok("已經交給高德搜尋，請他從高德的結果點一個") }
            "to" -> if (app.navTo(a.getString("name"), a.getDouble("lat"), a.getDouble("lon"))) ok("高德開始導航到 ${a.getString("name")}") else no("這個導航 App 不能直接指定地點")
            "home" -> { app.navHome(false); ok() }
            "work" -> { app.navHome(true); ok() }
            "open" -> if (app.apps.launch(app.navPackage()!!)) ok("導航打開了") else no("導航打不開")
            "stop" -> if (app.navStop()) ok("已經叫高德結束導航") else no("這個導航 App 不能用語音結束")
            "no_highway", "no_toll", "fast" -> if (app.navPrefer(a.getString("action"))) ok("已經叫高德重新選路") else no("這個導航 App 不能用語音選路")
            else -> no("沒有這個導航動作")
        }
    }

    private suspend fun shield(on: Boolean): Reply {
        if (app.shieldPackage() == null) return no("找不到神盾 App，請在車機桌面設定裡選")
        if (on) { app.openShieldBackground(); return ok("神盾正在打開") }
        if (app.shieldOn.value == false) return ok("神盾本來就關著")
        app.closeShield(); delay(2000)
        return if (app.shieldOn.value == false) ok("神盾關了") else no("神盾沒辦法自動關，已經打開神盾的畫面，請他自己按離開")
    }

    private fun setting(name: String, value: String): Reply {
        val on = value != "off"
        when (name) {
            "black" -> p.black.set(on)
            "swap" -> p.shieldLeft.set(if (value == "toggle" || value.isBlank()) !p.shieldLeft.value else on)
            "auto_radio" -> p.autoRadio.set(on)
            "auto_shield" -> p.autoShield.set(on)
            "auto_fm" -> p.autoFm.set(on)
            "hide_status" -> p.hideStatus.set(on)
            else -> return no("沒有這個設定")
        }
        if (name == "black" || name == "swap") page("home")
        return ok()
    }

    private suspend fun pigeon(action: String): Reply {
        when (action) {
            "off" -> { app.pigeon.setOn(false); return ok("飛鴿傳書關了") }
            "pair" -> { page("pair"); return ok("配對的 QR Code 在畫面上，請用手機的飛鴿傳書掃") }
        }
        if (!Engine.isOn) app.pigeon.setOn(true)
        page("pigeon")
        if (action == "on") return ok("飛鴿傳書開了")
        Engine.syncNow(); delay(6000)
        val u = Engine.ui.value
        return when {
            u.transfer != null -> ok("正在接收 ${u.transfer.file}")
            u.peers.any { it.online } -> ok("已連線，開始同步")
            else -> no(u.netNote.ifBlank { "找不到手機，請打開手機的飛鴿傳書" })
        }
    }

    private suspend fun openApp(name: String): Reply {
        val n = SongFinder.norm(name)
        if (n.isEmpty()) return no("沒有說要打開哪個 App")
        app.apps.refresh()
        val all = app.apps.apps.value
        val names = name.split("|").map { SongFinder.norm(it) }.filter { it.isNotEmpty() }
        val hit = names.firstNotNullOfOrNull { w -> all.firstOrNull { SongFinder.norm(it.label) == w } }
            ?: names.firstNotNullOfOrNull { w -> all.filter { SongFinder.norm(it.label).contains(w) }.minByOrNull { it.label.length } }
            ?: names.firstNotNullOfOrNull { w -> all.firstOrNull { SongFinder.norm(it.label).length >= 2 && w.contains(SongFinder.norm(it.label)) } }
            ?: return no("車機上沒有這個 App。有這些：" + all.take(40).joinToString("、") { it.label })
        return if (app.apps.launch(hit.pkg)) ok("${hit.label} 打開了") else no("${hit.label} 打不開")
    }
}

/** 用說的找歌。title、artist 可以用「|」隔開好幾種寫法（繁體|簡體|英文） */
object SongFinder {
    fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() }

    fun find(all: List<Song>, title: String, artist: String): List<Song> {
        val ts = title.split("|").map(::norm).filter { it.isNotEmpty() }.distinct()
        val ar = artist.split("|").map(::norm).filter { it.isNotEmpty() }.distinct()
        fun name(s: Song) = norm(s.title) + "\n" + norm(s.path.substringAfterLast('/').substringBeforeLast('.')) + "\n" + norm(TagBook.of(s.path).substringBefore('\n'))
        // 歌手可能寫在歌曲資料、檔名或資料夾裡
        fun who(s: Song) = norm(s.artist) + "\n" + norm(s.path) + "\n" + norm(TagBook.of(s.path).substringAfter('\n'))
        fun byArtist(l: List<Song>) = l.filter { s -> val w = who(s); ar.any { w.contains(it) } }
        if (ts.isEmpty()) return byArtist(all)
        val exact = all.filter { s -> val n = name(s); ts.any { n.contains(it) } }
            .sortedBy { s -> ts.minOf { t -> kotlin.math.abs(norm(s.title).length - t.length) } }
        if (exact.isNotEmpty()) { val b = if (ar.isEmpty()) exact else byArtist(exact); return b.ifEmpty { exact } }
        // 說的跟檔名差一點點也算：比對相鄰兩個字
        fun pairs(x: String) = x.windowed(2).toSet()
        val near = all.mapNotNull { s ->
            val n = pairs(name(s))
            val sc = ts.filter { it.length >= 3 }.maxOfOrNull { t -> val q = pairs(t); q.count { it in n } / q.size.toDouble() } ?: 0.0
            if (sc >= 0.6) s to sc + (if (ar.isNotEmpty() && ar.any { who(s).contains(it) }) 1 else 0) else null
        }.sortedByDescending { it.second }.map { it.first }
        return if (ar.isEmpty()) near.take(5) else byArtist(near).ifEmpty { near.take(5) }
    }
}
