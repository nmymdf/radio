package com.archiekuo.carhome.pigeon

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import android.util.Log
import com.archiekuo.carhome.CarApp
import com.archiekuo.carhome.media.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** 可以選的 USB 資料夾 */
data class UsbFolder(val path: String, val title: String, val songs: Int, val isNew: Boolean = false)

/** 目前狀態（設定頁、飛鴿傳書頁顯示） */
data class UsbStatus(val on: Boolean = false, val label: String = "", val online: Boolean = false, val waiting: Int = 0, val error: String = "")

/**
 * 把飛鴿傳書收到的歌曲搬到 USB 隨身碟上指定的資料夾。
 * 寫入方式依序試：直接寫 → 系統授權（按一次「允許」）→ USB 上車機桌面專用的資料夾。
 * 一律先複製、讀回來核對一樣，才刪掉車機裡的那份；USB 沒插就先留著，插回來再搬。
 * 作者：ArchieKUO
 */
class UsbMover(private val app: CarApp) {
    private class Vol(val dir: File, val id: String, val name: String, val sv: StorageVolume?)
    private enum class Put { OK, FULL, FAIL }
    class Sweep(val moved: Map<String, String>, val waiting: Int, val online: Boolean)
    /** 選好資料夾之後的下一步 */
    sealed interface Next {
        data object Done : Next
        data class Ask(val intent: Intent) : Next
        data class Failed(val why: String) : Next
    }

    private val lock = Mutex()
    private val waitFile get() = File(app.filesDir, "usb-waiting.json")
    private val waiting = LinkedHashSet<String>()
    private val _status = MutableStateFlow(UsbStatus())
    val status: StateFlow<UsbStatus> = _status.asStateFlow()
    /** 上一次用「允許存取整支 USB」的方式問；被拒絕或沒跳出來，就改用系統的選資料夾畫面 */
    private var useTreePicker = false
    private var askedAt = 0L

    private val on get() = app.prefs.usbMode.value.isNotBlank()

    fun init() {
        runCatching { val a = JSONArray(waitFile.readText()); for (i in 0 until a.length()) waiting += a.getString(i) }
        publish(false)
    }

    private fun publish(online: Boolean, error: String = "") {
        _status.value = UsbStatus(on, app.prefs.usbLabel.value, online, synchronized(waiting) { waiting.size }, error)
    }

    /** 記下「這首等著搬」（不管有沒有打開都記，之後打開就會一起搬） */
    fun addWaiting(paths: Collection<String>) {
        synchronized(waiting) { waiting += paths; saveWaiting() }
        publish(_status.value.online, _status.value.error)
    }

    private fun saveWaiting() { runCatching { waitFile.writeText(JSONArray(waiting.toList()).toString()) } }

    fun turnOff() {
        app.prefs.usbMode.set(""); app.prefs.usbLabel.set(""); app.prefs.usbPath.set(""); app.prefs.usbTree.set(""); app.prefs.usbDoc.set("")
        publish(false)
    }

    // ================= 找 USB =================

    private fun volumes(): List<Vol> {
        val out = ArrayList<Vol>()
        if (Build.VERSION.SDK_INT >= 24) runCatching {
            val sm = app.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            for (v in sm.storageVolumes) {
                if (v.isPrimary || v.state != Environment.MEDIA_MOUNTED) continue
                val p = if (Build.VERSION.SDK_INT >= 30) v.directory?.absolutePath
                else runCatching { v.javaClass.getMethod("getPath").invoke(v) as? String }.getOrNull()
                val dir = File(p ?: "/storage/${v.uuid ?: continue}")
                out += Vol(dir, v.uuid ?: dir.name, v.getDescription(app) ?: "USB", v)
            }
        }
        // 有些車機不照標準登記 USB，直接看常見的位置
        val raw = ArrayList<File>()
        File("/storage").listFiles()?.filter { it.name != "self" && it.name != "emulated" && !it.name.startsWith("sdcard") }?.let { raw += it }
        raw += listOf(File("/mnt/usb_storage"), File("/udisk"), File("/mnt/udisk"))
        for (d in raw) if (d.isDirectory && !d.listFiles().isNullOrEmpty() && out.none { it.dir.absolutePath == d.absolutePath }) out += Vol(d, d.name, "USB", null)
        return out
    }

    private fun under(path: String, dir: File) = path == dir.absolutePath || path.startsWith(dir.absolutePath + "/")
    private fun volOf(path: String) = volumes().filter { under(path, it.dir) }.maxByOrNull { it.dir.absolutePath.length }

