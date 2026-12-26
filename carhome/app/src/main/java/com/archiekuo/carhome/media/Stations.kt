package com.archiekuo.carhome.media

import android.content.Context
import com.archiekuo.carhome.net.Http
import com.archiekuo.carhome.voice.SongFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URLEncoder

data class StationItem(val id: String, val name: String, val alias: String, val url: String, val hls: Boolean)

/** 用名字找電台：先看精選電台，沒有再查 Radio Browser 公開資料庫 */
object Stations {
    private var cache: List<StationItem>? = null

    suspend fun curated(ctx: Context): List<StationItem> = cache ?: withContext(Dispatchers.IO) {
        val a = JSONArray(ctx.assets.open("stations.json").bufferedReader().use { it.readText() })
        (0 until a.length()).map { a.getJSONObject(it) }.map { StationItem(it.getString("id"), it.getString("name"), it.optString("rb"), it.getString("url"), it.optBoolean("hls")) }
    }.also { cache = it }

    /** 第一個是要播的，後面接著其他精選電台，這樣「換下一台」才有得換 */
    suspend fun find(ctx: Context, name: String): List<StationItem> {
        val all = curated(ctx)
        val words = name.split("|").map { SongFinder.norm(it) }.filter { it.isNotEmpty() }
        val i = all.indexOfFirst { s -> words.any { SongFinder.norm(s.name) == it } }.takeIf { it >= 0 }
            ?: all.indexOfFirst { s -> words.any { w -> SongFinder.norm(s.name).contains(w) || SongFinder.norm(s.alias).contains(w) || (SongFinder.norm(s.name).length >= 3 && w.contains(SongFinder.norm(s.name))) } }
        if (i >= 0) return all.drop(i) + all.take(i)
        for (w in name.split("|").map { it.trim() }.filter { it.isNotEmpty() }) for (h in listOf("all.api", "de1.api", "de2.api", "fi1.api")) {
            val a = runCatching { JSONArray(Http.get("https://$h.radio-browser.info/json/stations/search?name=${URLEncoder.encode(w, "UTF-8")}&hidebroken=true&order=votes&reverse=true&limit=5")) }.getOrNull() ?: continue
            if (a.length() == 0) break
            return (0 until a.length()).map { a.getJSONObject(it) }.map {
                StationItem(it.optString("stationuuid"), it.optString("name").trim(), "", it.optString("url_resolved").ifBlank { it.optString("url") }, it.optInt("hls") == 1)
            } + all
        }
        return emptyList()
    }
}
