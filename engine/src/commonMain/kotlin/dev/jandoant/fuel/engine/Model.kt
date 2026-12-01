package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.domain.Estimates
import dev.jandoant.fuel.core.domain.GarminDay
import dev.jandoant.fuel.core.domain.Measurement
import dev.jandoant.fuel.core.domain.MeasurementType
import dev.jandoant.fuel.core.domain.Phase
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.model.BandPoint
import dev.jandoant.fuel.core.model.CalorieZone
import dev.jandoant.fuel.core.model.CheckInModel
import dev.jandoant.fuel.core.model.CheckInResult
import dev.jandoant.fuel.core.model.CompositionTrend
import dev.jandoant.fuel.core.model.DailyWeight
import dev.jandoant.fuel.core.model.DayIntake
import dev.jandoant.fuel.core.model.GarminCalibration
import dev.jandoant.fuel.core.model.GarminCalibrationModel
import dev.jandoant.fuel.core.model.MacroNumbers
import dev.jandoant.fuel.core.model.MacroTargets
import dev.jandoant.fuel.core.model.MaintenanceEstimate
import dev.jandoant.fuel.core.model.MicroReferences
import dev.jandoant.fuel.core.model.ModelRun
import dev.jandoant.fuel.core.model.ModelSettings
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.TargetsEngine
import dev.jandoant.fuel.core.model.TrendPoint
import dev.jandoant.fuel.core.model.TrendWeight
import dev.jandoant.fuel.core.model.WeightReading
import dev.jandoant.fuel.core.time.isBefore
import dev.jandoant.fuel.core.time.minusDays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.toLocalDateTime

/** Planned and eaten totals of one day. [eaten] is null on days without a food log (never 0 kcal). */
data class DayTotals(
    val date: LocalDate,
    val planned: MacroNumbers,
    val eaten: MacroNumbers?,
    val eatenNutrients: Nutrients,
    val plannedNutrients: Nutrients,
    val itemCount: Int,
    val itemsWithFullData: Int,
    val estimateEntries: Int = 0,
    val eatenEstimateSd: Double = 0.0,
)

/** Everything the model knows right now; the screens derive their state from this (phone: ModelRepository). */
class ModelState(
    val today: LocalDate,
    val settings: WebSettings,
    val phase: Phase,
    /** True when no tracking phase was synced yet and a default one starting today stands in. */
    val virtualPhase: Boolean,
    val phases: List<Phase>,
    val run: ModelRun,
    val measurements: List<Measurement>,
    val dailyWeights: List<DailyWeight>,
    val trendAll: List<TrendPoint>,
    val bodyFat: List<BandPoint>,
    val leanMass: List<BandPoint>,
    val days: Map<LocalDate, DayTotals>,
    val checkIns: List<CheckInResult>,
    val garmin: GarminCalibration?,
    val garminDays: List<GarminDay>,
) {
    val zoneToday: CalorieZone? get() = run.today.zone
    val targetsToday: MacroTargets? get() = run.today.macroTargets
    private val runDays = run.days.associateBy { it.date }

    /** Future days use the current zone (PRD §6.4); past days their own replayed day (no zone before the phase). */
    fun zoneFor(date: LocalDate): CalorieZone? = if (!date.isBefore(today)) zoneToday else runDays[date]?.zone
    fun targetsFor(date: LocalDate): MacroTargets? = if (!date.isBefore(today)) targetsToday else runDays[date]?.macroTargets ?: targetsToday

    /** Logged intake (kcal) per logged day before today — the model input (decision #31). */
    val intakeByDay: Map<LocalDate, Double>
        get() = days.values.filter { it.eaten != null && it.date.isBefore(today) }.associate { it.date to it.eaten!!.kcal.toDouble() }

    /**
     * Maintenance measured from own data, for the starting-calories questionnaire (decision #41): the current phase
     * before "Start fresh"; otherwise the previous phase's last adapted value (replayed, since snapshots are not synced).
     */
    fun measuredMaintenance(forFreshStart: Boolean): Triple<MaintenanceEstimate, LocalDate, LocalDate>? {
        if (forFreshStart) {
            val last = run.updates.lastOrNull { it.adapted } ?: return null
            return Triple(run.today.maintenance, phase.startDate, last.windowEnd)
        }
        val prev = phases.filter { !it.scaleHistoryOnly && it.startDate.isBefore(phase.startDate) }.maxByOrNull { it.startDate } ?: return null
        val end = prev.endDate ?: phase.startDate.minusDays(1)
        val prevRun = Models.runFor(prev, settings, measurements, days, end)
        val last = prevRun.updates.lastOrNull { it.adapted } ?: return null
        return Triple(last.posterior, prev.startDate, last.windowEnd)
    }
}

