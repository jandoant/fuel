package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.model.ActivityLevel
import dev.jandoant.fuel.core.model.CycleSchedule
import dev.jandoant.fuel.core.model.GoalRange
import dev.jandoant.fuel.core.model.MacroSettings
import dev.jandoant.fuel.core.model.ModelDefaults
import dev.jandoant.fuel.core.model.Sex
import dev.jandoant.fuel.core.model.WeekType
import dev.jandoant.fuel.core.time.epochDay
import dev.jandoant.fuel.core.time.toEpochDay
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * The settings the model needs, synced as one `setting` row (id "user", decision #59). Same field names as the
 * phone's `UserSettings`, without the device-only ones (backup folder, sync status), so the phone can read this row
 * as it is once it syncs settings too. Until then the web keeps its own copy, filled by a backup import.
 */
@Serializable
data class WebSettings(
    val goalLowPct: Double = -0.2,
    val goalHighPct: Double = -0.5,
    val goalWeightKg: Double? = null,
    val referenceWindowDays: Int = 14,
    val proteinMinGPerKg: Double = 1.8,
    val proteinMaxGPerKg: Double = 2.0,
    val fatMinGPerKg: Double = 0.5,
    val fatMaxGPerKg: Double = 0.8,
    val fiberMinG: Int = 30,
    val maxChangePerCheckInKcal: Double = 200.0,
    /** Epoch day of a Monday that starts an A week; null = the week the phase started is an A week. */
    val aWeekMonday: Long? = null,
    val calorieFloorKcal: Double = 1800.0,
    val garminCalibration: Boolean = false,
    val offCountry: String = "de",
    val profileSex: Sex? = null,
    val birthYear: Int? = null,
    val heightCm: Double? = null,
    val aWeekActivity: ActivityLevel? = null,
    val bWeekActivity: ActivityLevel? = null,
) {
    val goal: GoalRange get() = GoalRange(goalLowPct, goalHighPct)

    fun modelDefaults(): ModelDefaults = ModelDefaults(
        maxTargetChangePerCheckInKcal = maxChangePerCheckInKcal,
        calorieFloorKcal = calorieFloorKcal,
        macros = MacroSettings(
            proteinGPerKg = proteinMinGPerKg..maxOf(proteinMinGPerKg, proteinMaxGPerKg),
            fatGPerKg = fatMinGPerKg..maxOf(fatMinGPerKg, fatMaxGPerKg),
            fiberMinG = fiberMinG,
            referenceWindowDays = referenceWindowDays.takeIf { it in setOf(7, 14, 28) } ?: 14,
        ),
    )

    fun schedule(phaseStart: LocalDate): CycleSchedule =
        aWeekMonday?.let { CycleSchedule.withWeek(epochDay(it), WeekType.A) } ?: CycleSchedule.withWeek(phaseStart, WeekType.A)

    /** Sets the type of the week that contains [date]. */
    fun withWeekType(date: LocalDate, type: WeekType): WebSettings =
        copy(aWeekMonday = CycleSchedule.withWeek(date, type).aWeekMonday.toEpochDay())

    fun toRow(): JsonObject = WireJson.encodeToJsonElement(serializer(), this).jsonObject

    companion object {
        const val ROW_ID = "user"

        /** Reads a settings row or the `settings` object of a phone backup; unknown fields are ignored. */
        fun fromRow(o: JsonObject): WebSettings = runCatching { LenientJson.decodeFromJsonElement(serializer(), o) }.getOrElse { WebSettings() }
    }
}
