package dev.jandoant.fuel.data.sync

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.jandoant.fuel.data.db.SyncSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * Local side of sync on the Room database, in plain SQL so it works the same for every synced table
 * (decision #54): a row travels as a JSON object of its columns. Writes from the server run with
 * `sync_state.applyingRemote = 1`, so the change-tracking triggers do not mark them as local changes.
 */
class SyncStore(private val db: () -> SupportSQLiteDatabase) {

    /** Parents before children, so foreign keys hold while rows are applied. */
    private val applyOrder = listOf(
        "food", "serving_unit", "recipe", "recipe_ingredient", "meal_slot", "plan_entry", "entry_ingredient",
        "measurement", "garmin_energy", "phase", "forecast",
    )

    private val columns = mutableMapOf<String, List<Column>>()

    private data class Column(val name: String, val pk: Boolean)

    private fun columnsOf(sql: SupportSQLiteDatabase, table: String): List<Column> = columns.getOrPut(table) {
        sql.query("PRAGMA table_info(`$table`)").use { c ->
            buildList { while (c.moveToNext()) add(Column(c.getString(c.getColumnIndexOrThrow("name")), c.getInt(c.getColumnIndexOrThrow("pk")) > 0)) }
        }
    }

    fun cursor(): Long = db().query("SELECT pullCursor FROM sync_state WHERE `key` = 1").use { if (it.moveToFirst()) it.getLong(0) else 0L }

    fun setCursor(seq: Long) = db().execSQL("UPDATE sync_state SET pullCursor = ? WHERE `key` = 1", arrayOf(seq))

    fun dirtyCount(): Int = db().query("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1").use { it.moveToFirst(); it.getInt(0) }

    /** Up to [limit] local changes, oldest first, each with the row's current content (or a tombstone). */
    fun dirtyRows(limit: Int): List<WireRow> {
        val sql = db()
        val metas = sql.query("SELECT tbl, rowId, updatedAt, updatedBy, deleted FROM sync_meta WHERE dirty = 1 ORDER BY updatedAt LIMIT ?", arrayOf(limit))
            .use { c -> buildList { while (c.moveToNext()) add(WireRow(c.getString(0), c.getString(1), c.getLong(2), c.getString(3), c.getInt(4) == 1)) } }
        return metas.map { m ->
            if (m.deleted) return@map m.copy(data = "{}")
            val idExpr = SyncSchema.TABLES[m.tbl] ?: return@map m.copy(deleted = true, data = "{}")
            val obj = sql.query("SELECT * FROM `${m.tbl}` WHERE $idExpr = ?", arrayOf(m.id)).use { c -> if (c.moveToFirst()) rowJson(c) else null }
            // A row that vanished without a delete trigger (should not happen) travels as a tombstone.
            if (obj == null) m.copy(deleted = true, data = "{}") else m.copy(data = obj.toString())
        }
    }


    /** Clears the dirty flag of pushed rows whose stamp did not change while the push was under way. */
    fun markPushed(rows: List<WireRow>) {
        val sql = db()
        sql.beginTransaction()
        try {
            rows.forEach { sql.execSQL("UPDATE sync_meta SET dirty = 0 WHERE tbl = ? AND rowId = ? AND updatedAt = ?", arrayOf<Any?>(it.tbl, it.id, it.updatedAt)) }
            sql.setTransactionSuccessful()
        } finally {
            sql.endTransaction()
        }
    }

    /**
     * Applies rows from the server where they are newer than the local version (newest stamp wins, ties go to the
     * higher device id, like on the server). Returns the ids of plan entries whose content changed.
     */
    fun apply(rows: List<WireRow>): ApplyResult {
        val sql = db()
        val changedEntries = mutableSetOf<String>()
        var applied = 0
        sql.beginTransaction()
        try {
            sql.execSQL("PRAGMA defer_foreign_keys = ON")
            sql.execSQL("UPDATE sync_state SET applyingRemote = 1 WHERE `key` = 1")
            val sorted = rows.filter { it.tbl in SyncSchema.TABLES }
                .sortedWith(compareBy<WireRow> { if (it.deleted) 1 else 0 }.thenBy { applyOrder.indexOf(it.tbl).let { i -> if (it.deleted) -i else i } })
            for (r in sorted) {
                if (!isNewer(sql, r)) continue
                val idExpr = SyncSchema.TABLES.getValue(r.tbl)
                if (r.deleted) {
                    entryIdOf(sql, r)?.let(changedEntries::add)
                    sql.execSQL("DELETE FROM `${r.tbl}` WHERE $idExpr = ?", arrayOf(r.id))
                } else {
                    upsert(sql, r.tbl, Json.parseToJsonElement(r.data).jsonObject)
                    entryIdOf(sql, r)?.let(changedEntries::add)
                }
                sql.execSQL(
                    "INSERT OR REPLACE INTO sync_meta(tbl, rowId, updatedAt, updatedBy, deleted, dirty) VALUES (?, ?, ?, ?, ?, 0)",
                    arrayOf<Any?>(r.tbl, r.id, r.updatedAt, r.updatedBy, if (r.deleted) 1 else 0),
                )
                applied++
            }
            removeOrphans(sql)
            sql.execSQL("UPDATE sync_state SET applyingRemote = 0 WHERE `key` = 1")
            sql.setTransactionSuccessful()
        } finally {
            sql.endTransaction()
        }
        return ApplyResult(applied, changedEntries)
    }

    data class ApplyResult(val applied: Int, val changedEntryIds: Set<String>)

    private fun isNewer(sql: SupportSQLiteDatabase, r: WireRow): Boolean =
        sql.query("SELECT updatedAt, updatedBy FROM sync_meta WHERE tbl = ? AND rowId = ?", arrayOf(r.tbl, r.id)).use { c ->
            if (!c.moveToFirst()) true
            else {
                val at = c.getLong(0)
                val by = c.getString(1)
                r.updatedAt > at || (r.updatedAt == at && r.updatedBy > by)
            }
        }

    /** The plan entry a row belongs to (the entry itself, or the entry of an ingredient). */
    private fun entryIdOf(sql: SupportSQLiteDatabase, r: WireRow): String? = when (r.tbl) {
        "plan_entry" -> r.id
        "entry_ingredient" ->
            if (!r.deleted) (Json.parseToJsonElement(r.data).jsonObject["entryId"] as? JsonPrimitive)?.content
            else sql.query("SELECT entryId FROM entry_ingredient WHERE id = ?", arrayOf(r.id)).use { if (it.moveToFirst()) it.getString(0) else null }
        else -> null
    }

    private fun upsert(sql: SupportSQLiteDatabase, table: String, obj: JsonObject) {
        val cols = columnsOf(sql, table)
        val present = cols.filter { it.name in obj }
        val pk = cols.filter { it.pk }.map { it.name }
        require(pk.isNotEmpty() && pk.all { it in obj }) { "row of $table without its key" }
        val names = present.joinToString(", ") { "`${it.name}`" }
        val marks = present.joinToString(", ") { "?" }
        val updates = present.filterNot { it.pk }.joinToString(", ") { "`${it.name}` = excluded.`${it.name}`" }
        // Never INSERT OR REPLACE: a replace deletes the old row first and would cascade to its children.
        val conflict = if (updates.isEmpty()) "DO NOTHING" else "DO UPDATE SET $updates"
        sql.execSQL(
            "INSERT INTO `$table` ($names) VALUES ($marks) ON CONFLICT(${pk.joinToString(", ") { "`$it`" }}) $conflict",
            present.map { value(obj.getValue(it.name)) }.toTypedArray(),
        )
    }

    private fun value(e: JsonElement): Any? = when {
        e is JsonNull -> null
        e is JsonPrimitive && e.isString -> e.content
        e is JsonPrimitive -> e.booleanOrNull?.let { if (it) 1L else 0L } ?: e.longOrNull ?: e.doubleOrNull ?: e.content
        else -> e.toString()
    }

    /** Children whose parent was deleted on another device (their own tombstones may still be on the way). */
    private fun removeOrphans(sql: SupportSQLiteDatabase) {
        val orphans = sql.query("PRAGMA foreign_key_check").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) }
        }
        orphans.forEach { (table, rowid) -> sql.execSQL("DELETE FROM `$table` WHERE rowid = ?", arrayOf(rowid)) }
    }

    companion object {
        /** A row as a JSON object of its columns (integers, reals, text, null). */
        fun rowJson(c: Cursor): JsonObject = JsonObject(
            (0 until c.columnCount).associate { i ->
                c.getColumnName(i) to when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> JsonNull
                    Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
                    else -> JsonPrimitive(c.getString(i))
                }
            },
        )
    }
}
