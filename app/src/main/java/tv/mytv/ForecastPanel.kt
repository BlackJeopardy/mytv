package tv.mytv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The weather forecast over Home: Now, 3-Day, 5-Day and 7-Day. It moves on to the next view every
 * 8 minutes by itself (Now again after 7-Day); Left and Right switch views, Back or OK closes it.
 */
class ForecastPanel(private val ctx: Context, private val host: FrameLayout, private val behind: ViewGroup) {

    companion object {
        val PAGES = listOf("Now", "3-Day", "5-Day", "7-Day")
        const val PAGE_MS = 8 * 60_000L
    }

    private var dim: View? = null
    private var view: ForecastView? = null
    val isOpen get() = view != null

    fun open() {
        if (isOpen) return
        val d = View(ctx).apply { setBackgroundColor(0xA6050811.toInt()); isClickable = true }
        host.addView(d, FrameLayout.LayoutParams(-1, -1))
        val v = ForecastView(ctx)
        host.addView(v, FrameLayout.LayoutParams(ctx.dp(860), ctx.dp(430), Gravity.CENTER))
        dim = d; view = v
        behind.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        v.alpha = 0f; v.scaleX = 0.97f; v.scaleY = 0.97f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
        v.forecast = Forecast.cached(ctx)
        if (v.forecast == null || Forecast.due(ctx)) {
            if (v.forecast == null) v.status = "Getting the forecast…"
            Forecast.refresh(ctx) { fc ->
                if (view !== v) return@refresh
                if (fc != null) { v.forecast = fc; v.status = null }
                else if (v.forecast == null) v.status = "Couldn't get the forecast right now. Check the internet connection, or set your place under Weather effects → Location."
                v.invalidate()
            }
        }
    }

