package tv.mytv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Seasonal decorations, drawn over the wallpaper and the weather but under the whole interface.
 * Everything is simple shapes in code; few particles, and a low frame rate (10 fps for twinkling
 * lights, 20 fps for things that drift), so it stays light on the TV. Stops while an app is open.
 */
class ThemeLayer(ctx: Context) : View(ctx) {

    var kind: Themes.Kind? = null
        set(v) { if (field != v) { field = v; setup(); invalidate() } }

    var running = false
        set(v) { if (field != v) { field = v; last = 0L; if (v) invalidate() } }

    private val rnd = Random(11)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val leaf = Path()
    private val heart = Path()
    private val oval = RectF()
    private var last = 0L

    // Drifting particles: leaves, confetti, hearts, balloons, embers.
    private var n = 0
    private var px = FloatArray(0); private var py = FloatArray(0)
    private var vx = FloatArray(0); private var vy = FloatArray(0)
    private var rot = FloatArray(0); private var vr = FloatArray(0)
    private var sz = FloatArray(0); private var ph = FloatArray(0)
    private var col = IntArray(0)

    // Christmas lights along the top edge.
    private val wire = Path()
    private var bx = FloatArray(0); private var by = FloatArray(0); private var bc = IntArray(0); private var bp = FloatArray(0)
    private var glows: Map<Int, Bitmap> = emptyMap()

    // Fireworks.
    private class Burst(val x: Float, val y: Float, val color: Int, val start: Long, val dx: FloatArray, val dy: FloatArray)
    private val bursts = ArrayList<Burst>()
    private var nextBurst = 0L

    // Halloween: a moon glow, and two carved pumpkins drawn once (see JackOLantern), then candle-flickered.
    private var moon: Bitmap? = null
    private var lanterns: List<JackOLantern> = emptyList()
    private var pumpkinGlow: Bitmap? = null
    private val lanternX = FloatArray(2); private var lanternY = 0f; private var lanternW = 0f; private var lanternH = 0f

    init {
        isFocusable = false
        leaf.apply { // a pointed leaf, 1 unit long, centered
            moveTo(0f, -0.5f); quadTo(0.42f, -0.1f, 0f, 0.5f); quadTo(-0.42f, -0.1f, 0f, -0.5f); close()
        }
        heart.apply { // 1 unit wide, centered
            moveTo(0f, 0.32f)
            cubicTo(-0.55f, -0.05f, -0.42f, -0.5f, 0f, -0.22f)
            cubicTo(0.42f, -0.5f, 0.55f, -0.05f, 0f, 0.32f); close()
        }
    }

    override fun hasOverlappingRendering() = false
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = setup()

    private fun palette(k: Themes.Kind): IntArray = when (k) {
        Themes.Kind.CHRISTMAS -> intArrayOf(0xFFFF3B3B.toInt(), 0xFF3DDC6A.toInt(), 0xFFFFC93C.toInt(), 0xFF4D8BFF.toInt(), 0xFFFF7AD9.toInt())
        Themes.Kind.NEW_YEAR -> intArrayOf(0xFFFFD166.toInt(), 0xFFDDE3EE.toInt(), 0xFFF3D9A4.toInt(), 0xFFFFFFFF.toInt())
        Themes.Kind.HALLOWEEN -> intArrayOf(0xFFFF8A1F.toInt(), 0xFFFFB347.toInt(), 0xFFB45CFF.toInt())
        Themes.Kind.THANKSGIVING -> intArrayOf(0xFFD9622B.toInt(), 0xFFB8432A.toInt(), 0xFFE8A33C.toInt(), 0xFF9A6332.toInt(), 0xFFC97B2A.toInt())
        Themes.Kind.VALENTINE -> intArrayOf(0xFFFF4F79.toInt(), 0xFFFF85A1.toInt(), 0xFFE0245E.toInt(), 0xFFFFB3C6.toInt())
        Themes.Kind.JULY4 -> intArrayOf(0xFFFF3B4A.toInt(), 0xFFFFFFFF.toInt(), 0xFF4A78FF.toInt())
        Themes.Kind.BIRTHDAY -> intArrayOf(0xFFFF5D73.toInt(), 0xFFFFC145.toInt(), 0xFF5BC0EB.toInt(), 0xFF9B5DE5.toInt(), 0xFF00C49A.toInt())
        Themes.Kind.ANNIVERSARY -> intArrayOf(0xFFF2A38A.toInt(), 0xFFE8C07D.toInt(), 0xFFFFD6C9.toInt(), 0xFFD98880.toInt())
        Themes.Kind.CELEBRATION -> intArrayOf(0xFFFF6B6B.toInt(), 0xFFFFD166.toInt(), 0xFF4ECDC4.toInt(), 0xFF7B8CFF.toInt(), 0xFFFF9FF3.toInt())
    }

