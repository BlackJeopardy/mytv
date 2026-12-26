package tv.mytv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Seasonal themes: on holidays, and on the user's own dates, Home gets drawn decorations over the
 * wallpaper, a matching highlight color and a holiday greeting. The wallpaper itself is unchanged.
 *
 * Personal dates (up to 10 birthdays, one anniversary, one celebration) are stored only on the TV,
 * in prefs "themes".
 */
object Themes {
    enum class Kind(val key: String, val label: String, val accent: Int) {
        CHRISTMAS("christmas", "Christmas", 0xFFFF5A5F.toInt()),
        NEW_YEAR("newyear", "New Year's", 0xFFFFCF5C.toInt()),
        HALLOWEEN("halloween", "Halloween", 0xFFFF8A1F.toInt()),
        THANKSGIVING("thanksgiving", "Thanksgiving", 0xFFE9A23B.toInt()),
        VALENTINE("valentine", "Valentine's Day", 0xFFFF6FA5.toInt()),
        JULY4("july4", "Fourth of July", 0xFFFF4D5A.toInt()),
        BIRTHDAY("birthday", "Birthday", 0xFFB57BFF.toInt()),
        ANNIVERSARY("anniversary", "Anniversary", 0xFFF2A38A.toInt()),
        CELEBRATION("other", "Celebration", 0xFF3DD6C6.toInt());

        companion object { fun of(k: String?) = values().firstOrNull { it.key == k } }
    }

    class Active(val kind: Kind, val greeting: String)

    /** A day of the year; Feb 29 shows on Feb 28 in other years. */
    class Day(val month: Int, val day: Int) {
        fun label(): String = LocalDate.of(2024, month, day).format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        fun matches(d: LocalDate) = (month == d.monthValue && day == d.dayOfMonth) ||
            (month == 2 && day == 29 && !d.isLeapYear && d.monthValue == 2 && d.dayOfMonth == 28)
        fun key() = "$month-$day"
        companion object {
            fun of(k: String?): Day? = k?.split('-')?.takeIf { it.size == 2 }?.let { (m, d) -> Day(m.toInt(), d.toInt()) }
        }
    }

    class Birthday(val name: String, val date: Day)
    class Celebration(val date: Day, val phrase: String)

    const val MAX_BIRTHDAYS = 10
    const val MAX_NAME = 20
    const val MAX_PHRASE = 40

