package dev.jandoant.fuel.core.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/*
 * Date helpers on kotlinx-datetime types, named like the java.time calls the code used before
 * the move to Kotlin Multiplatform (milestone S1). They keep the maths readable and identical on
 * Android and in the browser.
 */

fun LocalDate.plusDays(days: Long): LocalDate = plus(days, DateTimeUnit.DAY)
fun LocalDate.plusDays(days: Int): LocalDate = plus(days, DateTimeUnit.DAY)
fun LocalDate.minusDays(days: Long): LocalDate = minus(days, DateTimeUnit.DAY)
fun LocalDate.minusDays(days: Int): LocalDate = minus(days, DateTimeUnit.DAY)
fun LocalDate.plusWeeks(weeks: Long): LocalDate = plus(weeks * 7, DateTimeUnit.DAY)
fun LocalDate.plusWeeks(weeks: Int): LocalDate = plus(weeks * 7, DateTimeUnit.DAY)
fun LocalDate.minusWeeks(weeks: Long): LocalDate = minus(weeks * 7, DateTimeUnit.DAY)
fun LocalDate.minusWeeks(weeks: Int): LocalDate = minus(weeks * 7, DateTimeUnit.DAY)
fun LocalDate.plusMonths(months: Long): LocalDate = plus(months, DateTimeUnit.MONTH)
fun LocalDate.plusMonths(months: Int): LocalDate = plus(months, DateTimeUnit.MONTH)
fun LocalDate.minusMonths(months: Long): LocalDate = minus(months, DateTimeUnit.MONTH)
fun LocalDate.minusMonths(months: Int): LocalDate = minus(months, DateTimeUnit.MONTH)

fun LocalDate.isBefore(other: LocalDate): Boolean = this < other
fun LocalDate.isAfter(other: LocalDate): Boolean = this > other

/** Days since 1970-01-01, like java.time's `toEpochDay()`. */
fun LocalDate.toEpochDay(): Long = toEpochDays()

/** The date [epochDay] days after 1970-01-01, like java.time's `LocalDate.ofEpochDay`. */
fun epochDay(epochDay: Long): LocalDate = LocalDate.fromEpochDays(epochDay)

/** Whole days from [from] to [to] (negative when [to] is earlier), like `ChronoUnit.DAYS.between`. */
fun daysBetween(from: LocalDate, to: LocalDate): Long = from.daysUntil(to).toLong()

/** The latest [day] on or before this date. */
fun LocalDate.previousOrSame(day: DayOfWeek): LocalDate =
    minusDays((isoDay() - day.isoDayNumber).mod(7))

/** The earliest [day] on or after this date. */
fun LocalDate.nextOrSame(day: DayOfWeek): LocalDate =
    plusDays((day.isoDayNumber - isoDay()).mod(7))

/** The first [day] strictly after this date. */
fun LocalDate.next(day: DayOfWeek): LocalDate = plusDays(1).nextOrSame(day)

/** The last [day] strictly before this date. */
fun LocalDate.previous(day: DayOfWeek): LocalDate = minusDays(1).previousOrSame(day)

fun LocalDate.firstDayOfMonth(): LocalDate = LocalDate(year, month.number, 1)

fun LocalDate.lengthOfMonth(): Int = firstDayOfMonth().daysUntil(firstDayOfMonth().plus(1, DateTimeUnit.MONTH))

fun LocalDate.lastDayOfMonth(): LocalDate = LocalDate(year, month.number, lengthOfMonth())

/** Month as 1–12, like java.time's `monthValue`. */
val LocalDate.monthValue: Int get() = month.number

private fun LocalDate.isoDay(): Int = dayOfWeek.isoDayNumber

fun LocalDateTime.toLocalDate(): LocalDate = date

fun localTime(hour: Int, minute: Int): LocalTime = LocalTime(hour, minute)

/** Today in the device's time zone. */
fun today(clock: Clock = Clock.System, zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate = clock.todayIn(zone)

/** ISO day number, Monday = 1 … Sunday = 7, like java.time's `DayOfWeek.getValue()`. */
val DayOfWeek.value: Int get() = isoDayNumber
