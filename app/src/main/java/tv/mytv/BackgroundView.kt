package tv.mytv

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.ViewPropertyAnimator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * The Home background: one of a few drawn color presets, or a picture (a wallpaper, a photo of the
 * user's, or Plex artwork), always under a dark scrim so the text and rows stay readable.
 *
 * Layers, bottom to top: drawn preset · current picture · incoming picture · cottage effects · clouds · scrim · weather · theme.
 * The interface (text, tiles, tabs) is a separate layer above all of these.
 * A new picture fades in on the incoming layer; only that layer's opacity changes during the fade,
 * so nothing else on screen is redrawn, and the interface above stays put and usable.
 */
class BackgroundView(ctx: Context) : FrameLayout(ctx) {

    class Preset(val key: String, val name: String, val top: Int, val bottom: Int, val glows: List<Glow>)
    class Glow(val x: Float, val y: Float, val r: Float, val color: Int)

    companion object {
        val PRESETS = listOf(
            Preset("midnight", "Midnight", 0xFF0B1327.toInt(), 0xFF05080F.toInt(), listOf(
                Glow(0.78f, 0.10f, 0.75f, 0x8C2A4C8F.toInt()), Glow(0.15f, 1.05f, 0.6f, 0x5513254D))),
            Preset("dusk", "Dusk", 0xFF150C26.toInt(), 0xFF07050D.toInt(), listOf(
                Glow(0.74f, 0.32f, 0.55f, 0x80C2562E.toInt()), Glow(0.45f, 0.05f, 0.6f, 0x7A5A2A7A))),
            Preset("aurora", "Aurora", 0xFF041219.toInt(), 0xFF03070B.toInt(), listOf(
                Glow(0.70f, 0.05f, 0.65f, 0x801FA38A.toInt()), Glow(0.28f, 0.0f, 0.55f, 0x702C4FA8))),
            Preset("graphite", "Graphite", 0xFF17191E.toInt(), 0xFF0A0B0E.toInt(), listOf(
                Glow(0.80f, 0.08f, 0.70f, 0x663A3F4A))),
        )
    }

    private val base = PresetLayer(ctx)
    private val current = picLayer(ctx)
    private val incoming = picLayer(ctx)
    private val scrim = ScrimLayer(ctx)
    /** Rain, snow, fog and clouds over the picture. */
    val weather = WeatherLayer(ctx)
    /** Woodland Cottage animation (lights, glints, mist, seasonal particles), over the picture. */
    val cottage = CottageEffects(ctx)
    /** Seasonal decorations, over the weather. */
    val theme = ThemeLayer(ctx)
    private var fade: ViewPropertyAnimator? = null
    private var shown: Bitmap? = null

    init {
        addView(base, LayoutParams(-1, -1))
        addView(current, LayoutParams(-1, -1))
        addView(incoming, LayoutParams(-1, -1))
        addView(cottage, LayoutParams(-1, -1))
        addView(weather.sky, LayoutParams(-1, -1)) // clouds under the scrim, so the text over them stays readable
        addView(scrim, LayoutParams(-1, -1))
        addView(weather, LayoutParams(-1, -1)) // over the scrim, still under the whole interface
        addView(theme, LayoutParams(-1, -1))
        incoming.alpha = 0f
        weather.onChange = { cottage.weather(weather.condition, weather.windMph) }
        isFocusable = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
    }

    private fun picLayer(ctx: Context) = object : ImageView(ctx) {
        override fun hasOverlappingRendering() = false
    }.apply { scaleType = ImageView.ScaleType.CENTER_CROP } // fills 16:9 exactly; crops, never stretches

    val picture: Bitmap? get() = shown

    /** The darkening behind the interface; it fades out with the interface before the screen saver. */
    val scrimView: View get() = scrim

    fun setPreset(key: String) {
        finishFade()
        base.preset = PRESETS.firstOrNull { it.key == key } ?: PRESETS[0]
        base.invalidate()
        shown = null
        current.setImageDrawable(null)
        scrim.photo = false
    }

    /** Shows [b]; fades over [fadeMs] when there's already a picture on screen, otherwise at once. */
    fun setPicture(b: Bitmap?, fadeMs: Long = 0) {
        if (b == null) return
        if (b === shown) return
        finishFade()
        scrim.photo = true
        if (fadeMs <= 0 || shown == null || !isShown) {
            current.setImageBitmap(b)
            shown = b
            return
        }
        incoming.setImageBitmap(b)
        incoming.alpha = 0f
        shown = b
        fade = incoming.animate().alpha(1f).setDuration(fadeMs).setInterpolator(LinearInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { settle() }
            })
        fade?.start()
    }

    /** Ends a fade that's under way at its finished state (the newest picture fully shown). */
    private fun finishFade() {
        val f = fade ?: return
        fade = null
        f.setListener(null)
        f.cancel()
        settle()
    }

    /** The incoming picture becomes the current one in the same frame, so nothing flickers. */
    private fun settle() {
        fade = null
        val d = incoming.drawable ?: return
        current.setImageDrawable(d)
        incoming.alpha = 0f
        incoming.setImageDrawable(null)
    }

    /** The drawn color presets (used when no picture is set). */
    private class PresetLayer(ctx: Context) : View(ctx) {
        var preset = PRESETS[0]
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            paint.shader = LinearGradient(0f, 0f, 0f, h, preset.top, preset.bottom, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, paint)
            for (g in preset.glows) {
                paint.shader = RadialGradient(g.x * w, g.y * h, g.r * w, g.color, g.color and 0x00FFFFFF, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, paint)
            }
            paint.shader = null
        }
    }

    /** Darker on the left for the greeting, across the top for the tabs and clock, and toward the bottom for the rows. */
    private class ScrimLayer(ctx: Context) : View(ctx) {
        var photo = false
            set(v) { if (field != v) { field = v; invalidate() } }
        private val paint = Paint()

        override fun hasOverlappingRendering() = false

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val left = if (photo) 0xD9060A14.toInt() else 0x80060A14.toInt()
            paint.shader = LinearGradient(0f, 0f, w * 0.65f, 0f, left, 0x00060A14, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, paint)
            if (photo) {
                paint.shader = LinearGradient(0f, 0f, 0f, h * 0.22f, 0x99060A14.toInt(), 0x00060A14, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h * 0.22f, paint)
            }
            val bottom = if (photo) 0xF2060A14.toInt() else 0xB3060A14.toInt()
            paint.shader = LinearGradient(0f, h * 0.35f, 0f, h, 0x00060A14, bottom, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        }
    }
}
