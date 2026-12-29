package tv.mytv

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The 12 Mountainous Mist wallpapers and when each one shows.
 * Pictures live on the TV in Android/data/tv.mytv/files/backgrounds/mist-01.jpg … mist-12.jpg.
 *
 * Solar aware: anchored to the real sun for the TV's place and date —
 *   Midnight 12:00 AM · Pre-Sunrise = sunrise − 60 min · Sunrise · (Morning, Midmorning, Late Morning
 *   spread between sunrise and solar noon) · Noon = solar noon · (Afternoon, Late Afternoon spread
 *   between noon and Evening) · Evening = sunset − 60 · Sunset · Night = sunset + 60.
 * The in-between stages keep the same proportions as the fixed schedule. If the place is unknown,
 * or the sun times would put stages out of order, the fixed schedule is used instead.
 */
object Mist {
    const val COUNT = 12

    val NAMES = listOf(
        "Midnight", "Pre-Sunrise", "Sunrise", "Morning", "Midmorning", "Late Morning",
        "Noon", "Afternoon", "Late Afternoon", "Evening", "Sunset", "Night",
    )

    /** The fixed schedule: each stage's start, in minutes after midnight. */
    private val FIXED = intArrayOf(0, 300, 360, 420, 540, 630, 720, 840, 960, 1050, 1110, 1200)

    /** Shortest a stage may be before the solar schedule is judged unusable for that day. */
    private const val MIN_STAGE_MS = 5 * 60_000L

    enum class Mode(val key: String, val label: String) {
        SOLAR("solar", "Automatic — Solar Aware"),
        FIXED("fixed", "Automatic — Fixed Schedule"),
        MANUAL("manual", "Manual"),
    }

    // ---- settings (prefs "home") ------------------------------------------------------------------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)

    fun mode(ctx: Context): Mode = prefs(ctx).getString("mist_mode", null).let { k -> Mode.values().firstOrNull { it.key == k } } ?: Mode.SOLAR
    fun setMode(ctx: Context, m: Mode) = prefs(ctx).edit().putString("mist_mode", m.key).apply()

    /** The wallpaper kept in Manual mode, 0-based. */
    fun manualPick(ctx: Context): Int = prefs(ctx).getInt("mist_pick", 6).coerceIn(0, COUNT - 1)
    fun setManualPick(ctx: Context, i: Int) = prefs(ctx).edit().putInt("mist_pick", i).apply()

    /** Crossfade length, 0–30 seconds; 15 by default. */
    fun fadeSeconds(ctx: Context): Int = prefs(ctx).getInt("mist_fade", 15).coerceIn(0, 30)
    fun setFadeSeconds(ctx: Context, s: Int) = prefs(ctx).edit().putInt("mist_fade", s.coerceIn(0, 30)).apply()

    // ---- pictures ---------------------------------------------------------------------------------

    private fun dir(ctx: Context): File? = ctx.getExternalFilesDir(null)?.let { File(it, "backgrounds").apply { mkdirs() } }

    fun file(ctx: Context, index: Int): File? =
        dir(ctx)?.let { File(it, "mist-%02d.jpg".format(index + 1)) }?.takeIf { it.isFile }

    fun ready(ctx: Context): Boolean = (0 until COUNT).all { file(ctx, it) != null }

    /** Cloud color for wallpaper [index]: dark blue-grey at night, rosy around dawn and dusk, white by day. */
    fun cloudColor(index: Int) = when (index) {
        0, 1, 11 -> WeatherLayer.Clouds.NIGHT
        9, 10, 2 -> WeatherLayer.Clouds.DUSK
        else -> WeatherLayer.Clouds.DAY
    }

    // ---- schedule ---------------------------------------------------------------------------------

    /** One day's stage start times (epoch ms, 12 of them, in order) and whether they follow the sun. */
    class Plan(val date: LocalDate, val starts: LongArray, val solar: Boolean, val sun: Sun.Day?)

    fun plan(date: LocalDate, zone: ZoneId, place: Place?, solar: Boolean): Plan {
        if (solar && place != null) {
            val sun = Sun.day(date, place.lat, place.lon)
            if (sun != null) solarStarts(date, zone, sun)?.let { return Plan(date, it, true, sun) }
        }
        return Plan(date, fixedStarts(date, zone), false, null)
    }

    private fun fixedStarts(date: LocalDate, zone: ZoneId): LongArray {
        val midnight = date.atStartOfDay(zone)
        // Clock times, so a daylight-saving day still changes at the times on the schedule.
        return LongArray(COUNT) { i -> midnight.withHour(FIXED[i] / 60).withMinute(FIXED[i] % 60).toInstant().toEpochMilli() }
    }

    private fun solarStarts(date: LocalDate, zone: ZoneId, sun: Sun.Day): LongArray? {
        val midnight = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val nextMidnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val hour = 60 * 60_000L
        val rise = sun.sunrise; val noon = sun.noon; val set = sun.sunset
        val evening = set - hour
        // Fixed-schedule proportions: Morning/Midmorning/Late Morning start 1/6, 3/6 and 4.5/6 of the
        // way from sunrise (6:00) to noon (12:00); Afternoon/Late Afternoon 2/5.5 and 4/5.5 of the way
        // from noon to Evening (5:30 PM).
        fun between(a: Long, b: Long, f: Double) = a + ((b - a) * f).toLong()
        val s = longArrayOf(
            midnight,
            rise - hour,
            rise,
            between(rise, noon, 1.0 / 6), between(rise, noon, 3.0 / 6), between(rise, noon, 4.5 / 6),
            noon,
            between(noon, evening, 2.0 / 5.5), between(noon, evening, 4.0 / 5.5),
            evening,
            set,
            set + hour,
        )
        for (i in 1 until COUNT) if (s[i] - s[i - 1] < MIN_STAGE_MS) return null
        if (nextMidnight - s[COUNT - 1] < MIN_STAGE_MS) return null
        return s
    }

    /** Which wallpaper is due at [now], and when the next change is (epoch ms). */
    class Now(val index: Int, val nextChange: Long, val plan: Plan)

    fun now(ctx: Context, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Now {
        val mode = mode(ctx)
        val date = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone).toLocalDate()
        val plan = plan(date, zone, Where.known(ctx), mode == Mode.SOLAR)
        if (mode == Mode.MANUAL) return Now(manualPick(ctx), Long.MAX_VALUE, plan)
        var index = 0
        for (i in 0 until COUNT) if (plan.starts[i] <= now) index = i
        val next = if (index + 1 < COUNT) plan.starts[index + 1] else date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return Now(index, next, plan)
    }
}
