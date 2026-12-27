package com.archiekuo.carhome.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.util.Log

/**
 * 清記憶體：只請系統關掉自己安裝、在背景沒在用的 App。
 * 原廠系統、桌面、小寶、導航、神盾、收音機、藍牙電話、輸入法都不動；正在播放或正在顯示的，系統本來就不會關。
 */
object Cleaner {
    private fun mem(c: Context) = ActivityManager.MemoryInfo().also { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }

    /** 大約兩秒，要在背景執行緒叫用 */
    fun run(c: Context, mine: Set<String>): String {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager; val pm = c.packageManager
        val before = mem(c).availMem
        val keep = HashSet(mine); keep += listOf(c.packageName, "com.archiekuo.xiaobao", "com.archiekuo.radio")
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).forEach { keep += it.activityInfo.packageName }
        listOf(Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "enabled_notification_listeners").forEach { k ->
            (runCatching { Settings.Secure.getString(c.contentResolver, k) }.getOrNull() ?: "").split(":").forEach { keep += it.substringBefore("/") } }
        val words = listOf("神盾", "導航", "导航", "高德", "地圖", "地图", "藍牙", "蓝牙", "電話", "电话", "收音", "CarPlay", "carbit", "投屏")
        var n = 0
        for (a in pm.getInstalledApplications(0)) {
            if (a.flags and ApplicationInfo.FLAG_SYSTEM != 0 && a.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0) continue
            if (a.packageName in keep || a.packageName.startsWith("com.autonavi") || a.packageName.startsWith("com.google.android.gms")) continue
            val label = a.loadLabel(pm).toString()
            if (words.any { label.contains(it, true) }) continue
            runCatching { am.killBackgroundProcesses(a.packageName); n++ }
        }
        Thread.sleep(1500)
        val m = mem(c); val mb = (m.availMem - before) / 1048576; val used = ((m.totalMem - m.availMem) * 100 / m.totalMem).toInt()
        Log.i("CarHomeClean", "檢查了 $n 個，多出 $mb MB，用了 $used%")
        return if (mb >= 15) "清好了，多出 $mb MB（現在用了 $used%）" else "記憶體很夠，沒有需要清的（現在用了 $used%）"
    }
}
