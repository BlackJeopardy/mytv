package tv.mytv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Weather drawn over the background picture (the interface sits above it, so text is never covered):
 * soft clouds drifting across the sky (drawn by [sky], a separate layer placed under the scrim so the
 * darkening behind the text also dims them); a dimming tint; falling rain streaks; drifting snow; low fog;
 * and a soft lightning flicker in storms. Clear skies draw nothing and use no time at all.
 * Animates at about 30 frames a second, only while [running] is true (Home on screen).
 */
class WeatherLayer(ctx: Context) : View(ctx) {

    var condition: Sky.Condition = Sky.Condition.CLEAR
        set(v) { if (field != v) { field = v; reset(); onChange?.invoke() } }

    /** Wind in mph: slants the rain and pushes the snow. */
    var windMph = 0
        set(v) { val n = v.coerceIn(0, 40); if (field != n) { field = n; onChange?.invoke() } }

    /** Overall cloud opacity, 0–1: lower where nothing darkens the scene (the screen saver has no scrim). */
    var cloudStrength = 1f
        set(v) { field = v.coerceIn(0f, 1f); sky.invalidate() }

    /** Called when [condition] or [windMph] changes, so the scene's own effects can follow the weather. */
    var onChange: (() -> Unit)? = null

    /** Cloud color for the time of day: [Clouds.DAY], [Clouds.DUSK] or [Clouds.NIGHT]. */
    var cloudColor = Clouds.DAY
        set(v) { if (field != v) { field = v; cloudPaint.colorFilter = PorterDuffColorFilter(v, PorterDuff.Mode.SRC_IN); sky.invalidate() } }

