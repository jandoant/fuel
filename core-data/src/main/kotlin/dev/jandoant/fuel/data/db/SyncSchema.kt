package dev.jandoant.fuel.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import dev.jandoant.fuel.core.sync.Ids

/**
 * Change tracking for sync (milestone S2, decision #54), done by SQLite triggers so no DAO has to remember it:
 * every insert, update and delete on a synced table writes a [SyncMetaEntity] row with a hybrid-clock timestamp,
 * this device's id and `dirty = 1`. A delete leaves a tombstone. While rows from the server are applied
 * (`sync_state.applyingRemote = 1`) the triggers stay quiet.
 *
 * [install] is idempotent and runs every time the database opens; it recreates the triggers, so a changed trigger
 * reaches existing databases.
 */
object SyncSchema {

    /** Synced table → SQL expression for its row id (tables keyed by a day use that epoch day as text). */
    val TABLES: Map<String, String> = linkedMapOf(
        "food" to "id",
        "serving_unit" to "id",
        "recipe" to "id",
        "recipe_ingredient" to "id",
        "meal_slot" to "id",
        "plan_entry" to "id",
        "entry_ingredient" to "id",
        "measurement" to "id",
        "garmin_energy" to "CAST(date AS TEXT)",
        "phase" to "id",
        "forecast" to "CAST(weekEnd AS TEXT)",
    )

    private const val GUARD = "COALESCE((SELECT applyingRemote FROM sync_state WHERE `key` = 1), 0) = 0"

    /** Wall clock in ms, but always later than every stamp already written (hybrid logical clock). */
    private const val CLOCK =
        "MAX(CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER), COALESCE((SELECT MAX(updatedAt) FROM sync_meta), 0) + 1)"

    private const val DEVICE = "COALESCE((SELECT deviceId FROM sync_state WHERE `key` = 1), '')"

    fun install(db: SupportSQLiteDatabase, newDeviceId: () -> String = { Ids.newId() }) {
        db.execSQL("INSERT OR IGNORE INTO sync_state(`key`, deviceId, applyingRemote, pullCursor, seeded) VALUES (1, ?, 0, 0, 0)", arrayOf(newDeviceId()))
        // A crash while applying server rows must not leave tracking switched off.
        db.execSQL("UPDATE sync_state SET applyingRemote = 0 WHERE `key` = 1")
        TABLES.forEach { (table, idExpr) -> triggers(table, idExpr).forEach(db::execSQL) }
        seedExistingRows(db)
    }

    fun triggers(table: String, idExpr: String): List<String> {
        // An upsert, not INSERT OR REPLACE: the conflict clause of the statement that fires a trigger (Room inserts
        // with OR ABORT) overrides an OR clause inside the trigger, but not an ON CONFLICT upsert.
        fun stamp(event: String, ref: String, deleted: Int) = listOf(
            "DROP TRIGGER IF EXISTS sync_${table}_$event",
            """CREATE TRIGGER sync_${table}_$event AFTER ${event.uppercase()} ON `$table` WHEN $GUARD
               BEGIN
                 INSERT INTO sync_meta(tbl, rowId, updatedAt, updatedBy, deleted, dirty)
                 VALUES ('$table', ${qualify(idExpr, ref)}, $CLOCK, $DEVICE, $deleted, 1)
                 ON CONFLICT(tbl, rowId) DO UPDATE SET
                   updatedAt = excluded.updatedAt, updatedBy = excluded.updatedBy, deleted = excluded.deleted, dirty = 1;
               END""".trimIndent(),
        )
        return stamp("insert", "NEW", 0) + stamp("update", "NEW", 0) + stamp("delete", "OLD", 1)
    }

    /** Rows that existed before tracking (the whole history on the phone) count as local changes to upload once. */
    private fun seedExistingRows(db: SupportSQLiteDatabase) {
        val seeded = db.query("SELECT seeded FROM sync_state WHERE `key` = 1").use { it.moveToFirst() && it.getInt(0) == 1 }
        if (seeded) return
        db.beginTransaction()
        try {
            TABLES.forEach { (table, idExpr) ->
                db.execSQL(
                    """INSERT OR IGNORE INTO sync_meta(tbl, rowId, updatedAt, updatedBy, deleted, dirty)
                       SELECT '$table', $idExpr, $CLOCK, $DEVICE, 0, 1 FROM `$table`""",
                )
            }
            db.execSQL("UPDATE sync_state SET seeded = 1 WHERE `key` = 1")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun qualify(idExpr: String, ref: String): String =
        if (idExpr.startsWith("CAST(")) idExpr.replace("CAST(", "CAST($ref.") else "$ref.$idExpr"

    /** Rewrites the numeric ids of a v2 database as [Ids.legacyId] text (run by the 2 → 3 migration). */
    fun legacyIdSql(column: String): String =
        "'00000000-0000-0000-0000-' || substr('000000000000' || $column, -12, 12)"
}
