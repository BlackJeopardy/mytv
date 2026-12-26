package tv.mytv

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** What the sky is doing, reduced to the pictures the forecast draws. */
enum class WxIcon { CLEAR, MOSTLY_CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, SLEET, STORM }

class Forecast(
    val place: String,
    val fetchedAt: Long,
    val nowTemp: Int,
    val feelsLike: Int,
    val humidity: Int,
    val windMph: Int,
    val windDir: String,
    val gustMph: Int,
    val icon: WxIcon,
    val words: String,
    val isDay: Boolean,
    val days: List<Day>,
) {
    class Day(
        val label: String,      // Today, Sat, …
        val longLabel: String,  // Today, Saturday, …
        val date: String,       // Dec 26
        val icon: WxIcon,
        val words: String,      // "Rain showers"
        val hi: Int,
        val lo: Int,
        val rainPct: Int?,
        val windMph: Int,
        val windDir: String,
        val sunrise: String,
        val sunset: String,
    )

    companion object {
        const val REFRESH_MS = 30 * 60_000L
        private const val STALE_MS = 6 * 60 * 60_000L
        private const val PREFS = "forecast"
        private val io = Executors.newSingleThreadExecutor()

        /** The last forecast, if it isn't too old to show. */
        fun cached(ctx: Context): Forecast? {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val at = p.getLong("at", 0L)
            if (System.currentTimeMillis() - at > STALE_MS) return null
            val json = p.getString("json", null) ?: return null
            return try { parse(JSONObject(json), p.getString("place", "") ?: "", at) } catch (_: Exception) { null }
        }

        fun due(ctx: Context) = System.currentTimeMillis() -
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("at", 0L) > REFRESH_MS

        /**
         * Fetches the 7-day forecast from Open-Meteo for the TV's place (the one you entered, or the
         * town worked out from the internet connection). [done] runs on the main thread; null on failure.
         */
        fun refresh(ctx: Context, done: (Forecast?) -> Unit) {
            val app = ctx.applicationContext
            io.execute {
                val fc = try {
                    val place = Where.known(app) ?: Where.refresh(app)
                    if (place == null) null else {
                        val body = get(url(place.lat, place.lon))
                        val at = System.currentTimeMillis()
                        val fc = parse(JSONObject(body), place.name, at)
                        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                            .putString("json", body).putString("place", place.name).putLong("at", at).apply()
                        fc
                    }
                } catch (_: Exception) { null }
                Handler(Looper.getMainLooper()).post { done(fc) }
            }
        }

        private fun url(lat: Double, lon: Double) = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${"%.3f".format(Locale.US, lat)}&longitude=${"%.3f".format(Locale.US, lon)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m," +
            "wind_direction_10m,wind_gusts_10m,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max," +
            "wind_speed_10m_max,wind_direction_10m_dominant,sunrise,sunset" +
            "&temperature_unit=fahrenheit&wind_speed_unit=mph&timezone=auto&forecast_days=7"

        private fun get(url: String): String {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "MyTV/1.0")
            c.setRequestProperty("Accept", "application/json")
            try {
                if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
                return c.inputStream.bufferedReader().use { it.readText() }
            } finally { c.disconnect() }
        }

        // ---- parsing -------------------------------------------------------------------------

        private val ISO_DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        private val ISO_TIME = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US)
        private val SHORT = SimpleDateFormat("EEE", Locale.US)
        private val LONG = SimpleDateFormat("EEEE", Locale.US)
        private val MONTH_DAY = SimpleDateFormat("MMM d", Locale.US)
        private val CLOCK = SimpleDateFormat("h:mm a", Locale.US)

        @Synchronized
        private fun parse(o: JSONObject, place: String, at: Long): Forecast {
            val cur = o.getJSONObject("current")
            val d = o.getJSONObject("daily")
            val time = d.getJSONArray("time")
            val days = (0 until time.length()).map { i ->
                val date = ISO_DAY.parse(time.getString(i))!!
                val code = d.getJSONArray("weather_code").optInt(i)
                Day(
                    label = if (i == 0) "Today" else SHORT.format(date),
                    longLabel = if (i == 0) "Today" else LONG.format(date),
                    date = MONTH_DAY.format(date),
                    icon = icon(code), words = words(code, day = true),
                    hi = d.getJSONArray("temperature_2m_max").optDouble(i).roundToInt(),
                    lo = d.getJSONArray("temperature_2m_min").optDouble(i).roundToInt(),
                    rainPct = d.getJSONArray("precipitation_probability_max").let { if (it.isNull(i)) null else it.optInt(i) },
                    windMph = d.getJSONArray("wind_speed_10m_max").optDouble(i).roundToInt(),
                    windDir = compass(d.getJSONArray("wind_direction_10m_dominant").optDouble(i)),
                    sunrise = clock(d.getJSONArray("sunrise").optString(i)),
                    sunset = clock(d.getJSONArray("sunset").optString(i)),
                )
            }
            val code = cur.optInt("weather_code")
            val isDay = cur.optInt("is_day", 1) == 1
            return Forecast(
                place = place, fetchedAt = at,
                nowTemp = cur.optDouble("temperature_2m").roundToInt(),
                feelsLike = cur.optDouble("apparent_temperature").roundToInt(),
                humidity = cur.optInt("relative_humidity_2m"),
                windMph = cur.optDouble("wind_speed_10m").roundToInt(),
                windDir = compass(cur.optDouble("wind_direction_10m")),
                gustMph = cur.optDouble("wind_gusts_10m").roundToInt(),
                icon = icon(code), words = words(code, isDay), isDay = isDay,
                days = days,
            )
        }

        private fun clock(iso: String): String =
            try { CLOCK.format(ISO_TIME.parse(iso)!!) } catch (_: Exception) { "--" }

        private fun compass(deg: Double): String {
            if (deg.isNaN()) return ""
            val pts = arrayOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
            return pts[(((deg % 360) + 360) % 360 / 22.5).roundToInt() % 16]
        }

        /** WMO weather interpretation codes, as Open-Meteo reports them. */
        private fun icon(code: Int) = when (code) {
            0 -> WxIcon.CLEAR
            1 -> WxIcon.MOSTLY_CLEAR
            2 -> WxIcon.PARTLY
            3 -> WxIcon.CLOUDY
            45, 48 -> WxIcon.FOG
            51, 53, 55 -> WxIcon.DRIZZLE
            56, 57, 66, 67 -> WxIcon.SLEET
            61, 63, 65, 80, 81, 82 -> WxIcon.RAIN
            71, 73, 75, 77, 85, 86 -> WxIcon.SNOW
            95, 96, 99 -> WxIcon.STORM
            else -> WxIcon.CLOUDY
        }

        private fun words(code: Int, day: Boolean) = when (code) {
            0 -> if (day) "Sunny" else "Clear"
            1 -> if (day) "Mostly sunny" else "Mostly clear"
            2 -> "Partly cloudy"
            3 -> "Cloudy"
            45 -> "Fog"
            48 -> "Freezing fog"
            51 -> "Light drizzle"
            53 -> "Drizzle"
            55 -> "Heavy drizzle"
            56, 57 -> "Freezing drizzle"
            61 -> "Light rain"
            63 -> "Rain"
            65 -> "Heavy rain"
            66, 67 -> "Freezing rain"
            71 -> "Light snow"
            73 -> "Snow"
            75 -> "Heavy snow"
            77 -> "Snow grains"
            80 -> "Showers"
            81 -> "Rain showers"
            82 -> "Heavy showers"
            85, 86 -> "Snow showers"
            95 -> "Thunderstorms"
            96, 99 -> "Storms with hail"
            else -> "Cloudy"
        }
    }
}