    private fun setup() {
        val w = width.toFloat(); val h = height.toFloat()
        bursts.clear(); moon = null; lanterns = emptyList(); pumpkinGlow = null; glows = emptyMap()
        val k = kind
        if (k == null || w <= 0f) { alloc(0); return }
        val pal = palette(k)
        when (k) {
            Themes.Kind.CHRISTMAS -> { alloc(0); setupLights(w, h, pal) }
            Themes.Kind.THANKSGIVING -> { alloc(16); for (i in 0 until n) spawnFalling(i, w, h, pal, true, leafy = true) }
            Themes.Kind.NEW_YEAR, Themes.Kind.CELEBRATION -> { alloc(if (k == Themes.Kind.NEW_YEAR) 30 else 38); for (i in 0 until n) spawnFalling(i, w, h, pal, true, leafy = false) }
            Themes.Kind.VALENTINE, Themes.Kind.ANNIVERSARY -> { alloc(13); for (i in 0 until n) spawnRising(i, w, h, pal, true, balloon = false) }
            Themes.Kind.BIRTHDAY -> { alloc(7); for (i in 0 until n) spawnRising(i, w, h, pal, true, balloon = true) }
            Themes.Kind.HALLOWEEN -> {
                lanternH = h * 0.12f; lanternW = lanternH * 1.3f
                lanternX[0] = w * 0.055f; lanternX[1] = w * 0.945f // centers, in the lower corners
                lanternY = h - lanternH * 0.62f
                // turned toward the middle of the screen; the right one a little smaller
                lanterns = listOf(JackOLantern(lanternH * 0.62f, 32f, 5), JackOLantern(lanternH * 0.56f, -26f, 9))
                pumpkinGlow = glowBitmap((lanternH * 2.6f).toInt(), 0x66FF8A1F)
                alloc(12)
                for (i in 0 until n) spawnEmber(i, w, h, pal, true)
                moon = glowBitmap((h * 0.55f).toInt(), 0x66FF9A3C)
            }
            Themes.Kind.JULY4 -> alloc(0)
        }
        nextBurst = SystemClock.uptimeMillis() + 800
    }

    private fun alloc(count: Int) {
        n = count
        px = FloatArray(n); py = FloatArray(n); vx = FloatArray(n); vy = FloatArray(n)
        rot = FloatArray(n); vr = FloatArray(n); sz = FloatArray(n); ph = FloatArray(n); col = IntArray(n)
    }

    private fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    private fun spawnFalling(i: Int, w: Float, h: Float, pal: IntArray, anywhere: Boolean, leafy: Boolean) {
        px[i] = r(0f, w); py[i] = if (anywhere) r(-0.1f * h, h) else r(-0.15f * h, -0.03f * h)
        vy[i] = h * (if (leafy) r(0.035f, 0.07f) else r(0.04f, 0.08f))
        vx[i] = w * r(-0.006f, 0.012f)
        sz[i] = h * (if (leafy) r(0.022f, 0.04f) else r(0.008f, 0.013f))
        rot[i] = r(0f, 360f); vr[i] = r(-70f, 70f); ph[i] = r(0f, 6.28f)
        col[i] = pal[rnd.nextInt(pal.size)]
    }

    private fun spawnRising(i: Int, w: Float, h: Float, pal: IntArray, anywhere: Boolean, balloon: Boolean) {
        px[i] = r(0.03f * w, 0.97f * w); py[i] = if (anywhere) r(0.1f * h, 1.1f * h) else r(1.05f * h, 1.25f * h)
        vy[i] = -h * (if (balloon) r(0.035f, 0.05f) else r(0.03f, 0.055f))
        sz[i] = h * (if (balloon) r(0.045f, 0.065f) else r(0.018f, 0.034f))
        ph[i] = r(0f, 6.28f); vr[i] = r(0.5f, 1.1f)
        col[i] = pal[rnd.nextInt(pal.size)]
    }

