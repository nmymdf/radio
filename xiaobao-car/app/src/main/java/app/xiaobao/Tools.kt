package app.xiaobao

import android.content.Context
import android.media.AudioManager
import org.json.JSONArray
import org.json.JSONObject

/** 小寶除了聊天還能做的事。Gemini 選一個，車機照做。（查資料的五個跟平板 2.8 相同） */
object Tools {
    @Volatile var videos = ""; private set         // 最近一次唸的地點清單
    @Volatile var videosAt = 0L; private set
    @Volatile private var picks: List<Place> = emptyList()

    private fun f(name: String, about: String, vararg a: Triple<String, String, String>, need: Int = a.size) =
        JSONObject().put("name", name).put("description", about).also { o ->
            if (a.isNotEmpty()) o.put("parameters", JSONObject().put("type", "OBJECT")
                .put("properties", JSONObject().also { p -> a.forEach { (n, t, d) -> p.put(n, JSONObject().put("type", t).put("description", d)) } })
                .put("required", JSONArray().also { r -> a.take(need).forEach { r.put(it.first) } }))
        }
    private fun s(n: String, d: String) = Triple(n, "STRING", d)
    private fun n(n: String, d: String) = Triple(n, "NUMBER", d)

    fun declare(noise: Boolean): JSONArray = JSONArray()
        .put(f("get_weather", "查任何地方現在的天氣和未來七天預報", s("place", "地名"), n("latitude", "該地緯度"), n("longitude", "該地經度")))
        .put(f("get_news", "查即時新聞。問某個題目、人物、國家或事件時填 query；只要頭條時填 topic",
            s("topic", "top 綜合頭條、taiwan 台灣、us 美國、world 全球、business 財經、tech 科技、sports 體育、health 健康、entertainment 娛樂、science 科學"),
            s("query", "搜尋的關鍵字；問外國的事可以用英文關鍵字，結果更多"), need = 1))
        .put(f("search_web", "上網查任何會變動或你不確定的事：商品價錢、油價、店家、營業時間、活動、比賽結果、現任人物等", s("query", "搜尋關鍵字")))
        .put(f("read_page", "打開搜尋或新聞結果裡的網址，讀文章內容，用來講得更詳細", s("url", "結果裡給的網址")))
        .put(f("get_price", "查股票、指數、匯率、黃金、原油、加密貨幣的最新價格", s("symbol",
            "Yahoo 財經代號。台股上市 2330.TW、上櫃 6488.TWO、台股大盤 ^TWII、美股 NVDA、道瓊 ^DJI、那斯達克 ^IXIC、標普 ^GSPC、日經 ^N225、美元換台幣 TWD=X、日圓換台幣 JPYTWD=X、比特幣 BTC-USD、國際金價 GC=F、原油 CL=F。台灣的金價（銀樓、黃金存摺）用 GOLD_TW")))
        .put(f("car_play_song", "播放車機或 USB 裡的歌。說歌名就填 title，說歌手就填 artist，兩個都說就都填；只說放音樂不要用這個",
            s("title", "歌名，繁體|簡體|原文，用 | 隔開，例如 月亮代表我的心|月亮代表我的心；沒說就空白"), s("artist", "歌手，繁體|簡體|原文，例如 鄧麗君|邓丽君|Teresa Teng；沒說就空白")))
        .put(f("car_music", "控制正在播的歌或電台", s("action", "play 播放或繼續、pause 暫停、next 下一首或下一台、previous 上一首或上一台、shuffle_on 隨機播放車機裡的歌、shuffle_off 照順序播")))
        .put(f("car_radio", "用網路收音機播某個電台", s("station", "電台名稱，中文名|英文名|台號，例如 ICRT、飛碟電台、好事聯播網；繼續播上次的電台就空白")))
        .put(f("car_source", "切換音樂來源", s("name", "radio 網路收音機、local 車機裡的歌、fm 原廠 FM。只有他清楚說出「FM」才用 fm，因為會把全車的聲音拿走；說「收音機」「內部音樂」都不是 fm")))
        .put(f("say_volume", "調小寶（BoBo）你自己說話的大小聲，音樂不變。他說「小寶大聲一點」「你講話小聲一點」「speak louder」時用", s("action", "up 大聲、down 小聲、max 最大聲、normal 原來的聲音"), need = 1))
        .put(f("car_volume", "調整台車機的音量。他只說「大聲一點」、或說音樂、音量時用這個；說的是小寶的聲音時用 say_volume", s("action", "up 大聲、down 小聲、set 調到指定百分比、mute 靜音（先停止播放）、unmute 取消靜音（接著播）"), n("value", "set 時是 0 到 100；up、down 時是幾格，沒說就 2"), need = 1))
        .put(f("car_navigate", "導航到某個地方。店名、地標、地址都可以。找到一個就直接開始導航，找到好幾個會回清單",
            s("query", "要去的地方，寫正式的名稱；有說地區就加在前面，例如 新店 鼎泰豐。地址要完整，含縣市、路名、門牌"), Triple("near", "BOOLEAN", "他說附近的、最近的，填 true"), need = 1))
        .put(f("car_go_number", "導航到剛才清單裡的第幾個", n("number", "編號")))
        .put(f("car_nav", "其他導航動作", s("action", "home 回家、work 去公司、open 打開導航、stop 結束導航、no_highway 不走高速公路、no_toll 避開收費、fast 恢復最快的路")))
        .put(f("car_youtube", "用車機的 YouTube 播放影片、歌、某位歌手，會自動找到並直接播第一部；只要打開 YouTube 就留空白", s("query", "要播的內容，繁體|簡體|原文，用 | 隔開；沒聽過的人名就照他說的音寫，不要換成別人，例如 周杰倫 青花瓷|周杰伦 青花瓷"), need = 0))
        .put(f("car_youtube_other", "換播剛才找到的另一部 YouTube 影片", s("which", "next 下一部、previous 上一部，或第幾部的數字")))
        .put(f("car_sound_fix", "他說車機沒有聲音、只有雜音時用"))
        .put(f("car_clean", "清除車機用不到的記憶體，關掉背景沒在用的 App。他說清記憶體、車機好慢、變順一點時用"))
        .put(f("car_shield", "打開或關閉神盾（測速照相提醒 App）", s("state", "on 或 off")))
        .put(f("car_clock", "桌面上的圓要顯示什麼", s("mode", "compass 指南針、clock 大時鐘、both 時鐘和指南針一起")))
        .put(f("car_page", "打開車機桌面的某一頁", s("name", "home 回桌面、settings 桌面設定、weather 天氣、music 歌曲清單、apps 所有 App、nav 導航按鈕、usb 選放歌的 USB、memory 記憶體與背景 App")))
        .put(f("car_setting", "改車機桌面的設定", s("name", "black 全黑桌面、swap 左右對調、auto_radio 發動後自動播收音機、auto_shield 發動後自動開神盾、auto_fm 沒網路自動切 FM、hide_status 隱藏狀態列"),
            s("value", "on 開、off 關；左右對調用 toggle")))
        .put(f("car_pigeon", "飛鴿傳書（跟手機傳檔案）", s("action", "sync 開始同步、on 打開、off 關閉、pair 顯示配對的 QR Code")))
        .put(f("car_open_app", "打開車機上其他的 App，例如藍牙電話", s("name", "App 名稱，繁體|簡體|英文")))
        .put(f("car_status", "查車機現在的狀態：正在播什麼、在哪條路上、時速、車頭方向、這一趟開了多久、導航還剩多遠、神盾開著沒"))
        .put(f("change_voice", "換你自己說話的聲音。使用者說換一個聲音、換男生或女生的聲音、換溫暖一點的聲音時用", s("voice", "next 下一種；male 男生；female 女生；或直接填 輕柔、溫婉、溫暖、清亮、年輕、柔順、男生 穩重、男生 柔和、男生 活潑")))
        .put(f("end_conversation", "使用者表示聊完了，結束這次對話"))
        .also { if (noise) it.put(f("ignore_noise", "聽到的只是車子、路上的雜音、音樂或廣播，沒有人在對你說話。呼叫後不要出聲")) }

