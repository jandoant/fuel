package dev.jandoant.fuel.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jandoant.fuel.core.model.ActivityLevel
import dev.jandoant.fuel.core.model.CycleSchedule
import dev.jandoant.fuel.core.model.GoalRange
import dev.jandoant.fuel.core.model.MacroSettings
import dev.jandoant.fuel.core.model.ModelDefaults
import dev.jandoant.fuel.core.model.Sex
import dev.jandoant.fuel.core.model.WeekType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Everything the user can configure (PRD §5.1 Settings). Starting maintenance lives on the phase. */
@Serializable
data class UserSettings(
    val goalLowPct: Double = -0.2,
    val goalHighPct: Double = -0.5,
    val goalWeightKg: Double? = null,
    val referenceWindowDays: Int = 14,
    val proteinMinGPerKg: Double = 1.8,
    val proteinMaxGPerKg: Double = 2.0,
    val fatMinGPerKg: Double = 0.5,
    val fatMaxGPerKg: Double = 0.8,
    val fiberMinG: Int = 30,
    /** Largest change of the daily target at one cycle check-in (decision #40). */
    val maxChangePerCheckInKcal: Double = 200.0,
    /** Epoch day of a Monday that starts an A week; null = the week the phase started is an A week. */
    val aWeekMonday: Long? = null,
    val calorieFloorKcal: Double = 1800.0,
    val garminCalibration: Boolean = false,
    val offCountry: String = "de",
    val backupFolderUri: String? = null,
    val backupKeep: Int = 14,
    val lastBackupAt: Long? = null,
    val lastSyncAt: Long? = null,
    val lastSyncError: String? = null,
    /** Starting-calories questionnaire answers (decision #41), kept to prefill it next time. */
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
        aWeekMonday?.let { CycleSchedule.withWeek(LocalDate.ofEpochDay(it), WeekType.A) } ?: CycleSchedule.withWeek(phaseStart, WeekType.A)

    /** Sets the type of the week that contains [date]. */
    fun withWeekType(date: LocalDate, type: WeekType): UserSettings =
        copy(aWeekMonday = CycleSchedule.withWeek(date, type).aWeekMonday.toEpochDay())
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.dataStore)

    private object K {
        val goalLow = doublePreferencesKey("goal_low")
        val goalHigh = doublePreferencesKey("goal_high")
        val goalWeight = doublePreferencesKey("goal_weight")
        val refWindow = intPreferencesKey("ref_window")
        val pMin = doublePreferencesKey("protein_min")
        val pMax = doublePreferencesKey("protein_max")
        val fMin = doublePreferencesKey("fat_min")
        val fMax = doublePreferencesKey("fat_max")
        val fiber = intPreferencesKey("fiber_min")
        val maxChange = doublePreferencesKey("max_change_per_checkin")
        val aWeek = longPreferencesKey("a_week_monday")
        val floor = doublePreferencesKey("calorie_floor")
        val garmin = booleanPreferencesKey("garmin")
        val country = stringPreferencesKey("off_country")
        val backupUri = stringPreferencesKey("backup_uri")
        val backupKeep = intPreferencesKey("backup_keep")
        val lastBackup = longPreferencesKey("last_backup")
        val lastSync = longPreferencesKey("last_sync")
        val lastSyncError = stringPreferencesKey("last_sync_error")
        val sex = stringPreferencesKey("profile_sex")
        val birthYear = intPreferencesKey("birth_year")
        val height = doublePreferencesKey("height_cm")
        val aActivity = stringPreferencesKey("a_week_activity")
        val bActivity = stringPreferencesKey("b_week_activity")
    }

    val settings: Flow<UserSettings> = store.data.map { fromPrefs(it) }

    suspend fun current(): UserSettings = settings.first()

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        store.edit { p ->
            write(p, transform(fromPrefs(p)))
        }
    }

    /** Replaces everything (backup import). */
    suspend fun replace(s: UserSettings) = store.edit { p -> p.clear(); write(p, s) }

    private fun fromPrefs(p: Preferences): UserSettings {
        val d = UserSettings()
        return UserSettings(
            goalLowPct = p[K.goalLow] ?: d.goalLowPct,
            goalHighPct = p[K.goalHigh] ?: d.goalHighPct,
            goalWeightKg = p[K.goalWeight],
            referenceWindowDays = p[K.refWindow] ?: d.referenceWindowDays,
            proteinMinGPerKg = p[K.pMin] ?: d.proteinMinGPerKg,
            proteinMaxGPerKg = p[K.pMax] ?: d.proteinMaxGPerKg,
            fatMinGPerKg = p[K.fMin] ?: d.fatMinGPerKg,
            fatMaxGPerKg = p[K.fMax] ?: d.fatMaxGPerKg,
            fiberMinG = p[K.fiber] ?: d.fiberMinG,
            maxChangePerCheckInKcal = p[K.maxChange] ?: d.maxChangePerCheckInKcal,
            aWeekMonday = p[K.aWeek],
            calorieFloorKcal = p[K.floor] ?: d.calorieFloorKcal,
            garminCalibration = p[K.garmin] ?: d.garminCalibration,
            offCountry = p[K.country] ?: d.offCountry,
            backupFolderUri = p[K.backupUri],
            backupKeep = p[K.backupKeep] ?: d.backupKeep,
            lastBackupAt = p[K.lastBackup],
            lastSyncAt = p[K.lastSync],
            lastSyncError = p[K.lastSyncError],
            profileSex = p[K.sex]?.let { v -> Sex.entries.firstOrNull { it.name == v } },
            birthYear = p[K.birthYear],
            heightCm = p[K.height],
            aWeekActivity = p[K.aActivity]?.let { v -> ActivityLevel.entries.firstOrNull { it.name == v } },
            bWeekActivity = p[K.bActivity]?.let { v -> ActivityLevel.entries.firstOrNull { it.name == v } },
        )
    }

    private fun write(p: MutablePreferences, s: UserSettings) {
        p[K.goalLow] = s.goalLowPct
        p[K.goalHigh] = s.goalHighPct
        if (s.goalWeightKg != null) p[K.goalWeight] = s.goalWeightKg else p.remove(K.goalWeight)
        p[K.refWindow] = s.referenceWindowDays
        p[K.pMin] = s.proteinMinGPerKg
        p[K.pMax] = s.proteinMaxGPerKg
        p[K.fMin] = s.fatMinGPerKg
        p[K.fMax] = s.fatMaxGPerKg
        p[K.fiber] = s.fiberMinG
        p[K.maxChange] = s.maxChangePerCheckInKcal
        if (s.aWeekMonday != null) p[K.aWeek] = s.aWeekMonday else p.remove(K.aWeek)
        p[K.floor] = s.calorieFloorKcal
        p[K.garmin] = s.garminCalibration
        p[K.country] = s.offCountry
        if (s.backupFolderUri != null) p[K.backupUri] = s.backupFolderUri else p.remove(K.backupUri)
        p[K.backupKeep] = s.backupKeep
        if (s.lastBackupAt != null) p[K.lastBackup] = s.lastBackupAt else p.remove(K.lastBackup)
        if (s.lastSyncAt != null) p[K.lastSync] = s.lastSyncAt else p.remove(K.lastSync)
        if (s.lastSyncError != null) p[K.lastSyncError] = s.lastSyncError else p.remove(K.lastSyncError)
        if (s.profileSex != null) p[K.sex] = s.profileSex.name else p.remove(K.sex)
        if (s.birthYear != null) p[K.birthYear] = s.birthYear else p.remove(K.birthYear)
        if (s.heightCm != null) p[K.height] = s.heightCm else p.remove(K.height)
        if (s.aWeekActivity != null) p[K.aActivity] = s.aWeekActivity.name else p.remove(K.aActivity)
        if (s.bWeekActivity != null) p[K.bActivity] = s.bWeekActivity.name else p.remove(K.bActivity)
    }
}
