package com.archiekuo.carhome.pigeon

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import com.archiekuo.carhome.CarApp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 收到的檔案種類 */
enum class Kind { SONG, APK, PHOTO, VIDEO, OTHER }

data class Received(val path: String, val name: String, val kind: Kind, val from: String, val time: Long, val apkLabel: String = "", val usb: Boolean = false)

/** 收到新版本安裝檔：等使用者決定裝不裝 */
data class PendingApk(val file: File, val label: String, val version: String, val from: String, val sizeText: String)

/**
 * 車機桌面裡的飛鴿傳書：跟手機、電腦用同一套方法同步「同步區」。
 * 收到歌曲 → 自動加入內部音樂；收到安裝檔 → 問要不要安裝；照片、影片 → 列在清單。
 * 作者：ArchieKUO
 */
class PigeonHub(private val app: CarApp) {
    private val _received = MutableStateFlow<List<Received>>(emptyList())
    val received: StateFlow<List<Received>> = _received.asStateFlow()
    private val _pending = MutableStateFlow<PendingApk?>(null)
    val pending: StateFlow<PendingApk?> = _pending.asStateFlow()
    private val file get() = File(app.filesDir, "pigeon-received.json")

    // 一次收到好幾首歌：合併成一句提示
    private var songBatch = 0
    private var songJob: Job? = null

    /** 收到的歌曲搬到 USB */
    val usb = UsbMover(app)

    fun init() {
        Engine.init(app)
        load()
        usb.init()
        // USB 插回來時，把等著的歌搬過去
        app.scope.launch {
            while (true) {
                if (app.prefs.usbMode.value.isNotBlank() && songJob?.isActive != true) {
                    val r = usb.sweep()
                    if (r.moved.isNotEmpty()) { onMoved(r.moved); app.say("${r.moved.size} 首歌已搬到 USB") }
                }
                delay(12_000)
            }
        }
        Engine.onReceived = { f, from -> app.scope.launch { onFile(f, from) } }
        if (app.prefs.pigeonOn.value && Engine.storageOk(app)) Engine.start()
    }

    /** 權限剛拿到時（第一次開機）再試一次 */
    fun maybeStart() { if (app.prefs.pigeonOn.value && Engine.storageOk(app) && !Engine.isOn) Engine.start() }

    fun setOn(on: Boolean) {
        app.prefs.pigeonOn.set(on)
        if (on) { if (Engine.storageOk(app)) Engine.start() else app.say("請先允許車機桌面存取檔案") } else Engine.stop()
    }

    private fun onMoved(m: Map<String, String>) {
        _received.value = _received.value.map { r -> m[r.path]?.let { r.copy(path = it, usb = true) } ?: r }.distinctBy { it.path }
        save()
        app.local.rescan()
    }

    /** 資料夾選好了：之前收到、還留在車機裡的歌也一起搬 */
    fun usbReady() {
        usb.addWaiting(_received.value.filter { it.kind == Kind.SONG && !it.usb && File(it.path).exists() }.map { it.path })
        app.scope.launch {
            val r = usb.sweep()
            if (r.moved.isNotEmpty()) onMoved(r.moved)
            app.say("可以寫入 USB，以後收到的歌都會放過去" + (if (r.moved.isNotEmpty()) "（已搬 ${r.moved.size} 首）" else ""))
        }
    }

    private fun kindOf(f: File): Kind = when (f.extension.lowercase()) {
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma" -> Kind.SONG
        "apk" -> Kind.APK
        "jpg", "jpeg", "png", "webp", "heic", "gif", "bmp" -> Kind.PHOTO
        "mp4", "mkv", "mov", "avi", "3gp", "webm" -> Kind.VIDEO
        else -> Kind.OTHER
    }

    private fun onFile(f: File, from: String) {
        val k = kindOf(f)
        var label = ""
        if (k == Kind.APK) {
            val info = runCatching { app.packageManager.getPackageArchiveInfo(f.absolutePath, 0) }.getOrNull()
            info?.applicationInfo?.let { ai -> ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath; label = ai.loadLabel(app.packageManager).toString() }
            val ver = info?.versionName ?: ""
            if (label.isBlank()) label = f.nameWithoutExtension
            _pending.value = PendingApk(f, label, ver, from, SyncFiles.fmtSize(f.length()))
            label = if (ver.isNotBlank()) "$label v$ver" else label
        }
        _received.value = (listOf(Received(f.absolutePath, f.name, k, from, System.currentTimeMillis(), label)) + _received.value)
            .distinctBy { it.path }.take(40)
        save()
        when (k) {
            Kind.SONG -> {
                usb.addWaiting(listOf(f.absolutePath))
                songBatch++
                songJob?.cancel()
                songJob = app.scope.launch {
                    delay(2500)
                    val n = songBatch; songBatch = 0
                    val r = usb.sweep()
                    if (r.moved.isNotEmpty()) onMoved(r.moved) else app.local.rescan()
                    app.say(
                        "飛鴿傳書：收到 $n 首歌，" + when {
                            app.prefs.usbMode.value.isBlank() -> "已加入內部音樂"
                            r.waiting == 0 -> "已搬到 USB"
                            !r.online -> "USB 沒插好，先放車機，插回來再搬"
                            else -> usb.status.value.error.ifBlank { "先放在車機裡" }
                        },
                    )
                }
            }
            Kind.PHOTO -> app.say("飛鴿傳書：收到照片 ${f.name}")
            Kind.VIDEO -> app.say("飛鴿傳書：收到影片 ${f.name}")
            Kind.OTHER -> app.say("飛鴿傳書：收到 ${f.name}")
            Kind.APK -> {}
        }
    }

    fun dismissApk() { _pending.value = null }

    /** 安裝收到的 App（車機會先跳出系統確認畫面） */
    fun install(f: File) {
        _pending.value = null
        val ok = runCatching {
            val uri = FileProvider.getUriForFile(app, app.packageName + ".files", f)
            app.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
        if (!ok) app.say("無法安裝：找不到檔案")
    }

    /** 用其他 App 打開（照片、影片） */
    fun open(r: Received) {
        val f = File(r.path)
        if (r.kind == Kind.APK) { install(f); return }
        if (r.kind == Kind.SONG) { app.local.rescan(); app.say("已在內部音樂裡"); return }
        val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        val ok = runCatching {
            val uri = FileProvider.getUriForFile(app, app.packageName + ".files", f)
            app.startActivity(
                Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "用哪個 App 打開")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
        if (!ok) app.say("找不到可以打開的 App")
    }

    /** 配對用的 QR Code（手機上的飛鴿傳書掃這個） */
    fun qr(size: Int = 520): Bitmap? = runCatching {
        val m = QRCodeWriter().encode(Engine.pairCode(), BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8"))
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)
        bmp
    }.getOrNull()

    private fun save() {
        runCatching {
            val a = JSONArray()
            _received.value.forEach { a.put(JSONObject().put("p", it.path).put("n", it.name).put("k", it.kind.name).put("f", it.from).put("t", it.time).put("l", it.apkLabel).put("u", it.usb)) }
            file.writeText(a.toString())
        }
    }

    private fun load() {
        runCatching {
            val a = JSONArray(file.readText())
            _received.value = (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Received(o.getString("p"), o.getString("n"), Kind.valueOf(o.getString("k")), o.optString("f"), o.getLong("t"), o.optString("l"), o.optBoolean("u"))
            }.filter { it.usb || File(it.path).exists() }
        }
    }
}
