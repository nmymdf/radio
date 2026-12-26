package app.xiaobao

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 發動車子、車機桌面打開、或剛更新完：把圓球叫出來（不會開始聽） */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (!Prefs(c).quit) CarService.send(c, CarService.SHOW) }
}
