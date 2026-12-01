package dev.jandoant.fuel.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.data.db.FuelDatabase
import dev.jandoant.fuel.data.off.OpenFoodFactsClient
import dev.jandoant.fuel.data.repo.FoodRepository
import dev.jandoant.fuel.data.repo.PlanRepository
import dev.jandoant.fuel.data.repo.PortionDraft
import dev.jandoant.fuel.data.sync.PullResponse
import dev.jandoant.fuel.data.sync.PushResponse
import dev.jandoant.fuel.data.sync.SyncEngine
import dev.jandoant.fuel.data.sync.SyncStore
import dev.jandoant.fuel.data.sync.SyncTransport
import dev.jandoant.fuel.data.sync.WireRow
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Two devices sync through an in-memory server with the Worker's rules (milestone S3). */
@RunWith(AndroidJUnit4::class)
class CloudSyncTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    /** Same rules as worker/src/sync.ts: newest stamp wins, ties to the higher device id, check-ins frozen. */
    private class FakeServer : SyncTransport {
        val rows = linkedMapOf<Pair<String, String>, WireRow>()
        private var seq = 0L
        var pushes = 0
        override suspend fun push(rows: List<WireRow>): PushResponse {
            pushes++
            for (r in rows) {
                val key = r.tbl to r.id
                val old = this.rows[key]
                val wins = old == null || (old.tbl != "checkin" && (r.updatedAt > old.updatedAt || (r.updatedAt == old.updatedAt && r.updatedBy > old.updatedBy)))
                if (wins) { this.rows.remove(key); this.rows[key] = r.copy(seq = ++seq) }
            }
            return PushResponse(rows.size, seq)
        }
        override suspend fun pull(since: Long): PullResponse {
            val page = rows.values.filter { it.seq!! > since }.sortedBy { it.seq }
            val first = page.take(3) // small pages to exercise paging
            return PullResponse(first, first.lastOrNull()?.seq ?: since, page.size > first.size)
        }
    }

    private class Device(ctx: android.content.Context, server: FakeServer) {
        val db = FuelDatabase.build(ctx, inMemory = true)
        val foods = FoodRepository(db, OpenFoodFactsClient())
        val plan = PlanRepository(db, foods)
        val sync = SyncEngine(SyncStore { db.openHelper.writableDatabase }, server, pageSize = 4)
    }

    private val server = FakeServer()
    private val phone = Device(ctx, server)
    private val tablet = Device(ctx, server)

    @After fun tearDown() { phone.db.close(); tablet.db.close() }

    @Test fun changesTravelBothWays() = runBlocking {
        phone.db.ensureSeeded()
        val skyr = phone.foods.createCustom("Skyr", null, Nutrients.of(Nutrient.ENERGY to 63.0), emptyList())
        val g = phone.foods.get(skyr)!!.gramUnit.id
        val day = LocalDate(2026, 11, 30)
        val entry = phone.plan.addSingle(day, MealSlot.LUNCH, PortionDraft(skyr, g, 150.0), eaten = true)

        val up = phone.sync.run()
        assertTrue(up.pushed >= 8, "history uploaded in pages: $up") // 5 slots, food, unit, entry, ingredient
        assertTrue(server.pushes >= 2)
        assertEquals(0, SyncStore { phone.db.openHelper.writableDatabase }.dirtyCount())

        val down = tablet.sync.run()
        assertTrue(entry in down.changedEntryIds)
        val onTablet = tablet.plan.entry(entry)!!
        assertEquals(150.0, onTablet.portions.single().amount)
        assertEquals("Skyr", onTablet.portions.single().food.name)

        // The tablet deletes the entry; the phone gets the tombstone, including the ingredient.
        tablet.plan.deleteEntry(entry)
        tablet.sync.run()
        val back = phone.sync.run()
        assertTrue(entry in back.changedEntryIds)
        assertNull(phone.plan.entry(entry))
        val left = phone.db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM entry_ingredient").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(0, left)
    }

    @Test fun ownRowsComingBackDoNotChangeAnything() = runBlocking {
        phone.db.ensureSeeded()
        phone.sync.run()
        val again = phone.sync.run()
        assertEquals(0, again.pushed)
        assertEquals(0, again.applied)
    }

    @Test fun theNewerEditWins() = runBlocking {
        phone.db.ensureSeeded()
        val id = phone.foods.createCustom("Oats", null, Nutrients.of(Nutrient.ENERGY to 370.0), emptyList())
        phone.sync.run(); tablet.sync.run()
        tablet.foods.updateCustom(id, "Oats (tablet)", null, Nutrients.of(Nutrient.ENERGY to 370.0))
        Thread.sleep(5)
        phone.foods.updateCustom(id, "Oats (phone)", null, Nutrients.of(Nutrient.ENERGY to 370.0))
        tablet.sync.run(); phone.sync.run(); tablet.sync.run()
        assertEquals("Oats (phone)", phone.foods.get(id)!!.name)
        assertEquals("Oats (phone)", tablet.foods.get(id)!!.name)
    }
}
