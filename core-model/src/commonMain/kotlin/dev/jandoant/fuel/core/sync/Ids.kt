package dev.jandoant.fuel.core.sync

import kotlin.random.Random
import kotlin.time.Clock

/*
 * Row ids since milestone S2 (decision #54): UUIDv7 text, so every device can create rows without asking a server.
 * UUIDv7 starts with the creation time, so ids still sort by age like the old auto-increment numbers.
 * Rows created before S2 keep their number, written as [legacyId], which sorts before every UUIDv7.
 */
object Ids {
    /** Marks an object that has not been saved yet (was `0L` before S2). */
    const val NEW: String = ""

    /** A fresh UUIDv7, e.g. `019ad3c4-5e6f-7a8b-9c0d-1e2f3a4b5c6d`. */
    fun newId(nowMillis: Long = Clock.System.now().toEpochMilliseconds(), random: Random = Random.Default): String {
        val b = ByteArray(16)
        random.nextBytes(b)
        for (i in 0 until 6) b[i] = (nowMillis ushr (8 * (5 - i))).toByte()
        b[6] = ((b[6].toInt() and 0x0F) or 0x70).toByte() // version 7
        b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte() // RFC 4122 variant
        return format(b)
    }

    /** The id an auto-increment row [n] from before S2 gets: `00000000-0000-0000-0000-000000000012`. */
    fun legacyId(n: Long): String {
        require(n >= 0) { "negative id $n" }
        return "00000000-0000-0000-0000-" + n.toString().padStart(12, '0')
    }

    /**
     * Normalises an id read from an older backup or JSON snapshot: bare numbers become [legacyId], everything else
     * stays as it is.
     */
    fun normalize(id: String): String =
        if (id.isNotEmpty() && id.length <= 12 && id.all { it in '0'..'9' }) legacyId(id.toLong()) else id

    private const val HEX = "0123456789abcdef"

    private fun format(b: ByteArray): String = buildString(36) {
        for (i in b.indices) {
            if (i == 4 || i == 6 || i == 8 || i == 10) append('-')
            val v = b[i].toInt() and 0xFF
            append(HEX[v ushr 4]); append(HEX[v and 0x0F])
        }
    }
}
