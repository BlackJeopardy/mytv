package tv.mytv

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout

/** Inputs: a card per physical input showing what's plugged in, then shortcuts to the TV's own input settings. */
class InputsPage(private val act: MainActivity) {

    private val ctx = act
    private val side = ctx.dp(56)

    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private val cards = row()
    private val options = row()

    init {
        root.addView(ctx.label(20f, Ui.TEXT, Ui.MEDIUM, "Inputs").apply { setPadding(side, ctx.dp(18), 0, 0) })
        root.addView(cards.parent as View)
        root.addView(ctx.label(16f, Ui.TEXT, Ui.MEDIUM, "Related Options").apply { setPadding(side, ctx.dp(14), 0, 0) })
        root.addView(options.parent as View)
        bindOptions()
    }

    private fun row(): LinearLayout {
        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(side, ctx.dp(14), side, ctx.dp(14))
        }
        HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            addView(inner)
        }
        return inner
    }

    fun firstFocus(): View? = cards.getChildAt(0) ?: options.getChildAt(0)

    fun bind(ports: List<Inputs.Port>) {
        val focusedIndex = (0 until cards.childCount).firstOrNull { cards.getChildAt(it).hasFocus() } ?: -1
        cards.removeAllViews()
        val gap = ctx.dp(18)
        val w = ((ctx.resources.displayMetrics.widthPixels - 2 * side - 4 * gap) / 5).coerceAtMost(ctx.dp(170))
        val h = ctx.dp(150)
        for (port in ports) cards.addView(card(port, w, h), LinearLayout.LayoutParams(w, h).apply { marginEnd = gap })
        if (ports.isEmpty()) cards.addView(ctx.label(14f, Ui.SUB, Ui.REGULAR, "This TV doesn't report any inputs.").apply {
            setPadding(0, ctx.dp(30), 0, ctx.dp(30))
        })
        if (focusedIndex in 0 until cards.childCount) cards.getChildAt(focusedIndex).requestFocus()
    }

    private fun card(port: Inputs.Port, w: Int, h: Int): View {
        val radius = ctx.dpf(14)
        val card = Card(ctx, radius)
        card.contentDescription = "${port.portName}, ${port.device}"
        val empty = !port.connected
        card.background = GradientDrawable(
            GradientDrawable.Orientation.TR_BL,
            intArrayOf(blend(port.profile.tint, Ui.CARD, if (empty) 0.15f else 0.55f), Ui.CARD, 0xFF121828.toInt()),
        ).apply { cornerRadius = radius }

        val content = FrameLayout(ctx).apply { alpha = if (empty) 0.55f else 1f }
        content.addView(DeviceArt(ctx).apply { profile = port.profile },
            FrameLayout.LayoutParams(w, (h * 0.56f).toInt(), Gravity.TOP).apply { topMargin = ctx.dp(6) })
        val text = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(14), 0, ctx.dp(10), ctx.dp(14))
        }
        text.addView(ctx.label(17f, Ui.TEXT, Ui.BOLD, port.portName).apply { maxLines = 1 })
        text.addView(ctx.label(12f, Ui.SUB, Ui.REGULAR, port.device).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(4), 0, 0)
        })
        content.addView(text, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        card.addView(content, FrameLayout.LayoutParams(-1, -1))
        // Signal dot, top right, when something is plugged in and on.
        if (port.connected) card.addView(View(ctx).apply { background = rounded(0xFF2EE07A.toInt(), ctx.dpf(4)) },
            FrameLayout.LayoutParams(ctx.dp(8), ctx.dp(8), Gravity.TOP or Gravity.END).apply { topMargin = ctx.dp(12); rightMargin = ctx.dp(12) })

        card.setOnClickListener { act.switchInput(port) }
        card.setOnLongClickListener { act.inputMenu(port); true }
        return card
    }

    private fun bindOptions() {
        options.removeAllViews()
        val items = listOf(
            Triple("Input Settings", null, TvSettings.Screen.INPUTS),
            Triple("CEC Control", "(HDMI-CEC)", TvSettings.Screen.CEC),
            Triple("Rename Inputs", null, TvSettings.Screen.RENAME),
            Triple("Device Control", null, TvSettings.Screen.DEVICES),
        )
        for ((title, sub, screen) in items) {
            val card = Card(ctx, ctx.dpf(10))
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(ctx.dp(18), 0, ctx.dp(18), 0)
            }
            box.addView(ctx.label(14f, Ui.TEXT, Ui.MEDIUM, title).apply { gravity = Gravity.CENTER })
            if (sub != null) box.addView(ctx.label(10.5f, Ui.SUB, Ui.REGULAR, sub).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(2), 0, 0) })
            card.addView(box, FrameLayout.LayoutParams(-1, -1))
            card.setOnClickListener { act.openTvSetting(screen) }
            options.addView(card, LinearLayout.LayoutParams(ctx.dp(170), ctx.dp(52)).apply { marginEnd = ctx.dp(16) })
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * t + ((b shr shift) and 0xFF) * (1 - t)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
