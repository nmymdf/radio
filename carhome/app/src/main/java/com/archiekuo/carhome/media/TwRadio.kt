package com.archiekuo.carhome.media

import android.os.Handler
import android.os.Looper
import android.os.Message
import java.lang.reflect.Method

/**
 * TopWay 車機（com.tw.*）的原廠收音機在另一顆晶片裡，聲音要用原廠指令交還，不然音樂在播也聽不到。
 * 指令：40465、192、129＝離開收音機（和在原廠收音機按返回一樣）；769、192、0＝收音機關掉。
 * 每次用完就放掉，不佔著原廠的通道。
 */
object TwRadio {
    class Result(val found: Boolean, val sent: Boolean, val radioOn: Boolean?, val source: Int?, val text: String)

    // 直接找會被 Android 9 擋住，所以請系統自己的類別幫忙找
    private val byName = Class::class.java.getMethod("forName", String::class.java)
    private val getMethod = Class::class.java.getMethod("getMethod", String::class.java, arrayOf<Class<*>>()::class.java)
    private val getCtor = Class::class.java.getMethod("getConstructor", arrayOf<Class<*>>()::class.java)
    private fun Class<*>.m(name: String, vararg p: Class<*>) = getMethod.invoke(this, name, p) as Method

    /** 要在背景執行緒叫用。force：不管現在是不是收音機都送；hard：連收音機的電源也關 */
    @Synchronized
    fun leave(force: Boolean, hard: Boolean): Result {
        val k = try { Class.forName("android.tw.john.TWUtil") } catch (e: Throwable) {
            try { byName.invoke(null, "android.tw.john.TWUtil") as Class<*> } catch (e: Throwable) { return Result(false, false, null, null, "沒有原廠指令") } }
        var o: Any? = null
        val heard = java.util.concurrent.ConcurrentHashMap<Int, String>(); var on: Boolean? = null; var src: Int? = null
        try {
            val int = Int::class.javaPrimitiveType!!
            o = (getCtor.invoke(k, arrayOf<Class<*>>(int)) as java.lang.reflect.Constructor<*>).newInstance(1)
            val r = k.m("open", ShortArray::class.java).invoke(o, shortArrayOf(513, 769, 40448.toShort(), 40465.toShort())) as? Int ?: 0
            if (r != 0) return Result(true, false, null, null, "原廠通道打不開（$r）")
            k.m("start").invoke(o)
            val h = object : Handler(Looper.getMainLooper()) {
                override fun handleMessage(m: Message) {
                    val w = m.what and 0xffff; heard[w] = "${m.arg1},${m.arg2}"
                    if (w == 769) on = m.arg1 == 1 else if (w == 40448) src = m.arg1
                }
            }
            k.m("addHandler", String::class.java, Handler::class.java).invoke(o, "carhome", h)
            val w2 = k.m("write", int, int); val w3 = k.m("write", int, int, int)
            w2.invoke(o, 769, 255); Thread.sleep(60); w2.invoke(o, 40448, 255); Thread.sleep(60); w2.invoke(o, 513, 255); Thread.sleep(400)
            val was = on; val from = src
            val go = force || was == true || from == 1
            if (go) {
                w3.invoke(o, 40465, 192, 129); Thread.sleep(150)
                if (hard) { w3.invoke(o, 769, 192, 0); Thread.sleep(150) }
                w2.invoke(o, 769, 255); Thread.sleep(60); w2.invoke(o, 40448, 255); Thread.sleep(300)
            }
            return Result(true, go, on, src, "收音機 ${t(was)}→${t(on)}，來源 ${from ?: "?"}→${src ?: "?"}　[${heard.entries.joinToString(" ") { "${it.key}:${it.value}" }}]")
        } catch (e: Throwable) {
            val c = e.cause ?: e; return Result(true, false, on, src, "原廠指令不能用：${c.javaClass.simpleName} ${c.message ?: ""}")
        } finally {
            if (o != null) { try { k.m("removeHandler", String::class.java).invoke(o, "carhome") } catch (e: Throwable) {}
                try { k.m("stop").invoke(o) } catch (e: Throwable) {}; try { k.m("close").invoke(o) } catch (e: Throwable) {} }
        }
    }
    private fun t(b: Boolean?) = when (b) { true -> "開"; false -> "關"; null -> "?" }
}
