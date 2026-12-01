package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.model.Aggregation
import dev.jandoant.fuel.core.model.BalanceFromWeight
import dev.jandoant.fuel.core.model.Bucket
import dev.jandoant.fuel.core.model.CheckInResult
import dev.jandoant.fuel.core.model.DaySummaries
import dev.jandoant.fuel.core.model.GoalRange
import dev.jandoant.fuel.core.model.MaintenanceUpdate
import dev.jandoant.fuel.core.model.MacroTargetModel
import dev.jandoant.fuel.core.model.MicroReferences
import dev.jandoant.fuel.core.model.MicroScope
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.RateCheck
import dev.jandoant.fuel.core.model.WeightRegression
import dev.jandoant.fuel.core.time.isAfter
import dev.jandoant.fuel.core.time.isBefore
import dev.jandoant.fuel.core.time.minusDays
import dev.jandoant.fuel.core.time.plusDays
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

@Serializable data class PointDto(val date: String, val value: Double)
@Serializable data class TrendPointDto(val date: String, val weight: Double, val trend: Double)
@Serializable data class BandPointDto(val date: String, val value: Double, val trend: Double, val band: Double)
@Serializable data class BucketDto(val start: String, val value: Double?, val days: Int)
@Serializable data class RateDto(val pctPerWeek: Double, val status: String, val fastLossWarning: Boolean)
@Serializable data class BalanceDto(val kcalPerDay: Double, val low: Double, val high: Double, val label: String, val kgPerWeek: Double, val weighIns: Int)
@Serializable data class MaintenancePointDto(val date: String, val kcal: Double, val sd: Double, val target: Int?, val low: Int?, val high: Int?)
@Serializable data class GoalPresetDto(val low: Double, val high: Double, val label: String)
@Serializable data class PhaseDto(val id: String, val name: String, val start: String, val end: String?, val startingMaintenance: Double, val scaleHistoryOnly: Boolean)
@Serializable data class GarminDto(val weeks: Int, val factor: Double, val factorLow: Double, val factorHigh: Double, val intercept: Double, val totalRatio: Double)

@Serializable
data class EnergyDto(
    val today: String,
    val maintenance: Double, val maintenanceSd: Double, val startingMaintenance: Double,
    val series: List<MaintenancePointDto>,
    val zone: ZoneDto?, val targets: TargetsDto?, val indicativeCarbs: RangeDto?,
    val goalLow: Double, val goalHigh: Double, val goalKgLow: Double?, val goalKgHigh: Double?, val presets: List<GoalPresetDto>,
    val trendKg: Double?, val referenceKg: Double?, val rate: RateDto?, val balance: BalanceDto?,
    val nextCheckIn: String, val weekType: String, val targetHeld: Boolean,
    val phase: PhaseDto, val virtualPhase: Boolean, val garminEnabled: Boolean, val garmin: GarminDto?, val garminDays: Int,
    val lastCheckIn: String?, val hasWeighIns: Boolean,
)

@Serializable
data class BodyDto(
    val from: String, val to: String, val trendKg: Double?, val points: List<TrendPointDto>, val changeKg: Double?,
    val balance: BalanceDto?, val fat: List<BandPointDto>, val lean: List<BandPointDto>,
    val fatNow: Double?, val leanNow: Double?, val fatChange: Double?, val leanChange: Double?,
    val recent: List<MeasurementDto>, val firstDate: String?,
)

@Serializable data class MeasurementDto(val time: Long, val date: String, val type: String, val value: Double, val origin: String)

@Serializable
data class TrendsDto(
    val from: String, val to: String, val bucket: String,
    val intake: List<BucketDto>, val targets: List<BucketDto>, val weight: List<TrendPointDto>,
    val avgIntake: Double?, val avgTarget: Double?, val weightChange: Double?,
    val fiber: List<BucketDto>, val fiberMin: Int, val fiberAvg: Double?, val fiberHits: Int, val fiberWithData: Int,
    val micros: MicrosDto?, val loggedDays: Int,
)