    /** 可以放歌的資料夾：原本就有歌的排前面（歌多的先），再加上每支 USB 的新資料夾 */
    suspend fun folders(library: List<Song>): List<UsbFolder> = withContext(Dispatchers.IO) {
        val vols = volumes()
        val withSongs = library.filter { s -> s.path.isNotBlank() && vols.any { under(s.path, it.dir) } }
            .groupBy { it.folder }.mapValues { it.value.size }.toMutableMap()
            // 系統還沒掃描到的（剛插上、剛放進去）自己去 USB 上數
            .also { m -> vols.forEach { v -> walk(v.dir) { p, n -> m[p] = maxOf(n, m[p] ?: 0) } } }
            .toList().sortedByDescending { it.second }.take(30)
            .map { (p, n) -> UsbFolder(p, labelOf(p, vols), n) }
        val fresh = vols.map { v -> File(v.dir, NEW_DIR).absolutePath }.filter { p -> withSongs.none { it.path == p } }
            .map { p -> UsbFolder(p, labelOf(p, vols), 0, isNew = !File(p).exists()) }
        withSongs + fresh
    }

    private val audio = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "ape", "wma", "opus")

    /** 走過 USB 的資料夾，回報每個資料夾有幾首歌（最多 5 層、2000 個資料夾、4 秒，免得卡住） */
    private fun walk(root: File, found: (String, Int) -> Unit) {
        val until = System.currentTimeMillis() + 4000
        val queue = ArrayDeque<Pair<File, Int>>().apply { add(root to 0) }
        var seen = 0
        while (queue.isNotEmpty() && seen++ < 2000 && System.currentTimeMillis() < until) {
            val (d, depth) = queue.removeFirst()
            val list = d.listFiles() ?: continue
            var n = 0
            for (f in list) {
                if (f.name.startsWith(".")) continue
                if (f.extension.lowercase() in audio) n++
                else if (depth < 5 && f.name != "Android" && f.name != "LOST.DIR" && f.isDirectory) queue.add(f to depth + 1)
            }
            if (n > 0) found(d.absolutePath, n)
        }
    }

    private fun labelOf(path: String, vols: List<Vol>): String {
        val v = vols.filter { under(path, it.dir) }.maxByOrNull { it.dir.absolutePath.length } ?: return File(path).name
        val rel = path.removePrefix(v.dir.absolutePath).trim('/')
        return if (rel.isEmpty()) "${v.name}（最外層）" else "${v.name} › " + rel.replace("/", " › ")
    }

    // ================= 選資料夾 =================

    /** 選了一個資料夾：能直接寫就完成；不行就回傳要請使用者按「允許」的畫面 */
    suspend fun choose(path: String): Next = withContext(Dispatchers.IO) {
        val v = volOf(path) ?: return@withContext Next.Failed("找不到 USB，請確認有插好")
        if (canWrite(File(path))) { finish("direct", path, labelOf(path, volumes())); return@withContext Next.Done }
        // 之前已經允許過這支 USB
        app.contentResolver.persistedUriPermissions.filter { it.isWritePermission }.forEach { p ->
            if (useTree(p.uri, path) == null) return@withContext Next.Done
        }
        app.prefs.usbWant.set(path)
        val i = askIntent(v)
        if (i != null) { askedAt = System.currentTimeMillis(); return@withContext Next.Ask(i) }
        fallback(v)
    }

    private fun askIntent(v: Vol): Intent? {
        val list = ArrayList<Intent>()
        if (!useTreePicker && v.sv != null) runCatching {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT in 24..28) v.sv.createAccessIntent(null)?.let { list += it }
        }
        if (Build.VERSION.SDK_INT >= 29 && v.sv != null) runCatching { list += v.sv.createOpenDocumentTreeIntent() }
        if (Build.VERSION.SDK_INT >= 21) list += Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra("android.content.extra.SHOW_ADVANCED", true)
        return list.firstOrNull { app.packageManager.resolveActivity(it, 0) != null }
    }

    /** 授權畫面回來了；uri＝null 表示沒有按允許 */
    suspend fun onGranted(uri: Uri?): Next = withContext(Dispatchers.IO) {
        val want = app.prefs.usbWant.value
        val v = volOf(want) ?: return@withContext Next.Failed("找不到 USB，請確認有插好")
        if (uri == null) {
            if (useTreePicker) { useTreePicker = false; return@withContext Next.Failed("沒有允許，歌曲先留在車機裡") }
            useTreePicker = true
            // 一閃就回來＝車機根本沒有問，直接換另一種方式
            if (System.currentTimeMillis() - askedAt < 1200) {
                val i = askIntent(v) ?: return@withContext fallback(v)
                return@withContext Next.Ask(i)
            }
            return@withContext Next.Failed("沒有允許。再點一次資料夾，會換另一種授權畫面")
        }
        runCatching { app.contentResolver.takePersistableUriPermission(uri, RW) }
        val err = useTree(uri, want)
        if (err == null) { useTreePicker = false; Next.Done } else Next.Failed(err)
    }

    /** 用系統授權的位置；成功回傳 null，失敗回傳原因 */
    private fun useTree(tree: Uri, want: String): String? = runCatching {
        if (tree.authority != AUTH) return "請選 USB 上的資料夾"
        val root = DocumentsContract.getTreeDocumentId(tree)
        val id = root.substringBefore(':')
        if (id == "primary" || id == "home") return "這是車機內部，不是 USB，請重選"
        val v = volumes().firstOrNull { it.id == id || it.dir.name == id } ?: return "找不到這支 USB"
        val rootRel = root.substringAfter(':')
        val wantRel = want.removePrefix(v.dir.absolutePath).trim('/')
        // 允許的是整支 USB（或包含想要的資料夾）→ 用選好的資料夾；不然就用使用者在系統畫面選的那個
        val inside = under(want, v.dir) && (rootRel.isEmpty() || wantRel == rootRel || wantRel.startsWith("$rootRel/"))
        val rel = if (inside) wantRel else rootRel
        var doc = root
        for (seg in rel.removePrefix(rootRel).split('/').filter { it.isNotEmpty() }) {
            val next = child(doc, seg)
            if (!exists(tree, next)) DocumentsContract.createDocument(app.contentResolver, docUri(tree, doc), DocumentsContract.Document.MIME_TYPE_DIR, seg) ?: return "無法在 USB 建立資料夾"
            doc = next
        }
        val dir = File(v.dir, rel)
        // 搬過去卻讀不到，歌就不能播了：先確認讀得到
        if (dir.listFiles() == null) return "車機桌面讀不到這個資料夾，請選別的"
        val probe = File(app.cacheDir, "probe.txt").apply { writeText("車機桌面測試") }
        val made = treePut(tree, doc, probe, ".carhome-test-${System.currentTimeMillis()}.txt") ?: return "沒辦法寫入 USB（可能是唯讀）"
        runCatching { DocumentsContract.deleteDocument(app.contentResolver, docUri(tree, made)) }
        app.prefs.usbTree.set(tree.toString()); app.prefs.usbDoc.set(doc)
        finish("tree", dir.absolutePath, labelOf(dir.absolutePath, volumes()))
        null
    }.getOrElse { Log.w(TAG, "useTree", it); "沒辦法寫入 USB" }

    /** 最後一招：USB 上車機桌面自己的資料夾，不需要授權 */
    private fun fallback(v: Vol): Next {
        val d = app.getExternalFilesDirs(null).filterNotNull().firstOrNull { under(it.absolutePath, v.dir) }?.let { File(it, "Music") }
        if (d != null && canWrite(d)) { finish("direct", d.absolutePath, "${v.name} › 車機桌面專用資料夾"); return Next.Done }
        return Next.Failed("這台車機不允許寫入 USB，歌曲會留在車機裡，一樣可以播")
    }

    private fun finish(mode: String, path: String, label: String) {
        app.prefs.usbPath.set(path); app.prefs.usbLabel.set(label); app.prefs.usbMode.set(mode)
        Log.i(TAG, "usb target mode=$mode path=$path")
        publish(true)
    }

    private fun canWrite(dir: File): Boolean = runCatching {
        if (!dir.isDirectory && !dir.mkdirs()) return false
        val t = File(dir, ".carhome-test")
        t.writeText("ok"); (t.readText() == "ok").also { t.delete() }
    }.getOrDefault(false)

    // ================= 搬歌 =================

    private fun online(): Boolean = when (app.prefs.usbMode.value) {
        "direct" -> File(app.prefs.usbPath.value).isDirectory
        "tree" -> exists(Uri.parse(app.prefs.usbTree.value), app.prefs.usbDoc.value)
        else -> false
    }

    /** 把等著的歌都搬到 USB。回傳：搬好的（原路徑 → 新路徑） */
    suspend fun sweep(): Sweep = lock.withLock {
        withContext(Dispatchers.IO) {
            val todo = synchronized(waiting) {
                if (waiting.removeAll { !File(it).exists() }) saveWaiting()
                waiting.toList()
            }
            if (!on) return@withContext Sweep(emptyMap(), todo.size, false)
            val ready = runCatching { online() }.getOrDefault(false)
            if (!ready) { publish(false); return@withContext Sweep(emptyMap(), todo.size, false) }
            val moved = LinkedHashMap<String, String>()
            var error = ""
            for (p in todo) {
                if (!on) break
                val src = File(p)
                val (r, dest) = put(src)
                if (r == Put.OK) {
                    // 搬好了：車機裡的刪掉；同步紀錄會記成「這裡刪的」，不會通知手機刪，也不會再傳一次
                    if (!src.delete()) Log.w(TAG, "delete failed $p")
                    synchronized(waiting) { waiting -= p; saveWaiting() }
                    moved[p] = dest
                    Log.i(TAG, "moved $p -> $dest")
                    runCatching { MediaScannerConnection.scanFile(app, arrayOf(dest, p), null, null) }
                    publish(true)
                } else {
                    error = if (r == Put.FULL) "USB 空間不夠" else "寫入 USB 失敗，稍後會再試"
                    if (r == Put.FULL || !runCatching { online() }.getOrDefault(false)) break
                }
            }
            val still = runCatching { online() }.getOrDefault(false)
            publish(still, error)
            Sweep(moved, todo.size - moved.size, still)
        }
    }

    private fun put(src: File): Pair<Put, String> {
        val dir = File(app.prefs.usbPath.value)
        val name = src.name.map { if (it in "\\/:*?\"<>|" || it.code < 32) '_' else it }.joinToString("").trim().trimEnd('.')
        return try {
            // 同名的檔案：內容一樣就不用再放一次，不一樣就改名，絕不蓋掉原本的歌
            var target = File(dir, name)
            var i = 2
            while (target.exists()) {
                if (target.length() == src.length() && Crypto.sha256(target) == Crypto.sha256(src)) return Put.OK to target.absolutePath
                target = File(dir, "${name.substringBeforeLast('.')} (${i++}).${name.substringAfterLast('.')}")
            }
            if (dir.usableSpace in 1 until src.length() + 1_000_000) return Put.FULL to ""
            if (app.prefs.usbMode.value == "tree") {
                val doc = treePut(Uri.parse(app.prefs.usbTree.value), app.prefs.usbDoc.value, src, target.name) ?: return Put.FAIL to ""
                Put.OK to File(dir, doc.substringAfterLast('/').substringAfterLast(':')).absolutePath
            } else {
                val tmp = File(dir, target.name + PART)
                try {
                    val h = FileOutputStream(tmp).use { copy(src, it) }
                    if (hash(FileInputStream(tmp)) != h || !tmp.renameTo(target)) { tmp.delete(); return Put.FAIL to "" }
                } catch (e: Exception) { tmp.delete(); throw e }
                Put.OK to target.absolutePath
            }
        } catch (e: Exception) {
            Log.w(TAG, "put ${src.name}", e)
            (if (e.toString().contains("ENOSPC")) Put.FULL else Put.FAIL) to ""
        }
    }

    /** 透過系統授權寫一個檔案：先寫成 .part，核對內容一樣才改成正式檔名。回傳檔案編號 */
    private fun treePut(tree: Uri, dirDoc: String, src: File, name: String): String? {
        val cr = app.contentResolver
        val old = child(dirDoc, name + PART)
        if (exists(tree, old)) runCatching { DocumentsContract.deleteDocument(cr, docUri(tree, old)) }
        val part = DocumentsContract.createDocument(cr, docUri(tree, dirDoc), "application/octet-stream", name + PART) ?: return null
        try {
            val h = cr.openFileDescriptor(part, "w")!!.use { pfd -> FileOutputStream(pfd.fileDescriptor).use { copy(src, it) } }
            if (hash(cr.openInputStream(part)!!) == h) {
                // Android 9 改名成功後，系統會誤報「找不到舊檔案」：不看它回報什麼，直接看新檔名在不在
                val done = runCatching { DocumentsContract.renameDocument(cr, part, name) }.getOrNull()
                if (done != null) return DocumentsContract.getDocumentId(done)
                val renamed = child(dirDoc, name)
                if (exists(tree, renamed) && !exists(tree, old)) return renamed
            }
            runCatching { DocumentsContract.deleteDocument(cr, part) }
            return null
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(cr, part) }
            throw e
        }
    }

    private fun copy(src: File, out: FileOutputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        src.inputStream().use { ins ->
            val b = ByteArray(1 shl 16)
            while (true) { val n = ins.read(b); if (n < 0) break; out.write(b, 0, n); md.update(b, 0, n) }
        }
        out.flush()
        out.fd.sync()
        return hex(md)
    }

    private fun hash(ins: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        ins.use { val b = ByteArray(1 shl 16); while (true) { val n = it.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return hex(md)
    }

    private fun hex(md: MessageDigest) = md.digest().joinToString("") { "%02x".format(it) }
    private fun child(doc: String, name: String) = if (doc.endsWith(":")) doc + name else "$doc/$name"
    private fun docUri(tree: Uri, doc: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, doc)
    private fun exists(tree: Uri, doc: String): Boolean = runCatching {
        app.contentResolver.query(docUri(tree, doc), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

    companion object {
        private const val TAG = "CarHomeUSB"
        private const val AUTH = "com.android.externalstorage.documents"
        private const val PART = ".part"
        private const val RW = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        const val NEW_DIR = "飛鴿傳書音樂"
    }
}
