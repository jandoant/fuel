package dev.jandoant.fuel.core.model

import dev.jandoant.fuel.core.time.*
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** One day of the check-in week. Days without a food log have [eaten] = null and are excluded from averages. */
data class CheckInDay(
    val date: LocalDate,
    val planned: MacroNumbers?,
    val eaten: MacroNumbers?,
    val zone: CalorieZone?,
    val targets: MacroTargets?,
)

enum class CheckInNutrient { CALORIES, PROTEIN, FAT, CARBS, FIBER }

/** One row of the "Plan or execution?" chart. */
data class NutrientWeek(
    val nutrient: CheckInNutrient,
    /** Daily eaten values of logged days (dots). */
    val dailyEaten: List<Double>,
    val actualAvg: Double?,
    val plannedAvg: Double?,
    /** Average target band over the week; carbs use each day's dynamic zone. */
    val bandLow: Double?,
    val bandHigh: Double?,
    val daysInRange: Int,
    val loggedDays: Int,
)

enum class Diagnosis {
    /** Too few weigh-ins or logged days, or a weight gap froze the model. */
    NOT_ENOUGH_DATA,
    /** Ate on target and the rate is on target. */
    ON_TRACK,
    /** Ate on target but the rate is off: the maintenance estimate was off and gets corrected. */
    ESTIMATE_WRONG,
    /** Ate off target: execution, not the estimate, explains the rate. */
    EXECUTION,
}

/** Decision #40: the cycle check-in changes targets; the weekly review in between only gives feedback. */
enum class CheckInKind { CYCLE, REVIEW }

/** Expected vs actual weight change over one cycle (PRD §6.7.3). */
data class Forecast(val checkIn: LocalDate, val expectedKg: Double, val actualKg: Double?) {
    /** Hit = within ±0.2 kg over the two weeks. Null while the outcome is unknown. */
    val hit: Boolean? get() = actualKg?.let { abs(it - expectedKg) <= CheckInModel.FORECAST_TOLERANCE_KG }
}

/** One point of the "last check-ins" chart: what the cycle measured and where the estimate went. */
data class SteeringPoint(val checkIn: LocalDate, val observedKcal: Double?, val estimateKcal: Double, val estimateSd: Double)

enum class ReviewTopic { CALORIES, RATE, PROTEIN, FAT, FIBER }

/** One tick-or-warning row of the weekly review. [value] is the average (kcal, g) or %/week for RATE. */
data class ReviewPoint(val topic: ReviewTopic, val ok: Boolean, val value: Double?, val daysInRange: Int, val loggedDays: Int)

data class CompositionNote(val fatMassChangeKg: Double, val leanMassChangeKg: Double, val weeks: Int)

data class CheckInResult(
    val kind: CheckInKind,
    /** The Sunday of the check-in or review. */
    val date: LocalDate,
    val windowStart: LocalDate,
    val windowEnd: LocalDate,
    val loggedDays: Int,
    val windowDays: Int,
    val weighIns: Int,
    /** CYCLE: from the cycle averages. REVIEW: from the 28-day regression (two A and two B weeks). */
    val rate: RateCheck?,
    /** CYCLE: change of the cycle average weight. */
    val weightChangeKg: Double?,
    val avgWeightKg: Double?,
    val prevAvgWeightKg: Double?,
    val weeksToGoal: Double?,
    val goalWeightKg: Double?,
    /** Zone that applied during the window. */
    val zone: CalorieZone?,
    val avgIntakeKcal: Double?,
    val aWeekAvgKcal: Double?,
    val bWeekAvgKcal: Double?,
    val ateOnTarget: Boolean?,
    val nutrients: List<NutrientWeek>,
    val diagnosis: Diagnosis,
    /** CYCLE only. */
    val update: MaintenanceUpdate?,
    val target: TargetChange?,
    /** Goal expressed as kcal/day below (or above) maintenance at [TargetChange.weightKg]; low ≤ high. */
    val goalDeltaLowKcal: Double?,
    val goalDeltaHighKcal: Double?,
    /** Expected and actual change for the cycle that just ended, and the expectation for the next one. */
    val forecast: Forecast?,
    val nextForecastKg: Double?,
    val steering: List<SteeringPoint>,
    /** REVIEW only. */
    val review: List<ReviewPoint>,
    val nextCheckIn: LocalDate,
    val composition: CompositionNote?,
    /** Logged days in the window with entries marked as estimates (decision #43). */
    val estimateDays: Int = 0,
) {
    val onTrack: Boolean get() = diagnosis == Diagnosis.ON_TRACK
}

/**
 * Planned and eaten numbers of one day; [eaten] is null on days without a food log. [estimateSd] is the 1 sd (kcal)
 * of the eaten entries marked as estimates (0 = all exact).
 */
