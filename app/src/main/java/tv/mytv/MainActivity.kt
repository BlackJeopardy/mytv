package tv.mytv

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.view.FocusFinder
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Date

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var background: BackgroundView
    private lateinit var topBar: LinearLayout
    private lateinit var clock: TextView
    private lateinit var wxLabel: TextView
    private lateinit var rootFrame: FrameLayout
    private lateinit var logoView: TextView
    private lateinit var gear: View
    private lateinit var quick: QuickSettings
    private lateinit var forecastPanel: ForecastPanel
    private var pageInside = 0
    private lateinit var pages: FrameLayout
    private lateinit var home: HomePage
    private lateinit var appsPage: AppsPage
    private lateinit var inputsPage: InputsPage
    private var tvInputs: android.media.tv.TvInputManager? = null
    private val tabs = ArrayList<TextView>()
    private var page = 0
    private var isHome = false
    private var demo = false

    private var apps: List<AppEntry> = emptyList()
    private var allApps: List<AppEntry> = emptyList()
    private var watching: List<Plex.Item> = emptyList()
    private var watchingAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            clock.text = DateFormat.getTimeFormat(this@MainActivity).format(Date())
            if (java.time.LocalDate.now() != themeDay) applyTheme()
            home.updateGreeting()
            val now = System.currentTimeMillis()
            handler.postDelayed(this, 60_000 - now % 60_000 + 50)
        }
    }

    /** Re-reads the inputs when something is plugged in, unplugged, switched on or renamed. */
    private val inputCallback = object : android.media.tv.TvInputManager.TvInputCallback() {
        override fun onInputStateChanged(inputId: String, state: Int) = reloadInputs()
        override fun onInputAdded(inputId: String) = reloadInputs()
        override fun onInputRemoved(inputId: String) = reloadInputs()
        override fun onInputUpdated(inputId: String) = reloadInputs()
    }

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = reloadApps()
    }

    /** Wake from sleep, a new time zone, or the clock or date being changed: pick the wallpaper again. */
    private val timeChanges = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (backgroundKey() == "mist" || backgroundKey() == "cottage") applyBackground(fade = false); applyTheme() }
    }

    // ---- Lifecycle ----------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isHome = intent.hasCategory(Intent.CATEGORY_HOME)
        demo = intent.getBooleanExtra(EXTRA_DEMO, false)
        buildUi()
        reloadApps()
        reloadInputs()
        tvInputs = (getSystemService(Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager)?.also {
            try { it.registerCallback(inputCallback, handler) } catch (_: Exception) { }
        }
        applyBackground()
        registerReceiver(packages, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        registerReceiver(timeChanges, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        })
        showPage(0)
        handler.post { home.firstFocus()?.requestFocus() }
        if (intent.getBooleanExtra("timelapse", false)) handler.postDelayed({ startTimelapse() }, 1500)
        if (intent.getBooleanExtra("wxpreview", false)) handler.postDelayed({ startWxPreview() }, 1500)
        if (intent.getBooleanExtra("themepreview", false)) handler.postDelayed({ startThemePreview() }, 1500)
        if (intent.getBooleanExtra("fadetest", false)) handler.postDelayed({ startAmbient() }, 1500)
        if (intent.getBooleanExtra("forecast", false)) handler.postDelayed({ openForecast() }, 800)
        handleHomeRequest(intent)
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(tick)
        tick.run()
        refreshWatching(false)
        resumed = true
        background.weather.running = true
        applyWeather()
        background.theme.running = true
        background.cottage.running = true
        applyTheme()
        handler.removeCallbacks(skyTick); skyTick.run()
        when (backgroundKey()) {
            "timeofday" -> applyBackground()
            "mist", "cottage" -> { applyBackground(fade = false); refreshPlace() }
        }
        noteActivity()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(slotChange)
        handler.removeCallbacks(mistPreload)
        resumed = false
        background.weather.running = false
        background.theme.running = false
        background.cottage.running = false
        handler.removeCallbacks(skyTick)
        handler.removeCallbacks(ambientStart)
        if (ambient) wake(0)
        stopWxPreview()
        stopThemePreview()
        stopTimelapse()
        home.endMove()
        forecastPanel.close()
    }

    override fun onDestroy() {
        try { unregisterReceiver(packages) } catch (_: Exception) { }
        try { unregisterReceiver(timeChanges) } catch (_: Exception) { }
        try { tvInputs?.unregisterCallback(inputCallback) } catch (_: Exception) { }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra(EXTRA_DEMO)) {
            demo = intent.getBooleanExtra(EXTRA_DEMO, false)
            refreshWatching(true)
            reloadInputs()
        }
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            isHome = true
            goHome()
        }
        intent.getStringExtra(EXTRA_PAGE)?.toIntOrNull()?.let { showPage(it); focusPage() }
        if (intent.getBooleanExtra("timelapse", false)) handler.postDelayed({ startTimelapse() }, 1500)
        if (intent.getBooleanExtra("wxpreview", false)) handler.postDelayed({ startWxPreview() }, 1500)
        if (intent.getBooleanExtra("themepreview", false)) handler.postDelayed({ startThemePreview() }, 1500)
        if (intent.getBooleanExtra("fadetest", false)) handler.postDelayed({ startAmbient() }, 1500)
        if (intent.getBooleanExtra("forecast", false)) handler.postDelayed({ openForecast() }, 800)
        if (intent.hasExtra(EXTRA_SLOT)) { forcedSlot = intent.getIntExtra(EXTRA_SLOT, 0); applyBackground() }
        handleHomeRequest(intent)
    }

    // ---- Layout -------------------------------------------------------------------------

    private fun buildUi() {
        val root = FrameLayout(this)
        rootFrame = root
        background = BackgroundView(this)
        root.addView(background, FrameLayout.LayoutParams(-1, -1))

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
        }
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(56), dp(22), dp(56), 0)
        }
        logoView = label(24f, Ui.TEXT, Ui.BOLD, logoText())
        topBar.addView(logoView)
        topBar.addView(View(this), LinearLayout.LayoutParams(dp(40), 1))
        for ((i, name) in listOf("Home", "Apps", "Inputs").withIndex()) {
            val t = tab(name)
            t.setOnFocusChangeListener { _, f -> if (f) showPage(i) }
            t.setOnClickListener { showPage(i); focusPage() }
            tabs += t
            topBar.addView(t, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        gear = IconButton(this, R.drawable.ic_settings).apply { setOnClickListener { quick.open(this) } }
        topBar.addView(gear,
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(22) })
        // The temperature by the clock: OK opens the forecast.
        wxLabel = tab("").apply { visibility = View.GONE; setOnClickListener { openForecast() } }
        topBar.addView(wxLabel, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        clock = label(17f, Ui.TEXT, Ui.MEDIUM)
        topBar.addView(clock)
        column.addView(topBar)

        pages = FrameLayout(this).apply { clipChildren = false }
        home = HomePage(this)
        appsPage = AppsPage(this)
        inputsPage = InputsPage(this)
        pages.addView(home.root, FrameLayout.LayoutParams(-1, -1))
        pages.addView(appsPage.root, FrameLayout.LayoutParams(-1, -1))
        pages.addView(inputsPage.root, FrameLayout.LayoutParams(-1, -1))
        column.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        quick = QuickSettings(this, root, column)
        forecastPanel = ForecastPanel(this, root, column)
        // Passing over the tabs on the way to the gear shouldn't leave you on another page.
        root.viewTreeObserver.addOnGlobalFocusChangeListener { _, now ->
            if (now != null && !inTopBar(now)) pageInside = page
            if ((now === gear || now === wxLabel) && page != pageInside) showPage(pageInside)
        }
    }

    private fun tab(name: String): TextView = label(15f, Ui.TEXT, Ui.MEDIUM, name).apply {
        isFocusable = true
        isClickable = true
        setPadding(dp(16), dp(8), dp(16), dp(8))
        val r = dpf(20)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(Ui.TEXT, r))
            addState(intArrayOf(android.R.attr.state_selected), rounded(Ui.PILL, r, dp(2), 0x99B9D4FF.toInt()))
            addState(intArrayOf(), rounded(Color.TRANSPARENT, r))
        }
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_selected), intArrayOf()),
            intArrayOf(Ui.INK, Ui.TEXT, 0xFFD0D6E4.toInt()),
        ))
    }

    private fun showPage(i: Int) {
        page = i.coerceIn(0, tabs.size - 1)
        if (tabs[page].visibility != View.VISIBLE) page = 0 // e.g. Inputs on a box with no HDMI ports
        tabs.forEachIndexed { k, t -> t.isSelected = k == page }
        home.root.visibility = if (page == 0) View.VISIBLE else View.GONE
        appsPage.root.visibility = if (page == 1) View.VISIBLE else View.GONE
        inputsPage.root.visibility = if (page == 2) View.VISIBLE else View.GONE
    }

    private fun firstOfPage(): View? = when (page) {
        0 -> home.firstFocus()
        1 -> appsPage.firstFocus()
        2 -> inputsPage.firstFocus()
        else -> null
    }

    private fun focusPage() { firstOfPage()?.requestFocus() }

    private fun goHome() {
        home.endMove()
        forecastPanel.close()
        quick.close()
        showPage(0)
        (home.root.getChildAt(4) as? ViewGroup)?.scrollTo(0, 0)
        (home.root.getChildAt(6) as? ViewGroup)?.scrollTo(0, 0)
        home.firstFocus()?.requestFocus() ?: tabs[0].requestFocus()
    }

    private fun inTopBar(v: View?): Boolean {
        var p: Any? = v
        while (p is View) { if (p === topBar) return true; p = p.parent }
        return false
    }

    // ---- Remote -------------------------------------------------------------------------

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        // Number keys 1–9 open that favorite, from anywhere on Home (even while it's faded).
        val n = Favorites.number(e.keyCode)
        if (n > 0 && !home.isMoving) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) openFavorite(n)
            return true
        }
        // While the interface has faded for the screen saver, the first button just brings it back.
        if (ambient || swallowUp == e.keyCode) {
            if (e.action == KeyEvent.ACTION_DOWN && ambient) { wake(WAKE_MS); swallowUp = e.keyCode }
            if (e.action == KeyEvent.ACTION_UP) swallowUp = -1
            return true
        }
        noteActivity()
        if (forecastPanel.isOpen) return forecastPanel.onKey(e)
        if (lapseLabel != null) { if (e.action == KeyEvent.ACTION_UP) stopTimelapse(); return true }
        if (wxPreviewLabel != null) { if (e.action == KeyEvent.ACTION_UP) stopWxPreview(); return true }
        if (themePreviewLabel != null) { if (e.action == KeyEvent.ACTION_UP) stopThemePreview(); return true }
        if (quick.onKey(e)) return true
        if (quick.isOpen) return super.dispatchKeyEvent(e) // focus is held inside the panel
        if (home.isMoving) return super.dispatchKeyEvent(e) // the card handles its own keys
        if (e.keyCode == KeyEvent.KEYCODE_MENU) {
            if (e.action == KeyEvent.ACTION_UP) quick.open(currentFocus)
            return true
        }
        if (e.action == KeyEvent.ACTION_DOWN) {
            val focused = currentFocus
            when (e.keyCode) {
                // Up from a page's first row always lands on that page's tab.
                KeyEvent.KEYCODE_DPAD_UP -> if (focused != null && !inTopBar(focused)) {
                    val next = FocusFinder.getInstance().findNextFocus(window.decorView as ViewGroup, focused, View.FOCUS_UP)
                    if (next == null || inTopBar(next)) { tabs[page].requestFocus(); return true }
                }
                // Down from the top bar goes into the page.
                KeyEvent.KEYCODE_DPAD_DOWN -> if (inTopBar(focused)) {
                    firstOfPage()?.let { it.requestFocus(); return true }
                    return true
                }
                KeyEvent.KEYCODE_BACK -> { onBack(); return true }
            }
        }
        if (e.keyCode == KeyEvent.KEYCODE_BACK) return true
        return super.dispatchKeyEvent(e)
    }

    private fun onBack() {
        val first = home.firstFocus()
        when {
            page != 0 -> goHome()
            currentFocus !== first && first != null -> goHome()
            !isHome -> finish()
        }
    }

    // ---- Apps ---------------------------------------------------------------------------

    private fun reloadApps() {
        allApps = Apps.load(this)
        val hidden = Hidden.get(this)
        apps = allApps.filter { it.pkg !in hidden }
        val byPkg = apps.associateBy { it.pkg }
        home.bindFavorites(Favorites.get(this, apps).mapNotNull { byPkg[it] })
        appsPage.bind(apps)
    }

    private fun favorites(): MutableList<String> = Favorites.get(this, apps)

    private fun openFavorite(n: Int) {
        val pkg = favorites().getOrNull(n - 1)
        val app = apps.firstOrNull { it.pkg == pkg }
        if (app == null) { toast("No favorite in spot $n"); return }
        wake(0)
        quick.close(); forecastPanel.close()
        launch(app)
    }

    fun openForecast() {
        quick.close()
        forecastPanel.open()
    }

    fun launch(app: AppEntry) {
        try { startActivity(app.launch) } catch (_: Exception) { toast("Couldn't open ${app.label}") }
    }

    // ---- Inputs -------------------------------------------------------------------------

    /**
     * Streaming boxes (Chromecast, Shield…) have no HDMI or AV inputs of their own, so the Inputs tab is
     * hidden there. It comes back by itself if the system ever reports one.
     */
    private fun reloadInputs() {
        val ports = Inputs.load(this, demo)
        inputsPage.bind(ports)
        val show = ports.isNotEmpty()
        val tab = tabs.getOrNull(2) ?: return
        if ((tab.visibility == View.VISIBLE) == show) return
        val wasHere = page == 2
        tab.visibility = if (show) View.VISIBLE else View.GONE
        if (!show && wasHere) goHome()
    }

    fun switchInput(port: Inputs.Port) {
        when {
            port.id == null -> toast("Demo input")
            !Inputs.switchTo(this, port) -> toast("Couldn't switch to ${port.portName}")
        }
    }

    fun inputMenu(port: Inputs.Port) {
        val id = port.id
        if (id == null) { toast("Demo input"); return }
        val choices = listOf(null) + Profile.values().filter { it != Profile.NONE && it != Profile.DEVICE && it != Profile.AV } + Profile.DEVICE
        val names = choices.map { it?.title?.let { t -> if (it == Profile.DEVICE) "Other device" else t } ?: "Automatic (detect it)" }
        val current = Inputs.override(this, id)
        menu("What's on ${port.portName}?", names, choices.indexOf(current).coerceAtLeast(0)) { which ->
            Inputs.setOverride(this, id, choices[which])
            reloadInputs()
        }
    }

    fun openTvSetting(screen: TvSettings.Screen) {
        if (!TvSettings.open(this, screen)) toast("This TV has no settings screen for that")
    }

    private fun appInfo(app: AppEntry) {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { toast("No app info screen on this TV") }
    }

    fun favoriteMenu(app: AppEntry, index: Int) {
        menu(app.label, listOf("Move", "Remove from Favorites", "App info")) { which ->
            when (which) {
                0 -> home.startMove(index)
                1 -> {
                    val f = favorites().apply { remove(app.pkg) }
                    Favorites.save(this, f)
                    reloadApps()
                    goHome()
                }
                2 -> appInfo(app)
            }
        }
    }

    fun appMenu(app: AppEntry) {
        val f = favorites()
        val isFav = app.pkg in f
        menu(app.label, listOf(if (isFav) "Remove from Favorites" else "Add to Favorites", "Hide from MyTV", "App info")) { which ->
            when (which) {
                0 -> {
                    if (isFav) f.remove(app.pkg) else f.add(app.pkg)
                    Favorites.save(this, f)
                    val byPkg = apps.associateBy { it.pkg }
                    home.bindFavorites(f.mapNotNull { byPkg[it] })
                    toast(if (isFav) "Removed from Favorites" else "Added to Favorites")
                }
                1 -> {
                    Hidden.save(this, Hidden.get(this) + app.pkg)
                    reloadApps()
                    appsPage.firstFocus()?.requestFocus()
                    toast("${app.label} hidden. Quick Settings \u2192 Hidden apps brings it back.")
                }
                2 -> appInfo(app)
            }
        }
    }

    /** Quick Settings: unhide apps. */
    fun hiddenAppsMenu() {
        val hidden = Hidden.get(this)
        val list = allApps.filter { it.pkg in hidden }
        if (list.isEmpty()) { toast("No hidden apps"); return }
        menu("Hidden apps \u2014 pick one to show it again", list.map { it.label }) { which ->
            Hidden.save(this, hidden - list[which].pkg)
            reloadApps()
            toast("${list[which].label} is back in Apps")
        }
    }

    fun hiddenCount(): Int = allApps.count { it.pkg in Hidden.get(this) }

    // ---- Plex: Continue Watching --------------------------------------------------------

    fun refreshWatching(force: Boolean) {
        if (demo) {
            watching = DEMO
            home.bindWatching(HomePage.Watching.Items("Demo", DEMO))
            return
        }
        if (!Plex.linked(this)) {
            watching = emptyList()
            home.bindWatching(HomePage.Watching.NotLinked)
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - watchingAt < 60_000 && watching.isNotEmpty()) return
        val server = Plex.serverName(this)
        if (watching.isEmpty()) home.bindWatching(HomePage.Watching.Loading(server))
        Thread {
            val items = Plex.continueWatching(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val hadFocus = currentFocus?.let { !inTopBar(it) && page == 0 && !home.isTopRow(it) } == true
                if (items == null) {
                    if (watching.isEmpty()) home.bindWatching(HomePage.Watching.Unreachable(server))
                } else {
                    watching = items
                    watchingAt = System.currentTimeMillis()
                    home.bindWatching(HomePage.Watching.Items(server, items))
                    if (backgroundKey() == "plex") applyBackground()
                }
                if (hadFocus && currentFocus == null) home.firstFocus()?.requestFocus()
            }
        }.start()
    }

    fun openWatching(item: Plex.Item) {
        if (item.demoColors != null) { toast("Demo item"); return }
        if (!Plex.open(this, item)) toast("Plex isn't installed")
    }

    fun linkPlex() {
        val code = label(46f, Ui.TEXT, Ui.BOLD, "····").apply { letterSpacing = 0.25f; gravity = Gravity.CENTER }
        val msg = label(15f, Ui.SUB, Ui.REGULAR, "Getting a code from plex.tv…").apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(20), dp(32), dp(8))
            addView(label(15f, Ui.TEXT, Ui.REGULAR, "On your phone or computer, go to  plex.tv/link  and enter:").apply { gravity = Gravity.CENTER })
            addView(code, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
            addView(msg)
        }
        var open = true
        val dlg = AlertDialog.Builder(this, DIALOG_THEME)
            .setTitle("Link Plex")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .create()
        dlg.setOnDismissListener { open = false }
        dlg.show()
        Thread {
            try {
                val pin = Plex.newPin(this)
                runOnUiThread { code.text = pin.code; msg.text = "Waiting for you to enter the code…" }
                val until = System.currentTimeMillis() + 15 * 60_000
                var token: String? = null
                while (open && token == null && System.currentTimeMillis() < until) {
                    Thread.sleep(2000)
                    token = try { Plex.pinToken(this, pin) } catch (_: Exception) { null }
                }
                if (token == null) {
                    runOnUiThread { if (open) msg.text = "The code expired. Cancel and try again." }
                    return@Thread
                }
                runOnUiThread { msg.text = "Linked. Finding your Plex server…" }
                val servers = Plex.servers(this, token)
                runOnUiThread {
                    when {
                        servers.isEmpty() -> msg.text = "This Plex account has no servers."
                        servers.size == 1 -> connect(servers[0], dlg)
                        else -> {
                            dlg.dismiss()
                            menu("Which Plex server?", servers.map { it.name + if (it.owned) "" else "  (shared)" }) { connect(servers[it], null) }
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { if (open) msg.text = "Couldn't reach plex.tv (${e.javaClass.simpleName}). Check the internet connection." }
            }
        }.start()
    }

    private fun connect(s: Plex.Server, dlg: AlertDialog?) {
        Thread {
            val ok = Plex.use(this, s)
            runOnUiThread {
                dlg?.dismiss()
                toast(if (ok) "Plex linked: ${s.name}" else "Linked ${s.name}, but it isn't answering right now")
                watching = emptyList()
                refreshWatching(true)
            }
        }.start()
    }

    // ---- Background ---------------------------------------------------------------------

    /** Mountainous Mist is the default once its 12 pictures are on the TV, then the six photos, then Midnight. */
    private fun backgroundKey(): String = Saver.homeBackground(this)

    // ---- Mountainous Mist ---------------------------------------------------------------

    private var resumed = false
    private var shownMist = -1
    private var preloaded: Pair<Int, android.graphics.Bitmap>? = null
    private val mistPreload = Runnable { preloadNextMist() }
    private val screenW get() = resources.displayMetrics.widthPixels

    /**
     * Shows the wallpaper that's due now. [fade]: crossfade if it changes while Home is on screen;
     * otherwise (launch, wake, coming back from an app) the right one appears at once.
     */
    private fun applyMist(fade: Boolean) {
        val now = Mist.now(this)
        logPlan(now)
        val fadeMs = if (fade && resumed) Mist.fadeSeconds(this) * 1000L else 0L
        if (now.index != shownMist) {
            val f = Mist.file(this, now.index)
            if (f == null) { shownMist = -1; background.setPreset("midnight"); return }
            val ready = preloaded?.takeIf { it.first == now.index }?.second
            preloaded = null
            shownMist = now.index
            background.weather.cloudColor = cloudColorNow()
            if (ready != null) background.setPicture(ready, fadeMs)
            else {
                val want = now.index
                Images.file(f, screenW, fullColor = true) { b ->
                    if (shownMist == want && backgroundKey() == "mist") {
                        if (b != null) background.setPicture(b, fadeMs) else { shownMist = -1; background.setPreset("midnight") }
                    }
                }
            }
        }
        if (now.nextChange != Long.MAX_VALUE) {
            val wait = now.nextChange - System.currentTimeMillis()
            // Decode the next picture a minute early, then swap on the dot.
            handler.postDelayed(mistPreload, (wait - 60_000).coerceAtLeast(0))
            handler.postDelayed(slotChange, wait.coerceAtLeast(0) + 250)
        }
    }

    // ---- Woodland Cottage ---------------------------------------------------------------

    private var shownCottage: Pair<Cottage.Set, Int>? = null

    /** The season's picture for this time of day: the same one the screen saver shows. */
    private fun applyCottage(fade: Boolean) {
        val now = Cottage.now(this)
        val want = now.set to now.stage
        if (want != shownCottage) {
            val f = Cottage.file(this, now.set, now.stage)
            if (f == null) { shownCottage = null; background.cottage.clear(); background.setPreset("midnight"); return }
            shownCottage = want
            val fadeMs = if (fade && resumed) 20_000L else 0L
            Images.file(f, screenW, fullColor = true) { b ->
                if (shownCottage != want || backgroundKey() != "cottage") return@file
                if (b == null) { shownCottage = null; background.setPreset("midnight"); return@file }
                background.weather.cloudColor = Cottage.cloudColor(now.stage)
                background.setPicture(b, fadeMs)
                background.cottage.show(now.set, now.stage, CottageEffects.Spots.find(b, now.stage), fadeMs)
            }
        }
        handler.postDelayed(slotChange, (now.nextChange - System.currentTimeMillis()).coerceAtLeast(0) + 500)
    }

    // ---- Fading for the screen saver ---------------------------------------------------
    //
    // MyTV knows when the TV's screen saver is due (Settings → screen saver "start after"), so a few
    // seconds before it, Home slowly fades everything but the background away. The screen saver then
    // opens on the same picture, so the hand-over can't be seen. When the screen saver ends, MyTV gets
    // the screen back and fades everything in again. Without a screen saver, any button does the same.

    private var ambient = false
    private var swallowUp = -1
    private val ambientStart = Runnable { startAmbient() }

    /** The TV's idle delay before its screen saver, or 0 if unknown. */
    private fun idleTimeoutMs(): Long = try {
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT).toLong()
    } catch (_: Exception) { 0L }

    private fun noteActivity() {
        handler.removeCallbacks(ambientStart)
        if (!resumed) return
        val t = idleTimeoutMs()
        if (t < 30_000L || t > 24 * 3_600_000L) return
        handler.postDelayed(ambientStart, t - AMBIENT_LEAD_MS)
    }

    private fun fading(): List<View> =
        (0 until rootFrame.childCount).map { rootFrame.getChildAt(it) }.filter { it !== background } + background.scrimView

    private fun startAmbient() {
        if (ambient || !resumed) return
        // Not while something else is going on: a menu or dialog, a preview, or a card being moved.
        if (!hasWindowFocus() || lapseLabel != null || wxPreviewLabel != null || themePreviewLabel != null || home.isMoving) {
            noteActivity(); return
        }
        ambient = true
        for (v in fading()) v.animate().alpha(0f).setDuration(AMBIENT_FADE_MS).setStartDelay(0).start()
    }

    private fun wake(ms: Long) {
        if (!ambient) return
        ambient = false
        for (v in fading()) { v.animate().cancel(); if (ms <= 0) v.alpha = 1f else v.animate().alpha(1f).setDuration(ms).start() }
        noteActivity()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The screen saver has ended and Home is on screen again.
        if (hasFocus && ambient) wake(WAKE_MS)
        if (hasFocus) noteActivity()
    }

    // ---- Weather on the background --------------------------------------------------

    /** Checks the weather every 30 minutes while Home is showing (it's skipped if a reading is fresh). */
    private val skyTick = object : Runnable {
        override fun run() {
            refreshSky(force = false)
            handler.postDelayed(this, Sky.REFRESH_MS)
        }
    }

    private fun refreshSky(force: Boolean) {
        if (!force && !Sky.due(this)) return
        if (!Sky.effectsOn(this) && !Sky.showTemp(this)) return
        Thread {
            val place = Where.known(this) ?: Where.refresh(this)
            val r = place?.let { Sky.refresh(this, it) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                applyWeather()
                if (force) toast(if (r != null) "Weather: ${r.condition.label}, ${r.tempF}°" else "Couldn't get the weather right now")
            }
        }.start()
    }

    private fun applyWeather() {
        if (wxPreviewLabel != null) return
        val r = Sky.cached(this)
        background.weather.condition = if (Sky.effectsOn(this) && r != null) r.condition else Sky.Condition.CLEAR
        background.weather.windMph = r?.windMph ?: 0
        background.weather.cloudColor = cloudColorNow()
        if (r != null && Sky.showTemp(this)) {
            wxLabel.text = "${r.tempF}°  ${r.condition.label}"
            wxLabel.visibility = View.VISIBLE
        } else wxLabel.visibility = View.GONE
    }

    /** White clouds by day, rosy at dusk, dark blue-grey at night (by the Mist stage, else the hour). */
    private fun cloudColorNow(): Int {
        if (backgroundKey() == "cottage") shownCottage?.let { return Cottage.cloudColor(it.second) }
        val stage = if (backgroundKey() == "mist" && shownMist >= 0) shownMist else {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            when { h < 5 || h >= 20 -> 11; h < 7 -> 1; h >= 17 -> 9; else -> 6 }
        }
        return Mist.cloudColor(stage)
    }

    fun weatherName(): String {
        if (!Sky.effectsOn(this)) return "Off"
        return Sky.cached(this)?.condition?.label ?: "On"
    }

    /** Quick Settings → Weather effects. */
    fun chooseWeather() {
        val on = Sky.effectsOn(this); val temp = Sky.showTemp(this)
        val r = Sky.cached(this)
        val now = r?.let { "  (now: ${it.condition.label}, ${it.tempF}°F, wind ${it.windMph} mph)" } ?: ""
        val items = listOf(
            (if (on) "Turn weather effects off" else "Turn weather effects on") + now,
            if (temp) "Hide the temperature by the clock" else "Show the temperature by the clock",
            "Preview each effect",
            "Check the weather now",
        )
        menu("Weather effects", items) { which ->
            when (which) {
                0 -> { Sky.setEffectsOn(this, !on); applyWeather(); if (!on) refreshSky(force = false) }
                1 -> { Sky.setShowTemp(this, !temp); applyWeather(); if (!temp) refreshSky(force = false) }
                2 -> startWxPreview()
                3 -> refreshSky(force = true)
            }
        }
    }

    private var wxPreviewLabel: TextView? = null
    private var wxPreviewStep = 0
    private val wxPreviewNext = Runnable { wxPreviewShow() }
    private val WX_STEPS = listOf(
        Sky.Condition.CLEAR, Sky.Condition.CLOUDY, Sky.Condition.OVERCAST, Sky.Condition.FOG, Sky.Condition.DRIZZLE,
        Sky.Condition.RAIN, Sky.Condition.HEAVY_RAIN, Sky.Condition.STORM, Sky.Condition.SNOW, Sky.Condition.HEAVY_SNOW,
    )

    private fun startWxPreview() {
        if (wxPreviewLabel != null || lapseLabel != null || themePreviewLabel != null) return
        val label = previewLabel()
        wxPreviewLabel = label
        wxPreviewStep = 0
        background.weather.windMph = 8
        wxPreviewShow()
    }

    private fun wxPreviewShow() {
        val label = wxPreviewLabel ?: return
        if (wxPreviewStep >= WX_STEPS.size) { stopWxPreview(); return }
        val c = WX_STEPS[wxPreviewStep]
        background.weather.condition = c
        background.weather.cloudColor = cloudColorNow()
        label.text = "Weather preview   ·   ${wxPreviewStep + 1}/${WX_STEPS.size}  ${c.label}   ·   any button stops"
        wxPreviewStep++
        handler.postDelayed(wxPreviewNext, if (c == Sky.Condition.STORM) 12_000L else 6_000L)
    }

    private fun stopWxPreview() {
        val label = wxPreviewLabel ?: return
        wxPreviewLabel = null
        handler.removeCallbacks(wxPreviewNext)
        rootFrame.removeView(label)
        applyWeather()
    }

    // ---- Seasonal themes ------------------------------------------------------------------

    private var themeDay: java.time.LocalDate? = null
    private var activeTheme: Themes.Active? = null

    private fun logoText() = SpannableString("MyTV").apply {
        setSpan(ForegroundColorSpan(Ui.ACCENT), 2, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Picks today's theme (or none) and shows it. */
    private fun applyTheme() {
        themeDay = java.time.LocalDate.now()
        if (themePreviewLabel != null) return
        activeTheme = if (Themes.enabled(this)) Themes.forDate(this) else null
        showTheme(activeTheme)
    }

    private fun showTheme(a: Themes.Active?) {
        background.theme.kind = a?.kind
        Ui.ACCENT = a?.kind?.accent ?: Ui.BLUE
        Ui.FOCUS = a?.kind?.accent ?: Ui.TEXT
        logoView.text = logoText()
        home.greetingOverride = a?.greeting
        home.updateGreeting()
        Glass.applyAll(rootFrame) // re-rings every card in the new color
    }

    fun themeName(): String = when {
        !Themes.enabled(this) -> "Off"
        else -> activeTheme?.kind?.label ?: "Automatic"
    }

    /** Quick Settings → Seasonal themes. */
    fun chooseThemes() {
        val on = Themes.enabled(this)
        val now = activeTheme?.let { "  (today: ${it.kind.label})" } ?: Themes.next(this)?.let { "  (next: $it)" } ?: ""
        val b = Themes.birthdays(this).size
        val ann = Themes.anniversary(this)
        val cel = Themes.celebration(this)
        val items = listOf(
            (if (on) "Turn seasonal themes off" else "Turn seasonal themes on") + now,
            "Birthdays  ($b of ${Themes.MAX_BIRTHDAYS})",
            "Anniversary  (" + (ann?.label() ?: "not set") + ")",
            "Celebration  (" + (cel?.let { "${it.date.label()}: ${Themes.tidy(it.phrase)}" } ?: "not set") + ")",
            "Preview each theme",
            "This year's dates",
        )
        menu("Seasonal themes", items) { which ->
            when (which) {
                0 -> { Themes.setEnabled(this, !on); applyTheme(); toast(if (on) "Seasonal themes off" else "Seasonal themes on") }
                1 -> birthdaysMenu()
                2 -> anniversaryMenu()
                3 -> celebrationMenu()
                4 -> startThemePreview()
                5 -> themeCalendar()
            }
        }
    }

    private fun themeCalendar() {
        val year = java.time.LocalDate.now().year
        val lines = Themes.calendar(year).joinToString("\n") { (name, dates) -> "$name:  $dates" }
        val mine = buildList {
            Themes.birthdays(this@MainActivity).forEach { add("${it.date.label()}:  Happy Birthday, ${it.name}!") }
            Themes.anniversary(this@MainActivity)?.let { add("${it.label()}:  Happy Anniversary.") }
            Themes.celebration(this@MainActivity)?.let { add("${it.date.label()}:  ${Themes.tidy(it.phrase)}") }
        }.joinToString("\n")
        AlertDialog.Builder(this, DIALOG_THEME)
            .setTitle("Seasonal themes in $year")
            .setMessage(lines + if (mine.isNotEmpty()) "\n\nYour dates (these win over a holiday):\n$mine" else "")
            .setPositiveButton("OK", null)
            .show()
    }

    /** Month, then day; Feb 29 is allowed. */
    private fun pickDay(title: String, done: (Themes.Day) -> Unit) {
        val months = java.text.DateFormatSymbols(java.util.Locale.US).months.take(12)
        menu("$title: month", months) { m ->
            val days = java.time.YearMonth.of(2024, m + 1).lengthOfMonth() // 2024 is a leap year
            menu("$title: day in ${months[m]}", (1..days).map { it.toString() }) { d -> done(Themes.Day(m + 1, d + 1)) }
        }
    }

    private fun birthdaysMenu() {
        val list = Themes.birthdays(this)
        val full = list.size >= Themes.MAX_BIRTHDAYS
        val items = list.map { "${it.date.label()}  ·  ${it.name}" } + (if (full) "All ${Themes.MAX_BIRTHDAYS} used: remove one to add another" else "Add a birthday")
        menu("Birthdays  (${list.size} of ${Themes.MAX_BIRTHDAYS})", items) { which ->
            if (which < list.size) {
                val b = list[which]
                AlertDialog.Builder(this, DIALOG_THEME)
                    .setTitle("${b.name}, ${b.date.label()}")
                    .setMessage("Remove this birthday?")
                    .setPositiveButton("Remove") { _, _ ->
                        Themes.saveBirthdays(this, list.filterIndexed { i, _ -> i != which }); applyTheme(); toast("Removed ${b.name}")
                    }
                    .setNegativeButton("Keep", null)
                    .show()
            } else if (!full) {
                askText("Whose birthday?", "Name, e.g. Sam", "", Themes.MAX_NAME) { name ->
                    pickDay("$name's birthday") { day ->
                        Themes.saveBirthdays(this, Themes.birthdays(this) + Themes.Birthday(name, day))
                        applyTheme(); toast("Saved: ${day.label()}, Happy Birthday, $name!")
                    }
                }
            } else birthdaysMenu()
        }
    }

    private fun anniversaryMenu() {
        val cur = Themes.anniversary(this)
        val set = { pickDay("Anniversary") { d -> Themes.setAnniversary(this, d); applyTheme(); toast("Anniversary: ${d.label()}") } }
        if (cur == null) { set(); return }
        menu("Anniversary: ${cur.label()}", listOf("Change the date", "Remove it")) { w ->
            if (w == 0) set() else { Themes.setAnniversary(this, null); applyTheme(); toast("Anniversary removed") }
        }
    }

    private fun celebrationMenu() {
        val cur = Themes.celebration(this)
        val set = {
            askText("Celebration phrase (up to ${Themes.MAX_PHRASE} characters)", "e.g. Congratulations, Jo!", cur?.phrase ?: "", Themes.MAX_PHRASE) { text ->
                pickDay("Celebration") { d ->
                    Themes.setCelebration(this, Themes.Celebration(d, text)); applyTheme(); toast("Saved: ${d.label()}, ${Themes.tidy(text)}")
                }
            }
        }
        if (cur == null) { set(); return }
        menu("Celebration: ${cur.date.label()}, ${Themes.tidy(cur.phrase)}", listOf("Change it", "Remove it")) { w ->
            if (w == 0) set() else { Themes.setCelebration(this, null); applyTheme(); toast("Celebration removed") }
        }
    }

    private fun askText(title: String, hint: String, initial: String, maxLen: Int, done: (String) -> Unit) {
        val input = android.widget.EditText(this).apply {
            this.hint = hint
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            filters = arrayOf(android.text.InputFilter.LengthFilter(maxLen))
            setText(initial.take(maxLen)); setSelection(text.length)
        }
        val pad = dp(24)
        val box = FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        val dialog = AlertDialog.Builder(this, DIALOG_THEME)
            .setTitle(title).setView(box)
            .setPositiveButton("Next", null).setNegativeButton("Cancel", null)
            .create()
        val save = {
            val t = input.text.toString().trim()
            if (t.isEmpty()) toast("Type something first")
            else {
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
                dialog.dismiss(); done(t)
            }
        }
        input.setOnEditorActionListener { _, action, _ -> if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { save(); true } else false }
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save() }; input.requestFocus() }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
    }

    private var themePreviewLabel: TextView? = null
    private var themePreviewStep = 0
    private val themePreviewNext = Runnable { themePreviewShow() }

    private fun startThemePreview() {
        if (themePreviewLabel != null || wxPreviewLabel != null || lapseLabel != null) return
        themePreviewLabel = previewLabel()
        themePreviewStep = 0
        themePreviewShow()
    }

    private fun themePreviewShow() {
        val label = themePreviewLabel ?: return
        val all = Themes.Kind.values()
        if (themePreviewStep >= all.size) { stopThemePreview(); return }
        val k = all[themePreviewStep]
        showTheme(Themes.Active(k, Themes.sample(k)))
        label.text = "Theme preview   ·   ${themePreviewStep + 1}/${all.size}  ${k.label}   ·   any button stops"
        themePreviewStep++
        handler.postDelayed(themePreviewNext, 8_000L)
    }

    private fun stopThemePreview() {
        val label = themePreviewLabel ?: return
        themePreviewLabel = null
        handler.removeCallbacks(themePreviewNext)
        rootFrame.removeView(label)
        applyTheme()
    }

    /** The pill along the bottom used by the time lapse and the weather preview. */
    private fun previewLabel(): TextView {
        val label = label(18f, Ui.TEXT, Ui.MEDIUM).apply {
            background = rounded(0xCC0B1226.toInt(), dpf(22))
            setPadding(dp(22), dp(12), dp(22), dp(12))
            elevation = dpf(12)
        }
        rootFrame.addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(36) })
        return label
    }

    // ---- Time lapse: the whole day in about a minute ----------------------------------

    private var lapseLabel: TextView? = null
    private var lapseStep = 0
    private val lapseNext = Runnable { lapseShow() }
    private val LAPSE_HOLD = 5000L
    private val LAPSE_FADE = 2500L

    private fun startTimelapse() {
        if (!Mist.ready(this) || lapseLabel != null) return
        handler.removeCallbacks(slotChange); handler.removeCallbacks(mistPreload)
        stopWxPreview(); stopThemePreview()
        val label = previewLabel()
        lapseLabel = label
        lapseStep = 0
        lapseShow()
    }

    private fun lapseShow() {
        val label = lapseLabel ?: return
        if (lapseStep >= Mist.COUNT) { stopTimelapse(); return }
        val i = lapseStep
        val plan = Mist.now(this).plan
        val t = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(plan.starts[i]))
        val f = Mist.file(this, i) ?: run { stopTimelapse(); return }
        Images.file(f, screenW, fullColor = true) { b ->
            if (lapseLabel !== label) return@file
            if (b != null) background.setPicture(b, if (i == 0) 0L else LAPSE_FADE)
            label.text = "Time lapse   ·   ${i + 1}/12  ${Mist.NAMES[i]}  ·  $t" + (if (plan.solar) "" else " (fixed)") + "   ·   any button stops"
            lapseStep++
            handler.postDelayed(lapseNext, LAPSE_HOLD)
        }
    }

    private fun stopTimelapse() {
        val label = lapseLabel ?: return
        lapseLabel = null
        handler.removeCallbacks(lapseNext)
        rootFrame.removeView(label)
        shownMist = -1
        preloaded = null
        applyBackground(fade = false)
    }

    private fun preloadNextMist() {
        val next = Mist.now(this, System.currentTimeMillis() + 61_000).index
        if (next == shownMist || preloaded?.first == next) return
        val f = Mist.file(this, next) ?: return
        Images.file(f, screenW, fullColor = true) { b -> if (b != null) preloaded = next to b }
    }

    private var loggedPlan: java.time.LocalDate? = null
    private fun logPlan(n: Mist.Now) {
        if (loggedPlan == n.plan.date) return
        loggedPlan = n.plan.date
        val t = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US)
        val place = Where.known(this)?.name ?: "unknown place"
        android.util.Log.i("MyTV", "Mist ${Mist.mode(this).key} for ${n.plan.date} at $place (${if (n.plan.solar) "solar" else "fixed"}): " +
            n.plan.starts.mapIndexed { i, s -> "${Mist.NAMES[i]} ${t.format(java.util.Date(s))}" }.joinToString(" · "))
    }

    /** Looks the TV's place up again (at most once a day) and re-plans if it moved. */
    private fun refreshPlace() {
        if (Mist.mode(this) != Mist.Mode.SOLAR || !Where.due(this)) return
        Thread {
            val p = Where.refresh(this)
            if (p != null) runOnUiThread { loggedPlan = null; if (backgroundKey() == "mist") applyBackground(fade = true) }
        }.start()
    }

    private var shownSlot = -1
    private var forcedSlot = 0 // preview aid: --ei slot 1..6
    private val slotChange = Runnable { applyBackground(fade = true) }

    private fun photoFile(): File? = Saver.photoFile(this)

    private fun applyBackground(fade: Boolean = false) {
        handler.removeCallbacks(slotChange)
        handler.removeCallbacks(mistPreload)
        val key = backgroundKey()
        if (key != "timeofday") shownSlot = -1
        if (key != "mist") { shownMist = -1; preloaded = null }
        if (key != "cottage") { shownCottage = null; background.cottage.clear() }
        when (key) {
            "mist" -> applyMist(fade)
            "cottage" -> applyCottage(fade)
            "timeofday" -> {
                val slot = if (forcedSlot in 1..6) forcedSlot else TimeOfDay.slotNow()
                val f = TimeOfDay.file(this, slot)
                if (f == null) { shownSlot = -1; background.setPreset("midnight") }
                else if (slot != shownSlot) {
                    shownSlot = slot
                    val fadeMs = if (fade && resumed) 1500L else 0L
                    Images.file(f, resources.displayMetrics.widthPixels) { b -> if (b != null) background.setPicture(b, fadeMs) else { shownSlot = -1; background.setPreset("midnight") } }
                }
                // Swap the picture the moment the next time slot starts, even if nobody touches the remote.
                if (forcedSlot !in 1..6) handler.postDelayed(slotChange, TimeOfDay.millisToNextSlot() + 500)
            }
            "photo" -> {
                val f = photoFile()
                if (f == null) background.setPreset("midnight")
                else Images.file(f, resources.displayMetrics.widthPixels) { b -> if (b != null) background.setPicture(b) else background.setPreset("midnight") }
            }
            "plex" -> {
                val url = watching.firstOrNull()?.let { Plex.backdrop(this, it) }
                if (url == null) background.setPreset("midnight")
                else Images.bitmap(url) { b -> if (b != null) background.setPicture(b) }
            }
            else -> background.setPreset(key)
        }
    }

    fun chooseBackground() {
        val presets = BackgroundView.PRESETS
        val names = listOf("Woodland Cottage (follows the season and the sun)", "Mountainous Mist (12, follows the sun)", "Time of day (your 6 photos)") + presets.map { it.name } + listOf("Plex artwork (what you're watching)", "My own photo")
        val keys = listOf("cottage", "mist", "timeofday") + presets.map { it.key } + listOf("plex", "photo")
        menu("Background", names, keys.indexOf(backgroundKey())) { which ->
            val key = keys[which]
            if (key == "timeofday" && !TimeOfDay.ready(this)) {
                AlertDialog.Builder(this, DIALOG_THEME)
                    .setTitle("Pictures missing")
                    .setMessage("The six time-of-day pictures (tod-1.jpg … tod-6.jpg) aren't in\nAndroid/data/$packageName/files/backgrounds/ on this TV.")
                    .setPositiveButton("OK", null)
                    .show()
                return@menu
            }
            if (key == "cottage" && !Cottage.ready(this)) {
                AlertDialog.Builder(this, DIALOG_THEME)
                    .setTitle("Pictures missing")
                    .setMessage("The 24 Woodland Cottage pictures (cottage-<season>-1.jpg … -4.jpg) aren't in\nAndroid/data/$packageName/files/backgrounds/ on this TV.")
                    .setPositiveButton("OK", null)
                    .show()
                return@menu
            }
            if (key == "mist" && !Mist.ready(this)) {
                AlertDialog.Builder(this, DIALOG_THEME)
                    .setTitle("Pictures missing")
                    .setMessage("The 12 Mist wallpapers (mist-01.jpg … mist-12.jpg) aren't in\nAndroid/data/$packageName/files/backgrounds/ on this TV.")
                    .setPositiveButton("OK", null)
                    .show()
                return@menu
            }
            if (key == "photo" && photoFile() == null) {
                AlertDialog.Builder(this, DIALOG_THEME)
                    .setTitle("No photo yet")
                    .setMessage("Copy a JPG or PNG named background.jpg to this TV's folder\nAndroid/data/$packageName/files/\n(for example with adb push), then pick this again.")
                    .setPositiveButton("OK", null)
                    .show()
                return@menu
            }
            if (key == "plex" && !Plex.linked(this) && !demo) toast("Link Plex first; until then this uses Midnight")
            getSharedPreferences("home", MODE_PRIVATE).edit().putString("background", key).apply()
            applyBackground()
        }
    }

    /** Quick Settings → Transparency: how see-through the tiles and the panel are. */
    fun chooseGlass() {
        val levels = Glass.LEVELS
        menu("Transparency", levels.map { it.name }, levels.indexOf(Glass.current(this))) { which ->
            Glass.set(this, levels[which].key)
            Glass.applyAll(window.decorView)
        }
    }

    // ---- Top bar actions ----------------------------------------------------------------

    // ---- Quick Settings: MyTV's own options ---------------------------------------------

    fun backgroundName(): String = BackgroundView.PRESETS.firstOrNull { it.key == backgroundKey() }?.name
        ?: when (backgroundKey()) { "cottage" -> "Woodland Cottage"; "mist" -> "Mountainous Mist"; "timeofday" -> "Time of day"; "plex" -> "Plex artwork"; else -> "My own photo" }

    fun isMist() = backgroundKey() == "mist"

    fun screenSaverName(): String = Saver.name(this)

    fun chooseScreenSaver() {
        val all = Saver.backgrounds()
        val keys = listOf(Saver.MATCH) + all.map { it.first }
        val names = listOf("Match Home background (now ${Saver.nameOf(backgroundKey())})") + all.map { (k, n) ->
            when (k) {
                "cottage" -> "$n (follows the season and the sun)"
                "mist" -> "$n (follows the sun)"
                "timeofday" -> "$n (your 6 photos)"
                "plex" -> "$n (slideshow of what you're watching)"
                else -> n
            }
        }
        menu("Screen saver", names, keys.indexOf(Saver.choice(this))) { which ->
            val key = keys[which]
            if (key != Saver.MATCH && !Saver.available(this, key)) {
                toast(if (key == "plex") "Link Plex first" else "Those pictures aren't on this TV yet")
                return@menu
            }
            Saver.setChoice(this, key)
            toast("Screen saver: ${Saver.nameOf(Saver.sceneKey(this))}")
        }
    }

    fun mistScheduleName(): String = when (Mist.mode(this)) {
        Mist.Mode.SOLAR -> "Solar aware"
        Mist.Mode.FIXED -> "Fixed"
        Mist.Mode.MANUAL -> Mist.NAMES[Mist.manualPick(this)]
    }

    fun mistFadeName(): String = Mist.fadeSeconds(this).let { if (it == 0) "Instant" else "$it s" }

    /** Quick Settings → Wallpaper schedule. */
    fun chooseMistSchedule() {
        val t = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US)
        val today = Mist.plan(java.time.LocalDate.now(), java.time.ZoneId.systemDefault(), Where.known(this), true)
        val sunNote = today.sun?.let { "  (sunrise ${t.format(java.util.Date(it.sunrise))}, sunset ${t.format(java.util.Date(it.sunset))})" }
            ?: "  (place unknown: using the fixed times)"
        val place = Where.known(this)
        val modes = Mist.Mode.values()
        val names = listOf(
            modes[0].label + sunNote,
            modes[1].label,
            "Manual: " + (if (Mist.mode(this) == Mist.Mode.MANUAL) Mist.NAMES[Mist.manualPick(this)] else "choose a wallpaper…"),
            "Location: " + (place?.name?.ifBlank { null } ?: "not found yet") + (if (Where.isManual(this)) "" else " (automatic)") + "  · change…",
            "Today's times",
            "Watch today as a time lapse",
        )
        menu("Wallpaper schedule", names, modes.indexOf(Mist.mode(this))) { which ->
            when (which) {
                0, 1 -> { Mist.setMode(this, modes[which]); loggedPlan = null; applyBackground(fade = true); if (which == 0) refreshPlace() }
                2 -> chooseMistWallpaper()
                3 -> locationMenu()
                4 -> showMistTimes()
                5 -> startTimelapse()
            }
        }
    }

    private fun chooseMistWallpaper() {
        val current = if (Mist.mode(this) == Mist.Mode.MANUAL) Mist.manualPick(this) else shownMist
        menu("Keep this wallpaper", Mist.NAMES.mapIndexed { i, n -> "${i + 1}  $n" }, current) { which ->
            Mist.setManualPick(this, which)
            Mist.setMode(this, Mist.Mode.MANUAL)
            applyBackground(fade = true)
        }
    }

    private fun showMistTimes() {
        val n = Mist.now(this)
        val t = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US)
        val lines = Mist.NAMES.indices.joinToString("\n") { i ->
            val end = if (i + 1 < Mist.COUNT) n.plan.starts[i + 1] else java.time.LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            (if (i == n.index) "▶ " else "    ") + "${Mist.NAMES[i]}:  ${t.format(java.util.Date(n.plan.starts[i]))} – ${t.format(java.util.Date(end))}"
        }
        val how = when {
            Mist.mode(this) == Mist.Mode.MANUAL -> "Manual: keeping ${Mist.NAMES[Mist.manualPick(this)]}. Times shown for reference."
            n.plan.solar -> "Following the sun at ${Where.known(this)?.name ?: "this TV's location"}."
            else -> "Fixed schedule."
        }
        AlertDialog.Builder(this, DIALOG_THEME).setTitle("Today's wallpaper times").setMessage("$how\n\n$lines").setPositiveButton("OK", null).show()
    }

    /** Quick Settings → Transition: crossfade length. */
    fun chooseMistFade() {
        val steps = listOf(0, 5, 10, 15, 20, 25, 30)
        menu("Transition", steps.map { if (it == 0) "Instant" else "$it seconds" + if (it == 15) " (default)" else "" },
            steps.indexOf(Mist.fadeSeconds(this))) { which -> Mist.setFadeSeconds(this, steps[which]) }
    }

    private fun locationMenu() {
        val manual = Where.isManual(this)
        val items = listOf(
            "Follow this TV's internet connection" + (if (!manual) Where.known(this)?.name?.let { "  (now: $it)" } ?: "" else ""),
            "Enter a ZIP code or city…",
        )
        menu("Location for sunrise and sunset", items, if (manual) 1 else 0) { which ->
            if (which == 0) {
                if (manual) { Where.clearManual(this); toast("Following the TV's location") }
                Thread { Where.refresh(this); runOnUiThread { loggedPlan = null; applyBackground(fade = true) } }.start()
            } else askForPlace()
        }
    }

    private fun askForPlace() {
        val input = android.widget.EditText(this).apply {
            hint = "ZIP code or city, e.g. 97205 or Portland, OR"
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            if (Where.isManual(this@MainActivity)) Where.known(this@MainActivity)?.let { setText(it.name); selectAll() }
        }
        val pad = dp(24)
        val box = FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        val dialog = AlertDialog.Builder(this, DIALOG_THEME)
            .setTitle("Location for sunrise and sunset")
            .setView(box)
            .setPositiveButton("Search", null)
            .setNegativeButton("Cancel", null)
            .create()
        val search = {
            val q = input.text.toString().trim()
            if (q.length < 2) toast("Type a ZIP code or city name")
            else {
                toast("Looking up $q…")
                Thread {
                    val result = try { Where.search(q) } catch (_: Exception) { null }
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        when {
                            result == null -> toast("Couldn't search: check the TV's internet connection")
                            result.isEmpty() -> toast("No place found for \"$q\"")
                            else -> {
                                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                                    .hideSoftInputFromWindow(input.windowToken, 0)
                                dialog.dismiss()
                                if (result.size == 1) usePlace(result[0])
                                else menu("Which one?", result.map { it.name }) { i -> usePlace(result[i]) }
                            }
                        }
                    }
                }.start()
            }
        }
        input.setOnEditorActionListener { _, action, _ ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH || action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { search(); true } else false
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { search() }
            input.requestFocus()
        }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
    }

    private fun usePlace(p: Place) {
        Where.setManual(this, p)
        toast("Wallpaper follows the sun at ${p.name}")
        loggedPlan = null
        applyBackground(fade = true)
    }

    fun plexStatus(): String = if (Plex.linked(this)) Plex.serverName(this) else "Not linked"

    fun plexAction() {
        if (!Plex.linked(this)) { linkPlex(); return }
        AlertDialog.Builder(this, DIALOG_THEME)
            .setTitle("Plex: ${Plex.serverName(this)}")
            .setMessage("Continue Watching comes from this server. Unlink it?")
            .setPositiveButton("Unlink") { _, _ -> Plex.unlink(this); watching = emptyList(); refreshWatching(true); applyBackground() }
            .setNegativeButton("Keep", null)
            .show()
    }

    fun editFavoritesHelp() {
        AlertDialog.Builder(this, DIALOG_THEME)
            .setTitle("Edit Favorites")
            .setMessage("Hold OK on a favorite to move or remove it.\nHold OK on any app in Apps to add it.")
            .setPositiveButton("OK") { _, _ -> goHome() }
            .show()
    }

    // ---- Home role (same safeguard as Retro Guide) --------------------------------------

    private fun handleHomeRequest(i: Intent) {
        val req = i.getStringExtra(EXTRA_HOME_ROLE) ?: return
        i.removeExtra(EXTRA_HOME_ROLE)
        if (req != "enable" && req != "disable") return
        val enable = req == "enable"
        AlertDialog.Builder(this, DIALOG_THEME)
            .setTitle(if (enable) "Offer MyTV as Home?" else "Stop offering MyTV as Home?")
            .setMessage(if (enable) "MyTV will become a Home screen option. Your current home screen stays installed."
                else "MyTV will no longer be a Home screen option.")
            .setPositiveButton(if (enable) "Enable" else "Disable") { _, _ ->
                packageManager.setComponentEnabledSetting(
                    ComponentName(packageName, "$packageName.HomeAlias"),
                    if (enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
                toast(if (enable) "MyTV is now a Home option" else "MyTV is no longer a Home option")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- Helpers ------------------------------------------------------------------------

    private fun menu(title: String, items: List<String>, checked: Int = -1, pick: (Int) -> Unit) {
        val b = AlertDialog.Builder(this, DIALOG_THEME).setTitle(title)
        if (checked >= 0) b.setSingleChoiceItems(items.toTypedArray(), checked) { d, w -> d.dismiss(); pick(w) }
        else b.setItems(items.toTypedArray()) { _, w -> pick(w) }
        b.setNegativeButton("Cancel", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_HOME_ROLE = "home_role"
        const val EXTRA_DEMO = "demo"
        const val EXTRA_PAGE = "page"
        const val EXTRA_SLOT = "slot"
        /** The fade starts this long before the TV's screen saver is due… */
        const val AMBIENT_LEAD_MS = 10_000L
        /** …and takes this long, so the screen is down to the bare scene a few seconds early. */
        const val AMBIENT_FADE_MS = 7_000L
        /** Fading back in when the screen saver ends or a button is pressed. */
        const val WAKE_MS = 4_000L
        private val DIALOG_THEME = android.R.style.Theme_DeviceDefault_Dialog_Alert

        /** Preview only (--ez demo true): made-up titles on plain color art, never real posters. */
        private val DEMO = listOf(
            Plex.Item("d1", "Harbor Lights", "S2 · E4  The Long Tide", null, 0.35f, intArrayOf(0xFF1E3C72.toInt(), 0xFF2A5298.toInt())),
            Plex.Item("d2", "Red Canyon", "2024", null, 0.62f, intArrayOf(0xFF8E2DE2.toInt(), 0xFFF0712C.toInt())),
            Plex.Item("d3", "Deep Station", "S1 · E7  Pressure", null, 0.48f, intArrayOf(0xFF0F2027.toInt(), 0xFF2C5364.toInt())),
            Plex.Item("d4", "Summit", "2023", null, 0.8f, intArrayOf(0xFF3A1C71.toInt(), 0xFFD76D77.toInt())),
            Plex.Item("d5", "Night Market", "S3 · E1  Opening", null, 0.15f, intArrayOf(0xFF134E5E.toInt(), 0xFF71B280.toInt())),
        )
    }
}
