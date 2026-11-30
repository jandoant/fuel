package dev.jandoant.fuel.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.sqrt

/** Maintenance (expenditure) estimate with its uncertainty. */
data class MaintenanceEstimate(val kcal: Double, val variance: Double) {
    /** One standard deviation in kcal/day (the "± kcal" on Energy). */
    val sd: Double get() = sqrt(variance)
}

enum class MaintenanceOutcome {
    /** Normal update. */
    UPDATED,
    /** Updated, but trusted less because of a 2–6 day weight gap. */
    UPDATED_CAUTIOUSLY,
    /** The phase started too recently for this check-in to measure anything: not adapted. */
    SKIPPED_TOO_EARLY,
    /** Too few logged days in the cycle: not adapted. */
    SKIPPED_MISSING_LOGS,
    /** Too few weigh-ins for a weight change: not adapted. */
    SKIPPED_NO_WEIGHT_TREND,
    /** Weight gap of ≥ 7 days: maintenance frozen, target held, check-in "not enough data". */
    FROZEN_WEIGHT_GAP,
}

/** How the weight change of a cycle was measured. */
enum class WeightEvidence {
    /** Average weight of this cycle minus the average of the previous cycle (both hold one A and one B week). */
    CYCLE_AVERAGES,
    /** Fallback when the previous cycle has too few weigh-ins (e.g. first cycle of a phase): slope within this cycle. */
    REGRESSION,
}

/** What one cycle check-in measured and how maintenance moved; the check-in screen draws this. */
data class MaintenanceUpdate(
    /** The Sunday of the check-in; new targets apply from this day. */
    val checkIn: LocalDate,
    /** First and last day of the evidence (the 14 days before the check-in, clipped to the phase). */
    val windowStart: LocalDate,
    val windowEnd: LocalDate,
    val prior: MaintenanceEstimate,
    val posterior: MaintenanceEstimate,
    val outcome: MaintenanceOutcome,
    /** Average intake − balance: the maintenance the cycle implies on its own. */
    val observedKcal: Double? = null,
    /** 1 sd of [observedKcal] (the "±100 kcal" on screen). */
    val observedSd: Double? = null,
    /** Share of the gap (observed − prior) that was applied, 0..1. */
    val gain: Double? = null,
    val avgIntakeKcal: Double? = null,
    /** Average weigh-in of this cycle and of the previous one (null when the regression fallback was used). */
    val avgWeightKg: Double? = null,
    val prevAvgWeightKg: Double? = null,
    /** Weight change per day, from [evidence]. */
    val kgPerDay: Double? = null,
    /** kgPerDay × 7700 (negative = deficit). */
    val balanceKcal: Double? = null,
    val evidence: WeightEvidence? = null,
    val loggedDays: Int = 0,
    val windowDays: Int = 0,
    val weighIns: Int = 0,
    val longestWeightGapDays: Int = 0,
    /** Logged days in the window that contain entries marked as estimates (decision #43). */
    val estimateDays: Int = 0,
    /** 1 sd that the estimates add to the average intake, in kcal/day (0 without estimates). */
    val estimateSdKcal: Double = 0.0,
) {
    val adapted: Boolean get() = outcome == MaintenanceOutcome.UPDATED || outcome == MaintenanceOutcome.UPDATED_CAUTIOUSLY

    /** Weight change over one cycle at the measured rate. */
    fun cycleChangeKg(cycleDays: Int = 14): Double? = kgPerDay?.let { it * cycleDays }
}

/**
 * PRD §6.3, decision #40. One Kalman-style update per A+B cycle, at the cycle check-in (a Sunday):
 *
 * - evidence window = the 14 days before the check-in (Sunday → Saturday, all complete days), clipped to the phase;
 * - weight change = average weigh-in of this window − average of the 14 days before it, divided by the distance
 *   between the two windows' mean dates. Both windows hold one A and one B week, so the activity difference cancels.
 *   If the previous window lacks weigh-ins (first cycle of a phase), the slope of a regression inside this window;
 * - observation = average logged intake (logged days only) − weight change × 7700;
 * - observation noise = weight-change uncertainty + intake scatter / n + a logging-bias floor + the uncertainty of
 *   entries marked as estimates (decision #43), inflated during bootstrap (< 21 days in the phase) and during
 *   2–6 day weight gaps. More noise = smaller step: an uncertain cycle moves maintenance less;
 * - process noise lets true maintenance drift by [ModelDefaults.maintenanceDriftSdPerWeek] per week.
 *
 * Intake is a map of **logged days only**. A day that is absent was not logged and is never treated as 0 kcal.
 */
