package app.xiaobao

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/** 跟車機桌面說話：把指令交給它做。 */
object Desk {
    private val uri = Uri.parse("content://com.archiekuo.carhome.cmd")

    /** 車機桌面的版本；沒裝、太舊或簽章不同是空白 */
    fun version(c: Context): String = try { c.contentResolver.call(uri, "hello", null, null)?.getString("text") ?: "" } catch (e: Throwable) { "" }

    fun run(c: Context, cmd: String, a: JSONObject = JSONObject()): String {
        val b = try { c.contentResolver.call(uri, cmd, a.toString(), null) }
            catch (e: SecurityException) { throw IllegalStateException("車機桌面不接受，請重新安裝車機桌面") }
            catch (e: IllegalArgumentException) { throw IllegalStateException("連不到車機桌面，請先安裝車機桌面 2.2 以上") }
            ?: throw IllegalStateException("車機桌面沒有回應")
        val t = b.getString("text") ?: ""
        if (!b.getBoolean("ok")) throw IllegalStateException(t.ifBlank { "沒有成功" })
        return t
    }
    fun run(c: Context, cmd: String, vararg p: Pair<String, Any>) = run(c, cmd, JSONObject().also { o -> p.forEach { o.put(it.first, it.second) } })
}