    /** Embers rise from the top of one of the lanterns. */
    private fun spawnEmber(i: Int, w: Float, h: Float, pal: IntArray, anywhere: Boolean) {
        val top = lanternY - lanternH * 0.6f
        px[i] = lanternX[i % 2] + r(-0.25f, 0.25f) * lanternW
        py[i] = if (anywhere) r(top - h * 0.3f, top) else top
        vy[i] = -h * r(0.025f, 0.05f); sz[i] = resources.displayMetrics.density * r(1.4f, 2.8f)
        ph[i] = r(0f, 6.28f); col[i] = pal[rnd.nextInt(2)]
    }

    private fun setupLights(w: Float, h: Float, pal: IntArray) {
        val spans = 4; val per = 7
        val top = h * 0.006f; val sag = h * 0.05f
        val total = spans * per
        bx = FloatArray(total); by = FloatArray(total); bc = IntArray(total); bp = FloatArray(total)
        wire.reset()
        val spanW = w / spans
        for (s in 0 until spans) {
            val x0 = s * spanW
            if (s == 0) wire.moveTo(x0, top)
            wire.quadTo(x0 + spanW / 2, top + sag * 2, x0 + spanW, top)
            for (j in 0 until per) {
                val u = (j + 0.5f) / per
                val i = s * per + j
                bx[i] = x0 + u * spanW
                by[i] = top + sag * 4 * u * (1 - u) // the curve's height at u
                bc[i] = pal[i % pal.size]
                bp[i] = r(0f, 6.28f)
            }
        }
        val gr = (h * 0.05f).toInt().coerceAtLeast(8)
        glows = pal.associateWith { glowBitmap(gr, (it and 0x00FFFFFF) or 0x99000000.toInt()) }
    }

    private fun glowBitmap(size: Int, color: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(size / 2f, size / 2f, size / 2f, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        Canvas(b).drawCircle(size / 2f, size / 2f, size / 2f, p)
        return b
    }

    override fun onDraw(c: Canvas) {
        val k = kind ?: return
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.15f)
        last = now
        val t = now / 1000f
        val pal = palette(k)
        val delay: Long = when (k) {
            Themes.Kind.CHRISTMAS -> { drawLights(c, t); 100L }
            Themes.Kind.THANKSGIVING -> { drawFalling(c, w, h, dt, t, pal, leafy = true); 50L }
            Themes.Kind.CELEBRATION -> { drawFalling(c, w, h, dt, t, pal, leafy = false); 50L }
            Themes.Kind.NEW_YEAR -> { drawFalling(c, w, h, dt, t, pal, leafy = false); drawFireworks(c, w, h, now, pal, 5000, 9000); 42L }
            Themes.Kind.VALENTINE, Themes.Kind.ANNIVERSARY -> { drawRising(c, w, h, dt, t, pal, balloon = false); 50L }
            Themes.Kind.BIRTHDAY -> { drawRising(c, w, h, dt, t, pal, balloon = true); 50L }
            Themes.Kind.HALLOWEEN -> { drawHalloween(c, w, h, dt, t, pal); 50L }
            Themes.Kind.JULY4 -> {
                val busy = drawFireworks(c, w, h, now, pal, 2500, 5000)
                if (busy) 42L else (nextBurst - now).coerceIn(42L, 5000L)
            }
        }
        if (running) postInvalidateDelayed(delay)
    }

    // ---- Christmas: a string of lights along the top, each bulb twinkling softly ----------------

