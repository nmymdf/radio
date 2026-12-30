package app.xiaobao

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 發動車子、車機桌面打開、或剛更新完：把圓球叫出來（不會開始聽） */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (BuildConfig.HOOKS) i.getStringExtra("wav")?.let { CarService.testWav = it; return }     // 只給模擬車機測試用：假裝有人說話
        // 車機桌面要用語音輸入了：先把麥克風讓出來
        if (i.action == "com.archiekuo.xiaobao.HUSH") { if (CarService.up) CarService.send(c, CarService.HUSH); return }
        // 車機桌面請我幫忙把聲音從原廠 FM 拿回來
        if (i.action == "com.archiekuo.xiaobao.FM_OFF") { val p = goAsync(); Thread { try { Core.log("請 FM 離開：" + TwRadio.leave(true, false).text) } finally { p.finish() } }.start(); return }
        Tube.on = false          // 回到車機桌面了，之後說「下一首」是指車機的音樂
        if (!Prefs(c).quit) CarService.send(c, CarService.SHOW)
    }
}