object MaintenanceModel {

    fun initial(startingMaintenanceKcal: Double, defaults: ModelDefaults = ModelDefaults()) =
        MaintenanceEstimate(startingMaintenanceKcal, defaults.startingMaintenanceSd * defaults.startingMaintenanceSd)

    fun cycleUpdate(
        prior: MaintenanceEstimate,
        intakeByDay: Map<LocalDate, Double>,
        daily: List<DailyWeight>,
        checkIn: LocalDate,
        phaseStart: LocalDate,
        defaults: ModelDefaults = ModelDefaults(),
        /** 1 sd (kcal) of each logged day's intake from entries marked as estimates; absent = exact. */
        intakeSdByDay: Map<LocalDate, Double> = emptyMap(),
    ): MaintenanceUpdate {
        val end = checkIn.minusDays(1)
        val start = maxOf(phaseStart, checkIn.minusDays(defaults.cycleDays.toLong()))
        val windowDays = (ChronoUnit.DAYS.between(start, end).toInt() + 1).coerceAtLeast(0)
        fun inRange(d: LocalDate, a: LocalDate, b: LocalDate) = !d.isBefore(a) && !d.isAfter(b)
        val phaseWeights = daily.filter { !it.date.isBefore(phaseStart) }
        val intakeDays = intakeByDay.filterKeys { inRange(it, start, end) }
        val intake = intakeDays.values
        val estimateSds = intakeDays.keys.mapNotNull { intakeSdByDay[it]?.takeIf { sd -> sd > 0 } }
        // Guesses tend to be off in the same direction (eating out is usually underestimated), so their errors are
        // treated as fully correlated: the sd of the average is Σ sd / n, not √Σsd² / n.
        val estimateSd = if (intake.isEmpty()) 0.0 else estimateSds.sum() / intake.size
        val current = phaseWeights.filter { inRange(it.date, start, end) }
        val gap = if (windowDays > 0) longestWeightGap(phaseWeights.map { it.date }, start, end) else 0
        val q = defaults.maintenanceDriftSdPerWeek * defaults.maintenanceDriftSdPerWeek * defaults.cycleDays / 7.0
        val predicted = MaintenanceEstimate(prior.kcal, prior.variance + q)

        fun result(outcome: MaintenanceOutcome, posterior: MaintenanceEstimate) = MaintenanceUpdate(
            checkIn, start, end, prior, posterior, outcome,
            avgIntakeKcal = intake.takeIf { it.isNotEmpty() }?.average(),
            loggedDays = intake.size, windowDays = windowDays, weighIns = current.size, longestWeightGapDays = gap,
            estimateDays = estimateSds.size, estimateSdKcal = estimateSd,
        )

        if (windowDays < defaults.minCycleDaysForUpdate) return result(MaintenanceOutcome.SKIPPED_TOO_EARLY, prior)
        if (gap >= defaults.freezeWeightGapDays) return result(MaintenanceOutcome.FROZEN_WEIGHT_GAP, prior)
        // Not adapting still lets uncertainty grow: we know less than before.
        val minLogged = ceil(defaults.minLoggedDaysPerCycle * windowDays / defaults.cycleDays.toDouble()).toInt()
        if (intake.size < minLogged) return result(MaintenanceOutcome.SKIPPED_MISSING_LOGS, predicted)

        val prevStart = start.minusDays(defaults.cycleDays.toLong())
        val previous = phaseWeights.filter { inRange(it.date, prevStart, start.minusDays(1)) }
        val minW = ceil(defaults.minWeighInsPerCycle * windowDays / defaults.cycleDays.toDouble()).toInt()
        val change = if (windowDays == defaults.cycleDays && current.size >= minW && previous.size >= defaults.minWeighInsPerCycle) {
            cycleAverages(previous, current)
        } else {
            WeightRegression.fit(daily, end, windowDays, defaults.minWeighInsForRegression, from = start)?.let {
                WeightChange(it.kgPerDay, it.slopeSe, null, null, WeightEvidence.REGRESSION)
            }
        } ?: return result(MaintenanceOutcome.SKIPPED_NO_WEIGHT_TREND, predicted)

        val n = intake.size
        val meanIntake = intake.average()
        val intakeVar = if (n > 1) intake.sumOf { (it - meanIntake) * (it - meanIntake) } / (n - 1) else 0.0
        val balance = change.kgPerDay * defaults.kcalPerKg
        val observed = meanIntake - balance
        val balanceSe = change.se * defaults.kcalPerKg
        var r = balanceSe * balanceSe + intakeVar / n + defaults.loggingNoiseFloorSd * defaults.loggingNoiseFloorSd +
            estimateSd * estimateSd
        val observedSd = sqrt(r)
        val phaseDays = ChronoUnit.DAYS.between(phaseStart, end).toInt() + 1
        if (phaseDays < defaults.bootstrapDays) r *= defaults.bootstrapDays.toDouble() / phaseDays
        val cautious = gap >= defaults.cautiousWeightGapDays
        if (cautious) r *= defaults.cautiousNoiseFactor

        val k = predicted.variance / (predicted.variance + r)
        val posterior = MaintenanceEstimate(
            kcal = predicted.kcal + k * (observed - predicted.kcal),
            variance = (1 - k) * predicted.variance,
        )
        return result(if (cautious) MaintenanceOutcome.UPDATED_CAUTIOUSLY else MaintenanceOutcome.UPDATED, posterior).copy(
            observedKcal = observed, observedSd = observedSd, gain = k,
            avgWeightKg = change.avgKg, prevAvgWeightKg = change.prevAvgKg,
            kgPerDay = change.kgPerDay, balanceKcal = balance, evidence = change.evidence,
        )
    }

