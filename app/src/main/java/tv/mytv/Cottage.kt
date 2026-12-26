package tv.mytv

import android.content.Context
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The Woodland Cottage screen saver pictures and when each one shows.
 * Pictures live on the TV in Android/data/tv.mytv/files/backgrounds/cottage-<set>-<1..4>.jpg,
 * 1 = Dawn, 2 = Day, 3 = Dusk, 4 = Night.
 *
 * Sets change on the 1st of the month: Spring from Mar 1, Summer Jun 1, Autumn Sep 1, Winter Dec 1,
 * with Halloween week (Oct 25–31) and Christmas week (Dec 20–26) in place of Autumn and Winter.
 *
 * Time of day follows the real sun when the TV's place is known:
 *   Dawn = sunrise − 45 min · Day = sunrise + 75 min · Dusk = sunset − 60 min · Night = sunset + 45 min.
 * Otherwise a fixed schedule: Dawn 5:30 AM · Day 7:30 AM · Dusk 5:00 PM · Night 6:30 PM.
 */
object Cottage {

    enum class Set(val key: String, val label: String) {
        SPRING("spring", "Spring"),
        SUMMER("summer", "Summer"),
        AUTUMN("autumn", "Autumn"),
        WINTER("winter", "Winter"),
        HALLOWEEN("halloween", "Halloween week"),
        CHRISTMAS("christmas", "Christmas week"),
    }

    const val DAWN = 0
    const val DAY = 1
    const val DUSK = 2
    const val NIGHT = 3
    val STAGES = listOf("Dawn", "Day", "Dusk", "Night")

    fun setFor(date: LocalDate): Set {
        val m = date.monthValue; val d = date.dayOfMonth
        return when {
            m == 12 && d in 20..26 -> Set.CHRISTMAS
            m == 10 && d >= 25 -> Set.HALLOWEEN
            m in 3..5 -> Set.SPRING
            m in 6..8 -> Set.SUMMER
            m in 9..11 -> Set.AUTUMN
            else -> Set.WINTER
        }
    }

    /** Cloud color for the weather layer at each time of day. */
    fun cloudColor(stage: Int) = when (stage) {
        DAY -> WeatherLayer.Clouds.DAY
        NIGHT -> WeatherLayer.Clouds.NIGHT
        else -> WeatherLayer.Clouds.DUSK
    }

    private fun dir(ctx: Context): File? = ctx.getExternalFilesDir(null)?.let { File(it, "backgrounds") }

    fun file(ctx: Context, set: Set, stage: Int): File? =
        dir(ctx)?.let { File(it, "cottage-${set.key}-${stage + 1}.jpg") }?.takeIf { it.isFile }

    fun ready(ctx: Context): Boolean = Set.values().all { s -> (0..3).all { file(ctx, s, it) != null } }

    /** What is due at [now], and when it next changes (epoch ms). */
    class Now(val set: Set, val stage: Int, val nextChange: Long, val solar: Boolean)

    fun now(ctx: Context, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Now {
        val date = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), zone).toLocalDate()
        val (starts, solar) = starts(date, zone, Where.known(ctx))
        val midnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var stage = NIGHT
        var next = starts[DAWN]
        if (now >= starts[DAWN]) {
            for (i in 0..3) if (starts[i] <= now) stage = i
            next = if (stage < NIGHT) starts[stage + 1] else midnight
        }
        // Re-check at midnight too, since the set can change with the date.
        return Now(setFor(date), stage, minOf(next, midnight), solar)
    }

    private fun starts(date: LocalDate, zone: ZoneId, place: Place?): Pair<LongArray, Boolean> {
        val min = 60_000L
        if (place != null) {
            val sun = Sun.day(date, place.lat, place.lon)
            if (sun != null) {
                val s = longArrayOf(sun.sunrise - 45 * min, sun.sunrise + 75 * min, sun.sunset - 60 * min, sun.sunset + 45 * min)
                val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val ordered = s[0] > dayStart && (1..3).all { s[it] - s[it - 1] >= 20 * min } && s[3] < dayEnd
                if (ordered) return s to true
            }
        }
        val midnight = date.atStartOfDay(zone)
        fun at(h: Int, m: Int) = midnight.withHour(h).withMinute(m).toInstant().toEpochMilli()
        return longArrayOf(at(5, 30), at(7, 30), at(17, 0), at(18, 30)) to false
    }
}
