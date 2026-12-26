package tv.mytv

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A carved pumpkin, seen from a three-quarter view, drawn once with Canvas and cached.
 *
 * The pumpkin is a ribbed 3D surface (longitude u, latitude v), turned by [yawDeg] around its
 * vertical axis (-45° to +45°) and tipped slightly toward the viewer. The surface is drawn as a
 * shaded triangle mesh (per-vertex lighting, smoothly interpolated), then softened with gradient
 * passes for highlights, ambient and contact shadow. The face is defined on the surface itself, so
 * projecting it curves the mouth around the pumpkin and compresses the far side; the inner edge of
 * each cut is the same outline pushed inward by the rind's thickness, which shows the cut wall.
 *
 * Two bitmaps result: [body] (pumpkin, stem, shadow and the dark unlit cuts) and [lit] (the
 * candlelit cuts and the light spilling onto the rind), which the caller draws with a flickering
 * opacity. Drawn at 2x and filtered down for smooth edges. Sizes follow [size], the pumpkin's radius
 * in pixels, so it is resolution-independent.
 */
class JackOLantern(size: Float, yawDeg: Float, seed: Int) {

    val body: Bitmap
    val lit: Bitmap
    /** Where the pumpkin's center sits inside the bitmaps. */
    val anchorX: Float
    val anchorY: Float

    private val rnd = Random(seed)
    private val s1 = rnd.nextFloat() * 6.28f
    private val s2 = rnd.nextFloat() * 6.28f
    private val s3 = rnd.nextFloat() * 6.28f
    private val s4 = rnd.nextFloat() * 6.28f
    private val yaw = (yawDeg.coerceIn(-45f, 45f) * PI / 180).toFloat()
    private val pitch = 0.24f
    private val cy0 = cos(yaw); private val sy0 = sin(yaw)
    private val cp = cos(pitch); private val sp = sin(pitch)

    private val ss = 2f // drawn at 2x, then filtered down
    private val S = size * ss
    private val bw = (2.5f * S).toInt()
    private val bh = (2.35f * S).toInt()
    private val cx = bw / 2f
    private val cyc = 1.38f * S

    // Light from the upper left, in front.
    private val lx: Float; private val ly: Float; private val lz: Float
    private val hx: Float; private val hy: Float; private val hz: Float

    // ---- The surface ------------------------------------------------------------------------

    private val ribs = 10

    /** How deep the groove is at longitude u: 0 on a rib's crown, 1 in the crease. */
    private fun groove(u: Float): Float {
        val uw = u + 0.06f * sin(3 * u + s1) // ribs of slightly uneven width
        return ((1 - cos(ribs * uw)) / 2).pow(3)
    }

    /** A point on the pumpkin in its own frame: x right, y up, z toward its face. */
    private fun local(u: Float, v: Float, inset: Float, out: FloatArray) {
        val cv = cos(v)
        val lump = 1f + 0.035f * sin(u + s2) + 0.02f * sin(2 * u + s3) * cv
        val r = (1f - 0.085f * groove(u) * sqrt(max(cv, 0f))) * lump * (1f - inset)
        var y = 0.78f * sin(v) * (1f + 0.04f * sin(u + s4))
        val pole = exp(-((PI.toFloat() / 2 - abs(v)) / 0.32f).let { it * it })
        y -= sign(v) * (if (v > 0) 0.15f else 0.09f) * pole // dimples at the stem and the base
        if (y < -0.66f) y = -0.66f + (y + 0.66f) * 0.35f // a flatter base where it sits
        out[0] = r * cv * sin(u); out[1] = y * (1f - inset); out[2] = r * cv * cos(u)
    }

    /** Turns a local point into view space (yaw, then a slight tilt toward the viewer). */
    private fun view(p: FloatArray) {
        val x = p[0] * cy0 + p[2] * sy0
        val z = -p[0] * sy0 + p[2] * cy0
        val y = p[1]
        p[0] = x; p[1] = y * cp - z * sp; p[2] = y * sp + z * cp
    }

    private fun sx(x: Float) = cx + x * S
    private fun sy(y: Float) = cyc - y * S

    private val tmp = FloatArray(3)