@Serializable
data class CalendarDayDto(
    val date: String, val planned: NumbersDto?, val eaten: NumbersDto?, val zone: ZoneDto?,
    /** fits | off | planned | none */
    val state: String, val tone: String, val estimate: Boolean,
)

@Serializable data class NutrientWeekDto(val nutrient: String, val daily: List<Double>, val actualAvg: Double?, val plannedAvg: Double?, val bandLow: Double?, val bandHigh: Double?, val daysInRange: Int, val loggedDays: Int)
@Serializable data class ReviewPointDto(val topic: String, val ok: Boolean, val value: Double?, val daysInRange: Int, val loggedDays: Int)
@Serializable data class SteeringDto(val checkIn: String, val observed: Double?, val estimate: Double, val sd: Double)

@Serializable
data class UpdateDto(
    val outcome: String, val adapted: Boolean, val priorKcal: Double, val priorSd: Double, val posteriorKcal: Double, val posteriorSd: Double,
    val observedKcal: Double?, val observedSd: Double?, val gain: Double?, val avgIntakeKcal: Double?, val balanceKcal: Double?,
    val kgPerDay: Double?, val evidence: String?, val longestGap: Int, val estimateSdKcal: Double,
)

@Serializable
data class TargetChangeDto(val before: ZoneDto?, val after: ZoneDto?, val weightKg: Double?, val macrosAfter: TargetsDto?, val capped: Boolean)

@Serializable
data class CheckInDto(
    val kind: String, val date: String, val windowStart: String, val windowEnd: String, val loggedDays: Int, val windowDays: Int,
    val weighIns: Int, val rate: RateDto?, val weightChangeKg: Double?, val avgWeightKg: Double?, val prevAvgWeightKg: Double?,
    val weeksToGoal: Double?, val goalWeightKg: Double?, val zone: ZoneDto?, val avgIntakeKcal: Double?, val aWeekAvgKcal: Double?,
    val bWeekAvgKcal: Double?, val ateOnTarget: Boolean?, val nutrients: List<NutrientWeekDto>, val diagnosis: String,
    val update: UpdateDto?, val target: TargetChangeDto?, val goalDeltaLow: Double?, val goalDeltaHigh: Double?,
    val forecastExpected: Double?, val forecastActual: Double?, val forecastHit: Boolean?, val nextForecastKg: Double?,
    val steering: List<SteeringDto>, val review: List<ReviewPointDto>, val nextCheckIn: String,
    val fatMassChange: Double?, val leanMassChange: Double?, val compositionWeeks: Int?, val estimateDays: Int,
    val goalLow: Double, val goalHigh: Double, val windowWeekType: String = "A", val cycleFirstWeekType: String = "A",
)

@Serializable data class CheckInsDto(val items: List<CheckInDto>, val nextCheckIn: String, val today: String, val weekType: String, val forecastHits: Int, val forecastTotal: Int)

object InsightViews {

    fun rate(r: RateCheck?) = r?.let { RateDto(it.actualPctPerWeek, it.status.name, it.fastLossWarning) }

    fun balance(b: BalanceFromWeight?) = b?.let {
        BalanceDto(it.kcalPerDay, it.likelyLowKcal, it.likelyHighKcal, it.label.name, it.slope.kgPerDay * 7, it.slope.weighIns)
    }

    fun phase(p: dev.jandoant.fuel.core.domain.Phase) = PhaseDto(p.id, p.name, p.startDate.toString(), p.endDate?.toString(), p.startingMaintenanceKcal, p.scaleHistoryOnly)

    fun presetLabel(g: GoalRange): String = when {
        g.isMaintain -> "Maintain"
        g.highPct <= 0 -> "Lose ${pct(-g.highPct)}–${pct(-g.lowPct)} %"
        else -> "Gain ${pct(g.lowPct)}–${pct(g.highPct)} %"
    }

    private fun pct(v: Double): String = dev.jandoant.fuel.core.model.Amounts.formatNumber(v)

