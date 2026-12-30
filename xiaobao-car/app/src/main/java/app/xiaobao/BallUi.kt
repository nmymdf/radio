package app.xiaobao

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/** 極光圓球和底下的橫條。平常只有一顆不動的圓球；說話時才有動畫。作者：ArchieKUO */
@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
class BallUi(private val c: Context, private val player: Player) {
    companion object {
        val CYAN = Color.rgb(0x22, 0xE6, 0xE0); val VIOLET = Color.rgb(0x7A, 0x5C, 0xFF); val PINK = Color.rgb(0xFF, 0x4F, 0xB4); val INK = Color.rgb(0x12, 0x0B, 0x33)
        fun allowed(c: Context) = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c)
        fun paint(size: Float, bold: Boolean = true) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = Color.WHITE; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
        /** 一顆球：光環（可轉）、深色圓心、白字 */
        fun ball(cv: Canvas, x: Float, y: Float, r: Float, turn: Float, gray: Boolean = false, name: String = "小寶") {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(x - r, y - r, x + r, y + r, if (gray) intArrayOf(0xFF9AA0B5.toInt(), 0xFF6B7088.toInt(), 0xFF9AA0B5.toInt()) else intArrayOf(CYAN, VIOLET, PINK), null, Shader.TileMode.CLAMP)
            cv.save(); cv.rotate(turn, x, y); cv.drawCircle(x, y, r, p); cv.restore()
            p.shader = null; p.color = INK; cv.drawCircle(x, y, r * 0.8f, p)
            val t = paint(r * (if (name.length > 2) 0.5f else 0.56f)); t.textAlign = Paint.Align.CENTER
            cv.drawText(name, x, y - (t.ascent() + t.descent()) / 2, t)
        }
    }

    private val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = Prefs(c)
    private var ball: Ball? = null
    private var bar: Bar? = null
    private var w = 0; private var h = 0; private var s = 1f

    @Suppress("DEPRECATION")
    private fun measure() { val pt = Point(); wm.defaultDisplay.getSize(pt); w = maxOf(pt.x, pt.y); h = minOf(pt.x, pt.y); if (pt.y > pt.x) { w = pt.x; h = pt.y }; s = minOf(w / 1280f, h / 720f).coerceAtLeast(0.3f) }
    @Suppress("DEPRECATION")
    private fun params(ww: Int, hh: Int) = WindowManager.LayoutParams(ww, hh,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT }

    fun show() = Core.main.post {
        Core.onChange = { refresh() }
        if (ball == null) {
            if (!allowed(c)) { Core.log("還不能浮在別的畫面上，要先允許"); return@post }
            measure()
            val b = Ball(); val d = (132 * s).toInt(); val p = params(d, d); b.place(p)
            try { wm.addView(b, p); ball = b; Core.log("圓球出來了（${w}x$h）") } catch (e: Throwable) { Core.log("圓球放不上去：${e.message}") }
        }
        refresh()
    }
    fun hide() = Core.main.post { Core.onChange = null; listOfNotNull(ball, bar).forEach { try { wm.removeView(it) } catch (e: Throwable) {} }; ball = null; bar = null }

    private fun refresh() {
        val b = ball ?: return
        val on = Core.st != St.IDLE || Core.note.isNotBlank() || Core.cards.isNotEmpty()
        b.visibility = if (on || Core.page) View.GONE else View.VISIBLE
        if (!on) { bar?.let { try { wm.removeView(it) } catch (e: Throwable) {} }; bar = null; return }
        val hh = ((if (Core.cards.isNotEmpty()) 140 + 16 + 214 else 140) * s).toInt()
        val now = bar
        if (now == null) {
            measure(); val v = Bar(); val p = params(w - (48 * s).toInt(), hh); p.x = (24 * s).toInt(); p.y = h - hh - (14 * s).toInt()
            try { wm.addView(v, p); bar = v } catch (e: Throwable) { Core.log("橫條放不上去：${e.message}") }
        } else {
            val p = now.layoutParams as WindowManager.LayoutParams
            if (p.height != hh) { p.height = hh; p.y = h - hh - (14 * s).toInt(); try { wm.updateViewLayout(now, p) } catch (e: Throwable) {} }
            now.invalidate()
        }
    }

    // ---- 待機的圓球：按一下說話、長按設定、拖著走 ----
    inner class Ball : View(c) {
        private var dx = 0f; private var dy = 0f; private var ox = 0; private var oy = 0; private var moved = false; private var held = false
        private val hold = Runnable { if (!moved) { held = true; c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        fun place(p: WindowManager.LayoutParams) { p.x = if (prefs.ballRight) w - p.width - (6 * s).toInt() else (6 * s).toInt(); p.y = ((h - p.height) * prefs.ballY).toInt().coerceIn(0, h - p.height) }
        init { alpha = 0.8f; contentDescription = "小寶，按一下說話" }
        override fun onDraw(cv: Canvas) { ball(cv, width / 2f, height / 2f, width / 2f - 2 * s, 0f) }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val p = layoutParams as WindowManager.LayoutParams
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; ox = p.x; oy = p.y; moved = false; held = false; alpha = 1f; postDelayed(hold, 700) }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot(e.rawX - dx, e.rawY - dy) > 22 * s) { moved = true; removeCallbacks(hold) }
                    if (moved && !held) { p.x = (ox + e.rawX - dx).toInt().coerceIn(0, w - p.width); p.y = (oy + e.rawY - dy).toInt().coerceIn(0, h - p.height); try { wm.updateViewLayout(this, p) } catch (x: Throwable) {} }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(hold); alpha = 0.8f
                    if (held) return true
                    if (moved) { prefs.ballRight = p.x + p.width / 2 > w / 2; prefs.ballY = p.y.toFloat() / (h - p.height); place(p); try { wm.updateViewLayout(this, p) } catch (x: Throwable) {} }
                    else if (e.actionMasked == MotionEvent.ACTION_UP) CarService.send(c, CarService.TAP)
                }
            }
            return true
        }
    }

    // ---- 說話時的橫條，上面可以有大卡片 ----
    inner class Bar : View(c) {
        private var turn = 0f; private var shown = 0f; private var last = System.currentTimeMillis()
        private val f = Paint(Paint.ANTI_ALIAS_FLAG)
        private val boxes = ArrayList<Pair<RectF, () -> Unit>>()
        private val tick = object : Runnable { override fun run() { invalidate(); postDelayed(this, 40) } }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
        override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

        private fun words(): String {
            if (Core.note.isNotBlank()) return Core.note
            val m = Core.msgs.lastOrNull { it.text.isNotBlank() }
            if (Core.doing.isNotBlank() && Core.doing != "好") return Core.doing
            return m?.text?.replace("\n", " ") ?: "請說"
        }
        private fun state() = when { Core.note.isNotBlank() -> ""; Core.st == St.SPEAK -> ""; Core.thinking -> "在想"; else -> "" }

        override fun onDraw(cv: Canvas) {
            val now = System.currentTimeMillis(); val dt = (now - last).coerceIn(0, 200); last = now
            val idle = Core.st == St.IDLE
            if (!idle) turn = (turn + dt * (if (Core.thinking) 0.5f else 0.09f)) % 360f
            val bh = 140 * s; val top = height - bh; val r = bh / 2
            val edge = 4 * s
            val box = RectF(edge, top + edge, width - edge, height - edge)
            f.shader = null; f.style = Paint.Style.FILL; f.color = INK; cv.drawRoundRect(box, r, r, f)
            f.style = Paint.Style.STROKE; f.strokeWidth = 6 * s; f.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, intArrayOf(CYAN, VIOLET, PINK), null, Shader.TileMode.CLAMP)
            cv.drawRoundRect(box, r, r, f); f.style = Paint.Style.FILL; f.shader = null
            ball(cv, r + 4 * s, top + r, r - 18 * s, turn, idle, if (Core.en) "BoBo" else "小寶")
            // 聲波：聽的時候跟著他，說的時候跟著小寶
            val waveW = if (idle) 0f else 190 * s
            if (!idle) {
                val lv = if (Core.st == St.SPEAK) player.level() else Core.level
                shown += (lv - shown) * (if (lv > shown) 0.6f else 0.25f)
                val colors = intArrayOf(CYAN, 0xFF3FB4EE.toInt(), 0xFF5C8BF8.toInt(), VIOLET, 0xFFA659E8.toInt(), 0xFFD254CC.toInt(), PINK)
                val x0 = width - 212 * s
                if (Core.thinking) { val t = paint(40 * s); t.textAlign = Paint.Align.CENTER; cv.drawText(state(), x0 + 85 * s, top + r - (t.ascent() + t.descent()) / 2, t) }
                else for (i in 0 until 7) {
                    val k = 0.55f + 0.45f * abs(sin(now / 130.0 + i * 1.3).toFloat())
                    val hh = (12 * s + 78 * s * shown * k).coerceAtLeast(12 * s); f.color = colors[i]
                    val x = x0 + i * 25 * s; cv.drawRoundRect(RectF(x, top + r - hh / 2, x + 14 * s, top + r + hh / 2), 7 * s, 7 * s, f)
                }
            }
            // 大字，最多兩行；太長時留最後面的
            val left = bh + 14 * s; val room = (width - left - waveW - 44 * s).toInt().coerceAtLeast(50)
            var t = words(); val p = paint(42 * s)
            @Suppress("DEPRECATION") fun lay(x: String) = StaticLayout(x, p, room, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
            var l = lay(t)
            if (l.lineCount > 2) { val from = l.getLineStart(l.lineCount - 2); t = t.substring(from); l = lay(t) }
            cv.save(); cv.translate(left, top + r - l.height / 2f); l.draw(cv); cv.restore()
            cards(cv)
        }

        private fun cards(cv: Canvas) {
            boxes.clear(); val list = Core.cards; if (list.isEmpty()) return
            val gap = 18 * s; val cw = (width - gap * (list.size - 1)) / list.size; val ch = 214 * s
            list.forEachIndexed { i, k ->
                val b = RectF(i * (cw + gap) + 3 * s, 3 * s, i * (cw + gap) + cw - 3 * s, ch); boxes.add(b to k.run)
                f.style = Paint.Style.FILL; f.color = INK; cv.drawRoundRect(b, 26 * s, 26 * s, f)
                f.style = Paint.Style.STROKE; f.strokeWidth = 5 * s; f.shader = LinearGradient(b.left, 0f, b.right, 0f, intArrayOf(CYAN, VIOLET, PINK), null, Shader.TileMode.CLAMP)
                cv.drawRoundRect(b, 26 * s, 26 * s, f); f.shader = null; f.style = Paint.Style.FILL
                fun line(x: String, size: Float, y: Float, col: Int) { val p = paint(size * s); p.color = col; p.textAlign = Paint.Align.CENTER
                    val e = android.text.TextUtils.ellipsize(x, p, b.width() - 24 * s, android.text.TextUtils.TruncateAt.END).toString(); cv.drawText(e, b.centerX(), y - (p.ascent() + p.descent()) / 2, p) }
                if (k.top.isEmpty()) line(k.main, 54f, b.centerY(), Color.WHITE)
                else { line(k.top, 52f, b.top + 46 * s, CYAN); line(k.main, 40f, b.centerY() + 6 * s, Color.WHITE); line(k.sub, 36f, b.bottom - 40 * s, 0xFFD9D4F5.toInt()) }
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val hit = boxes.firstOrNull { it.first.contains(e.x, e.y) }
                if (hit != null) hit.second()
                else if (e.y > height - 140 * s) { if (Core.st == St.IDLE && !Core.note.startsWith("沒聽到您說話") && !Core.note.endsWith("請按圓球")) { Core.note = ""; Core.cards = emptyList(); Core.changed() } else CarService.send(c, CarService.TAP) }
            }
            return true
        }
    }
}
