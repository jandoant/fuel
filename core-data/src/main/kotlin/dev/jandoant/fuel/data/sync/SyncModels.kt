package dev.jandoant.fuel.data.sync

import kotlinx.serialization.Serializable

/** One row on the wire, as the Worker stores it (worker/src/sync.ts). [data] is the client row as JSON text. */
@Serializable
data class WireRow(
    val tbl: String,
    val id: String,
    val updatedAt: Long,
    val updatedBy: String,
    val deleted: Boolean = false,
    val data: String = "{}",
    /** Server change counter; only set on pulled rows. */
    val seq: Long? = null,
)

@Serializable
data class PushRequest(val rows: List<WireRow>)

@Serializable
data class PushResponse(val accepted: Int, val maxSeq: Long)

@Serializable
data class PullResponse(val rows: List<WireRow>, val next: Long, val more: Boolean)

/** Talks to the sync server. */
interface SyncTransport {
    suspend fun push(rows: List<WireRow>): PushResponse
    suspend fun pull(since: Long): PullResponse
}

/** What one sync run did. */
data class SyncReport(val pushed: Int, val pulled: Int, val applied: Int, val changedEntryIds: Set<String>)
