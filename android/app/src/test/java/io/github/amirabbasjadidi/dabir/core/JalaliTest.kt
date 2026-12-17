package io.github.amirabbasjadidi.dabir.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class JalaliTest {
    @Test fun knownDates() {
        assertEquals(Jalali.Date(1403, 1, 1), Jalali.fromGregorian(LocalDate.of(2024, 3, 20)))
        assertEquals(Jalali.Date(1405, 1, 1), Jalali.fromGregorian(LocalDate.of(2026, 3, 21)))
        assertEquals(Jalali.Date(1405, 9, 26), Jalali.fromGregorian(LocalDate.of(2026, 12, 17)))
        assertEquals(Jalali.Date(1403, 12, 30), Jalali.fromGregorian(LocalDate.of(2025, 3, 20)))
    }

    @Test fun roundTripEveryDay() {
        var d = LocalDate.of(2000, 1, 1)
        while (d.isBefore(LocalDate.of(2040, 1, 1))) {
            val j = Jalali.fromGregorian(d)
            assertEquals(d, Jalali.toGregorian(j.year, j.month, j.day))
            d = d.plusDays(1)
        }
    }

    @Test fun monthLengths() {
        assertEquals(30, Jalali.monthLength(1403, 12))
        assertEquals(29, Jalali.monthLength(1404, 12))
        assertEquals(31, Jalali.monthLength(1405, 6))
    }

    @Test fun formatting() {
        val today = LocalDate.of(2026, 12, 17)
        assertEquals("۲۶ آذر", Dates.date(today, true, CalendarKind.JALALI, today))
        assertEquals("Dec 17", Dates.date(today, false, CalendarKind.GREGORIAN, today))
        assertEquals("۰۹:۰۵", Dates.time(java.time.LocalTime.of(9, 5), true))
        assertEquals(30, Dates.monthDays(today, CalendarKind.JALALI).size) // Azar
        assertEquals(LocalDate.of(2026, 12, 22), Dates.shiftMonth(today, 1, CalendarKind.JALALI)) // 1 Dey 1405
    }
}

class RecurrenceTest {
    private val thu = LocalDate.of(2026, 12, 17)

    @Test fun rules() {
        assertEquals(LocalDate.of(2026, 12, 18), Recurrence("daily").next(thu))
        assertEquals(LocalDate.of(2026, 12, 31), Recurrence("weekly", 2).next(thu))
        assertEquals(LocalDate.of(2026, 12, 19), Recurrence("weekly", byweekday = listOf(5, 0)).next(thu))
        assertEquals(LocalDate.of(2026, 12, 21), Recurrence("weekly", byweekday = listOf(5, 0)).next(LocalDate.of(2026, 12, 19)))
        assertEquals(LocalDate.of(2026, 2, 28), Recurrence("monthly").next(LocalDate.of(2026, 1, 31)))
        assertEquals(LocalDate.of(2029, 2, 28), Recurrence("yearly").next(LocalDate.of(2028, 2, 29)))
        assertEquals(thu, Recurrence("weekly").nextAfter(LocalDate.of(2026, 12, 3), thu)) // today counts, like the server
    }
}
