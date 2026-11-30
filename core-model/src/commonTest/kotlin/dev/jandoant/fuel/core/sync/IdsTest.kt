package dev.jandoant.fuel.core.sync

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class IdsTest {
    private val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test fun `new ids are UUIDv7`() {
        repeat(50) { assertTrue(uuid.matches(Ids.newId()), Ids.newId()) }
    }

    @Test fun `new ids start with the creation time`() {
        val id = Ids.newId(nowMillis = 0x0192_3456_789AL, random = Random(1))
        assertTrue(id.startsWith("01923456-789a-7"), id)
    }

    @Test fun `ids sort by creation time`() {
        val ids = listOf(1_700_000_000_000L, 1_700_000_000_001L, 1_800_000_000_000L).map { Ids.newId(it) }
        assertEquals(ids, ids.sorted())
    }

    @Test fun `two ids in the same millisecond differ`() =
        assertNotEquals(Ids.newId(5L), Ids.newId(5L))

    @Test fun `legacy ids are padded numbers that sort before every UUIDv7`() {
        assertEquals("00000000-0000-0000-0000-000000000012", Ids.legacyId(12))
        val sorted = listOf(Ids.newId(1L), Ids.legacyId(100), Ids.legacyId(9)).sorted()
        assertEquals(listOf(Ids.legacyId(9), Ids.legacyId(100)), sorted.take(2))
    }

    @Test fun `normalize maps bare numbers and keeps everything else`() {
        assertEquals(Ids.legacyId(7), Ids.normalize("7"))
        assertEquals("breakfast", Ids.normalize("breakfast"))
        val id = Ids.newId()
        assertEquals(id, Ids.normalize(id))
        assertEquals("", Ids.normalize(""))
    }
}