data class DayIntake(val planned: MacroNumbers?, val eaten: MacroNumbers?, val estimateSd: Double = 0.0)

/** PRD §6.7 with decision #40. Pure: everything it needs is passed in. */
object CheckInModel {
    const val FORECAST_TOLERANCE_KG = 0.2
    const val MIN_WEIGH_INS_PER_WEEK = 4
    const val MIN_LOGGED_DAYS_PER_WEEK = 5

    /**
     * All check-ins and reviews of the phase up to [today], newest first. A review appears on the Sunday that ends
     * an A week; a cycle check-in on the Sunday that ends a B week. Each looks at the days before its Sunday.
     */
    fun build(
        run: ModelRun,
        days: Map<LocalDate, DayIntake>,
        goal: GoalRange,
        goalWeightKg: Double?,
        phaseStart: LocalDate,
        today: LocalDate,
        defaults: ModelDefaults = ModelDefaults(),
        composition: (LocalDate) -> CompositionNote? = { null },
    ): List<CheckInResult> {
        val snap = run.days.associateBy { it.date }
        val out = mutableListOf<CheckInResult>()
        val changes = run.targetChanges.associateBy { it.checkIn }
        run.updates.forEachIndexed { i, u ->
            out += cycle(u, changes[u.checkIn], run, snap, days, goal, goalWeightKg, defaults, run.updates.take(i + 1), composition(u.windowEnd))
        }
        var sunday = run.schedule.nextCycleCheckIn(phaseStart.minusDays(1)).minusDays(7)
        while (!sunday.isAfter(today)) {
            if (sunday.isAfter(phaseStart) && run.schedule.isWeeklyReview(sunday)) {
                out += review(sunday, run, snap, days, goal, goalWeightKg, phaseStart, defaults)
            }
            sunday = sunday.plusDays(7)
        }
        return out.sortedByDescending { it.date }
    }

    private fun window(start: LocalDate, end: LocalDate) =
        generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.toList()

    private fun checkInDays(dates: List<LocalDate>, snap: Map<LocalDate, DaySnapshot>, days: Map<LocalDate, DayIntake>) =
        dates.map { d -> CheckInDay(d, days[d]?.planned?.takeIf { it.kcal > 0 }, days[d]?.eaten, snap[d]?.zone, snap[d]?.macroTargets) }

    private fun avgKcal(list: List<CheckInDay>) = list.mapNotNull { it.eaten?.kcal?.toDouble() }.takeIf { it.isNotEmpty() }?.average()

    private fun cycle(
        u: MaintenanceUpdate,
        change: TargetChange?,
        run: ModelRun,
        snap: Map<LocalDate, DaySnapshot>,
        days: Map<LocalDate, DayIntake>,
        goal: GoalRange,
        goalWeightKg: Double?,
        d: ModelDefaults,
        history: List<MaintenanceUpdate>,
        composition: CompositionNote?,
    ): CheckInResult {
        val cDays = checkInDays(window(u.windowStart, u.windowEnd), snap, days)
        val nutrients = CheckInNutrient.entries.map { nutrientWeek(it, cDays) }
        val zone = snap[u.windowEnd]?.zone
        val avg = avgKcal(cDays)
        val ateOnTarget = if (avg == null || zone == null) null else avg in zone.low..zone.high
        val refKg = u.prevAvgWeightKg ?: u.avgWeightKg ?: TrendWeight.trendOn(run.trend, u.windowEnd)
        val rate = if (u.kgPerDay != null && refKg != null) GoalRate.check(u.kgPerDay * 7.0 / refKg * 100.0, goal, d) else null
        val scale = u.windowDays / 7.0
        val enough = u.adapted && u.weighIns >= MIN_WEIGH_INS_PER_WEEK * scale && u.loggedDays >= MIN_LOGGED_DAYS_PER_WEEK * scale
        val diagnosis = diagnose(enough, ateOnTarget, rate)
        val w = change?.weightKg
        val expected = zone?.let { (it.target - u.prior.kcal) * u.windowDays / d.kcalPerKg }
        val next = change?.after?.let { (it.target - u.posterior.kcal) * d.cycleDays / d.kcalPerKg }
        val trendEnd = TrendWeight.trendOn(run.trend, u.windowEnd)
        return CheckInResult(
            kind = CheckInKind.CYCLE, date = u.checkIn, windowStart = u.windowStart, windowEnd = u.windowEnd,
            loggedDays = u.loggedDays, windowDays = u.windowDays, weighIns = u.weighIns,
            rate = rate, weightChangeKg = u.cycleChangeKg(u.windowDays), avgWeightKg = u.avgWeightKg, prevAvgWeightKg = u.prevAvgWeightKg,
            weeksToGoal = weeksTo(goalWeightKg, u.avgWeightKg ?: trendEnd, rate), goalWeightKg = goalWeightKg,
            zone = zone, avgIntakeKcal = avg,
            aWeekAvgKcal = avgKcal(cDays.filter { run.schedule.weekType(it.date) == WeekType.A }),
            bWeekAvgKcal = avgKcal(cDays.filter { run.schedule.weekType(it.date) == WeekType.B }),
            ateOnTarget = ateOnTarget, nutrients = nutrients, diagnosis = diagnosis, update = u, target = change,
            goalDeltaLowKcal = w?.let { CalorieZoneModel.kcalDelta(goal.lowPct, it, d.kcalPerKg) },
            goalDeltaHighKcal = w?.let { CalorieZoneModel.kcalDelta(goal.highPct, it, d.kcalPerKg) },
            forecast = if (expected != null && u.kgPerDay != null) Forecast(u.checkIn, expected, u.cycleChangeKg(u.windowDays)) else null,
            nextForecastKg = next,
            steering = history.takeLast(6).map { SteeringPoint(it.checkIn, it.observedKcal, it.posterior.kcal, it.posterior.sd) },
            review = emptyList(), nextCheckIn = u.checkIn.plusDays(d.cycleDays.toLong()), composition = composition,
            estimateDays = u.estimateDays,
        )
    }

