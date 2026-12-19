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

/** Of the tasks due in a period: done on their day, postponed (moved to another day, or done later), not done at all. */
data class Completion(val done: Int, val moved: Int, val missed: Int) {
    val total get() = done + moved + missed
    fun percent(n: Int) = if (total == 0) 0 else Math.round(100f * n / total)
}

/**
 * Counts every day a task was due between [from] and [to] (up to [today]) from its due-date history: a day it was
 * moved away from is "moved"; its last day is "done" if it was done by then, "moved" if done later, "missed" if it is
 * still open after that day. Today's open tasks are not counted yet.
 */
fun completion(tasks: List<TaskEntity>, from: LocalDate, to: LocalDate, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Completion {
    var done = 0; var moved = 0; var missed = 0
    for (t in tasks) {
        if (t.deletedAt != null || t.kind == "idea") continue
        val days = t.dueHistory.split(',').filter { it.isNotBlank() }.ifEmpty { listOfNotNull(t.dueDate) }.map(LocalDate::parse)
        days.forEachIndexed { i, d ->
            if (d < from || d > to || d > today) return@forEachIndexed
            val last = i == days.lastIndex
            when {
                !last -> moved++
                t.doneAt != null -> if (parseStamp(t.doneAt).atZone(zone).toLocalDate() <= d) done++ else moved++
                d < today -> missed++
            }
        }
    }
    return Completion(done, moved, missed)
}
