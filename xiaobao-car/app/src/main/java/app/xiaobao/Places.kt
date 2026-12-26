package app.xiaobao

import android.content.Context
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.hypot

class Place(val name: String, val area: String, val lat: Double, val lon: Double, val km: Double, val exact: Boolean) {
    val far: String get() = if (km < 0.95) "${Math.round(km * 10).coerceAtLeast(1) * 100} 公尺" else "%.1f 公里".format(java.util.Locale.US, km)
}

/** 找地點的座標：OpenStreetMap 的公開資料（Nominatim 和 Photon） */
class Places(private val c: Context) {
    private val http = Core.http(c).newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(7, TimeUnit.SECONDS).build()
    private fun get(u: String) = http.newCall(Request.Builder().url(u).header("User-Agent", "ArchieKUO-XiaobaoCar/3.0 (personal car assistant)")
        .header("Accept-Language", "zh-TW,zh;q=0.9").build()).execute().use { r -> if (!r.isSuccessful) throw IllegalStateException("${r.code}"); r.body?.string() ?: "" }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    fun norm(s: String) = s.lowercase().replace('臺', '台').filter { it.isLetterOrDigit() }

    /** 有門牌號碼的地址：公開地圖常常只到路名，這種一律交給高德 */
    fun isAddress(q: String) = Regex("[0-9０-９一二三四五六七八九十百]+(之[0-9]+)?號").containsMatchIn(q)

    fun find(q: String, near: Boolean, lat: Double, lon: Double): List<Place> {
        val tw = lat in 21.5..26.5 && lon in 118.0..122.5
        val raw = java.util.Collections.synchronizedList(ArrayList<Place>())
        val key = norm(q)
        fun add(name: String, area: String, y: Double, x: Double) {
            if (name.isBlank()) return
            val km = hypot((y - lat) * 111.2, (x - lon) * 111.2 * cos(Math.toRadians(lat)))
            val n = norm(name); val all = n + norm(area)
            val words = q.split(" ", "　", "的").map(::norm).filter { it.isNotEmpty() }
            if (!(all.contains(key) || (key.contains(n) && n.length >= 2) || words.all { all.contains(it) })) return
            raw.add(Place(name, area, y, x, km, n == key))
        }
        val jobs = listOf(Thread { try {
            val box = if (near) "&bounded=1&viewbox=${lon - .12},${lat + .12},${lon + .12},${lat - .12}" else "&viewbox=${lon - .4},${lat + .4},${lon + .4},${lat - .4}"
            val a = JSONArray(get("https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=10&q=${enc(q)}$box" + if (tw) "&countrycodes=tw" else ""))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); val ad = o.optJSONObject("address") ?: JSONObject()
                add(o.optString("name").ifBlank { o.optString("display_name").substringBefore(",") }, listOf("city", "county", "town", "suburb", "city_district", "road").map { ad.optString(it) }.filter { it.isNotBlank() }.distinct().take(3).joinToString(""), o.getString("lat").toDouble(), o.getString("lon").toDouble()) }
        } catch (e: Throwable) { Core.log("找地點（一）：${e.message}") } }, Thread { try {
            val a = JSONObject(get("https://photon.komoot.io/api/?limit=12&lat=$lat&lon=$lon&q=${enc(q)}")).getJSONArray("features")
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); val p = o.getJSONObject("properties"); val g = o.getJSONObject("geometry").getJSONArray("coordinates")
                if (tw && p.optString("countrycode", "TW") != "TW") continue
                add(p.optString("name"), listOf("city", "county", "district", "street").map { p.optString(it) }.filter { it.isNotBlank() }.distinct().take(3).joinToString(""), g.getDouble(1), g.getDouble(0)) }
        } catch (e: Throwable) { Core.log("找地點（二）：${e.message}") } })
        jobs.forEach { it.isDaemon = true; it.start() }; jobs.forEach { it.join(9_000) }
        val out = ArrayList<Place>()
        val sorted = synchronized(raw) { raw.toList() }.sortedWith(compareBy({ if (near) false else !it.exact }, { it.km }))
        // 同一個地方常有好幾筆（車站、捷運站、出口），600 公尺內名字相近的算一個
        for (p in sorted) if (out.none { hypot((it.lat - p.lat) * 111.2, (it.lon - p.lon) * 100.0) < 0.6 && (norm(it.name).contains(norm(p.name).take(3)) || norm(p.name).contains(norm(it.name).take(3))) }) out.add(p)
        return if (near) out.filter { it.km < 15 } else out
    }
}