object Models {

    fun totalsByDay(entries: List<PlanEntry>): Map<LocalDate, DayTotals> =
        entries.groupBy { it.date }.mapValues { (date, list) ->
            val eaten = list.filter { it.eaten }
            DayTotals(
                date = date,
                planned = MacroNumbers.sum(list.map { it.numbers }),
                eaten = if (eaten.isEmpty()) null else MacroNumbers.sum(eaten.map { it.numbers }),
                eatenNutrients = Nutrients.sum(eaten.map { it.nutrients }),
                plannedNutrients = Nutrients.sum(list.map { it.nutrients }),
                itemCount = list.sumOf { it.portions.size },
                itemsWithFullData = list.sumOf { e -> e.portions.count { MicroReferences.hasFullData(it.food.per100g) } },
                estimateEntries = list.count { it.estimate },
                eatenEstimateSd = Estimates.eatenSd(list),
            )
        }

    fun localDateTime(m: Measurement): LocalDateTime {
        val ms = m.time.toEpochMilliseconds()
        return m.time.toLocalDateTime(UtcOffset(minutes = localOffsetMinutes(ms)).asTimeZone())
    }

    private fun readings(ms: List<Measurement>, type: MeasurementType) =
        ms.filter { it.type == type }.map { WeightReading(localDateTime(it), it.value) }

    fun runFor(phase: Phase, s: WebSettings, measurements: List<Measurement>, days: Map<LocalDate, DayTotals>, today: LocalDate): ModelRun {
        val start = minOf(phase.startDate, today)
        val intake = days.values.filter { it.eaten != null && it.date.isBefore(today) }.associate { it.date to it.eaten!!.kcal.toDouble() }
        val intakeSd = days.values.filter { it.eatenEstimateSd > 0 && intake.containsKey(it.date) }.associate { it.date to it.eatenEstimateSd }
        return TargetsEngine.run(
            readings(measurements, MeasurementType.WEIGHT), intake,
            ModelSettings(start, phase.startingMaintenanceKcal, s.goal, s.modelDefaults(), s.schedule(start)), today, intakeSd,
        )
    }

    /** Port of the phone's ModelRepository.compute (same inputs, same core-model calls). */
    fun compute(db: Db, today: LocalDate): ModelState {
        val s = db.settings
        val defaults = s.modelDefaults()
        val tracking = db.phases.filter { !it.scaleHistoryOnly }
        val real = tracking.lastOrNull { it.endDate == null } ?: tracking.lastOrNull()
        val phase = real ?: Phase("virtual", "Phase 1", today, null, 2500.0)
        val days = totalsByDay(db.allEntries)
        val measurements = db.measurements

        val daily = TrendWeight.dailyWeights(readings(measurements, MeasurementType.WEIGHT))
        val trendAll = TrendWeight.smooth(daily, defaults.trendAlphaPerDay)
        val run = runFor(phase, s, measurements, days, today)
        val start = minOf(phase.startDate, today)

        fun band(type: MeasurementType) = CompositionTrend.smooth(TrendWeight.dailyWeights(readings(measurements, type)), defaults.trendAlphaPerDay)
        val fat = band(MeasurementType.BODY_FAT)
        val lean = band(MeasurementType.LEAN_MASS)

        val checkIns = CheckInModel.build(
            run, days.mapValues { (_, t) -> DayIntake(t.planned, t.eaten, t.eatenEstimateSd) }, s.goal, s.goalWeightKg, start, today, defaults,
        ) { end ->
            CheckInModel.composition(
                fat.map { TrendPoint(it.date, it.value, it.trend) }, lean.map { TrendPoint(it.date, it.value, it.trend) },
                run.trend, end.minusDays(27), end,
            )
        }

        val intake = days.values.filter { it.eaten != null && it.date.isBefore(today) }.associate { it.date to it.eaten!!.kcal.toDouble() }
        val garminDays = db.garmin
        val garminCal = if (s.garminCalibration) {
            val ends = (0 until 26).map { today.minusDays(1 + 7L * it) }.reversed()
            GarminCalibrationModel.calibrate(
                GarminCalibrationModel.weeks(intake, daily, garminDays.associate { it.date to (it.totalKcal to it.activeKcal) }, ends, defaults),
            )
        } else null

        return ModelState(
            today = today, settings = s, phase = phase, virtualPhase = real == null, phases = db.phases, run = run,
            measurements = measurements, dailyWeights = daily, trendAll = trendAll, bodyFat = fat, leanMass = lean,
            days = days, checkIns = checkIns, garmin = garminCal, garminDays = garminDays,
        )
    }
}
