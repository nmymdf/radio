package app.xiaobao

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** YouTube 廣告出現「略過」時幫他按。只看 YouTube 的畫面，別的 App 都不看；不能略過的廣告不處理。 */
class SkipAd : AccessibilityService() {
    companion object {
        private val WORDS = setOf("略過", "略過廣告", "跳過", "跳過廣告", "跳过", "跳过广告", "skip", "skip ad", "skip ads")
        private val IDS = listOf("skip_ad_button", "modern_skip_ad_text", "skip_ad_button_container", "skip_ad_button_text")
        /** 系統的協助工具裡有沒有打開 */
        fun allowed(c: Context) = (Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(":").any { ComponentName.unflattenFromString(it) == ComponentName(c, SkipAd::class.java) }
    }
    private val h = Handler(Looper.getMainLooper())
    private var last = 0L; private var waiting = false
    private lateinit var prefs: Prefs

    override fun onServiceConnected() { prefs = Prefs(this); Core.log("自動略過廣告：可以用了") }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        // 影片播放時畫面一直在變，最多半秒看一次，才不會拖慢車機
        if (waiting || !::prefs.isInitialized || !prefs.skipAds) return
        waiting = true; h.postDelayed({ waiting = false; look() }, 500)
    }

    private fun look() {
        if (SystemClock.elapsedRealtime() - last < 1500) return
        val root = try { rootInActiveWindow } catch (e: Throwable) { null } ?: return
        val p = root.packageName?.toString() ?: return
        if (!p.contains("youtube")) return
        val n = IDS.firstNotNullOfOrNull { id -> root.findAccessibilityNodeInfosByViewId("$p:id/$id")?.firstOrNull { it.isVisibleToUser } }
            ?: listOf("略過", "跳過", "跳过", "Skip").firstNotNullOfOrNull { w -> root.findAccessibilityNodeInfosByText(w)?.firstOrNull { it.isVisibleToUser && word(it) } } ?: return
        var x: AccessibilityNodeInfo? = n; var up = 0
        while (x != null && !x.isClickable && up++ < 4) x = x.parent
        if (x?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { last = SystemClock.elapsedRealtime(); Core.log("幫他略過廣告") }
    }
    private fun word(n: AccessibilityNodeInfo) = listOf(n.text, n.contentDescription).any { it != null && it.toString().trim().lowercase() in WORDS }
}
