package tv.mytv

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.provider.Settings
import java.util.Locale

class AppEntry(
    val pkg: String,
    val label: String,
    val banner: Drawable?,
    val icon: Drawable,
    val launch: Intent,
)

/** Installed TV apps, in the mockup's order first and then A–Z. */
object Apps {

    /** The order the apps appear in the design mockup. Apps not installed are skipped. */
    val MOCKUP_ORDER = listOf(
        "com.netflix.ninja",                       // Netflix
        "com.google.android.youtube.tv",           // YouTube
        "com.plexapp.android",                     // Plex
        "com.disney.disneyplus",                   // Disney+
        "com.amazon.amazonvideo.livingroom",       // Prime Video
        "com.apple.atve.androidtv.appletv",        // Apple TV
        "com.wbd.stream",                          // Max
        "com.hulu.livingroomplus",                 // Hulu
        "com.cbs.ott",                             // Paramount+
        "com.espn.score_center",                   // ESPN
        "com.tubitv",                              // Tubi
        "tv.pluto.android",                        // Pluto TV
        "com.spotify.tv.android",                  // Spotify
        "com.apple.android.music",                 // Apple Music
        "org.videolan.vlc",                        // VLC
    )

    fun load(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val settingsPkg = pm.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val byPkg = LinkedHashMap<String, AppEntry>()
        for (ri in pm.queryIntentActivities(query, 0)) {
            val act = ri.activityInfo
            val pkg = act.packageName
            if (pkg == ctx.packageName || pkg == settingsPkg || pkg in byPkg) continue
            val launch = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setClassName(pkg, act.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            byPkg[pkg] = AppEntry(
                pkg = pkg,
                label = ri.loadLabel(pm).toString().trim(),
                banner = act.loadBanner(pm) ?: act.applicationInfo.loadBanner(pm),
                icon = ri.loadIcon(pm),
                launch = launch,
            )
        }
        return byPkg.values.sortedWith(
            compareBy<AppEntry>({ MOCKUP_ORDER.indexOf(it.pkg).let { i -> if (i < 0) Int.MAX_VALUE else i } })
                .thenBy { it.label.lowercase(Locale.US) },
        )
    }
}

/** Apps hidden from MyTV's Apps grid. They stay installed; "Show hidden apps" in Quick Settings brings them back. */
object Hidden {
    private const val PREFS = "hidden"
    private const val KEY = "pkgs"
    // First run: Sony's Album, Music, Video and Program Guide (the user asked for these to be hidden).
    private val DEFAULT = setOf(
        "com.sony.dtv.osat.album", "com.sony.dtv.osat.music", "com.sony.dtv.osat.video",
        "com.sony.dtv.tvxlauncher.programguide",
    )

    fun get(ctx: Context): MutableSet<String> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return (p.getStringSet(KEY, null) ?: DEFAULT.also { save(ctx, it) }).toMutableSet()
    }

    fun save(ctx: Context, pkgs: Set<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, HashSet(pkgs)).apply()
    }
}

/** The Favorite Apps row: an ordered list of package names, editable from the remote. */
object Favorites {
    private const val PREFS = "favorites"
    private const val KEY = "order"
    private const val DEFAULT_COUNT = 6

    fun get(ctx: Context, apps: List<AppEntry>): MutableList<String> {
        val installed = apps.map { it.pkg }.toSet()
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = p.getString(KEY, null)
        if (saved != null) return saved.split(',').filter { it in installed }.toMutableList()
        // First run: the mockup's apps in its order (apps is already sorted that way).
        val first = apps.take(DEFAULT_COUNT).map { it.pkg }.toMutableList()
        save(ctx, first)
        return first
    }

    /** 1–9 for the remote's number keys (top row or keypad), else 0. */
    fun number(keyCode: Int): Int = when (keyCode) {
        in android.view.KeyEvent.KEYCODE_1..android.view.KeyEvent.KEYCODE_9 -> keyCode - android.view.KeyEvent.KEYCODE_0
        in android.view.KeyEvent.KEYCODE_NUMPAD_1..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - android.view.KeyEvent.KEYCODE_NUMPAD_0
        else -> 0
    }

    /** How to open favorite number [n] (1-based) without loading every app; null if there isn't one. */
    fun launchIntent(ctx: Context, n: Int): Intent? {
        val pkg = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?.split(',')?.filter { it.isNotBlank() }?.getOrNull(n - 1) ?: return null
        val pm = ctx.packageManager
        return (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg))
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun save(ctx: Context, order: List<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, order.joinToString(",")).apply()
    }
}
