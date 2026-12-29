package tv.mytv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Animation drawn over a single-layer Woodland Cottage picture.
 *
 * The picture is looked at once when it loads ([Spots.find]) to find, by color alone:
 *  - warm lights (windows, lanterns, jack-o'-lanterns, string lights), which then flicker;
 *  - bright cool highlights low in the picture (water, ice, snow), which then glint;
 *  - clear night sky, where faint stars twinkle.
 * On top come the season's particles and a slow drifting mist, all following the real weather
 * ([weather]): falling snow comes only from the weather layer when it is actually snowing; leaves
 * and petals fall only when it's windy; fireflies only on dry, fairly calm evenings; floating dust
 * and stars only when the sky is clear; glints dim under a grey sky; mist thickens in fog and rain.
 * Nothing in the picture itself moves, so nothing can uncover unpainted background.
 */
class CottageEffects(ctx: Context) : View(ctx) {

    /** Positions found in one picture, as fractions of its width and height. */
    class Spots(val lights: FloatArray, val lightSize: FloatArray, val glints: FloatArray, val sky: FloatArray) {
        companion object {
            private const val GW = 192
            private const val GH = 108

            fun find(picture: Bitmap, stage: Int): Spots {
                val small = Bitmap.createScaledBitmap(picture, GW, GH, true)
                val px = IntArray(GW * GH)
                small.getPixels(px, 0, GW, 0, 0, GW, GH)
                if (small !== picture) small.recycle()
                val lum = FloatArray(px.size) { val c = px[it]; 0.3f * Color.red(c) + 0.59f * Color.green(c) + 0.11f * Color.blue(c) }
                fun around(x: Int, y: Int, r: Int): Float {
                    var s = 0f; var n = 0
                    for (yy in max(0, y - r)..min(GH - 1, y + r)) for (xx in max(0, x - r)..min(GW - 1, x + r)) { s += lum[yy * GW + xx]; n++ }
                    return s / n
                }
                val rnd = Random(px.size + px[px.size / 2])

                // Warm lights: bright, yellow-orange, and clearly brighter than their surroundings.
                // By day nothing is lit, so only dawn, dusk and night pictures get them.
                val lights = ArrayList<Float>(); val sizes = ArrayList<Float>()
                if (stage != Cottage.DAY) {
                    val cand = ArrayList<IntArray>()
                    for (y in 2 until GH - 2) for (x in 2 until GW - 2) {
                        val c = px[y * GW + x]; val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                        if (r >= 205 && g >= 135 && b <= 140 && r - b >= 95 && lum[y * GW + x] - around(x, y, 3) >= 28)
                            cand += intArrayOf(x, y, (lum[y * GW + x]).toInt())
                    }
                    cand.sortByDescending { it[2] }
                    val taken = ArrayList<IntArray>()
                    for (c in cand) {
                        val near = taken.firstOrNull { abs(it[0] - c[0]) <= 3 && abs(it[1] - c[1]) <= 3 }
                        if (near != null) { near[2]++; continue }
                        taken += intArrayOf(c[0], c[1], 1)
                        if (taken.size >= 48) break
                    }
                    for (t in taken) { lights += (t[0] + 0.5f) / GW; lights += (t[1] + 0.5f) / GH; sizes += min(1f, 0.45f + t[2] / 8f) }
                }

                // Glints: small cool-white highlights in the lower part of the picture.
                val glintCand = ArrayList<Int>()
                for (y in (GH * 0.55f).toInt() until GH - 1) for (x in 1 until GW - 1) {
                    val i = y * GW + x; val c = px[i]
                    if (lum[i] >= 150 && Color.blue(c) >= Color.red(c) - 6 && lum[i] - around(x, y, 2) >= 22) glintCand += i
                }
                glintCand.shuffle(rnd)
                val glints = FloatArray(min(70, glintCand.size) * 2)
                for (k in 0 until glints.size / 2) { val i = glintCand[k]; glints[k * 2] = (i % GW + rnd.nextFloat()) / GW; glints[k * 2 + 1] = (i / GW + rnd.nextFloat()) / GH }

                // Night sky: dark blue and smooth, in the upper part.
                val skyCand = ArrayList<Int>()
                if (stage == Cottage.NIGHT) for (y in 1 until (GH * 0.42f).toInt()) for (x in 1 until GW - 1) {
                    val i = y * GW + x; val c = px[i]
                    if (lum[i] < 70 && Color.blue(c) > Color.red(c) + 18 && abs(lum[i] - around(x, y, 1)) < 5) skyCand += i
                }
                skyCand.shuffle(rnd)
                val sky = FloatArray(min(55, skyCand.size) * 2)
                for (k in 0 until sky.size / 2) { val i = skyCand[k]; sky[k * 2] = (i % GW + rnd.nextFloat()) / GW; sky[k * 2 + 1] = (i / GW + rnd.nextFloat()) / GH }

                return Spots(lights.toFloatArray(), sizes.toFloatArray(), glints, sky)
            }
        }
    }

    private enum class Fall { NONE, LEAVES, PETALS, FIREFLIES, MOTES }

    /** Wind (mph) from which leaves and petals start to blow down. */
    private val WINDY_LEAVES = 10
    private val WINDY_PETALS = 8

    private var sky = Sky.Condition.CLEAR
    private var wind = 0
    private val wet get() = sky in setOf(Sky.Condition.DRIZZLE, Sky.Condition.RAIN, Sky.Condition.HEAVY_RAIN, Sky.Condition.STORM)
    private val snowing get() = sky == Sky.Condition.SNOW || sky == Sky.Condition.HEAVY_SNOW
    private val clearSky get() = sky == Sky.Condition.CLEAR || sky == Sky.Condition.CLOUDY

    /** The current weather (CLEAR and 0 when unknown or weather effects are off). */
    fun weather(condition: Sky.Condition, windMph: Int) {
        if (condition == sky && windMph == wind) return
        sky = condition; wind = windMph.coerceAtLeast(0)
        val newFall = fallFor(set, stage)
        if (newFall != fall || count() != px.size) { fall = newFall; seed() }
        invalidate()
    }

    var running = false
        set(v) { field = v; if (v) invalidate() }

    private var set = Cottage.Set.WINTER
    private var stage = Cottage.DAY
    private var spots: Spots? = null
    private var oldSpots: Spots? = null
    private var spotsSince = 0L
    private var fadeMs = 1L

    private var fall = Fall.NONE
    private var px = FloatArray(0); private var py = FloatArray(0); private var pz = FloatArray(0)
    private var pa = FloatArray(0); private var pv = FloatArray(0); private var pc = IntArray(0)

    private val rnd = Random(20261224)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG)
    private val add = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val leaf = Path()
    private val src = Rect(); private val dst = RectF()

    private var warmGlow: Bitmap? = null
    private var flyGlow: Bitmap? = null
    private var fogBlob: Bitmap? = null
    private var last = 0L

    /** Shows a new picture's set, time of day and spots, crossfading old spots out over [fadeMs]. */
    fun show(set: Cottage.Set, stage: Int, spots: Spots, fadeMs: Long) {
        val newFall = fallFor(set, stage)
        oldSpots = this.spots; this.spots = spots
        spotsSince = SystemClock.uptimeMillis(); this.fadeMs = max(1L, fadeMs)
        this.set = set; this.stage = stage
        if (newFall != fall || px.isEmpty()) { fall = newFall; seed() }
        invalidate()
    }

    /** Nothing at all (another background is showing). */
    fun clear() {
        spots = null; oldSpots = null; fall = Fall.NONE; px = FloatArray(0)
        invalidate()
    }

    private fun fallFor(set: Cottage.Set, stage: Int): Fall {
        val fireflies = !wet && !snowing && sky != Sky.Condition.FOG && wind < 15
        return when (set) {
            Cottage.Set.WINTER, Cottage.Set.CHRISTMAS -> Fall.NONE // snow falls only when it really snows (WeatherLayer)
            Cottage.Set.AUTUMN, Cottage.Set.HALLOWEEN -> if (wind >= WINDY_LEAVES && !snowing) Fall.LEAVES else Fall.NONE
            Cottage.Set.SPRING -> when {
                stage == Cottage.NIGHT -> if (fireflies) Fall.FIREFLIES else Fall.NONE
                wind >= WINDY_PETALS && !wet && !snowing -> Fall.PETALS
                else -> Fall.NONE
            }
            Cottage.Set.SUMMER -> when {
                stage == Cottage.DUSK || stage == Cottage.NIGHT -> if (fireflies) Fall.FIREFLIES else Fall.NONE
                clearSky -> Fall.MOTES
                else -> Fall.NONE
            }
        }
    }

    /** Leaves and petals: more the harder it blows (a breeze brings a few, a gale a flurry). */
    private fun windy(base: Int, from: Int) = (base * (0.6f + (wind - from).coerceIn(0, 20) / 10f)).toInt()

    private fun count() = when (fall) {
        Fall.LEAVES -> windy(16, WINDY_LEAVES); Fall.PETALS -> windy(18, WINDY_PETALS)
        Fall.FIREFLIES -> if (set == Cottage.Set.SPRING) 14 else 34
        Fall.MOTES -> 24; Fall.NONE -> 0
    }

    private fun seed() {
        val n = count()
        px = FloatArray(n) { rnd.nextFloat() }; py = FloatArray(n) { rnd.nextFloat() }
        pz = FloatArray(n) { 0.35f + 0.65f * rnd.nextFloat() }      // depth: size and speed
        pa = FloatArray(n) { rnd.nextFloat() * 2f * PI.toFloat() }  // phase
        pv = FloatArray(n) { rnd.nextFloat() * 2f - 1f }            // spin / wander
        val leafColors = intArrayOf(0xFFE8731E.toInt(), 0xFFC9461B.toInt(), 0xFFF2B636.toInt(), 0xFFA8341A.toInt(), 0xFFD9902A.toInt())
        val petalColors = intArrayOf(0xFFFFD6E4.toInt(), 0xFFFFFFFF.toInt(), 0xFFF7B8CF.toInt())
        pc = IntArray(n) { if (fall == Fall.LEAVES) leafColors[rnd.nextInt(leafColors.size)] else petalColors[rnd.nextInt(petalColors.size)] }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val r = h / 1080f
        warmGlow = glow((90 * r).toInt().coerceAtLeast(8), 0xFFFFB35C.toInt())
        flyGlow = glow((34 * r).toInt().coerceAtLeast(6), 0xFFE6FF7A.toInt())
        fogBlob = glow(128, 0xFFDDE6F5.toInt())
        leaf.reset()
        leaf.moveTo(0f, -1f); leaf.cubicTo(0.75f, -0.55f, 0.6f, 0.45f, 0f, 1f); leaf.cubicTo(-0.6f, 0.45f, -0.75f, -0.55f, 0f, -1f); leaf.close()
    }

    private fun glow(size: Int, color: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); val r = size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val clear = color and 0x00FFFFFF
        p.shader = RadialGradient(r, r, r, intArrayOf(color, (color and 0x00FFFFFF) or 0x66000000, clear), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(r, r, r, p)
        return b
    }

    override fun onDraw(c: Canvas) {
        if (!running || width == 0 || (spots == null && fall == Fall.NONE)) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.04f else min(0.1f, (now - last) / 1000f)
        last = now
        val t = now / 1000f
        val w = width.toFloat(); val h = height.toFloat()
        val k = ((now - spotsSince).toFloat() / fadeMs).coerceIn(0f, 1f)

        drawMist(c, t, w, h)
        oldSpots?.let { if (k < 1f) drawSpots(c, it, 1f - k, t, w, h) }
        spots?.let { drawSpots(c, it, k, t, w, h) }
        drawFall(c, dt, t, w, h)

        postInvalidateDelayed(if (fall == Fall.NONE || fall == Fall.LEAVES) 50L else 42L)
    }

    private fun drawSpots(c: Canvas, s: Spots, fade: Float, t: Float, w: Float, h: Float) {
        // Flickering warm lights.
        warmGlow?.let { g ->
            val base = if (stage == Cottage.NIGHT) 0.85f else 0.6f
            for (i in 0 until s.lights.size / 2) {
                val p = i * 1.7f
                val f = 0.55f + 0.2f * sin(2.3f * t + p) + 0.15f * sin(6.1f * t + 2.1f * p) + 0.1f * sin(13.7f * t + 0.7f * p)
                val r = g.width * 0.5f * s.lightSize[i]
                val x = s.lights[i * 2] * w; val y = s.lights[i * 2 + 1] * h
                add.alpha = (255 * base * f * fade).toInt().coerceIn(0, 255)
                dst.set(x - r, y - r, x + r, y + r)
                c.drawBitmap(g, null, dst, add)
            }
        }
        // Glints on water, ice and snow: each one briefly flashes now and then. They need light:
        // fainter under a grey sky, none in rain, snow or fog.
        val unit = h / 1080f
        val shine = when {
            clearSky -> 1f
            sky == Sky.Condition.OVERCAST -> 0.4f
            else -> 0f
        }
        if (shine > 0f) for (i in 0 until s.glints.size / 2) {
            val cycle = 3.5f + (i % 7) * 0.6f
            val ph = ((t + i * 0.731f) % cycle) / 0.9f
            if (ph >= 1f) continue
            val a = sin(ph * PI.toFloat())
            val x = s.glints[i * 2] * w; val y = s.glints[i * 2 + 1] * h
            val len = (5f + 4f * (i % 3)) * unit * a
            dot.color = Color.WHITE; dot.alpha = (230 * a * fade * shine).toInt(); dot.strokeWidth = 1.6f * unit
            c.drawLine(x - len, y, x + len, y, dot); c.drawLine(x, y - len, x, y + len, dot)
            c.drawCircle(x, y, 1.8f * unit, dot)
        }
        // Faint twinkling stars in clear night sky (hidden when clouds cover it).
        if (clearSky) for (i in 0 until s.sky.size / 2) {
            val a = 0.5f + 0.5f * sin(t * (0.8f + (i % 5) * 0.35f) + i * 2.3f)
            dot.color = 0xFFEAF0FF.toInt(); dot.alpha = (40 + 170 * a * a * fade).toInt().coerceIn(0, 255)
            c.drawCircle(s.sky[i * 2] * w, s.sky[i * 2 + 1] * h, (0.9f + 0.9f * (i % 3) / 2f) * unit, dot)
        }
    }

    /** Two or three slow, faint mist banks low across the forest floor, strongest at dawn and night. */
    private fun drawMist(c: Canvas, t: Float, w: Float, h: Float) {
        val g = fogBlob ?: return
        val base = when (stage) { Cottage.DAWN -> 0.32f; Cottage.NIGHT -> 0.2f; Cottage.DUSK -> 0.16f; else -> 0.1f }
        val strength = when {
            sky == Sky.Condition.FOG -> base + 0.25f
            wet -> base + 0.08f
            else -> base
        }
        for (i in 0 until 5) {
            val speed = 0.006f + 0.003f * i
            val x = (((t * speed + i * 0.29f) % 1.4f) - 0.2f) * w
            val y = h * (0.6f + 0.035f * i)
            val rw = w * (0.22f + 0.05f * (i % 3)); val rh = h * 0.055f
            bmp.alpha = (255 * strength * (0.7f + 0.3f * sin(t * 0.21f + i))).toInt()
            dst.set(x - rw, y - rh, x + rw, y + rh)
            c.drawBitmap(g, null, dst, bmp)
        }
    }

    private fun drawFall(c: Canvas, dt: Float, t: Float, w: Float, h: Float) {
        val unit = h / 1080f
        val dim = when (stage) { Cottage.DAY -> 1f; Cottage.DAWN -> 0.85f; Cottage.DUSK -> 0.78f; else -> 0.55f }
        when (fall) {
            Fall.LEAVES, Fall.PETALS -> {
                val petals = fall == Fall.PETALS
                // Carried sideways by the wind: a 10 mph breeze drifts them, 30 mph sends them flying.
                val push = 0.012f * (wind / 10f).coerceIn(0.5f, 3f)
                for (i in px.indices) {
                    py[i] += dt * (if (petals) 0.018f + 0.02f * pz[i] else 0.03f + 0.035f * pz[i])
                    px[i] += dt * ((if (petals) 0.6f else 1f) * push * (0.6f + 0.8f * pz[i]) + 0.03f * sin(t * 0.9f + pa[i]))
                    if (py[i] > 1.05f) { py[i] = -0.05f; px[i] = rnd.nextFloat() }
                    val s = (if (petals) 5f else 11f) * (0.6f + 0.6f * pz[i]) * unit
                    dot.color = shade(pc[i], dim); dot.alpha = if (petals) 220 else 235
                    c.save()
                    c.translate(wrap(px[i]) * w, py[i] * h)
                    c.rotate(t * 60f * pv[i] + pa[i] * 57f)
                    c.scale(s * (0.4f + 0.6f * abs(cos(t * 1.7f + pa[i]))), s)  // tumbling
                    c.drawPath(leaf, dot)
                    c.restore()
                }
            }
            Fall.FIREFLIES -> flyGlow?.let { g ->
                for (i in px.indices) {
                    px[i] += dt * 0.01f * sin(t * 0.37f + pa[i] * 3f)
                    py[i] += dt * 0.008f * cos(t * 0.29f + pa[i] * 2f)
                    val y = 0.45f + 0.5f * wrap(py[i])
                    val on = sin(t * (0.6f + 0.25f * pz[i]) + pa[i])
                    if (on <= 0.2f) continue
                    add.alpha = (255 * ((on - 0.2f) / 0.8f)).toInt()
                    val r = g.width * 0.5f * (0.6f + 0.5f * pz[i])
                    val x = wrap(px[i]) * w
                    dst.set(x - r, y * h - r, x + r, y * h + r)
                    c.drawBitmap(g, null, dst, add)
                }
            }
            Fall.MOTES -> {
                dot.color = 0xFFFFF4C8.toInt()
                for (i in px.indices) {
                    px[i] += dt * 0.006f * sin(t * 0.3f + pa[i])
                    py[i] -= dt * (0.004f + 0.006f * pz[i])
                    if (py[i] < -0.02f) { py[i] = 1.02f; px[i] = rnd.nextFloat() }
                    dot.alpha = (60 + 90 * (0.5f + 0.5f * sin(t * 1.3f + pa[i]))).toInt()
                    c.drawCircle(wrap(px[i]) * w, py[i] * h, (1.3f + 1.6f * pz[i]) * unit, dot)
                }
            }
            Fall.NONE -> {}
        }
    }

    private fun wrap(v: Float) = ((v % 1f) + 1f) % 1f

    private fun shade(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())
}
