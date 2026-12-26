package tv.mytv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Colors, type and the small building blocks every screen uses. */
object Ui {
    const val TEXT = 0xFFFFFFFF.toInt()
    const val SUB = 0xFFAEB7CC.toInt()
    const val DIM = 0xFF6F7A93.toInt()
    const val CARD = 0xFF1A2236.toInt()
    const val EDGE = 0x26FFFFFF
    const val BLUE = 0xFF6CB4FF.toInt()
    /** The highlight color: blue, or the seasonal theme's color. */
    var ACCENT = BLUE
    /** The ring on the highlighted card: white, or the seasonal theme's color. */
    var FOCUS = TEXT
    const val PILL = 0xFF1C3566.toInt()
    const val INK = 0xFF0B1226.toInt()

    val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    const val FOCUS_SCALE = 1.08f
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Number): Float = v.toFloat() * resources.displayMetrics.density
fun View.dp(v: Number): Int = context.dp(v)
fun View.dpf(v: Number): Float = context.dpf(v)

fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (stroke > 0) setStroke(stroke, strokeColor)
}

fun Context.label(sp: Float, color: Int = Ui.TEXT, face: Typeface = Ui.REGULAR, s: CharSequence = ""): TextView =
    TextView(this).apply {
        textSize = sp
        setTextColor(color)
        typeface = face
        text = s
        includeFontPadding = false
    }

fun Context.ring(radius: Float, color: Int = Ui.FOCUS): Drawable = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_focused), rounded(Color.TRANSPARENT, radius, dp(3), color))
    addState(intArrayOf(), rounded(Color.TRANSPARENT, radius, dp(1), Ui.EDGE))
}

/**
 * See-through tiles. [backing] is how solid a card's own backing is, [rest] how solid a card is
 * while the remote isn't on it (the highlighted card is always fully solid), and [panel] the
 * Quick Settings panel's opacity. Saved in prefs "home" / "glass".
 */
object Glass {
    class Level(val key: String, val name: String, val backing: Float, val rest: Float, val panel: Float)

    val LEVELS = listOf(
        Level("off", "Off", 1f, 1f, 0.98f),
        Level("light", "Light", 0.75f, 0.88f, 0.92f),
        Level("medium", "Medium", 0.5f, 0.74f, 0.84f),
        Level("strong", "Strong", 0.3f, 0.58f, 0.74f),
    )

    fun current(ctx: Context): Level {
        val key = ctx.getSharedPreferences("home", Context.MODE_PRIVATE).getString("glass", "off")
        return LEVELS.firstOrNull { it.key == key } ?: LEVELS[0]
    }

    fun set(ctx: Context, key: String) =
        ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putString("glass", key).apply()

    /** Re-applies the current level to every card under [root]. */
    fun applyAll(root: View) {
        if (root is Card) root.applyGlass()
        if (root is android.view.ViewGroup) for (i in 0 until root.childCount) applyAll(root.getChildAt(i))
    }
}

/** A focusable rounded card: grows a little and gets a white ring when the remote lands on it. */
open class Card(ctx: Context, private val radius: Float = ctx.dpf(10)) : FrameLayout(ctx) {
    var moving = false
        set(v) { field = v; foreground = if (v) context.ring(radius, Ui.ACCENT) else context.ring(radius) }

    init {
        isFocusable = true
        isClickable = true
        background = rounded(Ui.CARD, radius)
        foreground = ctx.ring(radius)
        outlineProvider = ViewOutlineProvider.BACKGROUND
        clipToOutline = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyGlass()
    }

    /** Sets backing and resting opacity from [Glass]; call again after replacing the background. */
    fun applyGlass() {
        val g = Glass.current(context)
        background?.mutate()?.alpha = (255 * g.backing).toInt()
        alpha = if (isFocused) 1f else g.rest
        if (!moving) foreground = context.ring(radius) // picks up a seasonal highlight color
        // A see-through card is otherwise redrawn off-screen on every frame the weather
        // animates behind it. A hardware layer keeps it as a cached texture instead.
        if (layerType != LAYER_TYPE_HARDWARE) setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        val s = if (gainFocus) Ui.FOCUS_SCALE else 1f
        animate().scaleX(s).scaleY(s).alpha(if (gainFocus) 1f else Glass.current(context).rest)
            .translationZ(if (gainFocus) dpf(8) else 0f).setDuration(130).start()
    }
}

/** A card for an installed app: its own TV banner, or its icon and name if it has no banner. */
fun Context.appCard(app: AppEntry, w: Int, h: Int): Card {
    val card = Card(this)
    card.contentDescription = app.label
    val banner = app.banner?.let { it.constantState?.newDrawable(resources)?.mutate() ?: it }
    if (banner != null) {
        card.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageDrawable(banner)
        }, FrameLayout.LayoutParams(w, h))
    } else {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val icon = app.icon.constantState?.newDrawable(resources)?.mutate() ?: app.icon
        val side = (h * 0.42f).toInt()
        box.addView(ImageView(this).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(side, side))
        box.addView(label(12f, Ui.TEXT, Ui.MEDIUM, app.label).apply {
            setPadding(dp(6), dp(6), dp(6), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        card.addView(box, FrameLayout.LayoutParams(w, h))
    }
    return card
}

/** A round icon button for the top bar (settings). */
class IconButton(ctx: Context, icon: Int) : FrameLayout(ctx) {
    init {
        isFocusable = true
        isClickable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(Ui.TEXT, ctx.dpf(20)))
            addState(intArrayOf(), rounded(Color.TRANSPARENT, ctx.dpf(20)))
        }
        addView(ImageView(ctx).apply {
            setImageResource(icon)
            imageTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                intArrayOf(Ui.INK, Ui.TEXT),
            )
            isDuplicateParentStateEnabled = true
        }, LayoutParams(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
    }
}
