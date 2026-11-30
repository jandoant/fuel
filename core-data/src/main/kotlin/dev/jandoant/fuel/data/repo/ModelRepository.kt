package dev.jandoant.fuel.data.repo

import dev.jandoant.fuel.core.domain.Estimates
import dev.jandoant.fuel.core.domain.GarminDay
import dev.jandoant.fuel.core.domain.Measurement
import dev.jandoant.fuel.core.domain.MeasurementType
import dev.jandoant.fuel.core.domain.Phase
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.model.BalanceFromWeight
import dev.jandoant.fuel.core.model.BandPoint
import dev.jandoant.fuel.core.model.CalorieZone
import dev.jandoant.fuel.core.model.CheckInModel
import dev.jandoant.fuel.core.model.CheckInResult
import dev.jandoant.fuel.core.model.CompositionTrend
import dev.jandoant.fuel.core.model.DailyWeight
import dev.jandoant.fuel.core.model.DayIntake
import dev.jandoant.fuel.core.model.DaySnapshot
import dev.jandoant.fuel.core.model.GarminCalibration
import dev.jandoant.fuel.core.model.GarminCalibrationModel
import dev.jandoant.fuel.core.model.MacroNumbers
import dev.jandoant.fuel.core.model.MacroTargets
import dev.jandoant.fuel.core.model.MicroReferences
import dev.jandoant.fuel.core.model.MaintenanceEstimate
import dev.jandoant.fuel.core.model.ModelRun
import dev.jandoant.fuel.core.model.ModelSettings
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.TargetsEngine
import dev.jandoant.fuel.core.model.TrendPoint
import dev.jandoant.fuel.core.model.TrendWeight
import dev.jandoant.fuel.core.model.WeightReading
import dev.jandoant.fuel.data.db.FuelDatabase
import dev.jandoant.fuel.data.db.ModelSnapshotEntity
import dev.jandoant.fuel.data.db.PhaseEntity
import dev.jandoant.fuel.data.settings.SettingsRepository
import dev.jandoant.fuel.data.settings.UserSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Planned and eaten totals of one day. [eaten] is null on days without a food log (never 0 kcal). */
data class DayTotals(
    val date: LocalDate,
    val planned: MacroNumbers,
    val eaten: MacroNumbers?,
    val eatenNutrients: Nutrients,
    val plannedNutrients: Nutrients,
    val itemCount: Int,
    val itemsWithFullData: Int,
    /** Entries of the day marked as estimates (decision #43); > 0 → totals read "about". */
    val estimateEntries: Int = 0,
    /** 1 sd (kcal) of the eaten total that comes from estimates. */
    val eatenEstimateSd: Double = 0.0,
)

/** A maintenance estimate measured by check-ins between [from] and [to]. */
data class MeasuredMaintenance(val estimate: MaintenanceEstimate, val from: LocalDate, val to: LocalDate)

/** Everything the model knows right now; the screens derive their state from this. */
data class ModelState(
    val today: LocalDate,
    val settings: UserSettings,
    val phase: Phase,
    val phases: List<Phase>,
    val run: ModelRun,
    val measurements: List<Measurement>,
    /** All daily weigh-ins (all phases, incl. imported history). */
    val dailyWeights: List<DailyWeight>,
    /** Trend over all history (for Body "All time"); the model itself uses only the phase. */
    val trendAll: List<TrendPoint>,
    val bodyFat: List<BandPoint>,
    val leanMass: List<BandPoint>,
    val days: Map<LocalDate, DayTotals>,
    val snapshots: List<ModelSnapshotEntity>,
    /** Cycle check-ins and in-between reviews, newest first (decision #40). */
    val checkIns: List<CheckInResult>,
    val garmin: GarminCalibration?,
    val garminDays: List<GarminDay>,
) {
    val snapshotToday: DaySnapshot get() = run.today
    val zoneToday: CalorieZone? get() = run.today.zone
    val targetsToday: MacroTargets? get() = run.today.macroTargets
    val trendToday: Double? get() = run.today.trendKg
    val balance: BalanceFromWeight? get() = run.balance
    /** The next Sunday on which the targets can change. */
    val nextCheckIn: LocalDate get() = run.nextCheckIn

    /** Future days use the current zone (PRD §6.4); past days their own snapshot. */
    fun zoneFor(date: LocalDate): CalorieZone? =
        if (!date.isBefore(today)) zoneToday
        else run.days.firstOrNull { it.date == date }?.zone ?: snapshots.firstOrNull { it.date == date.toEpochDay() }?.let { s ->
            if (s.zoneLow != null && s.zoneHigh != null && s.target != null) CalorieZone(s.zoneLow, s.zoneHigh, s.target) else null
        }

    fun targetsFor(date: LocalDate): MacroTargets? =
        if (!date.isBefore(today)) targetsToday else run.days.firstOrNull { it.date == date }?.macroTargets ?: targetsToday

    /**
     * Maintenance measured from own data, for the starting-calories questionnaire (decision #41). Before "Start
     * fresh" it is the current phase (it is about to end); otherwise the previous phase, because the current
     * phase's own result already builds on its starting value. Null when no check-in has adapted maintenance.
     */
    fun measuredMaintenance(forFreshStart: Boolean): MeasuredMaintenance? {
        if (forFreshStart) {
            val last = run.updates.lastOrNull { it.adapted } ?: return null
            return MeasuredMaintenance(run.today.maintenance, phase.startDate, last.windowEnd)
        }
        val prev = phases.filter { !it.scaleHistoryOnly && it.startDate.isBefore(phase.startDate) }.maxByOrNull { it.startDate } ?: return null
        val startSd = settings.modelDefaults().startingMaintenanceSd
        val snap = snapshots.filter { it.phaseId == prev.id && it.maintenanceSd < startSd - 1 }.maxByOrNull { it.date } ?: return null
        return MeasuredMaintenance(MaintenanceEstimate(snap.maintenance, snap.maintenanceSd * snap.maintenanceSd), prev.startDate, LocalDate.ofEpochDay(snap.date))
    }

    /** Logged intake (kcal) per logged day before today — the model input. */
    val intakeByDay: Map<LocalDate, Double>
        get() = days.values.filter { it.eaten != null && it.date.isBefore(today) }.associate { it.date to it.eaten!!.kcal.toDouble() }
}

