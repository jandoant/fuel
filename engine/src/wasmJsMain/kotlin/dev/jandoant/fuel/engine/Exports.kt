package dev.jandoant.fuel.engine

import kotlinx.datetime.LocalDate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/*
 * The functions the React app calls (web/src/lib/engine.ts). Everything crosses the boundary as JSON text; errors
 * come back as {"error": "..."} instead of exceptions, so a bad row never breaks the page.
 */

private val engine = Engine()

private inline fun guarded(block: () -> String): String = try {
    block()
} catch (e: Throwable) {
    WireJson.encodeToString(JsonObject.serializer(), buildJsonObject { put("error", e.message ?: e.toString()) })
}

/** Applies rows from the server, the pending queue or this browser's own changes: `[{tbl,id,updatedAt,updatedBy,deleted,data}]`. */
@JsExport
fun fuelApply(rowsJson: String): String = guarded {
    val rows = WireJson.decodeFromString(ListSerializer(WireRow.serializer()), rowsJson).map(Row::fromWire)
    engine.apply(rows)
    """{"ok":true,"rows":${engine.db.rowCount}}"""
}

@JsExport
fun fuelReset(): String = guarded { engine.reset(); """{"ok":true}""" }

@JsExport
fun fuelSetToday(date: String): String = guarded { engine.setToday(LocalDate.parse(date)); """{"ok":true}""" }

@JsExport
fun fuelQuery(name: String, argsJson: String): String = guarded {
    val args = if (argsJson.isBlank()) JsonObject(emptyMap()) else WireJson.parseToJsonElement(argsJson).jsonObject
    val out = if (name == "voiceResolve") engine.voiceResolve(args) else engine.query(name, args)
    WireJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), out)
}

/** Returns `{drafts:[{tbl,id,data|null}], id, ids, error}`; the app stamps and pushes the drafts. */
@JsExport
fun fuelMutate(name: String, argsJson: String, now: Double): String = guarded {
    val args = if (argsJson.isBlank()) JsonObject(emptyMap()) else WireJson.parseToJsonElement(argsJson).jsonObject
    WireJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), Engine.changeJson(engine.mutate(name, args, now.toLong())))
}

/** Turns the phone's JSON backup into rows: `{rows:[wire rows], counts:{label:n}, createdAt}`. */
@JsExport
fun fuelParseBackup(text: String, deviceId: String): String = guarded {
    val r = BackupImport.parse(text, deviceId)
    WireJson.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("rows", JsonArray(r.rows.map { WireJson.encodeToJsonElement(WireRow.serializer(), it.toWire()) }))
        put("counts", buildJsonObject { r.counts.forEach { (t, n) -> put(BackupImport.labels[t] ?: t, n) } })
        put("createdAt", JsonPrimitive(r.createdAt.toDouble()))
    })
}