    fun energy(m: ModelState): EnergyDto {
        val today = m.run.today
        val d = m.settings.modelDefaults()
        val from = m.today.minusDays(55)
        val series = m.run.days.filter { !it.date.isBefore(from) }.map {
            val z = it.zone?.display()
            MaintenancePointDto(it.date.toString(), it.maintenance.kcal, it.maintenance.sd, z?.target, z?.low, z?.high)
        }
        val trend = today.trendKg
        val g = m.settings.goal
        return EnergyDto(
            today = m.today.toString(),
            maintenance = today.maintenance.kcal, maintenanceSd = today.maintenance.sd, startingMaintenance = m.phase.startingMaintenanceKcal,
            series = series, zone = Views.zone(today.zone), targets = Views.targets(today.macroTargets),
            indicativeCarbs = if (today.zone != null && today.macroTargets != null) Views.range(MacroTargetModel.indicativeCarbRange(today.zone!!.target, today.macroTargets!!)) else null,
            goalLow = g.lowPct, goalHigh = g.highPct,
            goalKgLow = trend?.let { it * g.lowPct / 100 }, goalKgHigh = trend?.let { it * g.highPct / 100 },
            presets = GoalRange.PRESETS.map { GoalPresetDto(it.lowPct, it.highPct, presetLabel(it)) },
            trendKg = trend, referenceKg = today.referenceKg, rate = rate(m.run.rate), balance = balance(m.run.balance),
            nextCheckIn = m.run.nextCheckIn.toString(), weekType = m.run.schedule.weekType(m.today).name, targetHeld = today.targetHeld,
            phase = phase(m.phase), virtualPhase = m.virtualPhase, garminEnabled = m.settings.garminCalibration,
            garmin = m.garmin?.let { GarminDto(it.weeks, it.factor, it.factorLow, it.factorHigh, it.intercept, it.totalRatio) },
            garminDays = m.garminDays.size, lastCheckIn = m.run.updates.lastOrNull()?.checkIn?.toString(),
            hasWeighIns = m.dailyWeights.isNotEmpty(),
        ).also { require(d.cycleDays > 0) }
    }

    /** Range index 0 = 4 weeks, 1 = 6 months, 2 = all time (phone: body.rangeStart). */
    fun rangeStart(index: Int, today: LocalDate, first: LocalDate?): LocalDate = when (index) {
        0 -> today.minusDays(27)
        1 -> today.minusDays(181)
        else -> minOf(first ?: today.minusDays(27), today.minusDays(27))
    }

    fun body(m: ModelState, range: Int): BodyDto {
        val first = m.dailyWeights.firstOrNull()?.date
        val from = rangeStart(range, m.today, first)
        val points = m.trendAll.filter { !it.date.isBefore(from) && !it.date.isAfter(m.today) }
        val fat = m.bodyFat.filter { !it.date.isBefore(from) }
        val lean = m.leanMass.filter { !it.date.isBefore(from) }
        // Always the 28-day regression (PRD §6.2), over all weigh-ins, not only the phase.
        val balance = WeightRegression.balance(m.dailyWeights, m.today, m.settings.modelDefaults())
        return BodyDto(
            from = from.toString(), to = m.today.toString(), trendKg = m.trendAll.lastOrNull()?.trendKg,
            points = points.map { TrendPointDto(it.date.toString(), it.weightKg, it.trendKg) },
            changeKg = if (points.size >= 2) points.last().trendKg - points.first().trendKg else null,
            balance = balance(balance),
            fat = fat.map { BandPointDto(it.date.toString(), it.value, it.trend, it.band) },
            lean = lean.map { BandPointDto(it.date.toString(), it.value, it.trend, it.band) },
            fatNow = m.bodyFat.lastOrNull()?.trend, leanNow = m.leanMass.lastOrNull()?.trend,
            fatChange = if (fat.size >= 2) fat.last().trend - fat.first().trend else null,
            leanChange = if (lean.size >= 2) lean.last().trend - lean.first().trend else null,
            recent = m.measurements.takeLast(40).reversed().map {
                MeasurementDto(it.time.toEpochMilliseconds(), Models.localDateTime(it).date.toString(), it.type.name, it.value, it.origin)
            },
            firstDate = first?.toString(),
        )
    }

