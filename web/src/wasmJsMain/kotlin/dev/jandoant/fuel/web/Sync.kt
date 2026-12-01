package dev.jandoant.fuel.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.jandoant.fuel.core.sync.Ids
import io.ktor.client.HttpClient
import io.ktor.client.engine.js.Js
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlin.time.Clock

class SyncHttpException(val status: Int, message: String) : Exception(message)

/** The Worker's sync API with the sync key (decision #56). Same origin as the page. */
class SyncApi(private val baseUrl: String, private val key: () -> String) {
    private val client = HttpClient(Js) { expectSuccess = false }

    suspend fun check(): Boolean = client.get("$baseUrl/sync/check") { auth() }.let {
        if (it.status.value == 401) false else { it.checked(); true }
    }

    suspend fun pull(since: Long): PullResponse =
        WireJson.decodeFromString(PullResponse.serializer(), client.get("$baseUrl/sync/pull?since=$since") { auth() }.checked())

    suspend fun push(rows: List<WireRow>): PushResponse =
        WireJson.decodeFromString(PushResponse.serializer(), client.post("$baseUrl/sync/push") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(WireJson.encodeToString(PushRequest.serializer(), PushRequest(rows)))
        }.checked())

    /** Deletes every row on the server (decision #58). */
    suspend fun reset() {
        client.post("$baseUrl/sync/reset") {
            auth()
            contentType(ContentType.Application.Json)
            setBody("""{"confirm":"delete everything"}""")
        }.checked()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.auth() = header("Authorization", "Bearer ${key()}")

    private suspend fun HttpResponse.checked(): String {
        val text = bodyAsText()
        if (status.value == 401) throw SyncHttpException(401, "The server doesn't accept this sync key.")
        if (!status.isSuccess()) throw SyncHttpException(status.value, "Server answered ${status.value}: ${text.take(160)}")
        return text
    }
}

enum class Connection { LOADING, ONLINE, OFFLINE, KEY_REJECTED, NO_KEY }

/**
 * The browser's copy of all rows and the sync loop. Changes are applied at once and queued; the queue is kept in
 * local storage until the server has it, so a reload or a lost connection loses nothing.
 * The full history is pulled on every page load (no local database yet; a few thousand rows load in a second).
 */
class AppState(private val scope: CoroutineScope, origin: String = currentOrigin()) {
    var key by mutableStateOf(Storage.get(KEY).orEmpty())
        private set
    var db by mutableStateOf(Db())
        private set
    var connection by mutableStateOf(if (key.length >= MIN_KEY) Connection.LOADING else Connection.NO_KEY)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    var pendingCount by mutableStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set

    val deviceId: String = Storage.get(DEVICE).takeIf { !it.isNullOrBlank() } ?: Ids.newId().also { Storage.set(DEVICE, it) }

    private val api = SyncApi(origin) { key }
    private val mutex = Mutex()
    private var cursor = 0L
    private var lastStamp = 0L
    private var pending: Map<Pair<String, String>, Row> = loadPending()
    private var loop: Job? = null

    init {
        db = db.apply(pending.values)
        pendingCount = pending.size
    }

    fun start() {
        if (key.length < MIN_KEY) { connection = Connection.NO_KEY; return }
        loop?.cancel()
        loop = scope.launch {
            while (isActive) {
                syncOnce()
                delay(if (connection == Connection.ONLINE) 30_000 else 15_000)
            }
        }
        onTabVisible { scope.launch { syncOnce() } }
    }

    fun saveKey(newKey: String) {
        key = newKey.trim()
        Storage.set(KEY, key)
        connection = Connection.LOADING
        start()
    }

    fun refresh() { scope.launch { syncOnce() } }

    /** Applies [drafts] now and queues them for the server. */
    fun write(drafts: List<Draft>) {
        if (drafts.isEmpty()) return
        val base = nextStamp(drafts.size)
        val rows = drafts.mapIndexed { i, d -> Row(d.tbl, d.id, base + i, deviceId, d.data == null, d.data ?: kotlinx.serialization.json.JsonObject(emptyMap())) }
        db = db.apply(rows)
        pending = pending + rows.associateBy { it.tbl to it.id }
        savePending()
        scope.launch { mutex.withLock { pushPending() } }
    }

    fun now(): Long = Clock.System.now().toEpochMilliseconds()

    /** Uploads a backup's rows in pages; reports progress as (done, total). */
    suspend fun import(rows: List<Row>, progress: (Int, Int) -> Unit) = mutex.withLock {
        var done = 0
        for (chunk in rows.chunked(MAX_PUSH)) {
            api.push(chunk.map { it.toWire() })
            done += chunk.size
            progress(done, rows.size)
        }
        pullAll()
    }

    /**
     * "Delete all server data": empties the server and this browser's copy, including changes not uploaded yet.
     * Meant for before the phone's first sync, so the phone's data becomes the truth.
     */
    suspend fun resetServer() = mutex.withLock {
        api.reset()
        pending = emptyMap()
        savePending()
        db = Db()
        cursor = 0
        lastStamp = 0
    }

    private suspend fun syncOnce() = mutex.withLock {
        try {
            pushPending()
            pullAll()
            connection = Connection.ONLINE
            lastError = null
            loaded = true
        } catch (e: SyncHttpException) {
            connection = if (e.status == 401) Connection.KEY_REJECTED else Connection.OFFLINE
            lastError = e.message
        } catch (e: Throwable) {
            connection = Connection.OFFLINE
            lastError = e.message ?: "No connection"
        }
    }

    private suspend fun pullAll() {
        var more = true
        var applied = db
        while (more) {
            val page = api.pull(cursor)
            applied = applied.apply(page.rows.map(Row::fromWire))
            cursor = page.next
            more = page.more && page.rows.isNotEmpty()
        }
        db = applied
        loaded = true
    }

    private suspend fun pushPending() {
        while (pending.isNotEmpty()) {
            val batch = pending.values.take(MAX_PUSH)
            api.push(batch.map { it.toWire() })
            // Only drop what was sent; a newer change to the same row made meanwhile stays queued.
            pending = pending.filterValues { p -> batch.none { it.tbl == p.tbl && it.id == p.id && it.updatedAt == p.updatedAt } }
            savePending()
        }
    }

    /** Hybrid clock: never behind wall time, always after every stamp seen, so this browser's change wins. */
    private fun nextStamp(count: Int): Long {
        val s = maxOf(now(), db.maxStamp + 1, lastStamp + 1)
        lastStamp = s + count - 1
        return s
    }

    private fun savePending() {
        pendingCount = pending.size
        if (pending.isEmpty()) Storage.remove(PENDING)
        else Storage.set(PENDING, WireJson.encodeToString(ListSerializer(WireRow.serializer()), pending.values.map { it.toWire() }))
    }

    private fun loadPending(): Map<Pair<String, String>, Row> = runCatching {
        Storage.get(PENDING)?.let { WireJson.decodeFromString(ListSerializer(WireRow.serializer()), it) }.orEmpty()
            .map(Row::fromWire).associateBy { it.tbl to it.id }
    }.getOrElse { emptyMap() }

    companion object {
        /** Same key the setup page (setup.html) saves. */
        const val KEY = "fuel.syncKey"
        const val DEVICE = "fuel.deviceId"
        const val PENDING = "fuel.pending"
        const val MIN_KEY = 32
        const val MAX_PUSH = 500
    }
}
