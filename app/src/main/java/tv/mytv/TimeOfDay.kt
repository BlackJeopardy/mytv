package tv.mytv

import android.content.Context
import java.io.File
import java.util.Calendar

/**
 * Six background pictures, one per part of the day (the user's schedule):
 *   1 early morning 5–8 AM · 2 morning 8 AM–12 PM · 3 afternoon 12–5 PM
 *   4 sunset 5–6 PM · 5 late evening 6–7 PM · 6 night 7 PM–5 AM
 * The pictures live on the TV in Android/data/tv.mytv/files/backgrounds/tod-1.jpg … tod-6.jpg,
 * not in the app, so they can be swapped without rebuilding.
 */
object TimeOfDay {
    /** Start hour of each slot, in slot order. */
    private val STARTS = intArrayOf(5, 8, 12, 17, 18, 19)

    fun slotFor(hour: Int): Int {
        var slot = 6 // 7 PM–5 AM wraps past midnight
        for (i in STARTS.indices) if (hour >= STARTS[i]) slot = i + 1
        return if (hour < STARTS[0]) 6 else slot
    }

    fun slotNow(): Int = slotFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))

    fun millisToNextSlot(): Long {
        val now = Calendar.getInstance()
        val hour = now.get(Calendar.HOUR_OF_DAY)
        val next = Calendar.getInstance().apply {
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            val h = STARTS.firstOrNull { it > hour }
            if (h != null) set(Calendar.HOUR_OF_DAY, h)
            else { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, STARTS[0]) }
        }
        return (next.timeInMillis - now.timeInMillis).coerceAtLeast(1000)
    }

    /** Created by the app itself, so it owns the folder (Android 11+ won't let it read one made over adb). */
    private fun dir(ctx: Context): File? = ctx.getExternalFilesDir(null)?.let { File(it, "backgrounds").apply { mkdirs() } }

    fun file(ctx: Context, slot: Int): File? = dir(ctx)?.let { File(it, "tod-$slot.jpg") }?.takeIf { it.isFile }

    fun ready(ctx: Context): Boolean = (1..6).all { file(ctx, it) != null }
}