    fun trends(m: ModelState, range: Int): TrendsDto {
        val firstLog = m.days.values.filter { it.eaten != null }.minOfOrNull { it.date }
        val first = listOfNotNull(firstLog, m.dailyWeights.firstOrNull()?.date).minOrNull()
        val from = rangeStart(range, m.today, first)
        val bucket = Aggregation.bucketFor(Aggregation.daysBetween(from, m.today))
        val intake = m.intakeByDay
        val bars = Aggregation.average(intake, from, m.today, bucket)
        val targetByDay = m.run.days.mapNotNull { d -> d.zone?.let { d.date to it.display().target.toDouble() } }.toMap()
            .filterKeys { !it.isBefore(from) && !it.isAfter(m.today) }
        val targetSteps = Aggregation.average(targetByDay, from, m.today, bucket)
        val trend = m.trendAll.filter { !it.date.isBefore(from) }
        val inRange = intake.filterKeys { !it.isBefore(from) }.values
        val fiber = m.days.values.filter { it.eaten != null && it.date.isBefore(m.today) && !it.date.isBefore(from) }.associate { it.date to it.eaten!!.fiber.toDouble() }
        val fiberBars = Aggregation.average(fiber, from, m.today, bucket)
        val min = m.settings.fiberMinG
        val logged = m.days.values.filter { it.eaten != null && !it.date.isBefore(from) && it.date.isBefore(m.today) }
        val avg = if (logged.isEmpty()) Nutrients.ZERO else Nutrients.sum(logged.map { it.eatenNutrients }) * (1.0 / logged.size)
        val target = logged.mapNotNull { m.zoneFor(it.date)?.target }.average().takeIf { !it.isNaN() } ?: MicroReferences.REFERENCE_ENERGY_KCAL
        fun b(list: List<dev.jandoant.fuel.core.model.BucketValue>) = list.map { BucketDto(it.start.toString(), it.value, it.days) }
        return TrendsDto(
            from = from.toString(), to = m.today.toString(), bucket = bucket.name,
            intake = b(bars), targets = b(targetSteps), weight = trend.map { TrendPointDto(it.date.toString(), it.weightKg, it.trendKg) },
            avgIntake = inRange.takeIf { it.isNotEmpty() }?.average(), avgTarget = targetByDay.values.takeIf { it.isNotEmpty() }?.average(),
            weightChange = if (trend.size >= 2) trend.last().trendKg - trend.first().trendKg else null,
            fiber = b(fiberBars), fiberMin = min, fiberAvg = fiber.values.takeIf { it.isNotEmpty() }?.average(),
            fiberHits = fiberBars.count { (it.value ?: -1.0) >= min }, fiberWithData = fiberBars.count { it.value != null },
            micros = if (logged.isEmpty()) null else Views.micros(MicroReferences.report(avg, target, MicroScope.AVERAGE, 0, logged.sumOf { it.itemCount }), MicroScope.AVERAGE),
            loggedDays = logged.size,
        )
    }

    fun calendar(m: ModelState, from: LocalDate, to: LocalDate): List<CalendarDayDto> {
        val out = mutableListOf<CalendarDayDto>()
        var d = from
        while (!d.isAfter(to)) {
            val t = m.days[d]
            val zone = m.zoneFor(d)
            val targets = m.targetsFor(d)
            if (t == null || t.planned.kcal == 0 && t.eaten == null) {
                out += CalendarDayDto(d.toString(), null, null, Views.zone(zone), "none", "none", false)
            } else {
                val s = DaySummaries.summarize(t.eaten ?: dev.jandoant.fuel.core.model.MacroNumbers.ZERO, t.planned, zone, targets)
                val st = Views.status(s.calories.status)
                // Past days are judged on what was eaten, today and later on the plan.
                val pastValue = t.eaten?.kcal
                val state = when {
                    d.isBefore(m.today) && pastValue == null -> "planned"
                    d.isBefore(m.today) -> {
                        val z = zone?.display()
                        if (z == null) "planned" else if (pastValue!! in z.low..z.high) "fits" else "off"
                    }
                    st.kind == "fits" -> "fits"
                    st.kind == "none" -> "planned"
                    else -> "off"
                }
                out += CalendarDayDto(d.toString(), Views.numbers(t.planned), t.eaten?.let(Views::numbers), Views.zone(zone), state, st.tone, t.estimateEntries > 0)
            }
            d = d.plusDays(1)
        }
        return out
    }

