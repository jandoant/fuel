package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.sync.Ids
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Turns the phone's JSON backup (core-data BackupDocument, format 1 or 2) into sync rows, so the web app has the
 * real history before the phone can sync. Ids are normalized the way the phone's v3 migration does it
 * ([Ids.normalize]), so the phone's own upload later lands on the same rows instead of duplicating them.
 * Every row is stamped with the backup's creation time: anything already on the server that is newer wins.
 * Model snapshots are skipped (the web computes them). The settings become the synced `setting` row (decision #59).
 */
object BackupImport {

    data class Result(val rows: List<Row>, val counts: Map<String, Int>, val createdAt: Long)

    private class Spec(val key: String, val tbl: String, val idOf: (JsonObject) -> String?, val refs: List<String>, val defaults: Map<String, Any?> = emptyMap())

    private val specs = listOf(
        Spec("foods", Tables.FOOD, { it.str("id") }, emptyList(), mapOf("overridesJson" to "{}", "hidden" to false, "favourite" to false, "verified" to false)),
        Spec("units", Tables.UNIT, { it.str("id") }, listOf("foodId")),
        Spec("recipes", Tables.RECIPE, { it.str("id") }, emptyList(), mapOf("tags" to "", "favourite" to false)),
        Spec("recipeIngredients", Tables.RECIPE_INGREDIENT, { it.str("id") }, listOf("recipeId", "foodId", "unitId")),
        Spec("slots", Tables.SLOT, { it.str("id") }, emptyList()),
        Spec("entries", Tables.ENTRY, { it.str("id") }, listOf("templateId"), mapOf("estimate" to false, "eaten" to false, "sortOrder" to 0)),
        Spec("entryIngredients", Tables.ENTRY_INGREDIENT, { it.str("id") }, listOf("entryId", "foodId", "unitId")),
        Spec("measurements", Tables.MEASUREMENT, { it.str("id") }, emptyList()),
        Spec("garmin", Tables.GARMIN, { it.long("date")?.toString() }, emptyList()),
        Spec("phases", Tables.PHASE, { it.str("id") }, emptyList(), mapOf("scaleHistoryOnly" to false)),
        Spec("forecasts", Tables.FORECAST, { it.long("weekEnd")?.toString() }, emptyList()),
    )

    val labels = mapOf(
        Tables.FOOD to "foods", Tables.UNIT to "serving units", Tables.RECIPE to "recipes", Tables.RECIPE_INGREDIENT to "recipe ingredients",
        Tables.SLOT to "meal slots", Tables.ENTRY to "plan entries", Tables.ENTRY_INGREDIENT to "entry ingredients",
        Tables.MEASUREMENT to "measurements", Tables.GARMIN to "Garmin days", Tables.PHASE to "phases", Tables.FORECAST to "forecasts", Tables.SETTING to "settings",
    )

    /** Throws [IllegalArgumentException] with a readable message when the file is not a Fuel backup. */
    fun parse(text: String, deviceId: String): Result {
        val root = runCatching { LenientJson.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw IllegalArgumentException("This file is not a Fuel backup (it isn't JSON).")
        if (root["foods"] !is JsonArray || root["entries"] !is JsonArray) throw IllegalArgumentException("This file is not a Fuel backup.")
        val format = root.int("format") ?: 1
        if (format > 2) throw IllegalArgumentException("This backup comes from a newer Fuel version (format $format).")
        val createdAt = root.long("createdAt") ?: 0L
        val rows = mutableListOf<Row>()
        val counts = mutableMapOf<String, Int>()
        for (spec in specs) {
            val items = root[spec.key] as? JsonArray ?: continue
            for (item in items) {
                val o = item as? JsonObject ?: continue
                val data = normalize(spec, o)
                val id = spec.idOf(data) ?: continue
                rows += Row(spec.tbl, id, createdAt, deviceId, false, data)
                counts[spec.tbl] = (counts[spec.tbl] ?: 0) + 1
            }
        }
        (root["settings"] as? JsonObject)?.let { s ->
            rows += Row(Tables.SETTING, WebSettings.ROW_ID, createdAt, deviceId, false, WebSettings.fromRow(s).toRow())
            counts[Tables.SETTING] = 1
        }
        return Result(rows, counts, createdAt)
    }

    private fun normalize(spec: Spec, o: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        spec.defaults.forEach { (k, v) -> out[k] = toJson(v) }
        for ((k, v) in o) out[k] = sqliteValue(v)
        if (spec.tbl !in setOf(Tables.GARMIN, Tables.FORECAST)) out["id"]?.let { out["id"] = id(it) }
        for (ref in spec.refs) out[ref]?.let { out[ref] = id(it) }
        if (spec.tbl == Tables.ENTRY) {
            (out["templateSnapshotJson"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.let { snap ->
                Db.decodeKeys(snap)?.let { out["templateSnapshotJson"] = JsonPrimitive(Db.encodeKeys(it)) }
            }
        }
        return JsonObject(out)
    }

    private fun id(v: JsonElement): JsonElement =
        (v as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { JsonPrimitive(Ids.normalize(it.content)) } ?: JsonNull

    /** Booleans as 0/1 (SQLite); everything else as it is. */
    private fun sqliteValue(v: JsonElement): JsonElement {
        val p = v as? JsonPrimitive ?: return v
        if (p is JsonNull || p.isString) return p
        return p.booleanOrNull?.let { JsonPrimitive(if (it) 1 else 0) } ?: p
    }
}
