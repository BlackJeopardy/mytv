package tv.mytv

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class Place(val lat: Double, val lon: Double, val name: String, val source: String)

/**
 * Where the TV is, for sunrise and sunset. A ZIP code or city the user picked always wins;
 * otherwise the internet connection's approximate location (looked up from its public IP at most
 * once a day). The last place found is kept, so a lost connection changes nothing.
 * [find] and [search] do network work: call them off the main thread.
 */
object Where {
    private const val PREFS = "location"
    private const val REFRESH_MS = 24 * 60 * 60_000L

    /** The place to use right now, without touching the network: the chosen one, else the last found. */
    fun known(ctx: Context): Place? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.contains("m_lat")) return Place(p.getFloat("m_lat", 0f).toDouble(), p.getFloat("m_lon", 0f).toDouble(), p.getString("m_name", "") ?: "", "manual")
        if (p.contains("lat")) return Place(p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble(), p.getString("name", "") ?: "", "ip")
        return null
    }

    fun isManual(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains("m_lat")

    /** True when an automatic lookup is due (nothing chosen, and nothing found in the last day). */
    fun due(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !p.contains("m_lat") && System.currentTimeMillis() - p.getLong("at", 0L) > REFRESH_MS
    }

    /** Looks the place up from the internet connection; returns null and keeps the old one on failure. */
    fun refresh(ctx: Context): Place? {
        val found = fromIp() ?: return null
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("lat", found.lat.toFloat()).putFloat("lon", found.lon.toFloat())
            .putString("name", found.name).putLong("at", System.currentTimeMillis()).apply()
        return found
    }

    fun setManual(ctx: Context, place: Place) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("m_lat", place.lat.toFloat()).putFloat("m_lon", place.lon.toFloat()).putString("m_name", place.name).apply()
    }

    fun clearManual(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("m_lat").remove("m_lon").remove("m_name").remove("at").apply()
    }

    /** A ZIP code ("97205") or city ("Portland, OR") through Open-Meteo's place search; best first. Throws on network errors. */
    fun search(query: String): List<Place> {
        val q = query.trim()
        val zip = Regex("^\\d{5}(-\\d{4})?$").matches(q)
        val parts = q.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val name = if (zip) q.take(5) else parts.firstOrNull() ?: return emptyList()
        val hint = if (zip) null else parts.getOrNull(1)?.lowercase(Locale.US)
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=10&language=en&format=json&name=" +
            java.net.URLEncoder.encode(name, "UTF-8") + (if (zip) "&countryCode=US" else "")
        val arr = JSONObject(get(url)).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<Pair<Int, Place>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val city = o.optString("name")
            val admin = o.optString("admin1")
            val cc = o.optString("country_code")
            val country = o.optString("country")
            val abbr = STATES[admin]
            val label = when {
                cc == "US" && abbr != null -> "$city, $abbr"
                admin.isNotBlank() && admin != city -> "$city, $admin, $country"
                else -> "$city, $country"
            }
            val fits = hint == null || listOf(abbr, admin, cc, country).any { it != null && it.lowercase(Locale.US).startsWith(hint) }
            if (!fits) continue
            out += ((if (cc == "US") 0 else 10) + i) to Place(o.optDouble("latitude"), o.optDouble("longitude"), label, "manual")
        }
        return out.sortedBy { it.first }.map { it.second }.distinctBy { it.name }.take(6)
    }

    private fun fromIp(): Place? {
        for (url in listOf("https://ipapi.co/json/", "https://ipwho.is/")) {
            try {
                val o = JSONObject(get(url))
                if (o.has("success") && !o.optBoolean("success")) continue
                if (o.optBoolean("error")) continue
                val lat = o.optDouble("latitude"); val lon = o.optDouble("longitude")
                if (lat.isNaN() || lon.isNaN()) continue
                val name = listOf(o.optString("city"), o.optString("region_code")).filter { it.isNotBlank() }.joinToString(", ")
                return Place(lat, lon, name, "ip")
            } catch (_: Exception) { }
        }
        return null
    }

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

    private val STATES = mapOf(
        "Alabama" to "AL", "Alaska" to "AK", "Arizona" to "AZ", "Arkansas" to "AR", "California" to "CA",
        "Colorado" to "CO", "Connecticut" to "CT", "Delaware" to "DE", "Florida" to "FL", "Georgia" to "GA",
        "Hawaii" to "HI", "Idaho" to "ID", "Illinois" to "IL", "Indiana" to "IN", "Iowa" to "IA",
        "Kansas" to "KS", "Kentucky" to "KY", "Louisiana" to "LA", "Maine" to "ME", "Maryland" to "MD",
        "Massachusetts" to "MA", "Michigan" to "MI", "Minnesota" to "MN", "Mississippi" to "MS",
        "Missouri" to "MO", "Montana" to "MT", "Nebraska" to "NE", "Nevada" to "NV", "New Hampshire" to "NH",
        "New Jersey" to "NJ", "New Mexico" to "NM", "New York" to "NY", "North Carolina" to "NC",
        "North Dakota" to "ND", "Ohio" to "OH", "Oklahoma" to "OK", "Oregon" to "OR", "Pennsylvania" to "PA",
        "Rhode Island" to "RI", "South Carolina" to "SC", "South Dakota" to "SD", "Tennessee" to "TN",
        "Texas" to "TX", "Utah" to "UT", "Vermont" to "VT", "Virginia" to "VA", "Washington" to "WA",
        "West Virginia" to "WV", "Wisconsin" to "WI", "Wyoming" to "WY", "District of Columbia" to "DC",
    )
}