    /** The clouds, as their own layer: [BackgroundView] puts it under the scrim. Moved by this layer's frames. */
    val sky: View = object : View(ctx) {
        private var skyLast = 0L
        override fun hasOverlappingRendering() = false
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f || cloudCount == 0) { skyLast = 0L; return }
            val now = SystemClock.uptimeMillis()
            val dt = if (skyLast == 0L || !running) 0f else ((now - skyLast).coerceAtMost(100)) / 1000f
            skyLast = now
            drawClouds(c, w, h, dt)
        }
    }

    object Clouds {
        const val DAY = 0xFFF1F4F9.toInt()
        const val DUSK = 0xFFC7B4C6.toInt()
        const val NIGHT = 0xFF56657E.toInt()

        /** By the clock, for pictures with no time of day of their own. */
        fun now(): Int {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            return when { h < 5 || h >= 20 -> NIGHT; h < 7 || h >= 17 -> DUSK; else -> DAY }
        }
    }

    var running = false
        set(v) { field = v; last = 0L; if (v && animated) postInvalidateOnAnimation() }

    private val rnd = Random(7)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint()
    private val fogPaint = Paint()
    private var fogFor = 0

    // Particles: x, y, speed (px/s), length or size, phase.
    private var count = 0
    private var px = FloatArray(0); private var py = FloatArray(0)
    private var pv = FloatArray(0); private var pl = FloatArray(0); private var pp = FloatArray(0)
    private var lines = FloatArray(0)
    private var last = 0L
    private var nextFlash = 0L
    private var flashStart = -1L

    private val isRain get() = condition in setOf(Sky.Condition.DRIZZLE, Sky.Condition.RAIN, Sky.Condition.HEAVY_RAIN, Sky.Condition.STORM)
    private val isSnow get() = condition == Sky.Condition.SNOW || condition == Sky.Condition.HEAVY_SNOW
    private val animated get() = isRain || isSnow || condition == Sky.Condition.FOG || cloudCount > 0

    // Clouds: a few soft cloud shapes made once, drifting slowly left to right, kept in the top
    // quarter of the screen (a dense sky may run off the top edge).
    private val SKY_BAND = 0.25f
    private val SQUASH = 0.62f
    private val SPRITE_W = 512; private val SPRITE_H = 256
    private val cloudPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(Clouds.DAY, PorterDuff.Mode.SRC_IN) }
    private var sprites: List<Bitmap> = emptyList()
    private var cloudCount = 0
    private var cx = FloatArray(0); private var cy = FloatArray(0); private var cw = FloatArray(0)
    private var cs = FloatArray(0); private var ca = FloatArray(0); private var ci = IntArray(0)
    private val dst = RectF()

    /**
     * A white puff cluster on transparent, used as a mask that [cloudPaint] colors. Every puff fades to
     * nothing inside the bitmap's edges: a puff cut off by an edge shows as a straight line in the sky.
     */
    private fun makeSprite(seed: Int): Bitmap {
        val w = SPRITE_W; val h = SPRITE_H
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val r = Random(seed)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(18) {
            val x = w * (0.15f + r.nextFloat() * 0.70f)
            // Puffs nearer the middle sit higher, so the cluster has a rounded top and an uneven base.
            val mid = 1f - kotlin.math.abs(x / w - 0.5f) * 2f
            val y = h * (0.62f - 0.14f * mid + (r.nextFloat() - 0.5f) * 0.16f)
            val want = h * (0.16f + r.nextFloat() * 0.18f) * (0.55f + 0.45f * mid)
            val rad = minOf(want, x - 1f, w - x - 1f, y - 1f, h - y - 1f)
            if (rad < 4f) return@repeat
            p.shader = RadialGradient(x, y, rad, intArrayOf(0x8CFFFFFF.toInt(), 0x40FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(x, y, rad, p)
        }
        return b
    }

    private fun resetClouds(w: Float, h: Float) {
        cloudCount = when (condition) {
            Sky.Condition.CLOUDY -> 5
            Sky.Condition.OVERCAST, Sky.Condition.HEAVY_RAIN, Sky.Condition.STORM -> 11
            Sky.Condition.RAIN, Sky.Condition.HEAVY_SNOW -> 9
            Sky.Condition.DRIZZLE, Sky.Condition.SNOW -> 7
            else -> 0
        }
        if (cloudCount > 0 && sprites.isEmpty()) sprites = listOf(makeSprite(3), makeSprite(11), makeSprite(29))
        val dense = cloudCount >= 9
        cx = FloatArray(cloudCount); cy = FloatArray(cloudCount); cw = FloatArray(cloudCount)
        cs = FloatArray(cloudCount); ca = FloatArray(cloudCount); ci = IntArray(cloudCount)
        for (i in 0 until cloudCount) {
            cw[i] = w * (if (dense) 0.40f + rnd.nextFloat() * 0.30f else 0.25f + rnd.nextFloat() * 0.20f)
            cx[i] = rnd.nextFloat() * (w + cw[i]) - cw[i]
            val ch = cloudHeight(i)
            val top = if (dense) -0.45f * ch else -0.15f * ch
            val bottom = (h * SKY_BAND - ch).coerceAtLeast(top)
            cy[i] = top + rnd.nextFloat() * (bottom - top)
            cs[i] = w * (0.004f + rnd.nextFloat() * 0.006f) // a slow drift: 4–10 minutes to cross the screen
            // The scrim over the clouds keeps the text readable, so they can stay fairly solid.
            ca[i] = if (dense) 0.80f + rnd.nextFloat() * 0.20f else 0.65f + rnd.nextFloat() * 0.25f
            ci[i] = i % 3
        }
    }

    private fun cloudHeight(i: Int) = cw[i] * SPRITE_H / SPRITE_W * SQUASH

    private fun drawClouds(c: Canvas, w: Float, h: Float, dt: Float) {
        val push = 1f + windMph / 20f
        for (i in 0 until cloudCount) {
            cx[i] += cs[i] * push * dt
            if (cx[i] > w) cx[i] = -cw[i]
            val s = sprites[ci[i]]
            val ch = cloudHeight(i)
            dst.set(cx[i], cy[i], cx[i] + cw[i], cy[i] + ch)
            cloudPaint.alpha = (255 * ca[i] * cloudStrength).toInt()
            c.drawBitmap(s, null, dst, cloudPaint)
        }
    }

    override fun hasOverlappingRendering() = false

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = reset()

    private fun reset() {
        val w = width.toFloat(); val h = height.toFloat()
        count = when (condition) {
            Sky.Condition.DRIZZLE -> 50
            Sky.Condition.RAIN -> 105
            Sky.Condition.HEAVY_RAIN, Sky.Condition.STORM -> 170
            Sky.Condition.SNOW -> 80
            Sky.Condition.HEAVY_SNOW -> 145
            else -> 0
        }
        px = FloatArray(count); py = FloatArray(count); pv = FloatArray(count); pl = FloatArray(count); pp = FloatArray(count)
        lines = FloatArray(count * 4)
        for (i in 0 until count) spawn(i, w, h, anywhere = true)
        resetClouds(w, h)
        nextFlash = SystemClock.uptimeMillis() + 4000
        flashStart = -1L
        fogFor = 0
        invalidate()
        sky.invalidate()
        if (running && animated) postInvalidateOnAnimation()
    }

    private fun spawn(i: Int, w: Float, h: Float, anywhere: Boolean) {
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        px[i] = rnd.nextFloat() * w * 1.2f - w * 0.1f
        if (isRain) {
            val heavy = condition == Sky.Condition.HEAVY_RAIN || condition == Sky.Condition.STORM
            pv[i] = h * (if (heavy) 1.25f else 1.0f) * (0.85f + rnd.nextFloat() * 0.5f)
            pl[i] = d * (if (condition == Sky.Condition.DRIZZLE) 8f else if (heavy) 22f else 16f) * (0.7f + rnd.nextFloat() * 0.6f)
        } else {
            pv[i] = h * (0.05f + rnd.nextFloat() * 0.07f)
            pl[i] = d * (1.2f + rnd.nextFloat() * rnd.nextFloat() * 2.6f) // flake radius, mostly small
            pp[i] = rnd.nextFloat() * 2f * PI.toFloat()
        }
        py[i] = if (anywhere) rnd.nextFloat() * h else -pl[i] - rnd.nextFloat() * h * 0.1f
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else ((now - last).coerceAtMost(50)) / 1000f
        last = now

        // Dimming tint: a grey sky makes the whole scene a little darker and flatter.
        val tintAlpha = when (condition) {
            Sky.Condition.CLEAR -> 0
            Sky.Condition.CLOUDY -> 0x1C
            Sky.Condition.OVERCAST -> 0x3A
            Sky.Condition.FOG -> 0x20
            Sky.Condition.DRIZZLE -> 0x30
            Sky.Condition.RAIN -> 0x45
            Sky.Condition.HEAVY_RAIN -> 0x55
            Sky.Condition.STORM -> 0x62
            Sky.Condition.SNOW -> 0x18
            Sky.Condition.HEAVY_SNOW -> 0x28
        }
        if (tintAlpha > 0) {
            tint.color = (tintAlpha shl 24) or 0x1A2230
            c.drawRect(0f, 0f, w, h, tint)
        }

        if (cloudCount > 0) sky.invalidate()
        if (condition == Sky.Condition.FOG) drawFog(c, w, h, now)
        if (isRain) drawRain(c, w, h, dt)
        if (isSnow) drawSnow(c, w, h, dt, now)
        if (condition == Sky.Condition.STORM) drawLightning(c, w, h, now)

        if (running && animated) postInvalidateDelayed(when {
            // Clouds and fog move slowly: 15 fps is plenty. Rain and snow: 24 fps.
            condition == Sky.Condition.FOG || (!isRain && !isSnow) -> 66L
            else -> 42L
        })
    }

    private fun drawFog(c: Canvas, w: Float, h: Float, now: Long) {
        if (fogFor != height) {
            fogFor = height
            // A bank of haze across the middle of the scene, thickest a little below center.
            fogPaint.shader = LinearGradient(0f, h * 0.25f, 0f, h, intArrayOf(0x00C8D2DE, 0x59C8D2DE, 0x40C8D2DE, 0x1AC8D2DE),
                floatArrayOf(0f, 0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
        }
        // Slow "breathing" so the haze feels alive without anything visibly moving.
        val a = 0.75f + 0.25f * sin(now / 6000.0 * PI).toFloat()
        fogPaint.alpha = (255 * a).toInt()
        c.drawRect(0f, h * 0.25f, w, h, fogPaint)
    }

    private fun drawRain(c: Canvas, w: Float, h: Float, dt: Float) {
        val slant = 0.06f + windMph / 40f * 0.3f
        for (i in 0 until count) {
            py[i] += pv[i] * dt
            px[i] -= pv[i] * dt * slant
            if (py[i] - pl[i] > h || px[i] < -w * 0.15f) spawn(i, w, h, anywhere = false)
            val j = i * 4
            lines[j] = px[i]; lines[j + 1] = py[i]
            lines[j + 2] = px[i] + pl[i] * slant; lines[j + 3] = py[i] - pl[i]
        }
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = resources.displayMetrics.density * (if (condition == Sky.Condition.DRIZZLE) 1.0f else 1.4f)
        paint.color = if (condition == Sky.Condition.DRIZZLE) 0x55C8D8EE else 0x73C8D8EE
        c.drawLines(lines, 0, count * 4, paint)
    }

    private fun drawSnow(c: Canvas, w: Float, h: Float, dt: Float, now: Long) {
        paint.style = Paint.Style.FILL
        paint.color = 0xD9FFFFFF.toInt()
        val push = windMph / 40f * h * 0.06f
        for (i in 0 until count) {
            py[i] += pv[i] * dt
            // Bigger flakes are "closer": they fall a bit faster and sway more.
            val sway = sin(now / 1000.0 * 0.9 + pp[i]).toFloat() * pl[i] * 6f
            px[i] += push * dt
            if (py[i] - pl[i] > h || px[i] > w * 1.1f) spawn(i, w, h, anywhere = false)
            c.drawCircle(px[i] + sway, py[i], pl[i], paint)
        }
    }

    /** A soft double flicker every 10–25 s; kept dim (well under full white) so it's never harsh. */
    private fun drawLightning(c: Canvas, w: Float, h: Float, now: Long) {
        if (flashStart < 0 && now >= nextFlash) flashStart = now
        if (flashStart < 0) return
        val t = now - flashStart
        val a = when {
            t < 60 -> 0x40
            t < 140 -> 0x10
            t < 220 -> 0x34
            t < 520 -> (0x34 * (1f - (t - 220) / 300f)).toInt()
            else -> { flashStart = -1; nextFlash = now + 10_000 + rnd.nextLong(15_000); 0 }
        }
        if (a > 0) {
            tint.color = (a shl 24) or 0xE8EEFF
            c.drawRect(0f, 0f, w, h, tint)
        }
    }
}
