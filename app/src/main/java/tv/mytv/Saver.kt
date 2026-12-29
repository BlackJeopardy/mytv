package tv.mytv

import android.content.Context
import java.io.File

/**
 * Which scene MyTV's screen saver shows. By default it matches the Home background, so Home fades
 * straight into the same picture; it can also be set to any background on its own. Every background
 * works as a screen saver: Woodland Cottage and Mountainous Mist follow the sun, Time of day follows
 * your six photos, Plex artwork becomes a slideshow of what you're watching, and the rest are shown as
 * they are, with the live weather over them. A choice whose pictures aren't on the TV falls back to
 * Woodland Cottage, then Midnight.
 */
object Saver {

    const val MATCH = "match"

    /** Every background, as (key, name), in menu order. */
    fun backgrounds(): List<Pair<String, String>> =
        listOf("cottage" to "Woodland Cottage", "mist" to "Mountainous Mist", "timeofday" to "Time of day") +
            BackgroundView.PRESETS.map { it.key to it.name } +
            listOf("plex" to "Plex artwork", "photo" to "My own photo")

    fun nameOf(key: String) = backgrounds().firstOrNull { it.first == key }?.second ?: "Midnight"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)

    /** [MATCH] or a background key. */
    fun choice(ctx: Context): String = prefs(ctx).getString("saver", null)
        ?.takeIf { k -> k == MATCH || backgrounds().any { it.first == k } } ?: MATCH
    fun setChoice(ctx: Context, key: String) = prefs(ctx).edit().putString("saver", key).apply()

    /** The Home background's key ("cottage", "mist", "timeofday", a preset, "plex" or "photo"). */
    fun homeBackground(ctx: Context): String = prefs(ctx).getString("background", null)
        ?: when { Cottage.ready(ctx) -> "cottage"; Mist.ready(ctx) -> "mist"; TimeOfDay.ready(ctx) -> "timeofday"; else -> "midnight" }

    /** The user's own photo, if one is on the TV. */
    fun photoFile(ctx: Context): File? = ctx.getExternalFilesDir(null)?.let { dir ->
        listOf("background.jpg", "background.jpeg", "background.png", "background.webp").map { File(dir, it) }.firstOrNull { it.isFile }
    }

    /** False when a background's pictures (or Plex link) are missing. */
    fun available(ctx: Context, key: String): Boolean = when (key) {
        "cottage" -> Cottage.ready(ctx)
        "mist" -> Mist.ready(ctx)
        "timeofday" -> TimeOfDay.ready(ctx)
        "photo" -> photoFile(ctx) != null
        "plex" -> Plex.linked(ctx)
        else -> true
    }

    /** The background the screen saver will show. */
    fun sceneKey(ctx: Context, choice: String = choice(ctx)): String {
        val want = if (choice == MATCH) homeBackground(ctx) else choice
        return when {
            available(ctx, want) -> want
            Cottage.ready(ctx) -> "cottage"
            else -> "midnight"
        }
    }

    /** For the settings row: "Matches Home" or the scene's name. */
    fun name(ctx: Context): String = if (choice(ctx) == MATCH) "Matches Home" else nameOf(sceneKey(ctx))
}