    private fun drawBody(c: Canvas) {
        val nu = 96; val nv = 48
        val count = nu * (nv + 1)
        val px = FloatArray(count); val py = FloatArray(count); val pz = FloatArray(count)
        val us = FloatArray(nu) { -PI.toFloat() + 2 * PI.toFloat() * it / nu }
        val vs = FloatArray(nv + 1) { -PI.toFloat() / 2 + PI.toFloat() * it / nv }
        for (i in 0 until nu) for (j in 0..nv) {
            local(us[i], vs[j], 0f, tmp); view(tmp)
            val k = i * (nv + 1) + j
            px[k] = tmp[0]; py[k] = tmp[1]; pz[k] = tmp[2]
        }
        // Normals from neighboring points, and a lit color for every vertex.
        val col = IntArray(count); val nz = FloatArray(count)
        for (i in 0 until nu) for (j in 0..nv) {
            val k = i * (nv + 1) + j
            val ia = ((i + 1) % nu) * (nv + 1) + j; val ib = ((i - 1 + nu) % nu) * (nv + 1) + j
            val ja = i * (nv + 1) + min(j + 1, nv); val jb = i * (nv + 1) + max(j - 1, 0)
            val ux = px[ia] - px[ib]; val uy = py[ia] - py[ib]; val uz = pz[ia] - pz[ib]
            val vx = px[ja] - px[jb]; val vy = py[ja] - py[jb]; val vz = pz[ja] - pz[jb]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nzz = ux * vy - uy * vx
            var len = sqrt(nx * nx + ny * ny + nzz * nzz)
            if (len < 1e-6f) { // at the poles
                val top = vs[j] > 0
                nx = 0f; ny = if (top) cp else -cp; nzz = if (top) sp else -sp; len = 1f
            }
            nx /= len; ny /= len; nzz /= len
            if (nx * px[k] + ny * py[k] + nzz * pz[k] < 0) { nx = -nx; ny = -ny; nzz = -nzz }
            nz[k] = nzz
            col[k] = shade(nx, ny, nzz, groove(us[i]), vs[j])
        }
        // Triangles that face the viewer, far ones first.
        val tris = ArrayList<IntArray>(nu * nv * 2)
        val depth = ArrayList<Float>(nu * nv * 2)
        for (i in 0 until nu) for (j in 0 until nv) {
            val a = i * (nv + 1) + j; val b = ((i + 1) % nu) * (nv + 1) + j
            val d = b + 1; val e = a + 1
            for (t in arrayOf(intArrayOf(a, b, d), intArrayOf(a, d, e))) {
                if ((nz[t[0]] + nz[t[1]] + nz[t[2]]) / 3f < -0.05f) continue
                tris += t; depth += (pz[t[0]] + pz[t[1]] + pz[t[2]]) / 3f
            }
        }
        val order = tris.indices.sortedBy { depth[it] }
        val verts = FloatArray(order.size * 6); val colors = IntArray(order.size * 3)
        var vi = 0; var ci = 0
        for (o in order) for (k in tris[o]) {
            verts[vi++] = sx(px[k]); verts[vi++] = sy(py[k]); colors[ci++] = col[k]
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, verts.size, verts, 0, null, 0, colors, 0, null, 0, 0, Paint(Paint.ANTI_ALIAS_FLAG))

        // Soft passes over the body only (SRC_ATOP keeps them inside its outline).
        val atop = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
        atop.shader = LinearGradient(0f, sy(0.1f), 0f, sy(-0.8f), 0x00000000, 0x70120500, Shader.TileMode.CLAMP) // ambient shadow underneath
        c.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), atop)
        atop.shader = RadialGradient(sx(-0.38f), sy(0.34f), 0.62f * S, 0x30FFF3E0, 0x00FFF3E0, Shader.TileMode.CLAMP) // broad sheen
        c.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), atop)
        atop.shader = null

        drawStem(c)
    }

    /** Diffuse light, a little sheen, darker creases, a deeper tone toward the edges and the top. */
    private fun shade(nx: Float, ny: Float, nz: Float, g: Float, v: Float): Int {
        val diff = max(0f, nx * lx + ny * ly + nz * lz)
        val spec = max(0f, nx * hx + ny * hy + nz * hz).pow(28) * 0.22f
        val rim = 0.55f + 0.45f * sqrt(max(nz, 0f))
        val top = ((v - 1.0f) / 0.5f).coerceIn(0f, 1f) // toward the stem: browner
        var r = lerp(0.95f, 0.60f, g); var gg = lerp(0.47f, 0.22f, g); var b = lerp(0.09f, 0.04f, g)
        r = lerp(r, 0.72f, top * 0.5f); gg = lerp(gg, 0.42f, top * 0.5f); b = lerp(b, 0.12f, top * 0.5f)
        val l = (0.26f + 0.80f * diff) * rim
        return Color.rgb(clamp(r * l + spec), clamp(gg * l + spec * 0.9f), clamp(b * l + spec * 0.7f))
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun clamp(f: Float) = (f.coerceIn(0f, 1f) * 255).toInt()

    private fun drawStem(c: Canvas) {
        local(0f, PI.toFloat() / 2, 0f, tmp); view(tmp)
        val bx = sx(tmp[0]); val by = sy(tmp[1]) + 0.03f * S
        val lean = (if (yaw >= 0) -1f else 1f) * 0.16f * S
        val tx = bx + lean; val ty = by - 0.44f * S
        val w0 = 0.12f * S; val w1 = 0.065f * S
        // a dark hollow where the stem meets the dimple
        val ao = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            shader = RadialGradient(bx, by, 0.26f * S, 0x66140600, 0x00140600, Shader.TileMode.CLAMP)
        }
        c.drawCircle(bx, by, 0.26f * S, ao)
        val path = Path().apply {
            moveTo(bx - w0 * 1.35f, by + 0.02f * S) // flared base
            quadTo(bx - w0 * 0.8f, by - 0.08f * S, bx - w0 * 0.85f, by - 0.12f * S)
            quadTo(bx - w0 + lean * 0.2f, by - 0.34f * S, tx - w1, ty)
            lineTo(tx + w1, ty + 0.02f * S)
            quadTo(bx + w0 + lean * 0.35f, by - 0.30f * S, bx + w0 * 0.85f, by - 0.12f * S)
            quadTo(bx + w0 * 0.8f, by - 0.08f * S, bx + w0 * 1.35f, by + 0.02f * S)
            quadTo(bx, by + 0.07f * S, bx - w0 * 1.35f, by + 0.02f * S)
            close()
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(bx - w0 * 1.3f, 0f, bx + w0 * 1.3f, 0f,
            intArrayOf(0xFF2C2810.toInt(), 0xFF6E6334.toInt(), 0xFF948654.toInt(), 0xFF5A5028.toInt(), 0xFF26220E.toInt()),
            floatArrayOf(0f, 0.32f, 0.45f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        // fibrous grooves along the stem
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.012f * S; color = 0x40201C08 }
        for (f in floatArrayOf(-0.45f, 0.05f, 0.5f)) {
            val l = Path().apply {
                moveTo(bx + f * w0, by - 0.06f * S)
                quadTo(bx + f * w0 + lean * 0.25f, by - 0.30f * S, tx + f * w1, ty + 0.03f * S)
            }
            c.drawPath(l, line)
        }
        // the dry cut end
        p.shader = null; p.color = 0xFF4E4422.toInt()
        c.save(); c.translate(tx, ty + 0.01f * S); c.scale(1f, 0.42f)
        c.drawCircle(0f, 0f, w1 * 1.05f, p)
        p.color = 0xFF8C7C4A.toInt(); c.drawCircle(-w1 * 0.1f, -w1 * 0.1f, w1 * 0.7f, p)
        c.restore()
    }

    private fun drawContactShadow(c: Canvas) {
        local(0f, -PI.toFloat() / 2, 0f, tmp); view(tmp)
        val gx = sx(tmp[0]); val gy = sy(tmp[1]) - 0.02f * S
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1.05f * S, intArrayOf(0xAA000000.toInt(), 0x55000000, 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        c.save(); c.translate(gx, gy); c.scale(1f, 0.2f)
        c.drawCircle(0f, 0f, 1.05f * S, p)
        c.restore()
    }

    // ---- The carved face ----------------------------------------------------------------------

    /** Eyes, nose and mouth as outlines on the surface, in (u, v) radians around the face's center. */
    private val features: List<FloatArray> = listOf(
        floatArrayOf(-0.44f, 0.21f, -0.31f, 0.44f, -0.13f, 0.19f, -0.27f, 0.17f),               // left eye
        floatArrayOf(0.12f, 0.20f, 0.29f, 0.45f, 0.43f, 0.17f, 0.27f, 0.16f),                    // right eye
        floatArrayOf(-0.07f, 0.03f, 0.0f, 0.15f, 0.07f, 0.02f, 0.0f, 0.04f),                     // nose
        floatArrayOf(                                                                             // mouth
            -0.54f, -0.02f, -0.40f, -0.11f, -0.30f, -0.12f, -0.27f, -0.03f, -0.19f, -0.04f, -0.16f, -0.13f,
            0.05f, -0.14f, 0.09f, -0.04f, 0.17f, -0.04f, 0.20f, -0.13f, 0.37f, -0.11f, 0.53f, 0.0f,
            0.43f, -0.19f, 0.24f, -0.30f, 0.10f, -0.27f, 0.06f, -0.20f, -0.02f, -0.20f, -0.06f, -0.28f,
            -0.25f, -0.32f, -0.44f, -0.20f,
        ),
    )
    private val faceV = 0.04f
    private val rind = 0.065f
    private val faceScale = 1.25f

    /** An outline on the surface, its straight edges split up so they bend with the pumpkin. */
    private fun projected(f: FloatArray, inset: Float): Path {
        val path = Path()
        val n = f.size / 2
        var first = true
        for (i in 0 until n) {
            val u0 = f[i * 2]; val v0 = f[i * 2 + 1]
            val u1 = f[((i + 1) % n) * 2]; val v1 = f[((i + 1) % n) * 2 + 1]
            val steps = max(1, (sqrt((u1 - u0) * (u1 - u0) + (v1 - v0) * (v1 - v0)) * faceScale / 0.025f).toInt())
            for (s in 0 until steps) {
                val t = s.toFloat() / steps
                local((u0 + (u1 - u0) * t) * faceScale, faceV + (v0 + (v1 - v0) * t) * faceScale, inset, tmp); view(tmp)
                if (first) { path.moveTo(sx(tmp[0]), sy(tmp[1])); first = false } else path.lineTo(sx(tmp[0]), sy(tmp[1]))
            }
        }
        path.close()
        return path
    }

    private fun drawFace(body: Canvas, lit: Canvas) {
        val outer = features.map { projected(it, 0f) }
        val inner = features.map { projected(it, rind) }
        val through = outer.indices.map { Path().apply { op(outer[it], inner[it], Path.Op.INTERSECT) } }
        local(0f, -0.2f, 0.6f, tmp); view(tmp) // the candle, low inside
        val candleX = sx(tmp[0]); val candleY = sy(tmp[1])
        local(0f, faceV + 0.5f * faceScale, 0f, tmp); view(tmp); val topY = sy(tmp[1])
        local(0f, faceV - 0.36f * faceScale, 0f, tmp); view(tmp); val botY = sy(tmp[1])

        // Unlit: the cut walls in shadow, and a dark hollow behind.
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, topY, 0f, botY, 0xFF4A220A.toInt(), 0xFF6E3612.toInt(), Shader.TileMode.CLAMP)
        outer.forEach { body.drawPath(it, p) }
        p.shader = RadialGradient(candleX, candleY, 0.9f * S, 0xFF3A1606.toInt(), 0xFF140602.toInt(), Shader.TileMode.CLAMP)
        through.forEach { body.drawPath(it, p) }

        // Lit: candlelight spilling onto the rind around each cut, the bright cut walls, the glowing inside.
        val spill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66FF9A30
            maskFilter = BlurMaskFilter(0.07f * S, BlurMaskFilter.Blur.NORMAL)
        }
        outer.forEach { lit.drawPath(it, spill) }
        p.shader = LinearGradient(0f, topY, 0f, botY, 0xFFF2A245.toInt(), 0xFFB8601E.toInt(), Shader.TileMode.CLAMP)
        outer.forEach { lit.drawPath(it, p) }
        p.shader = RadialGradient(candleX, candleY, 1.15f * S,
            intArrayOf(0xFFFFFBE0.toInt(), 0xFFFFDA6A.toInt(), 0xFFFFA530.toInt(), 0xFFD8661A.toInt()),
            floatArrayOf(0f, 0.4f, 0.75f, 1f), Shader.TileMode.CLAMP)
        through.forEach { lit.drawPath(it, p) }
        // a recessed shadow under the top edge of each opening, where the rind overhangs
        val lip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.035f * S; color = 0x55401808
            maskFilter = BlurMaskFilter(0.02f * S, BlurMaskFilter.Blur.NORMAL)
        }
        through.forEach { t -> lit.save(); lit.clipPath(t); lit.translate(0f, -0.015f * S); lit.drawPath(t, lip); lit.restore() }
    }

    // Runs last, so every property above is set before drawing starts.
    init {
        var a = -0.45f; var b = 0.55f; var c = 0.70f
        var n = sqrt(a * a + b * b + c * c); a /= n; b /= n; c /= n
        lx = a; ly = b; lz = c
        var p = a; var q = b; var r = c + 1f // half-vector with the view direction (0,0,1)
        n = sqrt(p * p + q * q + r * r); p /= n; q /= n; r /= n
        hx = p; hy = q; hz = r

        val big = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val shape = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        drawBody(Canvas(shape))
        val bigLit = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        drawFace(Canvas(shape), Canvas(bigLit))
        // Keep the light on the pumpkin: mask the lit layer by the body's shape.
        Canvas(bigLit).drawBitmap(shape, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        val bc = Canvas(big)
        drawContactShadow(bc)
        bc.drawBitmap(shape, 0f, 0f, null)
        shape.recycle()

        val w = (bw / ss).toInt(); val h = (bh / ss).toInt()
        body = Bitmap.createScaledBitmap(big, w, h, true)
        lit = Bitmap.createScaledBitmap(bigLit, w, h, true)
        big.recycle(); bigLit.recycle()
        anchorX = cx / ss; anchorY = cyc / ss
    }
}