    fun label(name: String) = when (name) { "car_navigate" -> "正在找地點…"; "car_play_song", "car_radio", "car_youtube" -> "正在找…"; "car_clean" -> "正在清記憶體…"; else -> if (name.startsWith("car_")) "好" else "正在查資料…" }

    /** 做完沒有聲音也看不太出來的，應一聲 */
    val ACK = setOf("car_clock", "car_setting", "car_nav", "car_shield")
    /** 做完就讓出聲音（音樂、導航、別的 App 要開始了） */
    fun ends(name: String, a: JSONObject) = name in setOf("car_play_song", "car_radio", "car_source", "car_music", "car_youtube", "car_youtube_other", "car_go_number", "car_navigate", "car_open_app", "car_shield") ||
        name == "car_nav" || (name == "car_page" && a.optString("name") != "home")

    // the same order again within seconds comes from the model, not from him
    private val lately = HashMap<String, Long>()
    private fun again(name: String, a: JSONObject): Boolean {
        val span = when (name) { "car_music", "car_volume" -> 2_500L; "car_play_song", "car_radio", "car_youtube", "car_youtube_other", "car_clean", "car_go_number", "car_navigate", "car_nav", "car_open_app", "car_shield" -> 8_000L; else -> return false }
        val k = name + a.keys().asSequence().toList().sorted().joinToString { it + "=" + a.opt(it) }; val now = android.os.SystemClock.elapsedRealtime()
        synchronized(lately) { val t = lately.put(k, now); return t != null && now - t < span }
    }