    private data class WeightChange(val kgPerDay: Double, val se: Double, val avgKg: Double?, val prevAvgKg: Double?, val evidence: WeightEvidence)

    /**
     * Difference of the two cycle averages over the distance between their mean dates. Its uncertainty uses the
     * scatter of weigh-ins around a straight line through both cycles (so the trend itself does not count as noise).
     */
    private fun cycleAverages(previous: List<DailyWeight>, current: List<DailyWeight>): WeightChange {
        val origin = previous.first().date
        fun x(d: DailyWeight) = ChronoUnit.DAYS.between(origin, d.date).toDouble()
        val m1 = previous.map { it.kg }.average()
        val m2 = current.map { it.kg }.average()
        val dt = current.map(::x).average() - previous.map(::x).average()
        val all = previous + current
        val xs = all.map(::x)
        val xm = xs.average()
        val ym = all.map { it.kg }.average()
        val sxx = xs.sumOf { (it - xm) * (it - xm) }
        val slope = if (sxx > 0) xs.indices.sumOf { (xs[it] - xm) * (all[it].kg - ym) } / sxx else 0.0
        val sse = xs.indices.sumOf { val res = all[it].kg - (ym + slope * (xs[it] - xm)); res * res }
        val residualSd = sqrt(sse / maxOf(1, all.size - 2))
        val se = residualSd * sqrt(1.0 / previous.size + 1.0 / current.size) / dt
        return WeightChange((m2 - m1) / dt, se, m2, m1, WeightEvidence.CYCLE_AVERAGES)
    }

    /**
     * Longest run of consecutive days without a weigh-in that touches [from]..[to]. A run that started before
     * [from] counts in full (a gap that began last week is still a gap). Returns the full span if no weigh-in exists.
     */
    fun longestWeightGap(weighInDates: List<LocalDate>, from: LocalDate, to: LocalDate): Int {
        val dates = weighInDates.filter { !it.isAfter(to) }.distinct().sorted()
        if (dates.isEmpty()) return ChronoUnit.DAYS.between(from, to).toInt() + 1
        var longest = 0
        // Gaps between consecutive weigh-ins, plus the open gap from the last weigh-in to `to`.
        val bounds = dates + to.plusDays(1)
        for (i in 0 until bounds.size - 1) {
            val a = bounds[i]
            val b = bounds[i + 1]
            if (b.isBefore(from)) continue
            longest = maxOf(longest, ChronoUnit.DAYS.between(a, b).toInt() - 1)
        }
        // Days in the window before the first weigh-in ever.
        if (dates.first().isAfter(from)) longest = maxOf(longest, ChronoUnit.DAYS.between(from, dates.first()).toInt())
        return longest
    }
}
