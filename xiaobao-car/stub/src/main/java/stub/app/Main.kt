package stub.app

import android.app.*
import android.content.*
import android.os.*
import android.util.Log
import android.widget.TextView

fun show(i: Intent) = (i.action ?: "") + " " + (i.extras?.let { b -> b.keySet().sorted().joinToString(" ") { "$it=${b.get(it)}" } } ?: "")

class Main : Activity() {
    private fun got(i: Intent) {
        val label = applicationInfo.loadLabel(packageManager)
        Log.i("STUB", "$label 打開 ${show(i)}")
        setContentView(TextView(this).apply { text = "$label（替身）\n${show(i)}"; textSize = 40f; setPadding(60, 60, 60, 60) })
        if (packageName.contains("youtube")) { if (i.hasExtra("deaf")) Tube.deaf = i.getStringExtra("deaf") == "1"
            if (i.action == Intent.ACTION_VIEW) Tube.play(applicationContext, i.dataString ?: "")
            if (i.hasExtra("ad")) setContentView(android.widget.LinearLayout(this).apply { orientation = 1; addView(TextView(context).apply { text = "廣告 略過前情提要 可在 5 秒後略過"; textSize = 40f; setOnClickListener { Log.i("STUB", "按錯了") } })
                postDelayed({ addView(android.widget.Button(context).apply { text = i.getStringExtra("ad"); textSize = 40f; setOnClickListener { Log.i("STUB", "廣告被略過了") } }) }, 5000) }) }
        if (packageName.contains("shield")) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("s", "s", NotificationManager.IMPORTANCE_LOW))
            val exit = PendingIntent.getBroadcast(this, 1, Intent(this, Ear::class.java).setAction("stub.EXIT"), PendingIntent.FLAG_IMMUTABLE)
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "s") else Notification.Builder(this)
            nm.notify(1, b.setSmallIcon(android.R.drawable.sym_def_app_icon).setContentTitle("神盾執行中").setOngoing(true).addAction(Notification.Action.Builder(null, "結束", exit).build()).build())
        }
    }
    override fun onCreate(b: Bundle?) { super.onCreate(b); got(intent) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); got(i) }
}

class Ear : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Log.i("STUB", "${c.applicationInfo.loadLabel(c.packageManager)} 收到 ${show(i)}")
        if (i.action == "stub.EXIT") (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll()
    }
}

/** 替身 YouTube：跟真的一樣會要聲音、被別人借走聲音時暫停、還回來就接著播，也聽媒體按鍵 */
object Tube {
    private var tr: android.media.AudioTrack? = null
    private var se: android.media.session.MediaSession? = null
    private var again = false
    @Volatile var deaf = false
    private var ear: android.media.AudioManager.OnAudioFocusChangeListener? = null
    private fun state(c: Context, on: Boolean) {
        if (on) tr?.play() else tr?.pause()
        se?.setPlaybackState(android.media.session.PlaybackState.Builder().setActions(android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE)
            .setState(if (on) 3 else 2, 0, 1f).build())
        Log.i("STUB", if (on) "YouTube 播放中" else "YouTube 暫停了")
    }
    fun play(c: Context, url: String) {
        Log.i("STUB", "YouTube 影片 $url")
        val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val f = ear ?: android.media.AudioManager.OnAudioFocusChangeListener { g ->
            if (!deaf) when (g) { 1 -> if (again) { again = false; state(c, true) }
                -1 -> { again = false; state(c, false) }
                else -> if (se?.controller?.playbackState?.state == 3) { again = true; state(c, false) } } }.also { ear = it }
        if (tr == null) {
            val n = 44100; val b = ShortArray(n) { (Math.sin(it * 440 * 2 * Math.PI / n) * 6000).toInt().toShort() }
            tr = android.media.AudioTrack(3, n, 4, 2, n * 2, 0).apply { write(b, 0, n); setLoopPoints(0, n, -1) }
            se = android.media.session.MediaSession(c, "tube").apply { setFlags(3); isActive = true
                setCallback(object : android.media.session.MediaSession.Callback() { override fun onPlay() { am.requestAudioFocus(f, 3, 1); state(c, true) }; override fun onPause() { again = again && false; state(c, false) } }) }
        }
        am.requestAudioFocus(f, 3, 1); again = false; state(c, true)
    }
}