    /** What the theme preview shows for each kind. */
    fun sample(k: Kind) = when (k) {
        Kind.CHRISTMAS -> "Merry Christmas."
        Kind.NEW_YEAR -> "Happy New Year."
        Kind.HALLOWEEN -> "Happy Halloween."
        Kind.THANKSGIVING -> "Happy Thanksgiving."
        Kind.VALENTINE -> "Happy Valentine's Day."
        Kind.JULY4 -> "Happy Fourth of July."
        Kind.BIRTHDAY -> "Happy Birthday!"
        Kind.ANNIVERSARY -> "Happy Anniversary."
        Kind.CELEBRATION -> "Congratulations!"
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("themes", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", true)
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("on", on).apply()

    // ---- Personal dates (stored only on the TV) ----

    fun birthdays(ctx: Context): List<Birthday> = try {
        val a = JSONArray(prefs(ctx).getString("birthdays", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Birthday(it.getString("name"), Day(it.getInt("m"), it.getInt("d"))) } }
            .sortedWith(compareBy({ it.date.month }, { it.date.day }, { it.name }))
    } catch (_: Exception) { emptyList() }

    fun saveBirthdays(ctx: Context, list: List<Birthday>) {
        val a = JSONArray()
        list.take(MAX_BIRTHDAYS).forEach { a.put(JSONObject().put("name", it.name).put("m", it.date.month).put("d", it.date.day)) }
        prefs(ctx).edit().putString("birthdays", a.toString()).apply()
    }

    fun anniversary(ctx: Context): Day? = Day.of(prefs(ctx).getString("anniversary", null))
    fun setAnniversary(ctx: Context, d: Day?) = prefs(ctx).edit().apply { if (d == null) remove("anniversary") else putString("anniversary", d.key()) }.apply()

    fun celebration(ctx: Context): Celebration? {
        val d = Day.of(prefs(ctx).getString("celebration_day", null)) ?: return null
        return Celebration(d, prefs(ctx).getString("celebration_text", "") ?: "")
    }
    fun setCelebration(ctx: Context, c: Celebration?) = prefs(ctx).edit().apply {
        if (c == null) { remove("celebration_day"); remove("celebration_text") }
        else { putString("celebration_day", c.date.key()); putString("celebration_text", c.phrase.take(MAX_PHRASE)) }
    }.apply()

    /** Ends a greeting with a period unless it already ends in punctuation. */
    fun tidy(s: String): String { val t = s.trim(); return if (t.isEmpty() || t.last() in ".!?") t else "$t." }

    /** "Sam", "Sam & Alex", "Sam, Alex & Jo" */
    private fun names(list: List<String>) = if (list.size <= 1) list.joinToString() else list.dropLast(1).joinToString(", ") + " & " + list.last()

    fun thanksgiving(year: Int): LocalDate =
        LocalDate.of(year, 11, 1).with(TemporalAdjusters.dayOfWeekInMonth(4, DayOfWeek.THURSDAY))

    /** Monday to Sunday of the week Thanksgiving falls in. */
    private fun thanksgivingWeek(year: Int): Pair<LocalDate, LocalDate> {
        val t = thanksgiving(year)
        return t.minusDays(3) to t.plusDays(3)
    }

    /** The theme for [d]: a birthday, then the anniversary, then the celebration, then a holiday. */
    fun forDate(ctx: Context, d: LocalDate = LocalDate.now()): Active? {
        val bdays = birthdays(ctx).filter { it.date.matches(d) }
        if (bdays.isNotEmpty()) return Active(Kind.BIRTHDAY, "Happy Birthday, ${names(bdays.map { it.name })}!")
        if (anniversary(ctx)?.matches(d) == true) return Active(Kind.ANNIVERSARY, "Happy Anniversary.")
        celebration(ctx)?.takeIf { it.date.matches(d) }?.let { return Active(Kind.CELEBRATION, tidy(it.phrase)) }
        return holiday(d)
    }

    fun holiday(d: LocalDate): Active? {
        val m = d.monthValue; val day = d.dayOfMonth
        val (tgFrom, tgTo) = thanksgivingWeek(d.year)
        return when {
            m == 12 && day == 31 -> Active(Kind.NEW_YEAR, "Happy New Year's Eve.")
            m == 1 && day == 1 -> Active(Kind.NEW_YEAR, "Happy New Year.")
            m == 12 && day <= 26 -> Active(Kind.CHRISTMAS, if (day == 24) "Merry Christmas Eve." else "Merry Christmas.")
            m == 10 && day >= 15 -> Active(Kind.HALLOWEEN, "Happy Halloween.")
            !d.isBefore(tgFrom) && !d.isAfter(tgTo) -> Active(Kind.THANKSGIVING, "Happy Thanksgiving.")
            m == 2 && day in 10..14 -> Active(Kind.VALENTINE, "Happy Valentine's Day.")
            m == 7 && day in 1..5 -> Active(Kind.JULY4, "Happy Fourth of July.")
            else -> null
        }
    }

    /** The holiday date ranges for [year], for the "This year's dates" list. */
    fun calendar(year: Int): List<Pair<String, String>> {
        val f = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        val (a, b) = thanksgivingWeek(year)
        return listOf(
            "New Year's" to "Jan 1, and Dec 31",
            "Valentine's Day" to "Feb 10 – 14",
            "Fourth of July" to "Jul 1 – 5",
            "Halloween" to "Oct 15 – 31",
            "Thanksgiving" to "${a.format(f)} – ${b.format(f)}",
            "Christmas" to "Dec 1 – 26",
        )
    }

    /** The next day with a theme after today, within a year: "Valentine's Day on Feb 10". */
    fun next(ctx: Context, from: LocalDate = LocalDate.now()): String? {
        val today = forDate(ctx, from)?.kind
        var d = from.plusDays(1)
        repeat(366) {
            val a = forDate(ctx, d)
            if (a != null && a.kind != today) return "${a.kind.label} on ${d.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))}"
            d = d.plusDays(1)
        }
        return null
    }
}