    private fun review(
        sunday: LocalDate,
        run: ModelRun,
        snap: Map<LocalDate, DaySnapshot>,
        days: Map<LocalDate, DayIntake>,
        goal: GoalRange,
        goalWeightKg: Double?,
        phaseStart: LocalDate,
        d: ModelDefaults,
    ): CheckInResult {
        val end = sunday.minusDays(1)
        val start = maxOf(phaseStart, sunday.minusDays(7))
        val cDays = checkInDays(window(start, end), snap, days)
        val nutrients = CheckInNutrient.entries.map { nutrientWeek(it, cDays) }
        val zone = snap[end]?.zone
        val avg = avgKcal(cDays)
        val ateOnTarget = if (avg == null || zone == null) null else avg in zone.low..zone.high
        val weighIns = run.daily.count { !it.date.isBefore(start) && !it.date.isAfter(end) }
        val balance = WeightRegression.balance(run.daily, end, d, from = phaseStart)
        val trendEnd = TrendWeight.trendOn(run.trend, end)
        val rate = if (balance != null && trendEnd != null) GoalRate.check(GoalRate.actualPctPerWeek(balance.slope, trendEnd), goal, d) else null
        val logged = cDays.count { it.eaten != null }
        val enough = weighIns >= MIN_WEIGH_INS_PER_WEEK && logged >= MIN_LOGGED_DAYS_PER_WEEK - 1
        fun point(topic: ReviewTopic, n: CheckInNutrient): ReviewPoint {
            val nw = nutrients.first { it.nutrient == n }
            val ok = nw.loggedDays > 0 && nw.daysInRange * 7 >= nw.loggedDays * 5
            return ReviewPoint(topic, ok, nw.actualAvg, nw.daysInRange, nw.loggedDays)
        }
        val points = listOf(
            ReviewPoint(ReviewTopic.CALORIES, ateOnTarget == true, avg, nutrients.first { it.nutrient == CheckInNutrient.CALORIES }.daysInRange, logged),
            ReviewPoint(ReviewTopic.RATE, rate?.status == RateStatus.ON_TRACK, rate?.actualPctPerWeek, 0, 0),
            point(ReviewTopic.PROTEIN, CheckInNutrient.PROTEIN),
            point(ReviewTopic.FAT, CheckInNutrient.FAT),
            point(ReviewTopic.FIBER, CheckInNutrient.FIBER),
        )
        return CheckInResult(
            kind = CheckInKind.REVIEW, date = sunday, windowStart = start, windowEnd = end,
            loggedDays = logged, windowDays = cDays.size, weighIns = weighIns,
            rate = rate, weightChangeKg = null, avgWeightKg = null, prevAvgWeightKg = null,
            weeksToGoal = weeksTo(goalWeightKg, trendEnd, rate), goalWeightKg = goalWeightKg,
            zone = zone, avgIntakeKcal = avg, aWeekAvgKcal = null, bWeekAvgKcal = null,
            ateOnTarget = ateOnTarget, nutrients = nutrients, diagnosis = diagnose(enough, ateOnTarget, rate),
            update = null, target = null, goalDeltaLowKcal = null, goalDeltaHighKcal = null,
            forecast = null, nextForecastKg = null, steering = emptyList(), review = points,
            nextCheckIn = run.schedule.nextCycleCheckIn(sunday), composition = null,
            estimateDays = cDays.count { it.eaten != null && (days[it.date]?.estimateSd ?: 0.0) > 0 },
        )
    }

