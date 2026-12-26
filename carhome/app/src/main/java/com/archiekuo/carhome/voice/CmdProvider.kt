package com.archiekuo.carhome.voice

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import com.archiekuo.carhome.CarApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * 讓「小寶車機版」下指令的入口。
 * 只接受同一把簽章的 App（也就是 ArchieKUO 自己的），別的 App 呼叫一律拒絕。
 */
class CmdProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return answer(false, "車機桌面還沒準備好")
        val uid = Binder.getCallingUid()
        if (uid != Process.myUid() && ctx.packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw SecurityException("只有小寶可以下指令")
        val id = Binder.clearCallingIdentity()
        try {
            val args = runCatching { JSONObject(arg ?: "{}") }.getOrElse { JSONObject() }
            android.util.Log.i("CarHomeCmd", "$method $args")
            val app = ctx.applicationContext as CarApp
            val r = runCatching {
                runBlocking(Dispatchers.Main) { withTimeoutOrNull(20_000) { Commander(app).run(method, args) } }
                    ?: Reply(false, "車機桌面太久沒有回應")
            }.getOrElse { android.util.Log.w("CarHomeCmd", method, it); Reply(false, it.message ?: "失敗") }
            android.util.Log.i("CarHomeCmd", "→ ${r.ok} ${r.text}")
            return answer(r.ok, r.text)
        } finally { Binder.restoreCallingIdentity(id) }
    }

    private fun answer(ok: Boolean, text: String) = Bundle().apply { putBoolean("ok", ok); putString("text", text) }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
