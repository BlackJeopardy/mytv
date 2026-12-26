package tv.mytv

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/**
 * Current weather for the background effects and the reading by the clock, from Open-Meteo
 * (free, no account or key). Only the place's coordinates are sent. Checked about every 30 minutes
 * while Home is showing; the last reading is kept, and one older than 3 hours is ignored.
 */
object Sky {

    enum class Condition(val label: String) {
        CLEAR("Clear"), CLOUDY("Partly cloudy"), OVERCAST("Overcast"), FOG("Fog"),
        DRIZZLE("Drizzle"), RAIN("Rain"), HEAVY_RAIN("Heavy rain"), STORM("Thunderstorm"),
        SNOW("Snow"), HEAVY_SNOW("Heavy snow"),
    }

    class Reading(val condition: Condition, val tempF: Int, val windMph: Int, val at: Long)

    private const val PREFS = "sky"
    const val REFRESH_MS = 30 * 60_000L
    private const val STALE_MS = 3 * 60 * 60_000L

    // ---- settings (prefs "home") ------------------------------------------------------------------

    private fun home(ctx: Context) = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)
    fun effectsOn(ctx: Context) = home(ctx).getBoolean("wx_effects", true)
    fun setEffectsOn(ctx: Context, on: Boolean) = home(ctx).edit().putBoolean("wx_effects", on).apply()
    fun showTemp(ctx: Context) = home(ctx).getBoolean("wx_temp", true)
    fun setShowTemp(ctx: Context, on: Boolean) = home(ctx).edit().putBoolean("wx_temp", on).apply()

    // ---- readings ---------------------------------------------------------------------------------

    /** The last reading, if it's recent enough to trust. */
    fun cached(ctx: Context): Reading? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = p.getLong("at", 0L)
        if (System.currentTimeMillis() - at > STALE_MS) return null
        val c = Condition.values().firstOrNull { it.name == p.getString("condition", null) } ?: return null
        return Reading(c, p.getInt("temp", 0), p.getInt("wind", 0), at)
    }

    fun due(ctx: Context) = System.currentTimeMillis() - ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("at", 0L) > REFRESH_MS

    /** Fetches the current weather for [place]; null (and the old reading kept) on any failure. Off the main thread. */
    fun refresh(ctx: Context, place: Place): Reading? = try {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}" +
            "&current=temperature_2m,weather_code,wind_speed_10m&temperature_unit=fahrenheit&wind_speed_unit=mph&timezone=auto"
        val cur = JSONObject(get(url)).getJSONObject("current")
        val r = Reading(
            condition(cur.optInt("weather_code", 0)),
            cur.optDouble("temperature_2m", 0.0).roundToInt(),
            cur.optDouble("wind_speed_10m", 0.0).roundToInt(),
            System.currentTimeMillis(),
        )
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("condition", r.condition.name).putInt("temp", r.tempF).putInt("wind", r.windMph).putLong("at", r.at).apply()
        r
    } catch (_: Exception) { null }

    /** WMO weather codes, as Open-Meteo reports them. */
    fun condition(code: Int): Condition = when (code) {
        0, 1 -> Condition.CLEAR
        2 -> Condition.CLOUDY
        3 -> Condition.OVERCAST
        45, 48 -> Condition.FOG
        51, 53, 55, 56, 57 -> Condition.DRIZZLE
        61, 63, 66, 80, 81 -> Condition.RAIN
        65, 67, 82 -> Condition.HEAVY_RAIN
        71, 73, 77, 85 -> Condition.SNOW
        75, 86 -> Condition.HEAVY_SNOW
        95, 96, 99 -> Condition.STORM
        else -> Condition.CLEAR
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.setRequestProperty("User-Agent", "MyTV/1.0")
        try {
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
