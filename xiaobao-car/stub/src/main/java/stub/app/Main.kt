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
