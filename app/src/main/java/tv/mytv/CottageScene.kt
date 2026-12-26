package tv.mytv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The Woodland Cottage scene for the screen saver ([CottageDream]) and its preview screen.
 *
 * It uses the very same background view as Home (picture, cottage animation, weather, seasonal
 * decorations) with Home's darkening removed, so when Home fades its interface away just before the
 * screen saver starts, the screen saver opens on exactly what was already on screen. Only the clock
 * is new, and it fades in gently.
 */
class CottageScene(private val ctx: Context) {

    val root = FrameLayout(ctx).apply { setBackgroundColor(Color.BLACK) }
    private val bg = BackgroundView(ctx)
    private val clockLayer = FrameLayout(ctx)
    private val box = LinearLayout(ctx)
    private val time = TextView(ctx)
    private val date = TextView(ctx)
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var shown: Pair<Cottage.Set, Int>? = null
    private var loading = 0

    /** Time lapse: steps through all 24 pictures, a few seconds each (preview only). */
    var timelapse = false
    private var lapse = 0

    /** Hold one picture instead of following the date and time (preview only). */
    var fixed: Pair<Cottage.Set, Int>? = null

    /** Fade the clock in after the scene appears (the screen saver), rather than showing it at once. */
    var easeInClock = false

    init {
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
        bg.scrimView.alpha = 0f
        val d = ctx.resources.displayMetrics.density
        fun style(v: TextView, sp: Float, face: Typeface) {
            v.textSize = sp; v.typeface = face; v.setTextColor(Color.WHITE)
            v.setShadowLayer(10 * d, 0f, 2 * d, 0xAA000000.toInt())
        }
        style(time, 64f, Typeface.create("sans-serif-light", Typeface.NORMAL))
        style(date, 20f, Typeface.create("sans-serif", Typeface.NORMAL))
        date.alpha = 0.9f
        box.orientation = LinearLayout.VERTICAL
        box.addView(time); box.addView(date)
        // A soft shade behind the clock so it reads over busy branches.
        val shade = object : View(ctx) {
            private val p = Paint()
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                p.shader = RadialGradient(w * 0.32f, h * 0.42f, w * 0.62f,
                    intArrayOf(0x8C000000.toInt(), 0x40000000, 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            }
            override fun onDraw(c: Canvas) { c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p) }
        }
        clockLayer.addView(shade, FrameLayout.LayoutParams((620 * d).toInt(), (260 * d).toInt(), Gravity.TOP or Gravity.START))
        clockLayer.addView(box, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = (56 * d).toInt(); topMargin = (40 * d).toInt()
        })
        root.addView(clockLayer, FrameLayout.LayoutParams(-1, -1))
    }

    fun start() {
        if (running) return
        running = true
        bg.cottage.running = true
        bg.weather.running = true
        bg.theme.running = true
        applyWeatherAndTheme()
        if (easeInClock) {
            clockLayer.alpha = 0f
            clockLayer.animate().alpha(1f).setStartDelay(1_500).setDuration(3_000).start()
        }
        tickClock()
        if (timelapse) step() else showDue(0)
    }

    fun stop() {
        running = false
        bg.cottage.running = false
        bg.weather.running = false
        bg.theme.running = false
        handler.removeCallbacksAndMessages(null)
    }

    /** The same weather and seasonal decorations Home shows, following the same settings. */
    private fun applyWeatherAndTheme() {
        val r = Sky.cached(ctx)
        bg.weather.condition = if (Sky.effectsOn(ctx) && r != null) r.condition else Sky.Condition.CLEAR
        bg.weather.windMph = r?.windMph ?: 0
        bg.theme.kind = if (Themes.enabled(ctx)) Themes.forDate(ctx)?.kind else null
    }

    private fun showDue(fadeMs: Long) {
        if (!running) return
        val pick = fixed
        if (pick != null) { show(pick.first, pick.second, fadeMs); return }
        val n = Cottage.now(ctx)
        show(n.set, n.stage, fadeMs)
        val wait = (n.nextChange - System.currentTimeMillis()).coerceIn(1_000L, 30 * 60_000L) + 500
        handler.postDelayed({ applyWeatherAndTheme(); showDue(20_000) }, wait)
    }

    private fun step() {
        if (!running) return
        val sets = Cottage.Set.values()
        val i = lapse++ % (sets.size * 4)
        show(sets[i / 4], i % 4, 2_500)
        handler.postDelayed({ step() }, 7_000)
    }

    private fun show(set: Cottage.Set, stage: Int, fadeMs: Long) {
        if (shown == set to stage) return
        val f = Cottage.file(ctx, set, stage)
        if (f == null) { date.text = "Woodland Cottage pictures aren't on this TV yet."; return }
        val ticket = ++loading
        Images.file(f, ctx.resources.displayMetrics.widthPixels, fullColor = true) { b ->
            if (b == null || ticket != loading || !running) return@file
            shown = set to stage
            bg.weather.cloudColor = Cottage.cloudColor(stage)
            bg.setPicture(b, fadeMs)
            bg.cottage.show(set, stage, CottageEffects.Spots.find(b, stage), fadeMs)
            if (timelapse) date.text = "${set.label} · ${Cottage.STAGES[stage]}"
        }
    }

    private fun tickClock() {
        if (!running) return
        val now = LocalDateTime.now()
        time.text = now.format(DateTimeFormatter.ofPattern("h:mm"))
        if (!timelapse) {
            var line = now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d"))
            Sky.cached(ctx)?.let { if (Sky.showTemp(ctx)) line += "  ·  ${it.tempF}°" }
            date.text = line
        }
        handler.postDelayed({ tickClock() }, 60_000L - System.currentTimeMillis() % 60_000L + 50)
    }
}
