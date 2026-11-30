package dev.jandoant.fuel.core.model

import dev.jandoant.fuel.core.time.*
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

/** Jan alternates between two kinds of weeks (Monday–Sunday) with very different activity. */
enum class WeekType { A, B }

/**
 * The A/B rhythm that targets follow (decision #40).
 *
 * - A **cycle** is one A week followed by one B week.
 * - The **cycle check-in** is the Sunday that ends a B week. It looks at the 14 days before it
 *   (Sunday → Saturday, so every day in it is complete) and sets the targets that apply from that Sunday on.
 * - The **weekly review** is the Sunday that ends an A week: feedback only, targets do not change.
 *
 * [aWeekMonday] is any Monday that starts an A week; every other week from there is A.
 */
data class CycleSchedule(val aWeekMonday: LocalDate) {
    init {
        require(aWeekMonday.dayOfWeek == DayOfWeek.MONDAY) { "aWeekMonday must be a Monday" }
    }

    fun weekType(date: LocalDate): WeekType {
        val monday = date.previousOrSame(DayOfWeek.MONDAY)
        val weeks = daysBetween(aWeekMonday, monday).floorDiv(7L)
        return if (weeks.mod(2L) == 0L) WeekType.A else WeekType.B
    }

    fun isCycleCheckIn(date: LocalDate): Boolean = date.dayOfWeek == DayOfWeek.SUNDAY && weekType(date) == WeekType.B

    fun isWeeklyReview(date: LocalDate): Boolean = date.dayOfWeek == DayOfWeek.SUNDAY && weekType(date) == WeekType.A

    /** The first cycle check-in strictly after [date]. */
    fun nextCycleCheckIn(date: LocalDate): LocalDate {
        var d = date.next(DayOfWeek.SUNDAY)
        if (!isCycleCheckIn(d)) d = d.plusDays(7)
        return d
    }

    /** The latest cycle check-in on or before [date]. */
    fun lastCycleCheckIn(date: LocalDate): LocalDate {
        var d = date.previousOrSame(DayOfWeek.SUNDAY)
        if (!isCycleCheckIn(d)) d = d.minusDays(7)
        return d
    }

    companion object {
        /** Schedule in which the Monday–Sunday week containing [date] has type [type]. */
        fun withWeek(date: LocalDate, type: WeekType): CycleSchedule {
            val monday = date.previousOrSame(DayOfWeek.MONDAY)
            return CycleSchedule(if (type == WeekType.A) monday else monday.minusDays(7))
        }
    }
}
