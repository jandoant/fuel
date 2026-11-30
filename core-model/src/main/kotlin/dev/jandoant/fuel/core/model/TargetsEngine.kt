package dev.jandoant.fuel.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Inputs that come from Settings and the current tracking phase. */
data class ModelSettings(
    val phaseStart: LocalDate,
    val startingMaintenanceKcal: Double,
    val goal: GoalRange,
    val defaults: ModelDefaults = ModelDefaults(),
    /** A/B rhythm; by default the week containing the phase start is an A week. */
    val schedule: CycleSchedule = CycleSchedule.withWeek(phaseStart, WeekType.A),
)

/** What the model knows on one day (feeds the daily ModelSnapshot in Room). */
data class DaySnapshot(
    val date: LocalDate,
    val trendKg: Double?,
    val referenceKg: Double?,
    val maintenance: MaintenanceEstimate,
    /** Null until the first weigh-in of the phase. Changes only at a cycle check-in. */
    val zone: CalorieZone?,
    /** Set together with [zone] and held until the next cycle check-in. */
    val macroTargets: MacroTargets?,
    /** True when there has been no weigh-in for ≥ 7 days. */
    val targetHeld: Boolean,
)

/** The targets a cycle check-in set (or kept), so the check-in screen can show old → new. */
data class TargetChange(
    val checkIn: LocalDate,
    val before: CalorieZone?,
    val after: CalorieZone?,
    /** Weight the new zone and macros were computed from (cycle average weigh-in, else trend). */
    val weightKg: Double?,
    val macrosAfter: MacroTargets?,
    /** True when the ±cap limited the change. */
    val capped: Boolean,
)

data class ModelRun(
    val days: List<DaySnapshot>,
    /** One entry per cycle check-in in the phase, oldest first. */
    val updates: List<MaintenanceUpdate>,
    val targetChanges: List<TargetChange>,
    val trend: List<TrendPoint>,
    /** Daily weigh-ins inside the phase. */
    val daily: List<DailyWeight>,
    val balance: BalanceFromWeight?,
    val rate: RateCheck?,
    val schedule: CycleSchedule,
    /** The next Sunday on which targets can change. */
    val nextCheckIn: LocalDate,
) {
    val today: DaySnapshot get() = days.last()
}

/**
 * Replays the model day by day from the phase start, so the result is a pure function of the stored data
 * (weigh-ins, logged intake, settings). Decision #40: targets change **only** at a cycle check-in (every second
 * Sunday, at the end of a B week), apart from the very first zone, which is set at the first weigh-in of the phase.
 * Between check-ins the calorie zone and the macro targets stay exactly the same.
 *
 * Only data inside the current phase is used.
 */
object TargetsEngine {

    fun run(
        readings: List<WeightReading>,
        intakeByDay: Map<LocalDate, Double>,
        settings: ModelSettings,
        today: LocalDate,
        /** 1 sd (kcal) of each day's intake from entries marked as estimates (decision #43); absent = exact. */
        intakeSdByDay: Map<LocalDate, Double> = emptyMap(),
    ): ModelRun {
        require(!today.isBefore(settings.phaseStart)) { "today is before the phase start" }
        val d = settings.defaults
        val start = settings.phaseStart
        val schedule = settings.schedule
        val daily = TrendWeight.dailyWeights(readings)
            .filter { !it.date.isBefore(start) && !it.date.isAfter(today) }
        val trend = TrendWeight.smooth(daily, d.trendAlphaPerDay)
        val intake = intakeByDay.filterKeys { !it.isBefore(start) && !it.isAfter(today) }
        val weighInDates = daily.map { it.date }

        var maintenance = MaintenanceModel.initial(settings.startingMaintenanceKcal, d)
        val updates = mutableListOf<MaintenanceUpdate>()
        val changes = mutableListOf<TargetChange>()
        val days = mutableListOf<DaySnapshot>()
        var zone: CalorieZone? = null
        var macros: MacroTargets? = null

        fun macrosAt(day: LocalDate): MacroTargets? =
            TrendWeight.referenceWeight(trend, day, d.macros.referenceWindowDays)?.let { MacroTargetModel.targets(it, d.macros) }

        var day = start
        while (!day.isAfter(today)) {
            val lastWeighIn = weighInDates.lastOrNull { !it.isAfter(day) }
            val gapDays = lastWeighIn?.let { ChronoUnit.DAYS.between(it, day) }

            if (schedule.isCycleCheckIn(day) && day.isAfter(start)) {
                val u = MaintenanceModel.cycleUpdate(maintenance, intake, daily, day, start, d, intakeSdByDay)
                updates += u
                maintenance = u.posterior
                val before = zone
                val held = u.outcome == MaintenanceOutcome.FROZEN_WEIGHT_GAP
                val weight = u.avgWeightKg ?: TrendWeight.trendOn(trend, day.minusDays(1))
                if (!held && weight != null) {
                    val raw = CalorieZoneModel.rawZone(maintenance.kcal, weight, settings.goal, d.kcalPerKg)
                    zone = CalorieZoneModel.applyLimits(raw, before?.target, d)
                    macros = macrosAt(day.minusDays(1)) ?: macros
                    changes += TargetChange(day, before, zone, weight, macros, capped = before != null && abs(raw.target - before.target) > d.maxTargetChangePerCheckInKcal)
                } else {
                    changes += TargetChange(day, before, before, weight, macros, capped = false)
                }
            }
            if (zone == null) {
                // First zone of the phase: from the starting maintenance at the first weigh-in. Held until the next check-in.
                TrendWeight.trendOn(trend, day)?.let { w ->
                    zone = CalorieZoneModel.applyLimits(CalorieZoneModel.rawZone(maintenance.kcal, w, settings.goal, d.kcalPerKg), null, d)
                    macros = macrosAt(day)
                }
            }

            days += DaySnapshot(
                date = day,
                trendKg = TrendWeight.trendOn(trend, day),
                referenceKg = TrendWeight.referenceWeight(trend, day, d.macros.referenceWindowDays),
                maintenance = maintenance,
                zone = zone,
                macroTargets = macros,
                targetHeld = gapDays != null && gapDays >= d.freezeWeightGapDays,
            )
            day = day.plusDays(1)
        }

        val balance = WeightRegression.balance(daily, today, d, from = start)
        val trendToday = TrendWeight.trendOn(trend, today)
        val rate = if (balance != null && trendToday != null) {
            GoalRate.check(GoalRate.actualPctPerWeek(balance.slope, trendToday), settings.goal, d)
        } else null
        return ModelRun(days, updates, changes, trend, daily, balance, rate, schedule, schedule.nextCycleCheckIn(today))
    }
}
