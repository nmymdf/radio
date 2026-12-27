package app.xiaobao

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings

/**
 * 清記憶體：只關自己安裝的、在背景沒在用的 App。
 * 原廠系統、桌面、導航、神盾、收音機、藍牙電話、輸入法都不動；正在播放或正在顯示的，系統本來就不會讓它被關。
 */
object Cleaner {
    private fun mem(c: Context) = ActivityManager.MemoryInfo().also { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }

    fun run(c: Context): String {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager; val pm = c.packageManager
        val before = mem(c).availMem
        val keep = hashSetOf(c.packageName, "com.archiekuo.carhome", "com.archiekuo.radio")
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).forEach { keep += it.activityInfo.packageName }
        listOf(Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "enabled_notification_listeners").forEach { k ->
            (Settings.Secure.getString(c.contentResolver, k) ?: "").split(":").forEach { keep += it.substringBefore("/") } }
        val words = listOf("神盾", "導航", "导航", "高德", "地圖", "地图", "藍牙", "蓝牙", "電話", "电话", "收音", "CarPlay", "carbit", "投屏")
        val gone = ArrayList<String>()
        for (a in pm.getInstalledApplications(0)) {
            if (a.flags and ApplicationInfo.FLAG_SYSTEM != 0 && a.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0) continue
            if (a.packageName in keep || a.packageName.startsWith("com.autonavi") || a.packageName.startsWith("com.google.android.gms") || (Tube.on && a.packageName.contains("youtube"))) continue
            val label = a.loadLabel(pm).toString()
            if (words.any { label.contains(it, true) }) continue
            try { am.killBackgroundProcesses(a.packageName); gone += label } catch (e: Throwable) {}
        }
        Thread.sleep(1500)
        val m = mem(c); val mb = (m.availMem - before) / 1048576; val used = ((m.totalMem - m.availMem) * 100 / m.totalMem).toInt()
        Core.log("清記憶體：檢查了 ${gone.size} 個（${gone.take(12).joinToString("、")}），多出 $mb MB")
        return (if (mb >= 15) "多出 $mb MB，現在用了 $used%" else "背景沒有什麼好清的，現在用了 $used%") + "（他如果問為什麼開過的視窗還在：那只是最近開過的紀錄，不佔什麼記憶體，要在那個畫面自己按全部清除）"
    }
}
