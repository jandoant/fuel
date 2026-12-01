package dev.jandoant.fuel.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One sync run (milestone S3): push local changes in pages of [pageSize] until none are left, then pull
 * everything the server has after the saved cursor. The first run on the phone uploads the whole history.
 * Runs never overlap.
 */
class SyncEngine(
    private val store: SyncStore,
    private val transport: SyncTransport,
    private val afterApply: suspend () -> Unit = {},
    private val pageSize: Int = 500,
    private val maxPages: Int = 200,
) {
    private val mutex = Mutex()

    suspend fun run(): SyncReport = mutex.withLock {
        withContext(Dispatchers.IO) {
            var pushed = 0
            for (i in 0 until maxPages) {
                val rows = store.dirtyRows(pageSize)
                if (rows.isEmpty()) break
                transport.push(rows)
                store.markPushed(rows)
                pushed += rows.size
            }
            var pulled = 0
            var applied = 0
            val changed = mutableSetOf<String>()
            var cursor = store.cursor()
            for (i in 0 until maxPages) {
                val page = transport.pull(cursor)
                if (page.rows.isNotEmpty()) {
                    val r = store.apply(page.rows)
                    applied += r.applied
                    changed += r.changedEntryIds
                    pulled += page.rows.size
                }
                cursor = page.next
                store.setCursor(cursor)
                if (!page.more) break
            }
            if (applied > 0) afterApply()
            SyncReport(pushed, pulled, applied, changed)
        }
    }
}
