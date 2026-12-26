package com.archiekuo.carhome.media

import android.content.Context
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * USB 裡系統沒有掃描到的歌，只看得到檔名。這裡慢慢把歌曲資料（歌名、歌手）讀出來記住，
 * 小寶才找得到「檔名是 Track01、資料寫著歌名」的歌。讀過的存起來，下次不用再讀。
 */
object TagBook {
    private val tags = ConcurrentHashMap<String, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var busy = false
    @Volatile private var loaded = false

    /** 歌名＋換行＋歌手；沒有就是空白 */
    fun of(path: String): String = tags[path] ?: ""

    private fun file(ctx: Context) = File(ctx.filesDir, "tags.txt")
    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        runCatching { file(ctx).forEachLine { l -> val p = l.split('\t'); if (p.size == 3) tags[p[0]] = p[1] + "\n" + p[2] } }
    }

    fun fill(ctx: Context, songs: List<Song>, wait: Long = 20_000) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                load(ctx)
                val need = songs.filter { it.uri.scheme == "file" && !tags.containsKey(it.path) }
                if (need.isEmpty()) return@launch
                delay(wait) // 剛發動時先讓別的事做完
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                var n = 0; var bad = 0
                for (s in need) {
                    if (!File(s.path).exists()) { if (++bad > 20) break else continue } // USB 拔掉了
                    val r = MediaMetadataRetriever()
                    val t = runCatching {
                        r.setDataSource(s.path)
                        fun g(k: Int) = (r.extractMetadata(k) ?: "").replace('\t', ' ').replace('\n', ' ').trim()
                        g(MediaMetadataRetriever.METADATA_KEY_TITLE) + "\n" + g(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    }.getOrDefault("\n")
                    runCatching { r.release() }
                    tags[s.path] = t
                    if (++n % 100 == 0) save(ctx)
                    delay(15)
                }
                save(ctx)
                android.util.Log.i("CarHomeCmd", "讀了 $n 首歌的資料")
            } catch (e: Exception) { android.util.Log.w("CarHomeCmd", "tags", e) } finally { busy = false }
        }
    }

    private fun save(ctx: Context) = runCatching {
        file(ctx).writeText(tags.entries.joinToString("\n") { (k, v) -> k + "\t" + v.substringBefore('\n') + "\t" + v.substringAfter('\n') })
    }
}