/**
 * Runs the pure TargetsEngine whenever weigh-ins, food logs, settings or phases change (off the main thread),
 * persists daily snapshots, and builds the check-ins. Targets only change at a cycle check-in (decision #40).
 */
class ModelRepository(
    private val db: FuelDatabase,
    private val settings: SettingsRepository,
    private val foods: FoodRepository,
    private val scope: CoroutineScope,
    private val clock: () -> LocalDate = { LocalDate.now() },
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val todayFlow = MutableDay(clock)

    val dayTotals: Flow<Map<LocalDate, DayTotals>> = combine(
        db.planDao().observeAllEntries(), db.planDao().observeAllIngredients(), foods.catalog,
    ) { e, i, cat -> totalsByDay(PlanRepository.assemble(e, i, cat)) }

    val phases: Flow<List<Phase>> = db.modelDao().observePhases().map { list -> list.map { it.toDomain() } }

    private val inputs = combine(
        db.bodyDao().observeAll(), dayTotals, settings.settings, phases, todayFlow.flow,
    ) { m, d, s, p, t -> Inputs(m.map { it.toDomain() }, d, s, p, t) }

    private val garminFlow = db.bodyDao().observeGarmin()

    val state: StateFlow<ModelState?> = combine(inputs, garminFlow, db.modelDao().observeSnapshots()) { inp, g, snaps ->
        compute(inp, g.map { GarminDay(LocalDate.ofEpochDay(it.date), it.totalKcal, it.activeKcal, it.origin) }, snaps)
    }.conflate().flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch { ensurePhase() }
        // Persist outputs whenever the model changes.
        scope.launch(Dispatchers.Default) {
            state.collect { s -> if (s != null) persist(s) }
        }
    }

    /** Call when the date may have changed (app resume, daily worker). */
    fun refreshDay() = todayFlow.refresh()

    private data class Inputs(
        val measurements: List<Measurement>,
        val days: Map<LocalDate, DayTotals>,
        val settings: UserSettings,
        val phases: List<Phase>,
        val today: LocalDate,
    )

    suspend fun ensurePhase(defaultMaintenance: Double = 2500.0) {
        val dao = db.modelDao()
        if (dao.phases().none { !it.scaleHistoryOnly }) {
            dao.insertPhase(PhaseEntity(name = "Phase 1", startDate = clock().toEpochDay(), startingMaintenance = defaultMaintenance))
        }
    }

    // --- Phases (PRD §7.12) ---

    suspend fun setPhaseStart(phaseId: Long, start: LocalDate) {
        val dao = db.modelDao()
        val p = dao.phases().firstOrNull { it.id == phaseId } ?: return
        dao.updatePhase(p.copy(startDate = minOf(start, clock()).toEpochDay()))
    }

    suspend fun setStartingMaintenance(phaseId: Long, kcal: Double) {
        val dao = db.modelDao()
        val p = dao.phases().firstOrNull { it.id == phaseId } ?: return
        dao.updatePhase(p.copy(startingMaintenance = kcal.coerceIn(1000.0, 6000.0)))
    }

    /** "Start fresh from today": closes the current phase and opens a new one. Nothing is deleted. */
    suspend fun startFresh(startingMaintenance: Double) = db.tx {
        val dao = db.modelDao()
        val today = clock()
        val all = dao.phases().filter { !it.scaleHistoryOnly }
        all.filter { it.endDate == null }.forEach { dao.updatePhase(it.copy(endDate = today.minusDays(1).toEpochDay())) }
        dao.insertPhase(PhaseEntity(name = "Phase ${all.size + 1}", startDate = today.toEpochDay(), startingMaintenance = startingMaintenance))
    }

    private fun compute(inp: Inputs, garmin: List<GarminDay>, snaps: List<ModelSnapshotEntity>): ModelState? {
        val phases = inp.phases.filter { !it.scaleHistoryOnly }
        val phase = phases.lastOrNull { it.endDate == null } ?: phases.lastOrNull() ?: return null
        val today = inp.today
        val s = inp.settings
        val defaults = s.modelDefaults()
        val tz = zone()

        val weights = inp.measurements.filter { it.type == MeasurementType.WEIGHT }
        val readings = weights.map { WeightReading(it.time.atZone(tz).toLocalDateTime(), it.value) }
        val daily = TrendWeight.dailyWeights(readings)
        val trendAll = TrendWeight.smooth(daily, defaults.trendAlphaPerDay)
        val intake = inp.days.values.filter { it.eaten != null && it.date.isBefore(today) }.associate { it.date to it.eaten!!.kcal.toDouble() }
        val start = minOf(phase.startDate, today)
        val intakeSd = inp.days.values.filter { it.eatenEstimateSd > 0 && intake.containsKey(it.date) }.associate { it.date to it.eatenEstimateSd }
        val run = TargetsEngine.run(readings, intake, ModelSettings(start, phase.startingMaintenanceKcal, s.goal, defaults, s.schedule(start)), today, intakeSd)

        fun bandSeries(type: MeasurementType) = CompositionTrend.smooth(
            TrendWeight.dailyWeights(inp.measurements.filter { it.type == type }.map { WeightReading(it.time.atZone(tz).toLocalDateTime(), it.value) }),
            defaults.trendAlphaPerDay,
        )
        val fat = bandSeries(MeasurementType.BODY_FAT)
        val lean = bandSeries(MeasurementType.LEAN_MASS)

        val checkIns = CheckInModel.build(
            run, inp.days.mapValues { (_, t) -> DayIntake(t.planned, t.eaten, t.eatenEstimateSd) }, s.goal, s.goalWeightKg, start, today, defaults,
        ) { end ->
            CheckInModel.composition(
                fat.map { TrendPoint(it.date, it.value, it.trend) }, lean.map { TrendPoint(it.date, it.value, it.trend) },
                run.trend, end.minusDays(27), end,
            )
        }

        val garminCal = if (s.garminCalibration) {
            val ends = (0 until 26).map { today.minusDays(1 + 7L * it) }.reversed()
            GarminCalibrationModel.calibrate(
                GarminCalibrationModel.weeks(intake, daily, garmin.associate { it.date to (it.totalKcal to it.activeKcal) }, ends, defaults),
            )
        } else null

        return ModelState(
            today = today, settings = s, phase = phase, phases = inp.phases, run = run, measurements = inp.measurements,
            dailyWeights = daily, trendAll = trendAll, bodyFat = fat, leanMass = lean, days = inp.days, snapshots = snaps,
            checkIns = checkIns, garmin = garminCal, garminDays = garmin,
        )
    }

    private suspend fun persist(s: ModelState) {
        val dao = db.modelDao()
        val existing = s.snapshots.associateBy { it.date }
        val changed = s.run.days.map { d ->
            ModelSnapshotEntity(
                date = d.date.toEpochDay(), phaseId = s.phase.id, trendKg = d.trendKg, maintenance = d.maintenance.kcal,
                maintenanceSd = d.maintenance.sd, zoneLow = d.zone?.low, zoneHigh = d.zone?.high, target = d.zone?.target,
                proteinMin = d.macroTargets?.protein?.min, proteinMax = d.macroTargets?.protein?.max,
                fatMin = d.macroTargets?.fat?.min, fatMax = d.macroTargets?.fat?.max, fiberMin = d.macroTargets?.fiber?.min,
                targetHeld = d.targetHeld,
            )
        }.filter { new -> existing[new.date] != new }
        if (changed.isNotEmpty()) dao.upsertSnapshots(changed)
    }

    companion object {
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
    }
}

fun PhaseEntity.toDomain() = Phase(id, name, LocalDate.ofEpochDay(startDate), endDate?.let { LocalDate.ofEpochDay(it) }, startingMaintenance, scaleHistoryOnly)

fun dev.jandoant.fuel.data.db.MeasurementEntity.toDomain() =
    Measurement(Instant.ofEpochMilli(time), MeasurementType.valueOf(type), value, origin)

/** A "today" that can be re-read (date changes at midnight / on resume). */
private class MutableDay(private val clock: () -> LocalDate) {
    private val state = kotlinx.coroutines.flow.MutableStateFlow(clock())
    val flow: Flow<LocalDate> = state
    fun refresh() { state.value = clock() }
}
