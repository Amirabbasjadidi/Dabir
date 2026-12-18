package io.github.amirabbasjadidi.dabir.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

enum class CalendarKind { JALALI, GREGORIAN }

/** Display helpers: Persian digits and the Jalali calendar for Persian, Latin digits for English. */
object Dates {
    private const val FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"
    private val WEEKDAYS_FA = mapOf(
        DayOfWeek.SATURDAY to "شنبه", DayOfWeek.SUNDAY to "یکشنبه", DayOfWeek.MONDAY to "دوشنبه", DayOfWeek.TUESDAY to "سه‌شنبه",
        DayOfWeek.WEDNESDAY to "چهارشنبه", DayOfWeek.THURSDAY to "پنجشنبه", DayOfWeek.FRIDAY to "جمعه",
    )

    fun digits(s: String, persian: Boolean): String =
        if (!persian) s else buildString { s.forEach { append(if (it in '0'..'9') FA_DIGITS[it - '0'] else it) } }

    fun weekday(d: LocalDate, persian: Boolean): String =
        if (persian) WEEKDAYS_FA.getValue(d.dayOfWeek) else d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    /** "۲۶ آذر" / "Dec 17" (+ year when not this year). */
    fun date(d: LocalDate, persian: Boolean, cal: CalendarKind, today: LocalDate = LocalDate.now()): String {
        val text = if (cal == CalendarKind.JALALI) {
            val j = Jalali.fromGregorian(d)
            val y = if (j.year != Jalali.fromGregorian(today).year) " ${j.year}" else ""
            "${j.day} ${(if (persian) Jalali.MONTHS_FA else Jalali.MONTHS_EN)[j.month - 1]}$y"
        } else {
            val m = if (persian) d.month.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("fa")) else d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            val y = if (d.year != today.year) (if (persian) " ${d.year}" else ", ${d.year}") else ""
            if (persian) "${d.dayOfMonth} $m$y" else "$m ${d.dayOfMonth}$y"
        }
        return digits(text, persian)
    }

    fun time(t: LocalTime, persian: Boolean): String = digits("%02d:%02d".format(t.hour, t.minute), persian)

    /** Days of the month that contains [anchor] in the chosen calendar, as Gregorian dates. */
    fun monthDays(anchor: LocalDate, cal: CalendarKind): List<LocalDate> = if (cal == CalendarKind.JALALI) {
        val j = Jalali.fromGregorian(anchor)
        val first = Jalali.toGregorian(j.year, j.month, 1)
        (0 until Jalali.monthLength(j.year, j.month)).map { first.plusDays(it.toLong()) }
    } else {
        val first = anchor.withDayOfMonth(1)
        (0 until anchor.lengthOfMonth()).map { first.plusDays(it.toLong()) }
    }

    fun monthTitle(anchor: LocalDate, persian: Boolean, cal: CalendarKind): String = if (cal == CalendarKind.JALALI) {
        val j = Jalali.fromGregorian(anchor)
        digits("${(if (persian) Jalali.MONTHS_FA else Jalali.MONTHS_EN)[j.month - 1]} ${j.year}", persian)
    } else {
        digits("${anchor.month.getDisplayName(TextStyle.FULL, if (persian) Locale.forLanguageTag("fa") else Locale.ENGLISH)} ${anchor.year}", persian)
    }

    fun shiftMonth(anchor: LocalDate, months: Int, cal: CalendarKind): LocalDate = if (cal == CalendarKind.JALALI) {
        val j = Jalali.fromGregorian(anchor)
        val total = j.year * 12 + (j.month - 1) + months
        Jalali.toGregorian(total / 12, total % 12 + 1, 1)
    } else anchor.withDayOfMonth(1).plusMonths(months.toLong())

    /** Default week start until the user picks one: Saturday in the Jalali calendar, Monday otherwise. */
    fun weekStart(cal: CalendarKind): DayOfWeek = if (cal == CalendarKind.JALALI) DayOfWeek.SATURDAY else DayOfWeek.MONDAY
}