    private fun drawLights(c: Canvas, t: Float) {
        val d = resources.displayMetrics.density
        stroke.color = 0xFF1C2B20.toInt(); stroke.strokeWidth = 2f * d
        c.drawPath(wire, stroke)
        val bw = height * 0.0085f; val bh = height * 0.014f
        for (i in bx.indices) {
            val lvl = 0.6f + 0.4f * sin(t * 1.6f + bp[i])
            val g = glows[bc[i]]
            if (g != null) {
                paint.alpha = (255 * lvl).toInt()
                c.drawBitmap(g, bx[i] - g.width / 2f, by[i] + bh * 0.9f - g.height / 2f, paint)
            }
            paint.alpha = 255
            paint.color = 0xFF2E3A30.toInt() // socket
            c.drawRect(bx[i] - bw * 0.45f, by[i], bx[i] + bw * 0.45f, by[i] + bh * 0.35f, paint)
            paint.color = bc[i]; paint.alpha = (150 + 105 * lvl).toInt()
            oval.set(bx[i] - bw / 2, by[i] + bh * 0.3f, bx[i] + bw / 2, by[i] + bh * 1.5f)
            c.drawOval(oval, paint)
        }
        paint.alpha = 255
    }

    // ---- Leaves and confetti drifting down -------------------------------------------------------

    private fun drawFalling(c: Canvas, w: Float, h: Float, dt: Float, t: Float, pal: IntArray, leafy: Boolean) {
        for (i in 0 until n) {
            py[i] += vy[i] * dt
            px[i] += (vx[i] + sin(t * 0.9f + ph[i]) * w * 0.012f) * dt
            rot[i] += vr[i] * dt
            if (py[i] > h + sz[i] * 2 || px[i] < -w * 0.1f || px[i] > w * 1.1f) spawnFalling(i, w, h, pal, false, leafy)
            paint.color = col[i]
            paint.alpha = if (leafy) 0xD8 else 0xE6
            c.save()
            c.translate(px[i], py[i]); c.rotate(rot[i])
            if (leafy) {
                c.scale(sz[i], sz[i]); c.drawPath(leaf, paint)
            } else {
                val flip = cos(t * 3f + ph[i]) // tumbling: the piece looks thinner as it turns
                c.drawRect(-sz[i] * 0.5f, -sz[i] * flip, sz[i] * 0.5f, sz[i] * flip, paint)
            }
            c.restore()
        }
    }

    // ---- Hearts and balloons drifting up ---------------------------------------------------------

    private fun drawRising(c: Canvas, w: Float, h: Float, dt: Float, t: Float, pal: IntArray, balloon: Boolean) {
        val d = resources.displayMetrics.density
        for (i in 0 until n) {
            py[i] += vy[i] * dt
            val x = px[i] + sin(t * vr[i] + ph[i]) * w * 0.012f
            if (py[i] < -sz[i] * 3) spawnRising(i, w, h, pal, false, balloon)
            // fade in from the bottom, out near the top
            val fade = ((h * 1.05f - py[i]) / (h * 0.15f)).coerceIn(0f, 1f) * ((py[i] + sz[i]) / (h * 0.12f)).coerceIn(0f, 1f)
            paint.color = col[i]
            if (balloon) {
                val bw = sz[i]; val bh = sz[i] * 1.22f
                stroke.color = 0x99DDE3EE.toInt(); stroke.strokeWidth = 1.2f * d; stroke.alpha = (0x99 * fade).toInt()
                path.reset(); path.moveTo(x, py[i] + bh / 2)
                path.quadTo(x + sin(t * 1.3f + ph[i]) * bw * 0.4f, py[i] + bh, x, py[i] + bh * 1.6f)
                c.drawPath(path, stroke)
                paint.alpha = (0xDC * fade).toInt()
                oval.set(x - bw / 2, py[i] - bh / 2, x + bw / 2, py[i] + bh / 2)
                c.drawOval(oval, paint)
                path.reset(); path.moveTo(x, py[i] + bh / 2 - 1); path.lineTo(x - bw * 0.07f, py[i] + bh / 2 + bw * 0.1f)
                path.lineTo(x + bw * 0.07f, py[i] + bh / 2 + bw * 0.1f); path.close()
                c.drawPath(path, paint) // knot
                paint.color = 0xFFFFFFFF.toInt(); paint.alpha = (0x55 * fade).toInt() // shine
                oval.set(x - bw * 0.3f, py[i] - bh * 0.34f, x - bw * 0.08f, py[i] - bh * 0.05f)
                c.drawOval(oval, paint)
            } else {
                paint.alpha = (0xB0 * fade).toInt()
                c.save(); c.translate(x, py[i]); c.rotate(sin(t * 0.8f + ph[i]) * 12f); c.scale(sz[i], sz[i])
                c.drawPath(heart, paint)
                c.restore()
            }
        }
    }

