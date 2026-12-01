package dev.jandoant.fuel.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/*
 * Rows as the sync server stores them (worker/src/sync.ts, decision #54): one JSON object per row with the phone's
 * SQLite column names. Booleans travel as 0/1, like SQLite stores them, so the phone can apply web rows unchanged.
 */

/** One row on the wire. [data] is the row's columns as JSON text ("{}" for a tombstone). */
@Serializable
data class WireRow(
    val tbl: String,
    val id: String,
    val updatedAt: Long,
    val updatedBy: String,
    val deleted: Boolean = false,
    val data: String = "{}",
    val seq: Long? = null,
)

@Serializable
data class PushRequest(val rows: List<WireRow>)

@Serializable
data class PushResponse(val accepted: Int, val maxSeq: Long)

@Serializable
data class PullResponse(val rows: List<WireRow>, val next: Long, val more: Boolean)

/** A row held in the browser. */
data class Row(val tbl: String, val id: String, val updatedAt: Long, val updatedBy: String, val deleted: Boolean, val data: JsonObject) {
    fun toWire() = WireRow(tbl, id, updatedAt, updatedBy, deleted, if (deleted) "{}" else WireJson.encodeToString(JsonObject.serializer(), data))

    /** Last write wins: newer stamp, ties go to the higher device id (same rule as the server). */
    fun isNewerThan(o: Row?): Boolean =
        o == null || updatedAt > o.updatedAt || (updatedAt == o.updatedAt && updatedBy > o.updatedBy)

    companion object {
        fun fromWire(w: WireRow) = Row(
            w.tbl, w.id, w.updatedAt, w.updatedBy, w.deleted,
            if (w.deleted) JsonObject(emptyMap()) else runCatching { WireJson.parseToJsonElement(w.data).jsonObject }.getOrElse { JsonObject(emptyMap()) },
        )
    }
}

val WireJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = true }

/** For data written by older app versions (numeric ids in snapshots and format-1 backups). */
val LenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

object Tables {
    const val FOOD = "food"
    const val UNIT = "serving_unit"
    const val RECIPE = "recipe"
    const val RECIPE_INGREDIENT = "recipe_ingredient"
    const val SLOT = "meal_slot"
    const val ENTRY = "plan_entry"
    const val ENTRY_INGREDIENT = "entry_ingredient"
    const val MEASUREMENT = "measurement"
    const val GARMIN = "garmin_energy"
    const val PHASE = "phase"
    const val FORECAST = "forecast"
    /** Settings the model needs (goal, macro ranges, A/B week), one row with id "user" (decision #59). */
    const val SETTING = "setting"
}

// --- Reading columns -------------------------------------------------------------------------------------------

private fun JsonObject.prim(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }

fun JsonObject.str(k: String): String? = prim(k)?.content
fun JsonObject.long(k: String): Long? = prim(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
fun JsonObject.dbl(k: String): Double? = prim(k)?.doubleOrNull
fun JsonObject.int(k: String): Int? = long(k)?.toInt()

/** SQLite booleans are 0/1; a JSON backup has true/false. Both read. */
fun JsonObject.bool(k: String): Boolean = prim(k)?.let { it.booleanOrNull ?: (it.longOrNull?.let { n -> n != 0L }) } ?: false

// --- Writing columns -------------------------------------------------------------------------------------------

/** Builds a row object; booleans become 0/1 and nulls stay explicit, as the phone's columns expect. */
fun columns(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to toJson(v) })

fun toJson(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is Boolean -> JsonPrimitive(if (v) 1 else 0)
    is Int -> JsonPrimitive(v)
    is Long -> JsonPrimitive(v)
    is Double -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v.toDouble())
    is String -> JsonPrimitive(v)
    is JsonElement -> v
    else -> JsonPrimitive(v.toString())
}

fun JsonObject.with(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(this + pairs.associate { (k, v) -> k to toJson(v) })
