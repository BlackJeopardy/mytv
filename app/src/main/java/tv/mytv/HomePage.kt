package tv.mytv

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import java.util.Calendar

/** Home: greeting, Favorite Apps (editable order) and Continue Watching from Plex. */
class HomePage(private val act: MainActivity) {

    sealed class Watching {
        object NotLinked : Watching()
        class Loading(val server: String) : Watching()
        class Unreachable(val server: String) : Watching()
        class Items(val server: String, val items: List<Plex.Item>) : Watching()
    }

    private val ctx = act
    private val side = ctx.dp(56)

    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private val greeting = ctx.label(40f, Ui.TEXT, Ui.BOLD).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }
    /** Today's quote, under the greeting. */
    private val quote = ctx.label(14f, Ui.SUB, Ui.REGULAR).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }
    private var quoteDay: java.time.LocalDate? = null
    private val favLabel = ctx.label(16f, Ui.TEXT, Ui.MEDIUM, "Favorite Apps")
    private val favRow = row()
    private val watchRow = row()

    private var favs = mutableListOf<AppEntry>()
    private var movingIndex = -1

    init {
        root.addView(ctx.label(11f, Ui.SUB, Ui.MEDIUM, "WELCOME BACK").apply {
            letterSpacing = 0.28f
            setPadding(side, ctx.dp(14), 0, 0)
        })
        root.addView(greeting.apply { setPadding(side, ctx.dp(6), 0, 0) })
        root.addView(quote.apply { setPadding(side, ctx.dp(8), ctx.dp(56), 0) })
        root.addView(favLabel.apply { setPadding(side, ctx.dp(26), 0, 0) })
        root.addView(favRow.parent as View)
        root.addView(ctx.label(16f, Ui.TEXT, Ui.MEDIUM, "Continue Watching").apply { setPadding(side, ctx.dp(8), 0, 0) })
        root.addView(watchRow.parent as View)
        updateGreeting()
    }

    private fun row(): LinearLayout {
        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(side, ctx.dp(12), side, ctx.dp(12))
        }
        HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            isFillViewport = false
            addView(inner)
        }
        return inner
    }

    /** A seasonal greeting, e.g. "Merry Christmas.", in place of the time of day. */
    var greetingOverride: String? = null

    fun updateGreeting() {
        val today = java.time.LocalDate.now()
        if (today != quoteDay) {
            quoteDay = today
            val (q, who) = Quotes.forDate(today)
            val s = "\u201C$q\u201D   \u2014 $who"
            quote.text = android.text.SpannableString(s).apply {
                val at = s.indexOf("   \u2014")
                setSpan(android.text.style.StyleSpan(android.graphics.Typeface.ITALIC), 0, at, 0)
                setSpan(android.text.style.ForegroundColorSpan(Ui.DIM), at, s.length, 0)
            }
        }
        greetingOverride?.let { if (greeting.text != it) { greeting.text = it; fitGreeting() }; return }
        greeting.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 40f) // back to full size after a long one
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        greeting.text = when (h) {
            in 5..11 -> "Good Morning."
            in 12..16 -> "Good Afternoon."
            else -> "Good Evening."
        }
    }

    /** Keeps the greeting on one line: a long one (several birthdays on one day) gets a smaller size. */
    private fun fitGreeting() {
        greeting.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 40f)
        greeting.post {
            val avail = greeting.width - greeting.paddingLeft - greeting.paddingRight - ctx.dp(56)
            if (avail <= 0) return@post
            var size = 40f
            while (size > 22f && greeting.paint.measureText(greeting.text.toString()) > avail) {
                size -= 2f; greeting.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size)
            }
        }
    }

    fun firstFocus(): View? = favRow.getChildAt(0) ?: watchRow.getChildAt(0)
    fun isTopRow(v: View) = v.parent === favRow
    val isMoving get() = movingIndex >= 0

    // ---- Favorite Apps ----------------------------------------------------------------------

    fun bindFavorites(list: List<AppEntry>, focusIndex: Int = -1) {
        favs = list.toMutableList()
        favRow.removeAllViews()
        val w = ctx.dp(132); val h = ctx.dp(74)
        favs.forEachIndexed { i, app ->
            val card = ctx.appCard(app, w, h)
            card.layoutParams = LinearLayout.LayoutParams(w, h).apply { marginEnd = ctx.dp(16) }
            card.setOnClickListener { if (!isMoving) act.launch(app) }
            card.setOnLongClickListener { if (!isMoving) act.favoriteMenu(app, favs.indexOf(app)); true }
            card.setOnKeyListener { _, code, ev -> moveKey(code, ev) }
            favRow.addView(card)
        }
        if (favs.isEmpty()) {
            favRow.addView(ctx.label(13f, Ui.SUB, Ui.REGULAR, "No favorites yet. Hold OK on an app in Apps to add one.").apply {
                setPadding(0, ctx.dp(26), 0, ctx.dp(26))
            })
        }
        if (focusIndex in favs.indices) favRow.getChildAt(focusIndex).requestFocus()
    }

    fun startMove(index: Int) {
        if (index !in favs.indices) return
        movingIndex = index
        (favRow.getChildAt(index) as? Card)?.apply { moving = true; requestFocus() }
        favLabel.text = "Favorite Apps    ◀ ▶ move   ·   OK done"
    }

    fun endMove() {
        if (!isMoving) return
        (favRow.getChildAt(movingIndex) as? Card)?.moving = false
        movingIndex = -1
        favLabel.text = "Favorite Apps"
        Favorites.save(ctx, favs.map { it.pkg })
    }

    private fun moveKey(code: Int, ev: KeyEvent): Boolean {
        if (!isMoving) return false
        if (ev.action != KeyEvent.ACTION_DOWN) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val to = movingIndex + if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (to in favs.indices) {
                    val app = favs.removeAt(movingIndex)
                    favs.add(to, app)
                    bindFavorites(favs, to)
                    startMove(to)
                }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK -> endMove()
        }
        return true
    }

    // ---- Continue Watching ------------------------------------------------------------------

    fun bindWatching(state: Watching) {
        watchRow.removeAllViews()
        val w = ctx.dp(196); val h = ctx.dp(110)
        when (state) {
            is Watching.NotLinked -> watchRow.addView(messageCard("Link Plex", "Press OK to show what you're watching", w, h) { act.linkPlex() })
            is Watching.Loading -> watchRow.addView(messageCard("Loading…", "From ${state.server}", w, h, null))
            is Watching.Unreachable -> watchRow.addView(messageCard("Can't reach ${state.server}", "Press OK to try again", w, h) { act.refreshWatching(true) })
            is Watching.Items -> {
                if (state.items.isEmpty()) watchRow.addView(messageCard("All caught up", "Nothing in progress on ${state.server}", w, h, null))
                for (item in state.items) watchRow.addView(watchCard(item, w, h))
            }
        }
    }

    private fun messageCard(title: String, sub: String, w: Int, h: Int, onClick: (() -> Unit)?): View {
        val card = Card(ctx)
        card.layoutParams = LinearLayout.LayoutParams(w, h).apply { marginEnd = ctx.dp(16) }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(16), 0, ctx.dp(16), 0)
        }
        box.addView(ctx.label(15f, Ui.TEXT, Ui.MEDIUM, title).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        box.addView(ctx.label(11.5f, Ui.SUB, Ui.REGULAR, sub).apply { setPadding(0, ctx.dp(6), 0, 0); maxLines = 2 })
        card.addView(box, FrameLayout.LayoutParams(w, h))
        if (onClick != null) card.setOnClickListener { onClick() } else card.isClickable = false
        return card
    }

    private fun watchCard(item: Plex.Item, w: Int, h: Int): View {
        val card = Card(ctx)
        card.layoutParams = LinearLayout.LayoutParams(w, h).apply { marginEnd = ctx.dp(16) }
        card.contentDescription = item.title
        val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        when {
            item.demoColors != null -> img.setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR, item.demoColors))
            item.art != null -> Images.into(img, item.art)
        }
        card.addView(img, FrameLayout.LayoutParams(w, h))
        card.addView(View(ctx).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE6000000.toInt()))
        }, FrameLayout.LayoutParams(w, h / 2, Gravity.BOTTOM))
        val text = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(16))
        }
        text.addView(ctx.label(14f, Ui.TEXT, Ui.BOLD, item.title).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        if (item.subtitle.isNotEmpty()) text.addView(ctx.label(10.5f, Ui.SUB, Ui.REGULAR, item.subtitle).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(3), 0, 0)
        })
        card.addView(text, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // Progress bar
        val track = FrameLayout(ctx).apply { background = rounded(0x55FFFFFF, ctx.dpf(2)) }
        track.addView(View(ctx).apply { background = rounded(Ui.TEXT, ctx.dpf(2)) },
            FrameLayout.LayoutParams(((w - ctx.dp(24)) * item.progress).toInt().coerceAtLeast(ctx.dp(4)), ctx.dp(3)))
        card.addView(track, FrameLayout.LayoutParams(w - ctx.dp(24), ctx.dp(3), Gravity.BOTTOM).apply {
            leftMargin = ctx.dp(12); bottomMargin = ctx.dp(8)
        })
        card.setOnClickListener { act.openWatching(item) }
        return card
    }
}