    // ---- Halloween: a low orange moon glow, two flickering jack-o'-lanterns, embers rising ------

    private fun drawHalloween(c: Canvas, w: Float, h: Float, dt: Float, t: Float, pal: IntArray) {
        moon?.let { paint.alpha = 255; c.drawBitmap(it, w * 0.80f - it.width / 2f, h * 0.18f - it.height / 2f, paint) }
        val top = lanternY - lanternH * 0.6f
        for (i in 0 until n) { // embers
            py[i] += vy[i] * dt
            val x = px[i] + sin(t * 1.3f + ph[i]) * lanternW * 0.15f
            if (py[i] < top - h * 0.3f) spawnEmber(i, w, h, pal, false)
            val fade = ((py[i] - (top - h * 0.3f)) / (h * 0.3f)).coerceIn(0f, 1f)
            paint.color = col[i]; paint.alpha = ((0.5f + 0.5f * sin(t * 6f + ph[i])) * 230 * fade).toInt()
            c.drawCircle(x, py[i], sz[i], paint)
        }
        val glow = pumpkinGlow
        for ((j, jack) in lanterns.withIndex()) {
            val p = j * 2.4f // each candle flickers on its own
            val f = (0.72f + 0.14f * sin(t * 2.1f + p) + 0.09f * sin(t * 5.3f + p * 1.7f) + 0.05f * sin(t * 11.7f + p * 3.1f)).coerceIn(0f, 1f)
            val cx = lanternX[j]
            if (glow != null) {
                paint.alpha = (255 * (0.3f + 0.45f * f)).toInt()
                c.drawBitmap(glow, cx - glow.width / 2f, lanternY - glow.height / 2f, paint)
            }
            paint.alpha = 255
            c.drawBitmap(jack.body, cx - jack.anchorX, lanternY - jack.anchorY, paint)
            paint.alpha = (255 * (0.4f + 0.6f * f)).toInt()
            c.drawBitmap(jack.lit, cx - jack.anchorX, lanternY - jack.anchorY, paint)
        }
        paint.alpha = 255
    }

    // ---- Fireworks: a burst every few seconds, then nothing to draw until the next ---------------

    /** Returns true while a burst is on screen. */
    private fun drawFireworks(c: Canvas, w: Float, h: Float, now: Long, pal: IntArray, minGap: Int, maxGap: Int): Boolean {
        if (now >= nextBurst) {
            val count = 34
            val dx = FloatArray(count); val dy = FloatArray(count)
            val reach = h * r(0.09f, 0.14f)
            for (j in 0 until count) {
                val a = (j.toFloat() / count) * 2f * PI.toFloat() + r(-0.08f, 0.08f)
                val s = reach * r(0.75f, 1f)
                dx[j] = cos(a) * s; dy[j] = sin(a) * s
            }
            bursts += Burst(r(0.12f, 0.88f) * w, r(0.08f, 0.32f) * h, pal[rnd.nextInt(pal.size)], now, dx, dy)
            nextBurst = now + minGap + rnd.nextInt(maxGap - minGap)
        }
        val life = 1700f
        val d = resources.displayMetrics.density
        val it = bursts.iterator()
        while (it.hasNext()) {
            val b = it.next()
            val age = (now - b.start) / life
            if (age >= 1f) { it.remove(); continue }
            val e = 1f - (1f - age) * (1f - age) * (1f - age) // eases out
            val drop = h * 0.05f * age * age // a little gravity
            paint.color = b.color; paint.alpha = (255 * (1f - age) * (1f - age)).toInt()
            stroke.color = b.color; stroke.alpha = (140 * (1f - age)).toInt(); stroke.strokeWidth = 1.6f * d
            for (j in b.dx.indices) {
                val x = b.x + b.dx[j] * e; val y = b.y + b.dy[j] * e + drop
                val tx = b.x + b.dx[j] * e * 0.82f; val ty = b.y + b.dy[j] * e * 0.82f + drop * 0.8f
                c.drawLine(tx, ty, x, y, stroke)
                c.drawCircle(x, y, 2.2f * d, paint)
            }
        }
        paint.alpha = 255
        return bursts.isNotEmpty()
    }
}