    fun diagnose(enough: Boolean, ateOnTarget: Boolean?, rate: RateCheck?): Diagnosis = when {
        !enough || ateOnTarget == null || rate == null -> Diagnosis.NOT_ENOUGH_DATA
        !ateOnTarget -> Diagnosis.EXECUTION
        rate.status == RateStatus.ON_TRACK -> Diagnosis.ON_TRACK
        else -> Diagnosis.ESTIMATE_WRONG
    }

    private fun value(n: CheckInNutrient, m: MacroNumbers): Double = when (n) {
        CheckInNutrient.CALORIES -> m.kcal.toDouble()
        CheckInNutrient.PROTEIN -> m.protein.toDouble()
        CheckInNutrient.FAT -> m.fat.toDouble()
        CheckInNutrient.CARBS -> m.carbs.toDouble()
        CheckInNutrient.FIBER -> m.fiber.toDouble()
    }

    /** Band for one day; carbs use that day's planned protein/fat (PRD §6.5). Max is null for fiber. */
    private fun band(n: CheckInNutrient, d: CheckInDay): Pair<Double, Double?>? = when (n) {
        CheckInNutrient.CALORIES -> d.zone?.let { it.low to it.high }
        CheckInNutrient.PROTEIN -> d.targets?.protein?.let { it.min.toDouble() to it.max?.toDouble() }
        CheckInNutrient.FAT -> d.targets?.fat?.let { it.min.toDouble() to it.max?.toDouble() }
        CheckInNutrient.FIBER -> d.targets?.fiber?.let { it.min.toDouble() to null }
        CheckInNutrient.CARBS -> {
            val basis = d.planned ?: d.eaten
            if (d.zone == null || basis == null) null
            else MacroTargetModel.carbZone(d.zone, basis.protein.toDouble(), basis.fat.toDouble())
                ?.let { it.min.toDouble() to it.max?.toDouble() }
        }
    }

    fun nutrientWeek(n: CheckInNutrient, days: List<CheckInDay>): NutrientWeek {
        val logged = days.filter { it.eaten != null }
        val eaten = logged.map { value(n, it.eaten!!) }
        val planned = days.mapNotNull { it.planned }.filter { it.kcal > 0 }.map { value(n, it) }
        val bands = days.mapNotNull { band(n, it) }
        val inRange = logged.count { d ->
            val b = band(n, d) ?: return@count false
            val v = value(n, d.eaten!!)
            v >= b.first && (b.second == null || v <= b.second!!)
        }
        val highs = bands.mapNotNull { it.second }
        return NutrientWeek(
            nutrient = n,
            dailyEaten = eaten,
            actualAvg = eaten.takeIf { it.isNotEmpty() }?.average(),
            plannedAvg = planned.takeIf { it.isNotEmpty() }?.average(),
            bandLow = bands.takeIf { it.isNotEmpty() }?.map { it.first }?.average(),
            bandHigh = highs.takeIf { it.isNotEmpty() }?.average(),
            daysInRange = inRange,
            loggedDays = logged.size,
        )
    }

    private fun weeksTo(goalKg: Double?, trendKg: Double?, rate: RateCheck?): Double? {
        if (goalKg == null || trendKg == null || rate == null) return null
        val kgPerWeek = rate.actualPctPerWeek / 100.0 * trendKg
        val needed = goalKg - trendKg
        if (kgPerWeek == 0.0 || needed == 0.0 || (needed > 0) != (kgPerWeek > 0)) return null
        return needed / kgPerWeek
    }

    /**
     * Composition note over ≥ 4 weeks: change of fat mass (weight × body fat %) and lean mass between the
     * trend at the start and the end. Low confidence by design; never used in calculations.
     */
    fun composition(
        fatPct: List<TrendPoint>,
        leanKg: List<TrendPoint>,
        weight: List<TrendPoint>,
        from: LocalDate,
        to: LocalDate,
    ): CompositionNote? {
        val weeks = ((to.toEpochDay() - from.toEpochDay()) / 7).toInt()
        if (weeks < 4) return null
        val w0 = TrendWeight.trendOn(weight, from) ?: return null
        val w1 = TrendWeight.trendOn(weight, to) ?: return null
        val f0 = TrendWeight.trendOn(fatPct, from) ?: return null
        val f1 = TrendWeight.trendOn(fatPct, to) ?: return null
        val fatChange = w1 * f1 / 100 - w0 * f0 / 100
        val l0 = TrendWeight.trendOn(leanKg, from)
        val l1 = TrendWeight.trendOn(leanKg, to)
        val leanChange = if (l0 != null && l1 != null) l1 - l0 else (w1 - w0) - fatChange
        return CompositionNote(fatChange, leanChange, weeks)
    }
}