    private fun update(u: MaintenanceUpdate) = UpdateDto(
        u.outcome.name, u.adapted, u.prior.kcal, u.prior.sd, u.posterior.kcal, u.posterior.sd, u.observedKcal, u.observedSd, u.gain,
        u.avgIntakeKcal, u.balanceKcal, u.kgPerDay, u.evidence?.name, u.longestWeightGapDays, u.estimateSdKcal,
    )

    fun checkIn(c: CheckInResult, goal: GoalRange, schedule: dev.jandoant.fuel.core.model.CycleSchedule? = null) = CheckInDto(
        kind = c.kind.name, date = c.date.toString(), windowStart = c.windowStart.toString(), windowEnd = c.windowEnd.toString(),
        loggedDays = c.loggedDays, windowDays = c.windowDays, weighIns = c.weighIns, rate = rate(c.rate),
        weightChangeKg = c.weightChangeKg, avgWeightKg = c.avgWeightKg, prevAvgWeightKg = c.prevAvgWeightKg,
        weeksToGoal = c.weeksToGoal, goalWeightKg = c.goalWeightKg, zone = Views.zone(c.zone), avgIntakeKcal = c.avgIntakeKcal,
        aWeekAvgKcal = c.aWeekAvgKcal, bWeekAvgKcal = c.bWeekAvgKcal, ateOnTarget = c.ateOnTarget,
        nutrients = c.nutrients.map { NutrientWeekDto(it.nutrient.name, it.dailyEaten, it.actualAvg, it.plannedAvg, it.bandLow, it.bandHigh, it.daysInRange, it.loggedDays) },
        diagnosis = c.diagnosis.name, update = c.update?.let(::update),
        target = c.target?.let { TargetChangeDto(Views.zone(it.before), Views.zone(it.after), it.weightKg, Views.targets(it.macrosAfter), it.capped) },
        goalDeltaLow = c.goalDeltaLowKcal, goalDeltaHigh = c.goalDeltaHighKcal,
        forecastExpected = c.forecast?.expectedKg, forecastActual = c.forecast?.actualKg, forecastHit = c.forecast?.hit,
        nextForecastKg = c.nextForecastKg,
        steering = c.steering.map { SteeringDto(it.checkIn.toString(), it.observedKcal, it.estimateKcal, it.estimateSd) },
        review = c.review.map { ReviewPointDto(it.topic.name, it.ok, it.value, it.daysInRange, it.loggedDays) },
        nextCheckIn = c.nextCheckIn.toString(), fatMassChange = c.composition?.fatMassChangeKg,
        leanMassChange = c.composition?.leanMassChangeKg, compositionWeeks = c.composition?.weeks, estimateDays = c.estimateDays,
        goalLow = goal.lowPct, goalHigh = goal.highPct,
        windowWeekType = schedule?.weekType(c.windowEnd)?.name ?: "A",
        cycleFirstWeekType = schedule?.weekType(c.nextCheckIn.plusDays(-14))?.name ?: "A",
    )

    fun checkIns(m: ModelState): CheckInsDto {
        val items = m.checkIns.map { checkIn(it, m.settings.goal, m.run.schedule) }
        val hits = m.checkIns.mapNotNull { it.forecast?.hit }
        return CheckInsDto(items, m.run.nextCheckIn.toString(), m.today.toString(), m.run.schedule.weekType(m.today).name, hits.count { it }, hits.size)
    }

}
