package tv.mytv

import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Sunrise, solar noon and sunset for a place and date, worked out on the TV itself with NOAA's
 * solar equations (accurate to about a minute), so no internet is needed once the place is known.
 */
object Sun {

    /** Event times as epoch milliseconds; the device's time zone turns them into local clock times. */
    class Day(val sunrise: Long, val noon: Long, val sunset: Long)

    /** Null when the sun doesn't rise or doesn't set that day (far north or south). */
    fun day(date: LocalDate, lat: Double, lon: Double): Day? {
        val utcMidnight = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val jd0 = utcMidnight / 86_400_000.0 + 2_440_587.5

        // First pass at local noon, then refine each event at its own time.
        val noon0 = noonMinutes(jd0 + 0.5 - lon / 360.0, lon)
        val noon = noonMinutes(jd0 + noon0 / 1440.0, lon)
        val rise = event(jd0, noon, lat, lon, rising = true) ?: return null
        val set = event(jd0, noon, lat, lon, rising = false) ?: return null
        fun at(min: Double) = utcMidnight + (min * 60_000).toLong()
        return Day(at(rise), at(noon), at(set))
    }

    private fun event(jd0: Double, noon: Double, lat: Double, lon: Double, rising: Boolean): Double? {
        var t = noon
        repeat(2) {
            val ha = hourAngle(jd0 + t / 1440.0, lat) ?: return null
            t = noonMinutes(jd0 + t / 1440.0, lon) + (if (rising) -4.0 else 4.0) * deg(ha)
        }
        return t
    }

    /** Solar noon in minutes after 00:00 UTC. */
    private fun noonMinutes(jd: Double, lon: Double) = 720.0 - 4.0 * lon - equationOfTime(jd)

    private class Pos(val decl: Double, val eqTime: Double)

    private fun position(jd: Double): Pos {
        val t = (jd - 2_451_545.0) / 36_525.0
        val l0 = ((280.46646 + t * (36_000.76983 + t * 0.0003032)) % 360 + 360) % 360
        val m = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val mr = rad(m)
        val c = sin(mr) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2 * mr) * (0.019993 - 0.000101 * t) + sin(3 * mr) * 0.000289
        val omega = 125.04 - 1934.136 * t
        val lambda = l0 + c - 0.00569 - 0.00478 * sin(rad(omega))
        val eps0 = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val eps = eps0 + 0.00256 * cos(rad(omega))
        val decl = asin(sin(rad(eps)) * sin(rad(lambda)))
        val y = tan(rad(eps) / 2).let { it * it }
        val l0r = rad(l0)
        val eq = y * sin(2 * l0r) - 2 * e * sin(mr) + 4 * e * y * sin(mr) * cos(2 * l0r) -
            0.5 * y * y * sin(4 * l0r) - 1.25 * e * e * sin(2 * mr)
        return Pos(decl, 4.0 * deg(eq))
    }

    private fun equationOfTime(jd: Double) = position(jd).eqTime

    /** Hour angle of sunrise/sunset (sun's upper edge on the horizon, with refraction), or null. */
    private fun hourAngle(jd: Double, lat: Double): Double? {
        val decl = position(jd).decl
        val latR = rad(lat)
        val x = cos(rad(90.833)) / (cos(latR) * cos(decl)) - tan(latR) * tan(decl)
        if (x < -1.0 || x > 1.0) return null
        return acos(x)
    }

    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
}
