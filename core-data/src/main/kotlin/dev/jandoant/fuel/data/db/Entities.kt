package dev.jandoant.fuel.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.jandoant.fuel.core.sync.Ids
import kotlinx.serialization.Serializable

/*
 * Room schema (PRD §5.1). Every entity is also @Serializable: the JSON backup is a dump of these rows.
 * Nutrient maps are stored as JSON text keyed by `Nutrient.name` (absent = unknown).
 * Since v3 (milestone S2, decision #54) ids are UUIDv7 text made on the device; rows from before keep their number
 * as `Ids.legacyId`. Changes to synced tables are recorded in [SyncMetaEntity] by SQLite triggers ([SyncSchema]).
 */

@Serializable
@Entity(tableName = "food", indices = [Index("barcode"), Index("name")])
data class FoodEntity(
    @PrimaryKey val id: String = Ids.newId(),
    val name: String,
    val brand: String? = null,
    val barcode: String? = null,
    /** FoodSource name. */
    val source: String,
    val nutrientsJson: String,
    val overridesJson: String = "{}",
    val favourite: Boolean = false,
    val createdAt: Long,
    val lastUsedAt: Long? = null,
    /** Hidden foods (deleted by the user but still referenced by entries) do not show in lists. */
    val hidden: Boolean = false,
    /** The user checked the values and marked the food as verified (v4, decision #63). */
    @ColumnInfo(defaultValue = "0") val verified: Boolean = false,
)

@Serializable
@Entity(
    tableName = "serving_unit",
    foreignKeys = [ForeignKey(entity = FoodEntity::class, parentColumns = ["id"], childColumns = ["foodId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("foodId")],
)
data class ServingUnitEntity(
    @PrimaryKey val id: String = Ids.newId(),
    val foodId: String,
    val name: String,
    val grams: Double,
    val step: Double,
    val min: Double,
    val max: Double?,
    val isDefault: Boolean,
    /** UnitSource name. */
    val source: String,
    val sortOrder: Int,
)

@Serializable
@Entity(tableName = "recipe")
data class RecipeEntity(
    @PrimaryKey val id: String = Ids.newId(),
    val name: String,
    /** Comma-separated RecipeTag names. */
    val tags: String = "",
    val favourite: Boolean = false,
    val createdAt: Long,
)

@Serializable
@Entity(
    tableName = "recipe_ingredient",
    foreignKeys = [ForeignKey(entity = RecipeEntity::class, parentColumns = ["id"], childColumns = ["recipeId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("recipeId"), Index("foodId")],
)
data class RecipeIngredientEntity(
    @PrimaryKey val id: String = Ids.newId(),
    val recipeId: String,
    val foodId: String,
    val unitId: String,
    val amount: Double,
    val sortOrder: Int,
)

@Serializable
@Entity(tableName = "meal_slot")
data class MealSlotEntity(
    @PrimaryKey val id: String,
    val name: String,
    val displayOrder: Int,
    val enabled: Boolean,
    val isExtra: Boolean,
)

@Serializable
@Entity(tableName = "plan_entry", indices = [Index("date"), Index("templateId")])
data class PlanEntryEntity(
    @PrimaryKey val id: String = Ids.newId(),
    /** Epoch day. */
    val date: Long,
    val slotId: String,
    /** EntryKind name. */
    val kind: String,
    val name: String,
    val templateId: String? = null,
    val eaten: Boolean = false,
    val sortOrder: Int = 0,
    /** JSON list of PortionKey at planning time (recipes only). */
    val templateSnapshotJson: String? = null,
    val updatedAt: Long,
    /** Tagged "Uncertain": amount or ingredients are a guess (eating out). Decision #43. */
    @ColumnInfo(defaultValue = "0") val estimate: Boolean = false,
)

@Serializable
@Entity(
    tableName = "entry_ingredient",
    foreignKeys = [ForeignKey(entity = PlanEntryEntity::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId"), Index("foodId")],
)
data class EntryIngredientEntity(
    @PrimaryKey val id: String = Ids.newId(),
    val entryId: String,
    val foodId: String,
    val unitId: String,
    val amount: Double,
    val sortOrder: Int,
)

@Serializable
@Entity(tableName = "measurement", indices = [Index(value = ["type", "time", "origin"], unique = true), Index("time")])
data class MeasurementEntity(
    @PrimaryKey val id: String = Ids.newId(),
    /** Epoch millis. */
    val time: Long,
    /** MeasurementType name. */
    val type: String,
    val value: Double,
    val origin: String,
    /** Health Connect record id, used to apply deletions. */
    val recordId: String? = null,
)

@Serializable
@Entity(tableName = "garmin_energy")
data class GarminEnergyEntity(
    /** Epoch day. */
    @PrimaryKey val date: Long,
    val totalKcal: Double,
    val activeKcal: Double,
    val origin: String,
)

@Serializable
@Entity(tableName = "phase")
data class PhaseEntity(
    @PrimaryKey val id: String = Ids.newId(),
    val name: String,
    val startDate: Long,
    val endDate: Long? = null,
    val startingMaintenance: Double,
    val scaleHistoryOnly: Boolean = false,
)

/** Daily model output (PRD §5.1 ModelSnapshot), kept for charts across phases. */
@Serializable
@Entity(tableName = "model_snapshot")
data class ModelSnapshotEntity(
    @PrimaryKey val date: Long,
    val phaseId: String,
    val trendKg: Double?,
    val maintenance: Double,
    val maintenanceSd: Double,
    val zoneLow: Double?,
    val zoneHigh: Double?,
    val target: Double?,
    val proteinMin: Int?,
    val proteinMax: Int?,
    val fatMin: Int?,
    val fatMax: Int?,
    val fiberMin: Int?,
    val targetHeld: Boolean,
)

/** Weekly forecast, frozen when first stored; the outcome is filled in once the week is over. */
@Serializable
@Entity(tableName = "forecast")
data class ForecastEntity(
    /** Epoch day of the week's last day. */
    @PrimaryKey val weekEnd: Long,
    val expectedKg: Double,
    val actualKg: Double? = null,
)

/**
 * Sync bookkeeping for one row of a synced table (decision #54), maintained by the triggers in [SyncSchema]:
 * every insert, update and delete stamps [updatedAt] (hybrid clock, epoch ms) and marks the row [dirty] until the
 * server has it. A deleted row keeps its entry here as a tombstone ([deleted]).
 */
@Entity(tableName = "sync_meta", primaryKeys = ["tbl", "rowId"], indices = [Index("dirty"), Index("updatedAt")])
data class SyncMetaEntity(
    val tbl: String,
    val rowId: String,
    val updatedAt: Long,
    val updatedBy: String,
    val deleted: Boolean,
    val dirty: Boolean,
)

/** One row ([key] = 1): this device's id, the pull cursor and the switch that pauses change tracking. */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val key: Int = 1,
    val deviceId: String,
    /** 1 while rows from the server are applied, so the triggers do not mark them as local changes. */
    @ColumnInfo(defaultValue = "0") val applyingRemote: Int = 0,
    /** Server change counter of the last pulled row. */
    @ColumnInfo(defaultValue = "0") val pullCursor: Long = 0,
    /** 1 once the rows that existed before change tracking was installed have been registered. */
    @ColumnInfo(defaultValue = "0") val seeded: Int = 0,
)
