package tv.mytv

import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView

/** Apps: every installed TV app as a grid of banners, five across. */
class AppsPage(private val act: MainActivity) {

    private val ctx = act
    private val side = ctx.dp(56)
    private val gap = ctx.dp(18)
    private val columns = 5

    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private val grid = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(side, ctx.dp(12), side, ctx.dp(40))
    }

    init {
        root.addView(ctx.label(20f, Ui.TEXT, Ui.MEDIUM, "All Apps").apply { setPadding(side, ctx.dp(18), 0, 0) })
        root.addView(ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            isFillViewport = true
            addView(grid)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun firstFocus(): View? = (grid.getChildAt(0) as? LinearLayout)?.getChildAt(0)
    fun isTopRow(v: View) = v.parent === grid.getChildAt(0)

    fun bind(apps: List<AppEntry>) {
        grid.removeAllViews()
        val screenW = ctx.resources.displayMetrics.widthPixels
        val w = (screenW - 2 * side - (columns - 1) * gap) / columns
        val h = w * 9 / 16
        var row: LinearLayout? = null
        apps.forEachIndexed { i, app ->
            if (i % columns == 0) {
                row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    clipChildren = false
                    clipToPadding = false
                }
                grid.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = gap
                })
            }
            val card = ctx.appCard(app, w, h)
            card.layoutParams = LinearLayout.LayoutParams(w, h).apply { if (i % columns != columns - 1) marginEnd = gap }
            card.setOnClickListener { act.launch(app) }
            card.setOnLongClickListener { act.appMenu(app); true }
            row!!.addView(card)
        }
    }
}