    private fun done(t: String) = JSONObject().put("result", t)
    /** 這個結果要說出來 */
    private fun tell(t: String) = done(t).put("_say", true)

    fun run(c: Context, name: String, a: JSONObject): JSONObject {
        if (again(name, a)) { Core.log("$name 剛做過，不重複"); return JSONObject().put("result", "這個剛剛已經做好了，不要再呼叫，也不用再說") }
        if (name in setOf("car_play_song", "car_radio", "car_source", "car_music", "car_youtube", "car_youtube_other") || (name == "car_volume" && a.optString("action").contains("mute"))) Tube.again = false
        return try {
            when (name) {
                "get_weather" -> Info(c).weather(a.optString("place"), a.getDouble("latitude"), a.getDouble("longitude"))
                "get_news" -> Info(c).news(a.optString("topic"), a.optString("query"))
                "search_web" -> Info(c).search(a.getString("query"))
                "read_page" -> Info(c).page(a.getString("url"))
                "get_price" -> Info(c).price(a.getString("symbol"))
                "car_play_song" -> done(Desk.run(c, "music_play", a)).also { Tube.on = false }
                "car_music" -> {
                    val k = a.optString("action")
                    if (Tube.on && k in setOf("pause", "play", "next", "previous")) done(when (k) { "next" -> Tube.step(c, 1); "previous" -> Tube.step(c, -1); else -> { Tube.hold = k == "pause"; Tube.key(c, k == "pause"); "好了" } })
                    else { Tube.on = false; if (k == "pause" && Tube.used) { Tube.hold = true; Tube.key(c, true) }; done(Desk.run(c, "music", a)) }
                }
                "car_radio" -> done(Desk.run(c, "radio_play", a)).also { Tube.on = false }
                "car_source" -> done(Desk.run(c, "source", a)).also { Tube.on = false }
                "say_volume" -> { val p = Prefs(c); val old = p.say
                    p.say = when (a.optString("action")) { "up" -> old + 1; "down" -> old - 1; "max" -> 6; else -> 4 }
                    Core.log("小寶自己的音量：$old → ${p.say}")
                    JSONObject().put("result", if (p.say == old && old == 6) "已經最大聲了，只說這句" else if (p.say == old && old == 1) "已經最小聲了，只說這句" else "調好了。用新的音量只說「這樣可以嗎」（英文時說 How is this?）").put("_say", true) }
                "car_volume" -> done(volume(c, a.optString("action"), a.optDouble("value", Double.NaN)))
                "car_navigate" -> navigate(c, a.getString("query").trim(), a.optBoolean("near"))
                "car_go_number" -> {
                    val i = a.optDouble("number", 0.0).toInt()
                    done(go(c, picks.getOrNull(i - 1) ?: throw IllegalStateException(if (picks.isEmpty()) "現在沒有清單，要先找地點" else "清單只有 ${picks.size} 個")))
                }
                "car_nav" -> done(Desk.run(c, "nav", a))
                "car_youtube" -> { val q = a.optString("query").trim(); if (q.isEmpty()) done(Desk.run(c, "youtube")).also { Tube.on = true } else done(Tube.play(c, q)) }
                "car_youtube_other" -> { val w = a.optString("which"); done(when { w.startsWith("n") -> Tube.step(c, 1); w.startsWith("p") -> Tube.step(c, -1); else -> Tube.number(c, w.filter { it.isDigit() }.toIntOrNull() ?: 0) }) }
                "car_sound_fix" -> done(Desk.run(c, "sound_fix"))
                "car_clean" -> tell(Cleaner.run(c))
                "car_shield" -> done(Desk.run(c, "shield", a))
                "car_clock" -> done(Desk.run(c, "circle", a))
                "car_page" -> done(Desk.run(c, "page", a))
                "car_setting" -> done(Desk.run(c, "setting", a))
                "car_pigeon" -> tell(Desk.run(c, "pigeon", a))
                "car_open_app" -> done(Desk.run(c, "open_app", a))
                "car_status" -> JSONObject(Desk.run(c, "state")).put("車機音量", "${percent(c)}%").put("_say", true)
                else -> done("ok")
            }
        } catch (e: Throwable) {
            Core.log("$name 失敗：${e.message}")
            synchronized(lately) { lately.keys.removeAll { it.startsWith(name) } }      // 沒做成的，可以馬上再試
            JSONObject().put("error", e.message ?: "失敗")
        }
    }

