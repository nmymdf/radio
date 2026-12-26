package app.xiaobao

import android.content.Context
import android.os.Environment
import java.io.File

/** 從 USB（或車機的同步區、下載）裡的文字檔找 Gemini 金鑰，不用在車上打那一長串 */
object KeyFinder {
    private val shape = Regex("AIza[0-9A-Za-z_\\-]{35}|AQ\\.[0-9A-Za-z_\\-]{30,}")

    /** 回傳（金鑰, 檔名）；找不到是 null */
    fun find(c: Context): Pair<String, String>? {
        val roots = ArrayList<File>()
        File("/storage").listFiles()?.filter { it.isDirectory && it.name != "self" && it.name != "emulated" }?.let { roots += it }
        roots += listOf(File("/mnt/usb_storage"), File("/mnt/media_rw"), File("/udisk"), File("/mnt/udisk"))
        c.getExternalFilesDirs(null).filterNotNull().forEach { f -> val r = f.path.substringBefore("/Android/"); roots += File(r) }
        val inner = Environment.getExternalStorageDirectory(); roots += listOf(inner, File(inner, "同步區"), File(inner, "Download"))
        val seen = HashSet<String>()
        for (r in roots) look(r, 0, seen)?.let { return it }
        return null
    }

    private fun look(d: File, depth: Int, seen: HashSet<String>): Pair<String, String>? {
        if (!seen.add(d.path) || seen.size > 400) return null
        val l = try { d.listFiles() } catch (e: Throwable) { null } ?: return null
        for (f in l) if (f.isFile && f.name.endsWith(".txt", true) && f.length() in 30..8000) {
            val b = try { f.readBytes() } catch (e: Throwable) { continue }
            // 記事本存成 Unicode 時每個字中間會夾著 0
            val t = String(b.filter { it != 0.toByte() }.toByteArray(), Charsets.ISO_8859_1)
            shape.find(t)?.let { return it.value to f.name }
        }
        if (depth < 2) for (f in l) if (f.isDirectory && !f.name.startsWith(".") && f.name != "Android") look(f, depth + 1, seen)?.let { return it }
        return null
    }
}
