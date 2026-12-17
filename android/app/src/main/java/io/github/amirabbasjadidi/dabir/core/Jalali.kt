package io.github.amirabbasjadidi.dabir.core

import java.time.LocalDate

/** Jalali (Persian) calendar, ported from jalaali-js (MIT) like the server's dates.py. */
object Jalali {
    data class Date(val year: Int, val month: Int, val day: Int)

    private val BREAKS = intArrayOf(-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178)
    val MONTHS_FA = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
    val MONTHS_EN = listOf("Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar", "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand")

    private fun div(a: Int, b: Int) = a / b // Kotlin truncates toward zero, like jalaali-js
    private fun mod(a: Int, b: Int) = a - div(a, b) * b

    /** (leap, gregorian year, March day of 1 Farvardin) */
    private fun jalCal(jy: Int): Triple<Int, Int, Int> {
        val gy = jy + 621
        var leapJ = -14
        var jp = BREAKS[0]
        var jump = 0
        for (i in 1 until BREAKS.size) {
            val jm = BREAKS[i]
            jump = jm - jp
            if (jy < jm) break
            leapJ += div(jump, 33) * 8 + div(mod(jump, 33), 4)
            jp = jm
        }
        var n = jy - jp
        leapJ += div(n, 33) * 8 + div(mod(n, 33) + 3, 4)
        if (mod(jump, 33) == 4 && jump - n == 4) leapJ += 1
        val leapG = div(gy, 4) - div((div(gy, 100) + 1) * 3, 4) - 150
        val march = 20 + leapJ - leapG
        if (jump - n < 6) n = n - jump + div(jump + 4, 33) * 33
        var leap = mod(mod(n + 1, 33) - 1, 4)
        if (leap == -1) leap = 4
        return Triple(leap, gy, march)
    }

    fun fromGregorian(d: LocalDate): Date {
        var jy = d.year - 621
        val (leap, _, march) = jalCal(jy)
        var k = (d.toEpochDay() - LocalDate.of(d.year, 3, march).toEpochDay()).toInt()
        if (k >= 0) {
            if (k <= 185) return Date(jy, 1 + div(k, 31), mod(k, 31) + 1)
            k -= 186
        } else {
            jy -= 1
            k += 179
            if (leap == 1) k += 1
        }
        return Date(jy, 7 + div(k, 30), mod(k, 30) + 1)
    }

    fun toGregorian(jy: Int, jm: Int, jd: Int): LocalDate {
        val (_, gy, march) = jalCal(jy)
        return LocalDate.of(gy, 3, march).plusDays(((jm - 1) * 31 - div(jm, 7) * (jm - 7) + jd - 1).toLong())
    }

    fun monthLength(jy: Int, jm: Int): Int = when {
        jm <= 6 -> 31
        jm <= 11 -> 30
        else -> if (jalCal(jy).first == 0) 30 else 29
    }
}