    fun close() {
        val v = view ?: return
        host.removeView(v); dim?.let { host.removeView(it) }
        view = null; dim = null
        behind.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    /** All keys while it's open. Returns true (nothing reaches the screen behind). */
    fun onKey(e: KeyEvent): Boolean {
        val v = view ?: return false
        if (e.action != KeyEvent.ACTION_DOWN) return true
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> v.goTo(v.page - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> v.goTo(v.page + 1)
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU -> close()
        }
        return true
    }

    // ---------------------------------------------------------------------------------------------

    private class ForecastView(ctx: Context) : View(ctx) {
        var forecast: Forecast? = null
            set(v) { field = v; invalidate() }
        var status: String? = null
        var page = 0
            private set
        private var pageSince = SystemClock.uptimeMillis()

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path(); private val path2 = Path()
        private val r = RectF()

        fun goTo(p: Int) {
            page = (p + PAGES.size) % PAGES.size
            pageSince = SystemClock.uptimeMillis()
            invalidate()
        }

        private fun t(face: android.graphics.Typeface, sp: Float, color: Int, align: Paint.Align = Paint.Align.LEFT) = text.apply {
            typeface = face; textSize = dpf(sp); this.color = color; textAlign = align
        }

        override fun onDraw(c: Canvas) {
            if (SystemClock.uptimeMillis() - pageSince >= PAGE_MS) goTo(page + 1)
            val time = SystemClock.uptimeMillis() / 1000f
            val w = width.toFloat(); val h = height.toFloat()
            val pad = dpf(28)

            // Card
            // Nearly solid whatever the Transparency setting, so Home's text doesn't show through.
            fill.color = ((255 * maxOf(0.94f, Glass.current(context).panel)).toInt() shl 24) or 0x101828
            r.set(0f, 0f, w, h); c.drawRoundRect(r, dpf(22), dpf(22), fill)
            stroke.color = 0x33FFFFFF; stroke.strokeWidth = dpf(1)
            r.inset(dpf(0.5f), dpf(0.5f)); c.drawRoundRect(r, dpf(22), dpf(22), stroke)

            val fc = forecast
            // Header: place on the left, the four views on the right.
            val headY = pad + dpf(20)
            c.drawText("Weather", pad, headY, t(Ui.MEDIUM, 20f, Ui.TEXT))
            val place = fc?.place?.takeIf { it.isNotBlank() }
            if (place != null) {
                val x = pad + text.measureText("Weather") + dpf(12)
                c.drawText(TextUtils.ellipsize(place, t(Ui.REGULAR, 15f, Ui.SUB), dpf(260), TextUtils.TruncateAt.END).toString(), x, headY, text)
            }
            var x = w - pad
            for (i in PAGES.indices.reversed()) {
                t(Ui.MEDIUM, 14f, if (i == page) Ui.INK else Ui.SUB)
                val tw = text.measureText(PAGES[i])
                val left = x - tw - dpf(28)
                if (i == page) {
                    fill.color = Ui.TEXT
                    r.set(left, headY - dpf(22), x, headY + dpf(9)); c.drawRoundRect(r, dpf(16), dpf(16), fill)
                }
                c.drawText(PAGES[i], left + dpf(14), headY, text)
                x = left - dpf(6)
            }

            val top = headY + dpf(26); val bottom = h - pad - dpf(22)
            if (fc == null) {
                t(Ui.REGULAR, 17f, Ui.SUB, Paint.Align.CENTER)
                val msg = status ?: "No forecast yet."
                val layout = android.text.StaticLayout(msg, text, (w - 2 * pad).toInt(), android.text.Layout.Alignment.ALIGN_NORMAL, 1.2f, 0f, false)
                c.save(); c.translate(w / 2, (top + bottom) / 2 - layout.height / 2); layout.draw(c); c.restore()
            } else when (page) {
                0 -> drawNow(c, fc, pad, top, w - pad, bottom, time)
                1 -> drawDays(c, fc.days.take(3), pad, top, w - pad, bottom, time, detail = 2)
                2 -> drawDays(c, fc.days.take(5), pad, top, w - pad, bottom, time, detail = 1)
                else -> drawDays(c, fc.days.take(7), pad, top, w - pad, bottom, time, detail = 0)
            }

            // Footer
            val updated = fc?.let { "Updated " + DateFormat.getTimeFormat(context).format(Date(it.fetchedAt)) + "   ·   " } ?: ""
            c.drawText("$updated◀ ▶ switch view   ·   next view in ${minutesLeft()} min   ·   Back closes", pad, h - pad + dpf(4), t(Ui.REGULAR, 12.5f, Ui.DIM))

            postInvalidateDelayed(50)
        }

        private fun minutesLeft(): Long = ((PAGE_MS - (SystemClock.uptimeMillis() - pageSince)) / 60_000L + 1).coerceIn(1, 8)

        private fun drawNow(c: Canvas, fc: Forecast, left: Float, top: Float, right: Float, bottom: Float, t: Float) {
            val midY = (top + bottom) / 2
            val s = min(bottom - top, dpf(210))
            drawIcon(c, fc.icon, !fc.isDay, left + s * 0.55f, midY - dpf(4), s, t)
            val tx = left + s * 1.15f
            c.drawText("${fc.nowTemp}°", tx, midY + dpf(18), t(Ui.REGULAR, 84f, Ui.TEXT))
            c.drawText(fc.words, tx + dpf(4), midY + dpf(56), t(Ui.MEDIUM, 21f, Ui.SUB))
            val today = fc.days.firstOrNull()
            today?.let { c.drawText("High ${it.hi}°  ·  Low ${it.lo}°", tx + dpf(4), midY - dpf(66), t(Ui.MEDIUM, 16f, Ui.SUB)) }

            val dx = right - dpf(250)
            val rows = buildList {
                add("Feels like" to "${fc.feelsLike}°")
                add("Humidity" to "${fc.humidity}%")
                add("Wind" to "${fc.windMph} mph ${fc.windDir}".trim())
                if (fc.gustMph > fc.windMph) add("Gusts" to "${fc.gustMph} mph")
                today?.rainPct?.let { add("Chance of rain" to "$it%") }
                today?.let { add("Sunrise" to it.sunrise); add("Sunset" to it.sunset) }
            }
            val step = dpf(32)
            var y = midY - step * (rows.size - 1) / 2 + dpf(6)
            for ((k, v) in rows) {
                c.drawText(k, dx, y, t(Ui.REGULAR, 15f, Ui.DIM))
                c.drawText(v, right, y, t(Ui.MEDIUM, 16f, Ui.TEXT, Paint.Align.RIGHT))
                y += step
            }
            fill.color = 0x22FFFFFF
            c.drawRect(dx - dpf(26), top + dpf(10), dx - dpf(25), bottom - dpf(10), fill)
        }

        /** [detail]: 2 = three wide cards, 1 = five cards, 0 = seven narrow cards. */
        private fun drawDays(c: Canvas, days: List<Forecast.Day>, left: Float, top: Float, right: Float, bottom: Float, t: Float, detail: Int) {
            if (days.isEmpty()) return
            val gap = dpf(if (detail == 0) 10 else 16)
            val cw = (right - left - gap * (days.size - 1)) / days.size
            for ((i, d) in days.withIndex()) {
                val x0 = left + i * (cw + gap); val cx = x0 + cw / 2
                fill.color = if (i == 0) 0x2EFFFFFF else 0x1AFFFFFF
                r.set(x0, top, x0 + cw, bottom); c.drawRoundRect(r, dpf(16), dpf(16), fill)
                var y = top + dpf(34)
                c.drawText(if (detail == 2) d.longLabel else d.label, cx, y, t(Ui.MEDIUM, if (detail == 0) 16f else 19f, Ui.TEXT, Paint.Align.CENTER))
                y += dpf(22)
                c.drawText(d.date, cx, y, t(Ui.REGULAR, 13f, Ui.DIM, Paint.Align.CENTER))
                val s = min(cw * 0.8f, dpf(if (detail == 2) 120 else if (detail == 1) 104 else 86))
                y += s * 0.62f
                drawIcon(c, d.icon, false, cx, y, s, t + i)
                y += s * 0.62f
                c.drawText("${d.hi}°", cx - dpf(6), y, t(Ui.MEDIUM, if (detail == 0) 22f else 26f, Ui.TEXT, Paint.Align.RIGHT))
                c.drawText("${d.lo}°", cx + dpf(6), y, t(Ui.REGULAR, if (detail == 0) 18f else 21f, Ui.SUB, Paint.Align.LEFT))
                y += dpf(26)
                if (detail >= 1) {
                    c.drawText(TextUtils.ellipsize(d.words, t(Ui.REGULAR, 14f, Ui.SUB, Paint.Align.CENTER), cw - dpf(16), TextUtils.TruncateAt.END).toString(), cx, y, text)
                    y += dpf(22)
                }
                d.rainPct?.let { c.drawText("Rain $it%", cx, y, t(Ui.REGULAR, 13.5f, 0xFF8CCBFF.toInt(), Paint.Align.CENTER)); y += dpf(20) }
                if (detail == 2) c.drawText("Wind ${d.windMph} mph ${d.windDir}".trim(), cx, y, t(Ui.REGULAR, 13.5f, Ui.DIM, Paint.Align.CENTER))
            }
        }

        // ---- weather pictures (the same drawings as Retro Guide's forecast) -------------------

        private fun drawIcon(c: Canvas, icon: WxIcon, night: Boolean, cx: Float, cy: Float, s: Float, t: Float) {
            val white = 0xFFF4F7FC.toInt()
            when (icon) {
                WxIcon.CLEAR -> if (night) moon(c, cx, cy, s * 0.3f) else sun(c, cx, cy, s * 0.24f, t)
                WxIcon.MOSTLY_CLEAR -> {
                    if (night) moon(c, cx - s * 0.06f, cy - s * 0.06f, s * 0.26f) else sun(c, cx - s * 0.06f, cy - s * 0.06f, s * 0.22f, t)
                    cloud(c, cx + s * 0.18f, cy + s * 0.2f, s * 0.5f, white, t)
                }
                WxIcon.PARTLY -> {
                    if (night) moon(c, cx - s * 0.14f, cy - s * 0.14f, s * 0.22f) else sun(c, cx - s * 0.14f, cy - s * 0.14f, s * 0.2f, t)
                    cloud(c, cx + s * 0.06f, cy + s * 0.1f, s * 0.78f, white, t)
                }
                WxIcon.CLOUDY -> {
                    cloud(c, cx - s * 0.12f, cy - s * 0.12f, s * 0.62f, 0xFF9AA6C8.toInt(), t + 2f)
                    cloud(c, cx + s * 0.05f, cy + s * 0.06f, s * 0.82f, white, t)
                }
                WxIcon.FOG -> { cloud(c, cx, cy - s * 0.12f, s * 0.78f, 0xFFC9D0E4.toInt(), t); fog(c, cx, cy + s * 0.2f, s, t) }
                WxIcon.DRIZZLE -> { precip(c, cx, cy, s, t, 4, 0, true); cloud(c, cx, cy - s * 0.1f, s * 0.82f, 0xFFDDE3F2.toInt(), t) }
                WxIcon.RAIN -> { precip(c, cx, cy, s, t, 7, 0, false); cloud(c, cx, cy - s * 0.1f, s * 0.82f, 0xFFB8C2DE.toInt(), t) }
                WxIcon.SNOW -> { precip(c, cx, cy, s, t, 0, 7, false); cloud(c, cx, cy - s * 0.1f, s * 0.82f, white, t) }
                WxIcon.SLEET -> { precip(c, cx, cy, s, t, 4, 4, false); cloud(c, cx, cy - s * 0.1f, s * 0.82f, 0xFFCAD2EA.toInt(), t) }
                WxIcon.STORM -> {
                    precip(c, cx, cy, s, t, 6, 0, false)
                    cloud(c, cx, cy - s * 0.12f, s * 0.84f, 0xFF6E7898.toInt(), t)
                    bolt(c, cx + s * 0.02f, cy + s * 0.02f, s, t)
                }
            }
        }

        private fun sun(c: Canvas, cx: Float, cy: Float, rad: Float, t: Float) {
            stroke.color = 0xFFFFD23A.toInt(); stroke.strokeWidth = rad * 0.16f
            val spin = t * 0.35f
            for (i in 0 until 10) {
                val a = spin + i * (2 * PI / 10).toFloat()
                val pulse = 1f + 0.08f * sin(t * 3f + i)
                c.drawLine(cx + cos(a) * rad * 1.3f, cy + sin(a) * rad * 1.3f, cx + cos(a) * rad * 1.75f * pulse, cy + sin(a) * rad * 1.75f * pulse, stroke)
            }
            fill.color = 0xFF000000.toInt()
            fill.shader = RadialGradient(cx - rad * 0.3f, cy - rad * 0.3f, rad * 1.3f, 0xFFFFF4A0.toInt(), 0xFFFFA800.toInt(), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rad, fill)
            fill.shader = null
        }

        private fun moon(c: Canvas, cx: Float, cy: Float, rad: Float) {
            path.reset(); path.addCircle(cx, cy, rad, Path.Direction.CW)
            path2.reset(); path2.addCircle(cx + rad * 0.55f, cy - rad * 0.35f, rad * 0.85f, Path.Direction.CW)
            path.op(path2, Path.Op.DIFFERENCE)
            fill.color = 0xFFF3EBC4.toInt()
            c.drawPath(path, fill)
        }

        private fun cloud(c: Canvas, cx0: Float, cy: Float, w: Float, color: Int, t: Float) {
            val cx = cx0 + sin(t * 0.6f) * w * 0.03f
            fun puffs(dx: Float, dy: Float) {
                c.drawCircle(cx - w * 0.22f + dx, cy + w * 0.04f + dy, w * 0.19f, fill)
                c.drawCircle(cx + w * 0.02f + dx, cy - w * 0.08f + dy, w * 0.26f, fill)
                c.drawCircle(cx + w * 0.25f + dx, cy + w * 0.05f + dy, w * 0.18f, fill)
                c.drawRoundRect(cx - w * 0.42f + dx, cy + w * 0.02f + dy, cx + w * 0.43f + dx, cy + w * 0.23f + dy, w * 0.1f, w * 0.1f, fill)
            }
            fill.color = 0x40000000; puffs(w * 0.025f, w * 0.035f)
            fill.color = color; puffs(0f, 0f)
            fill.color = 0x30FFFFFF; c.drawCircle(cx - w * 0.02f, cy - w * 0.14f, w * 0.13f, fill)
        }

        private fun precip(c: Canvas, cx: Float, cy: Float, s: Float, t: Float, drops: Int, flakes: Int, short: Boolean) {
            val top = cy + s * 0.08f; val fall = s * 0.32f; val total = drops + flakes
            for (i in 0 until total) {
                val x = cx - s * 0.3f + (s * 0.6f) * (i + 0.5f) / total
                val phase = ((t * (if (i < drops) 1.6f else 0.55f) + i * 0.37f) % 1f)
                val y = top + phase * fall
                val alpha = ((1f - phase) * 255).toInt().coerceIn(0, 255)
                if (i < drops) {
                    stroke.color = (alpha shl 24) or 0x5CC8FF; stroke.strokeWidth = s * 0.03f
                    val len = if (short) s * 0.05f else s * 0.09f
                    c.drawLine(x, y, x - len * 0.3f, y + len, stroke)
                } else {
                    fill.color = (alpha shl 24) or 0xFFFFFF
                    c.drawCircle(x + sin(t * 2f + i) * s * 0.03f, y, s * 0.028f, fill)
                }
            }
        }

        private fun bolt(c: Canvas, cx: Float, cy: Float, s: Float, t: Float) {
            path.reset()
            path.moveTo(cx + s * 0.04f, cy - s * 0.02f); path.lineTo(cx - s * 0.1f, cy + s * 0.2f); path.lineTo(cx - s * 0.01f, cy + s * 0.2f)
            path.lineTo(cx - s * 0.07f, cy + s * 0.38f); path.lineTo(cx + s * 0.12f, cy + s * 0.13f); path.lineTo(cx + s * 0.03f, cy + s * 0.13f)
            path.lineTo(cx + s * 0.1f, cy - s * 0.02f); path.close()
            fill.color = if ((t % 2.4f) < 0.25f) 0xFFFFFFFF.toInt() else 0xFFFFD23A.toInt()
            c.drawPath(path, fill)
        }

        private fun fog(c: Canvas, cx: Float, cy: Float, s: Float, t: Float) {
            stroke.color = 0xCCE6EAF5.toInt(); stroke.strokeWidth = s * 0.05f
            for (i in 0 until 3) {
                val y = cy + i * s * 0.1f
                val shift = sin(t * 0.8f + i * 1.3f) * s * 0.06f
                val half = s * (0.36f - i * 0.05f)
                c.drawLine(cx - half + shift, y, cx + half + shift, y, stroke)
            }
        }
    }
}
