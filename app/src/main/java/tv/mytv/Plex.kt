package tv.mytv

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Continue Watching from the user's Plex server.
 *
 * Linking uses Plex's own PIN flow: the TV shows a short code, the user enters it at plex.tv/link,
 * and plex.tv hands this app a token. The app then asks plex.tv for the account's servers and
 * remembers the first address that answers. Nothing here ever sees the Plex password.
 * Every call blocks: run them off the main thread.
 */
object Plex {
    const val PACKAGE = "com.plexapp.android"
    private const val PRODUCT = "MyTV"
    private const val PREFS = "plex"

    class Item(
        val ratingKey: String,
        val title: String,
        val subtitle: String,
        val art: String?,
        val progress: Float,
        val demoColors: IntArray? = null,
    )

    class Server(val name: String, val id: String, val token: String, val uris: List<String>, val owned: Boolean)
    class Pin(val id: Long, val code: String)
    class HttpError(val code: Int) : IOException("HTTP $code")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun clientId(ctx: Context): String {
        val p = prefs(ctx)
        return p.getString("client", null) ?: UUID.randomUUID().toString().also { p.edit().putString("client", it).apply() }
    }

    fun linked(ctx: Context) = prefs(ctx).getString("server_uri", null) != null
    fun serverName(ctx: Context): String = prefs(ctx).getString("server_name", null) ?: "Plex"

    fun unlink(ctx: Context) {
        val keep = clientId(ctx)
        prefs(ctx).edit().clear().putString("client", keep).apply()
    }

    // ---- HTTP -----------------------------------------------------------------------------

