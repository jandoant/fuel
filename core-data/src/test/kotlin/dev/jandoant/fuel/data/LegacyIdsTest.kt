package dev.jandoant.fuel.data

import dev.jandoant.fuel.core.domain.PortionKey
import dev.jandoant.fuel.core.sync.Ids
import dev.jandoant.fuel.data.backup.BackupDocument
import dev.jandoant.fuel.data.backup.BackupRepository
import dev.jandoant.fuel.data.db.DbJson
import dev.jandoant.fuel.data.db.SyncSchema
import dev.jandoant.fuel.data.healthconnect.HealthConnectGateway
import kotlinx.serialization.serializer
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Milestone S2: data written before text ids (numbers) must keep working. */
class LegacyIdsTest {

    @Test fun `template snapshots with numeric ids decode to legacy ids`() {
        val keys = DbJson.decodeKeys("""[{"f":12,"u":3,"a":150.0}]""")
        assertEquals(listOf(PortionKey(Ids.legacyId(12), Ids.legacyId(3), 150.0)), keys)
    }

    @Test fun `new snapshots round-trip`() {
        val keys = listOf(PortionKey(Ids.newId(), Ids.legacyId(3), 1.5))
        assertEquals(keys, DbJson.decodeKeys(DbJson.encodeKeys(keys)))
    }

    @Test fun `format 1 backups import with legacy ids`() {
        val v1 = """
            {"format":1,"createdAt":1,"settings":{},
             "foods":[{"id":5,"name":"Skyr","source":"CUSTOM","nutrientsJson":"{}","createdAt":1}],
             "units":[{"id":9,"foodId":5,"name":"g","grams":1.0,"step":10.0,"min":1.0,"max":2000.0,"isDefault":true,"source":"BUILT_IN","sortOrder":0}],
             "recipes":[],"recipeIngredients":[],"slots":[],
             "entries":[{"id":40,"date":20000,"slotId":"lunch","kind":"RECIPE","name":"Bowl","templateId":2,"templateSnapshotJson":"[{\"f\":5,\"u\":9,\"a\":150.0}]","updatedAt":1}],
             "entryIngredients":[{"id":41,"entryId":40,"foodId":5,"unitId":9,"amount":150.0,"sortOrder":0}],
             "measurements":[],"garmin":[],
             "phases":[{"id":1,"name":"Phase 1","startDate":20000,"startingMaintenance":2600.0}],
             "snapshots":[],"forecasts":[]}
        """.trimIndent()
        val doc = BackupRepository.json.decodeFromString(serializer<BackupDocument>(), v1).normalizedIds()
        assertEquals(Ids.legacyId(5), doc.foods.single().id)
        assertEquals(Ids.legacyId(5), doc.units.single().foodId)
        val e = doc.entries.single()
        assertEquals(Ids.legacyId(40), e.id)
        assertEquals(Ids.legacyId(2), e.templateId)
        assertEquals(listOf(PortionKey(Ids.legacyId(5), Ids.legacyId(9), 150.0)), DbJson.decodeKeys(e.templateSnapshotJson!!))
        val i = doc.entryIngredients.single()
        assertEquals(listOf(Ids.legacyId(41), Ids.legacyId(40), Ids.legacyId(5), Ids.legacyId(9)), listOf(i.id, i.entryId, i.foodId, i.unitId))
        assertEquals(Ids.legacyId(1), doc.phases.single().id)
    }

    @Test fun `entries from before S2 keep their Health Connect client id`() {
        assertEquals("fuel-entry-12", HealthConnectGateway.clientId(Ids.legacyId(12)))
        val id = Ids.newId()
        assertEquals("fuel-entry-$id", HealthConnectGateway.clientId(id))
    }

    @Test fun `the migration SQL pads like Ids legacyId`() {
        assertTrue(SyncSchema.legacyIdSql("id").contains("substr('000000000000' || id, -12, 12)"))
        assertEquals(36, Ids.legacyId(1).length)
    }

    @Test fun `every synced table gets three triggers`() {
        val sql = SyncSchema.triggers("garmin_energy", "CAST(date AS TEXT)")
        val creates = sql.filter { it.startsWith("CREATE TRIGGER") }
        assertEquals(3, creates.size)
        assertTrue(creates[0].contains("CAST(NEW.date AS TEXT)"), creates[0])
        assertTrue(creates[2].contains("CAST(OLD.date AS TEXT)") && creates[2].contains(", 1, 1)"), creates[2])
        assertTrue(creates.all { "ON CONFLICT(tbl, rowId) DO UPDATE" in it && "OR REPLACE" !in it })
    }
}
