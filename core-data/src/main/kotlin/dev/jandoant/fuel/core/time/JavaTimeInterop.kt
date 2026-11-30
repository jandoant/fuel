package dev.jandoant.fuel.core.time

import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjuster
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

/*
 * Android-side bridges between the multiplatform date types of :core-model (kotlinx-datetime, kotlin.time)
 * and java.time, which Android APIs (Health Connect, WorkManager, DateTimeFormatter) still use.
 * Same package as the common helpers in :core-model, so one `import dev.jandoant.fuel.core.time.*` brings both.
 */

/** Today in the device's time zone (java.time's `LocalDate.now()`). */
fun LocalDate.Companion.now(): LocalDate = today()

fun LocalDate.Companion.now(zone: ZoneId): LocalDate = java.time.LocalDate.now(zone).toKotlinLocalDate()

fun LocalDate.Companion.ofEpochDay(epochDay: Long): LocalDate = epochDay(epochDay)

fun LocalDate.Companion.of(year: Int, month: Int, day: Int): LocalDate = LocalDate(year, month, day)

fun LocalDate.format(formatter: DateTimeFormatter): String = toJavaLocalDate().format(formatter)

fun LocalDate.with(adjuster: TemporalAdjuster): LocalDate = toJavaLocalDate().with(adjuster).toKotlinLocalDate()

fun LocalDate.withDayOfMonth(day: Int): LocalDate = LocalDate(year, monthValue, day)

fun LocalDate.atStartOfDay(): java.time.LocalDateTime = toJavaLocalDate().atStartOfDay()

fun LocalDate.atStartOfDay(zone: ZoneId): ZonedDateTime = toJavaLocalDate().atStartOfDay(zone)

fun LocalDate.atTime(time: java.time.LocalTime): java.time.LocalDateTime = toJavaLocalDate().atTime(time)

/** The calendar date of [this] in [zone]. */
fun ZonedDateTime.toKotlinDate(): LocalDate = toLocalDate().toKotlinLocalDate()

fun java.time.LocalDate.toKotlin(): LocalDate = toKotlinLocalDate()

fun LocalDate.toJava(): java.time.LocalDate = toJavaLocalDate()

fun Instant.toJava(): java.time.Instant = toJavaInstant()

fun java.time.Instant.toKotlin(): Instant = toKotlinInstant()

fun Instant.Companion.ofEpochMilli(millis: Long): Instant = fromEpochMilliseconds(millis)

fun Instant.toEpochMilli(): Long = toEpochMilliseconds()

fun Instant.atZone(zone: ZoneId): ZonedDateTime = toJavaInstant().atZone(zone)
