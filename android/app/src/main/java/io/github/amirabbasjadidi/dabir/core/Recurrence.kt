package io.github.amirabbasjadidi.dabir.core

import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Same rule and algorithm as the server (tasks.next_occurrence). byweekday: 0 = Monday … 6 = Sunday. */
@Serializable
data class Recurrence(val freq: String, val interval: Int = 1, val byweekday: List<Int>? = null) {
    fun next(due: LocalDate): LocalDate {
        val n = interval.coerceAtLeast(1)
        return when (freq) {
            "daily" -> due.plusDays(n.toLong())
            "weekly" -> {
                val days = byweekday
                if (!days.isNullOrEmpty()) {
                    val weekStart = due.minusDays((due.dayOfWeek.value - 1).toLong())
                    for (i in 1..7 * n) {
                        val d = due.plusDays(i.toLong())
                        if ((d.dayOfWeek.value - 1) in days && ((d.toEpochDay() - weekStart.toEpochDay()) / 7) % n == 0L) return d
                    }
                }
                due.plusWeeks(n.toLong())
            }
            "monthly" -> due.plusMonths(n.toLong()) // java.time clamps 31 Jan + 1 month to 28/29 Feb
            else -> due.plusYears(n.toLong())
        }
    }

    fun nextAfter(due: LocalDate, today: LocalDate): LocalDate {
        var d = next(due)
        while (d.isBefore(today)) d = next(d)
        return d
    }
}
