package io.github.amirabbasjadidi.dabir.data

import java.time.LocalDate
import java.time.ZoneId

/** The weekly report, computed on the phone from the task list. */
data class WeeklyReport(
    val doneCount: Int,
    val createdCount: Int,
    val followupsOpen: Int,
    val perDay: List<Pair<LocalDate, Int>>,
    /** Category name (null = none) to tasks done. */
    val byCategory: List<Pair<String?, Int>>,
    val overdue: List<String>,
)

fun weeklyReport(tasks: List<TaskEntity>, categories: List<CategoryEntity>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): WeeklyReport {
    val live = tasks.filter { it.deletedAt == null }
    val first = today.minusDays(6)
    fun day(stamp: String) = parseStamp(stamp).atZone(zone).toLocalDate()
    val done = live.filter { it.doneAt != null && day(it.doneAt) >= first }
    val names = categories.associate { it.id to it.name }
    return WeeklyReport(
        doneCount = done.size,
        createdCount = live.count { day(it.createdAt) >= first },
        followupsOpen = live.count { it.kind == "followup" && it.doneAt == null },
        perDay = (0..6).map { i -> first.plusDays(i.toLong()).let { d -> d to done.count { day(it.doneAt!!) == d } } },
        byCategory = done.groupingBy { it.categoryId?.let(names::get) }.eachCount().toList().sortedByDescending { it.second },
        overdue = live.filter { it.doneAt == null && it.kind != "idea" && it.dueDate != null && it.dueDate < today.toString() }.map { it.title },
    )
}
