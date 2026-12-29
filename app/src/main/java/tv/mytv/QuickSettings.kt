package tv.mytv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.StateListDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Date

/**
 * The Quick Settings panel from the mockup: slides in from the right over a dimmed screen.
 * TV controls open the TV's own settings screens; the MyTV section holds this launcher's options.
 */
class QuickSettings(private val act: MainActivity, private val host: FrameLayout, private val behind: ViewGroup) {

    private val ctx: Context = act
    private var scrim: View? = null
    private var panel: View? = null
    private var returnFocus: View? = null
    val isOpen get() = panel != null

    fun open(from: View?) {
        if (isOpen) return
        returnFocus = from
        val dim = View(ctx).apply { setBackgroundColor(0xA6050811.toInt()); isClickable = true }
        host.addView(dim, FrameLayout.LayoutParams(-1, -1))

        val width = ctx.dp(360)
        val p = build()
        host.addView(p, FrameLayout.LayoutParams(width, -1, Gravity.END).apply {
            topMargin = ctx.dp(14); bottomMargin = ctx.dp(14); rightMargin = ctx.dp(14)
        })
        scrim = dim; panel = p
        // Keep the remote inside the panel while it's open.
        behind.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        p.translationX = width.toFloat()
        p.animate().translationX(0f).setDuration(180).start()
        p.post { firstFocusable?.requestFocus() }
    }

    fun close() {
        val p = panel ?: return
        host.removeView(p); scrim?.let { host.removeView(it) }
        panel = null; scrim = null; firstFocusable = null
        behind.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        returnFocus?.requestFocus()
    }

    /** Re-reads the values (after a setting changed) without moving the remote's position. */
    fun refresh() {
        if (!isOpen) return
        val from = returnFocus
        close(); open(from)
    }

    private var firstFocusable: View? = null

