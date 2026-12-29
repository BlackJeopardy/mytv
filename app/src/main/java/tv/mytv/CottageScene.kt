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
 * The screen saver's scene ([CottageDream]) and its preview screen: any Home background, as [Saver]
 * picks (by default the same one Home shows).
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

    /** Use this weather instead of the real reading (preview only): condition and wind in mph. */
    var forcedWeather: Pair<Sky.Condition, Int>? = null

    /** Show this scene regardless of the setting (preview only). */
    var forcedChoice: String? = null

    /** The background being shown: "cottage", "mist", "timeofday", "photo", "plex" or a preset. */
    private var key = "cottage"
    private var shownMist = -1
    private var shownSlot = -1
    private var plexArt: List<String> = emptyList()
    private var plexAt = 0L
    private var plexNext = 0

    /** Fade the clock in after the scene appears (the screen saver), rather than showing it at once. */
    var easeInClock = false

    init {
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
        bg.scrimView.alpha = 0f
        bg.weather.cloudStrength = 0.6f // no scrim here, so lighter clouds: a haze, not a white band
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
        // A soft shade behind the clock so it reads over busy branches. It's a full-screen layer with
        // an oval that fades to nothing well inside it: a shade cut off by its edge shows as a
        // straight line on a smooth sky.
        val shade = object : View(ctx) {
            private val p = Paint()
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                val cx = 200 * d; val cy = 110 * d; val r = 400 * d
                p.shader = RadialGradient(cx, cy, r,
                    intArrayOf(0x8C000000.toInt(), 0x40000000, 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(android.graphics.Matrix().apply { setScale(1f, 0.5f, cx, cy) })
                }
            }
            override fun onDraw(c: Canvas) { c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p) }
        }
        clockLayer.addView(shade, FrameLayout.LayoutParams(-1, -1))
        clockLayer.addView(box, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = (56 * d).toInt(); topMargin = (40 * d).toInt()
        })
        root.addView(clockLayer, FrameLayout.LayoutParams(-1, -1))
    }

    fun start() {
        if (running) return
        running = true
        key = Saver.sceneKey(ctx, forcedChoice ?: Saver.choice(ctx))
        shown = null; shownMist = -1; shownSlot = -1
        if (key != "cottage") bg.cottage.clear()
        bg.cottage.running = true
        bg.weather.running = true
        bg.theme.running = true
        applyWeatherAndTheme()
        if (easeInClock) {
            clockLayer.alpha = 0f
            clockLayer.animate().alpha(1f).setStartDelay(1_500).setDuration(3_000).start()
        }
        tickClock()
        if (timelapse && key == "cottage") step() else showDue(0)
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
        val f = forcedWeather
        bg.weather.condition = f?.first ?: if (Sky.effectsOn(ctx) && r != null) r.condition else Sky.Condition.CLEAR
        bg.weather.windMph = f?.second ?: r?.windMph ?: 0
        bg.theme.kind = if (Themes.enabled(ctx)) Themes.forDate(ctx)?.kind else null
    }

    private fun showDue(fadeMs: Long) {
        if (!running) return
        when (key) {
            "cottage" -> {}
            "mist" -> { showMistDue(fadeMs); return }
            "timeofday" -> { showTimeOfDayDue(); return }
            "plex" -> { showPlexDue(); return }
            "photo" -> { showPhoto(); return }
            else -> { showPreset(); return }
        }
        val pick = fixed
        if (pick != null) { show(pick.first, pick.second, fadeMs); return }
        val n = Cottage.now(ctx)
        show(n.set, n.stage, fadeMs)
        val wait = (n.nextChange - System.currentTimeMillis()).coerceIn(1_000L, 30 * 60_000L) + 500
        handler.postDelayed({ applyWeatherAndTheme(); showDue(20_000) }, wait)
    }

    /** The Mist wallpaper due now, on the same schedule (solar, fixed or manual) Home uses. */
    private fun showMistDue(fadeMs: Long) {
        val n = Mist.now(ctx)
        if (n.index != shownMist) {
            val f = Mist.file(ctx, n.index)
            if (f == null) { date.text = "Mountainous Mist pictures aren't on this TV yet."; return }
            val ticket = ++loading
            Images.file(f, ctx.resources.displayMetrics.widthPixels, fullColor = true) { b ->
                if (b == null || ticket != loading || !running) return@file
                shownMist = n.index
                bg.weather.cloudColor = Mist.cloudColor(n.index)
                bg.setPicture(b, fadeMs)
            }
        }
        val wait = (n.nextChange - System.currentTimeMillis()).coerceIn(1_000L, 30 * 60_000L) + 500
        handler.postDelayed({ applyWeatherAndTheme(); showDue(Mist.fadeSeconds(ctx) * 1000L) }, wait)
    }

    private val screenW get() = ctx.resources.displayMetrics.widthPixels

    /** A picture file, with clouds colored by the clock; [onFail] if it can't be read. */
    private fun showFile(f: java.io.File, fadeMs: Long, onFail: () -> Unit = { bg.setPreset("midnight") }) {
        val ticket = ++loading
        Images.file(f, screenW, fullColor = true) { b ->
            if (ticket != loading || !running) return@file
            if (b == null) { onFail(); return@file }
            bg.weather.cloudColor = WeatherLayer.Clouds.now()
            bg.setPicture(b, fadeMs)
        }
    }

    /** Pictures that never change on their own: just keep the weather and cloud color current. */
    private fun refreshLater() {
        handler.postDelayed({
            if (!running) return@postDelayed
            applyWeatherAndTheme(); bg.weather.cloudColor = WeatherLayer.Clouds.now(); refreshLater()
        }, 15 * 60_000L)
    }

    private fun showPreset() {
        bg.weather.cloudColor = WeatherLayer.Clouds.now()
        bg.setPreset(key)
        refreshLater()
    }

    private fun showPhoto() {
        val f = Saver.photoFile(ctx)
        if (f == null) bg.setPreset("midnight") else showFile(f, 0)
        refreshLater()
    }

    /** Your six photos, on the same schedule Home uses. */
    private fun showTimeOfDayDue() {
        val slot = TimeOfDay.slotNow()
        if (slot != shownSlot) {
            val f = TimeOfDay.file(ctx, slot)
            if (f == null) bg.setPreset("midnight")
            else {
                val fadeMs = if (shownSlot == -1) 0L else 3_000L
                shownSlot = slot
                showFile(f, fadeMs) { shownSlot = -1; bg.setPreset("midnight") }
            }
        }
        handler.postDelayed({ applyWeatherAndTheme(); showTimeOfDayDue() }, TimeOfDay.millisToNextSlot() + 500)
    }

    /**
     * Plex: a slow slideshow of the artwork from Continue Watching, starting with the show Home has
     * behind it. The list is fetched from the server and refreshed every 15 minutes.
     */
    private fun showPlexDue() {
        val now = System.currentTimeMillis()
        if (plexArt.isEmpty() || now - plexAt > 15 * 60_000L) {
            Thread {
                val items = Plex.continueWatching(ctx)
                val art = items?.mapNotNull { Plex.backdrop(ctx, it) }?.distinct().orEmpty()
                handler.post {
                    if (!running) return@post
                    if (items != null) { plexArt = art; plexAt = System.currentTimeMillis() }
                    if (plexArt.isEmpty()) { bg.setPreset("midnight"); handler.postDelayed({ showPlexDue() }, 5 * 60_000L) }
                    else nextPlex()
                }
            }.start()
        } else nextPlex()
    }

    private fun nextPlex() {
        if (!running || plexArt.isEmpty()) return
        val first = plexNext == 0
        val url = plexArt[plexNext % plexArt.size]
        plexNext = (plexNext + 1) % plexArt.size
        val ticket = ++loading
        Images.bitmap(url) { b ->
            if (ticket != loading || !running) return@bitmap
            if (b != null) {
                bg.weather.cloudColor = WeatherLayer.Clouds.now()
                bg.setPicture(b, if (first) 0 else 4_000)
            }
        }
        handler.postDelayed({ applyWeatherAndTheme(); showPlexDue() }, 45_000L)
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