    private fun open(ctx: Context, url: String, token: String? = null, method: String = "GET", timeoutMs: Int = 8000): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("X-Plex-Product", PRODUCT)
        c.setRequestProperty("X-Plex-Version", "0.1")
        c.setRequestProperty("X-Plex-Client-Identifier", clientId(ctx))
        c.setRequestProperty("X-Plex-Platform", "Android")
        c.setRequestProperty("X-Plex-Device", "Android TV")
        c.setRequestProperty("X-Plex-Device-Name", PRODUCT)
        if (token != null) c.setRequestProperty("X-Plex-Token", token)
        return c
    }

    private fun read(c: HttpURLConnection): String {
        try {
            val code = c.responseCode
            if (code !in 200..299) throw HttpError(code)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    // ---- Linking --------------------------------------------------------------------------

    fun newPin(ctx: Context): Pin {
        val c = open(ctx, "https://plex.tv/api/v2/pins?strong=false", method = "POST")
        c.doOutput = true
        c.outputStream.close()
        val j = JSONObject(read(c))
        return Pin(j.getLong("id"), j.getString("code"))
    }

    /** The account token once the code has been entered at plex.tv/link, else null. */
    fun pinToken(ctx: Context, pin: Pin): String? {
        val j = JSONObject(read(open(ctx, "https://plex.tv/api/v2/pins/${pin.id}")))
        return if (j.isNull("authToken")) null else j.optString("authToken").takeIf { it.isNotEmpty() }
    }

    fun servers(ctx: Context, userToken: String): List<Server> {
        val arr = JSONArray(read(open(ctx, "https://plex.tv/api/v2/resources?includeHttps=1&includeRelay=1", userToken)))
        val out = ArrayList<Server>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (!o.optString("provides").split(',').contains("server")) continue
            val conns = o.optJSONArray("connections") ?: JSONArray()
            val local = ArrayList<String>(); val remote = ArrayList<String>(); val relay = ArrayList<String>()
            for (k in 0 until conns.length()) {
                val cn = conns.getJSONObject(k)
                val uri = cn.optString("uri")
                when {
                    cn.optBoolean("relay") -> relay += uri
                    cn.optBoolean("local") -> {
                        local += uri
                        // Some routers block plex.direct names; the plain LAN address still works.
                        val addr = cn.optString("address"); val port = cn.optInt("port", 32400)
                        if (addr.isNotEmpty()) local += "http://$addr:$port"
                    }
                    else -> remote += uri
                }
            }
            val token = if (o.isNull("accessToken")) userToken else o.optString("accessToken").ifEmpty { userToken }
            out += Server(o.optString("name"), o.optString("clientIdentifier"), token, (local + remote + relay).distinct(), o.optBoolean("owned"))
        }
        return out.sortedByDescending { it.owned }
    }

    private fun reachable(ctx: Context, uri: String, token: String): Boolean = try {
        val c = open(ctx, "$uri/identity", token, timeoutMs = 3000)
        try { c.responseCode in 200..299 } finally { c.disconnect() }
    } catch (_: Exception) { false }

    /** Remember [s]. Returns false if none of its addresses answered (it is saved anyway, to retry later). */
    fun use(ctx: Context, s: Server): Boolean {
        val good = s.uris.firstOrNull { reachable(ctx, it, s.token) }
        prefs(ctx).edit()
            .putString("server_name", s.name).putString("server_id", s.id).putString("server_token", s.token)
            .putString("server_uri", good ?: s.uris.firstOrNull() ?: "")
            .putString("server_uris", JSONArray(s.uris).toString())
            .apply()
        return good != null
    }

    // ---- Continue Watching ----------------------------------------------------------------

    private val PATHS = listOf("/hubs/continueWatching/items", "/hubs/continueWatching", "/hubs/home/continueWatching", "/library/onDeck")

    /** Items in progress, or null when not linked or the server can't be reached. */
    fun continueWatching(ctx: Context): List<Item>? {
        val p = prefs(ctx)
        var uri = p.getString("server_uri", null) ?: return null
        val token = p.getString("server_token", null) ?: return null
        for (attempt in 0..1) {
            var networkFailed = false
            for (path in PATHS) {
                try {
                    val body = read(open(ctx, "$uri$path?X-Plex-Container-Start=0&X-Plex-Container-Size=20", token))
                    return parse(JSONObject(body), uri, token)
                } catch (e: HttpError) {
                    if (e.code == 401) return null
                    continue // try the next endpoint (older servers lack the newer ones)
                } catch (_: Exception) {
                    networkFailed = true
                    break
                }
            }
            if (!networkFailed || attempt == 1) return null
            // The saved address stopped answering (new IP, network change): find one that does.
            val all = JSONArray(p.getString("server_uris", "[]"))
            uri = (0 until all.length()).map { all.getString(it) }.firstOrNull { reachable(ctx, it, token) } ?: return null
            p.edit().putString("server_uri", uri).apply()
        }
        return null
    }

    private fun parse(root: JSONObject, uri: String, token: String): List<Item> {
        val mc = root.optJSONObject("MediaContainer") ?: return emptyList()
        var meta = mc.optJSONArray("Metadata")
        if (meta == null) {
            val hubs = mc.optJSONArray("Hub")
            if (hubs != null) for (i in 0 until hubs.length()) {
                val h = hubs.getJSONObject(i)
                if (h.optString("hubIdentifier").contains("continueWatching", true) || i == 0) {
                    meta = h.optJSONArray("Metadata")
                    if (meta != null) break
                }
            }
        }
        meta ?: return emptyList()
        val out = ArrayList<Item>()
        for (i in 0 until meta.length()) {
            val o = meta.getJSONObject(i)
            val episode = o.optString("type") == "episode"
            val title = if (episode) o.optString("grandparentTitle", o.optString("title")) else o.optString("title")
            val subtitle = when {
                episode -> "S${o.optInt("parentIndex")} · E${o.optInt("index")}  ${o.optString("title")}"
                o.has("year") -> o.optInt("year").toString()
                else -> ""
            }
            val art = listOf(if (episode) "grandparentArt" else "art", "art", "thumb")
                .map { o.optString(it) }.firstOrNull { it.isNotEmpty() }
            val duration = o.optLong("duration")
            val progress = if (duration > 0) (o.optLong("viewOffset").toFloat() / duration).coerceIn(0f, 1f) else 0f
            out += Item(o.optString("ratingKey"), title, subtitle, art?.let { image(uri, token, it, 400, 225) }, progress)
        }
        return out
    }

    /** A resized image straight from the server, so the TV never decodes a full-size poster. */
    fun image(uri: String, token: String, path: String, w: Int, h: Int): String =
        "$uri/photo/:/transcode?width=$w&height=$h&minSize=1&upscale=1&url=${URLEncoder.encode(path, "UTF-8")}&X-Plex-Token=$token"

    /** Larger artwork for the Home background. */
    fun backdrop(ctx: Context, item: Item): String? = item.art?.replace("width=400&height=225", "width=1280&height=720")

    /** Opens the item in the Plex app if it accepts a link to it; otherwise just opens Plex. */
    fun open(ctx: Context, item: Item): Boolean {
        val id = prefs(ctx).getString("server_id", null)
        val pm = ctx.packageManager
        val tries = buildList {
            if (id != null) {
                add(Intent(Intent.ACTION_VIEW, Uri.parse("plex://server://$id/com.plexapp.plugins.library/library/metadata/${item.ratingKey}")))
                add(Intent(Intent.ACTION_VIEW, Uri.parse("https://app.plex.tv/desktop#!/server/$id/details?key=%2Flibrary%2Fmetadata%2F${item.ratingKey}")))
            }
            pm.getLeanbackLaunchIntentForPackage(PACKAGE)?.let { add(it) }
        }
        for (i in tries) {
            i.setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(pm) != null) {
                try { ctx.startActivity(i); return true } catch (_: Exception) { }
            }
        }
        return false
    }
}