    private fun build(): View {
        val radius = ctx.dpf(20)
        val shell = FrameLayout(ctx).apply {
            background = rounded(((255 * Glass.current(ctx).panel).toInt() shl 24) or 0x101828, radius, ctx.dp(1), 0x33FFFFFF)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            isClickable = true
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(18), ctx.dp(16), ctx.dp(18), ctx.dp(18))
            clipChildren = false
            clipToPadding = false
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            addView(col)
        }
        shell.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        // Header
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(icon(R.drawable.ic_settings, 22), LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply { marginEnd = ctx.dp(12) })
        header.addView(ctx.label(18f, Ui.TEXT, Ui.MEDIUM, "Quick Settings"), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ctx.label(14f, Ui.SUB, Ui.MEDIUM, DateFormat.getTimeFormat(ctx).format(Date())))
        col.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(14) })

        // TV rows (open the TV's own screens)
        col.addView(row(R.drawable.ic_picture, "Picture", null) { act.openTvSetting(TvSettings.Screen.PICTURE) })
        col.addView(row(R.drawable.ic_sound, "Sound", null) { act.openTvSetting(TvSettings.Screen.SOUND) })
        col.addView(row(R.drawable.ic_wifi, "Network", networkName()) { act.openTvSetting(TvSettings.Screen.NETWORK) })
        col.addView(row(R.drawable.ic_timer, "Sleep Timer", null) { act.openTvSetting(TvSettings.Screen.SLEEP) })

        // Four tiles
        val tiles = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
        val tileList = listOf(
            Triple(R.drawable.ic_brightness, "Picture\nSettings", TvSettings.Screen.PICTURE),
            Triple(R.drawable.ic_tune, "Sound\nSettings", TvSettings.Screen.SOUND),
            Triple(R.drawable.ic_info, "Device\nInfo", TvSettings.Screen.ABOUT),
            Triple(R.drawable.ic_power, "Restart", TvSettings.Screen.RESTART),
        )
        tileList.forEachIndexed { i, (ic, title, screen) ->
            tiles.addView(tile(ic, title) { act.openTvSetting(screen) },
                LinearLayout.LayoutParams(0, ctx.dp(74), 1f).apply { if (i < 3) marginEnd = ctx.dp(10) })
        }
        col.addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(8) })

        // MyTV section
        col.addView(ctx.label(12f, Ui.SUB, Ui.MEDIUM, "MYTV").apply { letterSpacing = 0.2f },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(18); bottomMargin = ctx.dp(8) })
        col.addView(row(R.drawable.ic_image, "Background", act.backgroundName(), small = true) { close(); act.chooseBackground() })
        if (act.isMist()) {
            col.addView(row(R.drawable.ic_timer, "Wallpaper schedule", act.mistScheduleName(), small = true) { close(); act.chooseMistSchedule() })
            col.addView(row(R.drawable.ic_tune, "Transition", act.mistFadeName(), small = true) { close(); act.chooseMistFade() })
        }
        col.addView(row(R.drawable.ic_timer, "Screen saver", act.screenSaverName(), small = true) { close(); act.chooseScreenSaver() })
        col.addView(row(R.drawable.ic_cloud, "Forecast", "Now · 3 · 5 · 7 days", small = true) { close(); act.openForecast() })
        col.addView(row(R.drawable.ic_cloud, "Weather effects", act.weatherName(), small = true) { close(); act.chooseWeather() })
        col.addView(row(R.drawable.ic_sparkle, "Seasonal themes", act.themeName(), small = true) { close(); act.chooseThemes() })
        col.addView(row(R.drawable.ic_brightness, "Transparency", Glass.current(ctx).name, small = true) { close(); act.chooseGlass() })
        col.addView(row(R.drawable.ic_play, "Plex", act.plexStatus(), small = true) { close(); act.plexAction() })
        col.addView(row(R.drawable.ic_star, "Edit Favorites", null, small = true) { close(); act.editFavoritesHelp() })
        col.addView(row(R.drawable.ic_tune, "Hidden apps", act.hiddenCount().let { if (it == 0) "None" else "$it hidden" }, small = true) { close(); act.hiddenAppsMenu() })

        return shell
    }

    private fun icon(res: Int, size: Int): ImageView = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Ui.INK, Ui.TEXT))
        isDuplicateParentStateEnabled = true
    }

    private fun focusBg(radius: Float) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), rounded(Ui.TEXT, radius))
        addState(intArrayOf(), rounded(0x14FFFFFF, radius, ctx.dp(1), 0x1FFFFFFF))
    }

    private fun textColors(normal: Int) = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Ui.INK, normal))

    private fun row(iconRes: Int, title: String, value: String?, small: Boolean = false, onClick: () -> Unit): View {
        val h = ctx.dp(if (small) 40 else 46)
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true; isClickable = true
            background = focusBg(ctx.dpf(10))
            setPadding(ctx.dp(14), 0, ctx.dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(-1, h).apply { bottomMargin = ctx.dp(8) }
            setOnClickListener { onClick() }
        }
        r.addView(icon(iconRes, 22), LinearLayout.LayoutParams(ctx.dp(if (small) 20 else 22), ctx.dp(if (small) 20 else 22)).apply { marginEnd = ctx.dp(14) })
        r.addView(TextView(ctx).apply {
            text = title; textSize = if (small) 14f else 15.5f; typeface = Ui.MEDIUM
            setTextColor(textColors(Ui.TEXT)); isDuplicateParentStateEnabled = true
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (value != null) r.addView(TextView(ctx).apply {
            text = value; textSize = 12f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(textColors(Ui.SUB)); isDuplicateParentStateEnabled = true
            maxWidth = ctx.dp(130)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(6) })
        r.addView(icon(R.drawable.ic_chevron, 18), LinearLayout.LayoutParams(ctx.dp(18), ctx.dp(18)))
        if (firstFocusable == null) firstFocusable = r
        return r
    }

    private fun tile(iconRes: Int, title: String, onClick: () -> Unit): View {
        val t = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true; isClickable = true
            background = focusBg(ctx.dpf(12))
            setOnClickListener { onClick() }
        }
        t.addView(icon(iconRes, 22), LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)))
        t.addView(TextView(ctx).apply {
            text = title; textSize = 10.5f; gravity = Gravity.CENTER; typeface = Ui.MEDIUM
            setTextColor(textColors(Ui.TEXT)); isDuplicateParentStateEnabled = true
            setPadding(0, ctx.dp(5), 0, 0); setLineSpacing(0f, 0.95f)
        })
        return t
    }

    /** The network's name if Android will share it, otherwise just the connection type. */
    @Suppress("DEPRECATION")
    private fun networkName(): String {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Not connected"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                    val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    val ssid = wm.connectionInfo?.ssid?.trim('"')
                    if (ssid.isNullOrEmpty() || ssid == "<unknown ssid>") "Wi-Fi" else ssid
                }
                else -> "Connected"
            }
        } catch (_: Exception) { "" }
    }

    /** Back closes the panel. */
    fun onKey(e: KeyEvent): Boolean {
        if (!isOpen) return false
        if (e.keyCode == KeyEvent.KEYCODE_BACK || e.keyCode == KeyEvent.KEYCODE_MENU) {
            if (e.action == KeyEvent.ACTION_UP) close()
            return true
        }
        return false
    }
}
