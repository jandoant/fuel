package dev.jandoant.fuel.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.PortionKey
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.sync.Ids
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import java.io.File

@Database(
    entities = [
        FoodEntity::class, ServingUnitEntity::class, RecipeEntity::class, RecipeIngredientEntity::class,
        MealSlotEntity::class, PlanEntryEntity::class, EntryIngredientEntity::class, MeasurementEntity::class,
        GarminEnergyEntity::class, PhaseEntity::class, ModelSnapshotEntity::class, ForecastEntity::class,
        SyncMetaEntity::class, SyncStateEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 2, to = 3, spec = FuelDatabase.TextIds::class)],
)
abstract class FuelDatabase : RoomDatabase() {
    abstract fun foodDao(): FoodDao
    abstract fun recipeDao(): RecipeDao
    abstract fun planDao(): PlanDao
    abstract fun bodyDao(): BodyDao
    abstract fun modelDao(): ModelDao

    /** Inserts the default meal slots if missing (also after an import of an older backup). */
    suspend fun ensureSeeded() {
        val existing = planDao().slots().map { it.id }.toSet()
        val missing = MealSlot.DEFAULTS.filter { it.id !in existing }
        if (missing.isNotEmpty()) planDao().upsertSlots(missing.map { it.toEntity() })
    }

    suspend fun <T> tx(block: suspend () -> T): T = withTransaction(block)

    companion object {
        fun build(context: Context, inMemory: Boolean = false): FuelDatabase {
            if (!inMemory) keepCopyBeforeTextIds(context)
            val b = if (inMemory) Room.inMemoryDatabaseBuilder(context, FuelDatabase::class.java)
            else Room.databaseBuilder(context, FuelDatabase::class.java, NAME)
            return b.addMigrations(MIGRATION_1_2, MIGRATION_3_4).addCallback(TRACK_CHANGES).build()
        }

        const val NAME = "fuel.db"
        const val COPY_BEFORE_V3 = "fuel-before-v3.db"

        /**
         * Before the one-way move to text ids (v3) the untouched v2 files are copied to [COPY_BEFORE_V3], so the
         * data can be recovered even if the migration fails. Runs once: later opens find version 3.
         */
        private fun keepCopyBeforeTextIds(context: Context) {
            val file = context.getDatabasePath(NAME)
            if (!file.exists()) return
            val version = runCatching {
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
            }.getOrDefault(3)
            if (version >= 3) return
            listOf("", "-wal", "-shm").forEach { suffix ->
                val src = File(file.path + suffix)
                if (src.exists()) src.copyTo(File(context.getDatabasePath(COPY_BEFORE_V3).path + suffix), overwrite = true)
            }
        }

        /** Installs the sync triggers (idempotent) every time the database opens. */
        val TRACK_CHANGES = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) = SyncSchema.install(db)
        }

        /** v2: "Uncertain" tag on plan entries (decision #43). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE plan_entry ADD COLUMN estimate INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v4: foods the user verified themselves (decision #63). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE food ADD COLUMN verified INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    /**
     * v3 (milestone S2, decision #54): ids become text. Room recreates the tables and copies the rows; afterwards
     * every old number n is rewritten as `Ids.legacyId(n)`, in the id columns, the columns that point at them and the
     * template snapshots. Foreign keys are checked at commit, when all of them match again.
     */
    class TextIds : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("PRAGMA defer_foreign_keys = ON")
            val columns = mapOf(
                "food" to listOf("id"),
                "serving_unit" to listOf("id", "foodId"),
                "recipe" to listOf("id"),
                "recipe_ingredient" to listOf("id", "recipeId", "foodId", "unitId"),
                "plan_entry" to listOf("id", "templateId"),
                "entry_ingredient" to listOf("id", "entryId", "foodId", "unitId"),
                "measurement" to listOf("id"),
                "phase" to listOf("id"),
                "model_snapshot" to listOf("phaseId"),
            )
            columns.forEach { (table, cols) ->
                cols.forEach { c ->
                    db.execSQL("UPDATE `$table` SET `$c` = ${SyncSchema.legacyIdSql("`$c`")} WHERE `$c` NOT GLOB '*[^0-9]*' AND `$c` <> ''")
                }
            }
            val snapshots = db.query("SELECT id, templateSnapshotJson FROM plan_entry WHERE templateSnapshotJson IS NOT NULL").use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
            }
            snapshots.forEach { (id, json) ->
                db.execSQL("UPDATE plan_entry SET templateSnapshotJson = ? WHERE id = ?", arrayOf(DbJson.encodeKeys(DbJson.decodeKeys(json)), id))
            }
        }
    }
}

fun MealSlot.toEntity() = MealSlotEntity(id, name, order, enabled, isExtra)
fun MealSlotEntity.toDomain() = MealSlot(id, name, displayOrder, enabled, isExtra)

/** JSON helpers for nutrient maps and template snapshots. */
object DbJson {
    /** Lenient so that the numeric ids of older snapshots and backups read as text (then [Ids.normalize]d). */
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }
    private val mapSer = MapSerializer(String.serializer(), Double.serializer())

    fun encode(n: Nutrients): String = json.encodeToString(mapSer, n.values.mapKeys { it.key.name })
    fun decode(s: String): Nutrients = Nutrients(
        json.decodeFromString(mapSer, s).mapNotNull { (k, v) -> Nutrient.fromKey(k)?.let { it to v } }.toMap(),
    )

    @Serializable
    private data class Key(val f: String, val u: String, val a: Double)

    private val keysSer = ListSerializer(serializer<Key>())
    fun encodeKeys(keys: List<PortionKey>): String = json.encodeToString(keysSer, keys.map { Key(it.foodId, it.unitId, it.amount) })
    fun decodeKeys(s: String): List<PortionKey> = json.decodeFromString(keysSer, s).map { PortionKey(Ids.normalize(it.f), Ids.normalize(it.u), it.a) }
}
