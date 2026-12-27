package com.archiekuo.carhome.media

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import com.archiekuo.carhome.CarApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** 管聲音跟著誰走：要播音樂時，先請原廠 FM 把聲音還回來；真的沒聲音時，一鍵救回來。 */
class CarSound(private val app: CarApp) {
    private val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    /** FM 開過，還沒請它離開 */
    @Volatile var fmOpened = false; private set
    /** 最近發生的事，救聲音的畫面會列出來 */
    val events = MutableStateFlow<List<String>>(emptyList())
    data class Step(val title: String, val text: String, val good: Boolean?)
    val steps = MutableStateFlow<List<Step>>(emptyList())
    val busy = MutableStateFlow(false)

    fun note(s: String) {
        Log.i("CarHomeSound", s)
        events.value = (listOf(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + "　" + s) + events.value).take(12)
    }

    fun start() {
        app.apps.onLaunch = { pkg -> if (pkg == app.fmPackage()) { fmOpened = true; note("打開 FM") } }
        // 不管是用按的還是用說的，只要開始播，就確認聲音有還回來
        app.scope.launch { app.local.state.map { it.playing }.distinctUntilChanged().collect { if (it) { note("內部音樂開始播"); leaveFm("內部音樂") } } }
        app.scope.launch { app.radio.state.map { it.playing }.distinctUntilChanged().collect { if (it) { note("網路收音機開始播"); leaveFm("網路收音機") } } }
    }

    /** 請 FM 離開；不是在 FM 的時候什麼都不做 */
    fun leaveFm(who: String) {
        val was = fmOpened; fmOpened = false
        app.scope.launch {
            val r = withContext(Dispatchers.IO) { TwRadio.leave(force = was, hard = false) }
            if (r.sent) note("請 FM 離開，換$who：${r.text}")
            else if (was) { note("請 FM 離開，換$who（${r.text}，改請小寶送）"); askXiaobao() }
            if (was) killFm()
        }
    }

    private fun askXiaobao() = runCatching { app.sendBroadcast(Intent("com.archiekuo.xiaobao.FM_OFF").setClassName("com.archiekuo.xiaobao", "app.xiaobao.WakeReceiver")) }
    private fun killFm() { val p = app.fmPackage() ?: return; runCatching { (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).killBackgroundProcesses(p) } }

    fun run() { app.scope.launch { rescue() } }

    /** 一鍵救聲音：把會搶走聲音的都請走，再播一聲測試音 */
    @Suppress("DEPRECATION")
    suspend fun rescue(): String {
        if (busy.value) return "正在處理"
        busy.value = true; steps.value = emptyList()
        fun add(t: String, x: String, g: Boolean?) { steps.value = steps.value + Step(t, x, g); note("救聲音　$t：$x") }
        try {
            app.local.pause(); app.radio.pause()
            val r = withContext(Dispatchers.IO) { TwRadio.leave(force = true, hard = true) }
            if (!r.sent) askXiaobao(); killFm(); fmOpened = false
            add("原廠收音機", if (r.sent) "已請它關掉。${r.text}" else "${r.text}，已改請小寶處理", if (r.sent) true else null)
            runCatching { app.sendBroadcast(Intent("com.archiekuo.xiaobao.HUSH").setClassName("com.archiekuo.xiaobao", "app.xiaobao.WakeReceiver")) }
            val mode = am.mode
            if (mode != AudioManager.MODE_NORMAL) runCatching { am.mode = AudioManager.MODE_NORMAL }
            if (am.isBluetoothScoOn) runCatching { am.stopBluetoothSco(); am.isBluetoothScoOn = false }
            add("通話模式", if (mode == AudioManager.MODE_NORMAL) "正常" else "原本卡在通話（$mode），已恢復", true)
            if (Build.VERSION.SDK_INT >= 23) runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); val v = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (v < max * 0.3) runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * 0.4).toInt().coerceAtLeast(1), 0) }
            val now = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            add("音量", if (now == v) "$v / $max" else "原本 $v，調到 $now / $max", now > 0)
            delay(700)
            val ok = withContext(Dispatchers.IO) { bell() }
            add("測試音", if (ok) "已經播了「叮咚、叮咚」" else "播不出來", ok)
            return "處理好了"
        } finally { busy.value = false }
    }

    /** 叮咚兩次，大約兩秒 */
    @Suppress("DEPRECATION")
    private fun bell(): Boolean {
        val f = AudioManager.OnAudioFocusChangeListener { }
        am.requestAudioFocus(f, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        return try {
            val rate = 44100; val each = rate / 2; val x = ShortArray(each * 4)
            for (i in x.indices) { val n = i / each; val t = (i % each) / rate.toDouble(); x[i] = (sin(2 * PI * (if (n % 2 == 0) 880.0 else 659.3) * t) * exp(-t * 5) * 16000).toInt().toShort() }
            val t = AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, x.size * 2, AudioTrack.MODE_STATIC)
            t.write(x, 0, x.size); t.play(); Thread.sleep(2200); val good = t.playbackHeadPosition > 0; t.release(); good
        } catch (e: Throwable) { Log.i("CarHomeSound", "測試音：$e"); false } finally { am.abandonAudioFocus(f) }
    }

    /** 原廠的音樂 App：從它播一首，也能把聲音切回來 */
    fun factoryMusic(): Boolean {
        val all = app.apps.apps.value
        val a = all.firstOrNull { it.pkg == "com.tw.music" } ?: all.firstOrNull { it.system && listOf("音樂", "音乐", "Music").any { w -> it.label.contains(w, true) } }
        return a != null && app.apps.launch(a.pkg)
    }
}