    // ---- 音量 ----
    private fun am(c: Context) = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private fun percent(c: Context) = am(c).let { it.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / it.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    private var muted = false
    private fun volume(c: Context, action: String, value: Double): String {
        val m = am(c); val max = m.getStreamMaxVolume(AudioManager.STREAM_MUSIC); val now = m.getStreamVolume(AudioManager.STREAM_MUSIC)
        val step = maxOf(1, max / 15) * (if (value.isNaN() || value <= 0) 2 else value.toInt().coerceIn(1, 10))
        if (action == "mute") { Desk.run(c, "music", "action" to "pause"); if (Tube.used) { Tube.hold = true; Tube.key(c, true) }; muted = true; return "停下來了" }
        if (action == "unmute" && now > 0 && muted) { muted = false; if (Tube.on) { Tube.hold = false; Tube.key(c, false) } else Desk.run(c, "music", "action" to "play"); return "接著播了" }
        val to = when (action) {
            "up" -> now + step; "down" -> maxOf(1, now - step)
            "set" -> Math.round((if (value.isNaN()) throw IllegalStateException("沒說要調到多少") else value) * max / 100.0).toInt()
            "unmute" -> if (now > 0) now else maxOf(1, max / 3)
            else -> throw IllegalStateException("沒有這個動作")
        }.coerceIn(1, max)
        m.setStreamVolume(AudioManager.STREAM_MUSIC, to, AudioManager.FLAG_SHOW_UI)
        if (m.getStreamVolume(AudioManager.STREAM_MUSIC) != to) throw IllegalStateException("這台車機不讓 App 調音量，請用旋鈕")
        return "音量 ${percent(c)}%"
    }

    // ---- 導航 ----
    fun go(c: Context, p: Place): String { Core.cards = emptyList(); return Desk.run(c, "nav", "action" to "to", "name" to p.name, "lat" to p.lat, "lon" to p.lon) }

    private fun navigate(c: Context, q: String, near: Boolean): JSONObject {
        if (q.isEmpty()) throw IllegalStateException("沒有說要去哪裡")
        val st = try { JSONObject(Desk.run(c, "state")) } catch (e: Throwable) { Core.log("問位置：${e.message}"); throw e }
        val lat = st.optDouble("緯度", 24.9676); val lon = st.optDouble("經度", 121.5419)
        val pl = Places(c)
        fun amap(): JSONObject { Desk.run(c, "nav", "action" to "search", "query" to q); return tell("已經請高德搜尋「$q」，結果在高德的畫面上，請他點一個。用一句話告訴他") }
        if (!near && pl.isAddress(q)) return amap()
        val l = pl.find(q, near, lat, lon)
        Core.log("找「$q」：" + l.take(5).joinToString { "${it.name} ${it.far}" })
        if (l.isEmpty()) return amap()
        // 只有一個，或名字完全一樣的只有一個：直接去
        if (!near && (l.size == 1 || l.count { it.exact } == 1)) return done(go(c, l.first()))
        val three = l.take(3); picks = three
        videos = three.mapIndexed { i, p -> "${i + 1} ${p.name}（${p.area}，${p.far}）" }.joinToString("；"); videosAt = System.currentTimeMillis()
        Core.cards = three.mapIndexed { i, p -> Core.Card("${i + 1}", p.name, p.far) { Thread { try { go(c, p) } catch (e: Throwable) { Core.note = e.message ?: ""; Core.changed() } }.start(); CarService.send(c, CarService.STOP) } }
        Core.changed()
        return JSONObject().put("清單", JSONArray().also { x -> three.forEachIndexed { i, p -> x.put(JSONObject().put("編號", i + 1).put("名稱", p.name).put("地區", p.area).put("距離", p.far)) } })
            .put("說明", "簡短唸出每個的編號、名稱或地區、距離，問他要去第幾個").put("_say", true)
    }
}
