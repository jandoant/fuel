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
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The SQLite triggers record every change of a synced table (milestone S2). */
@RunWith(AndroidJUnit4::class)
class SyncTrackingTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = FuelDatabase.build(ctx, inMemory = true)
    private val sql get() = db.openHelper.writableDatabase

    @After fun tearDown() = db.close()

    private fun meta(): List<List<String>> = sql.query("SELECT tbl, rowId, deleted, dirty, updatedAt FROM sync_meta ORDER BY updatedAt").use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).map { c.getString(it) }) }
    }

    @Test fun insertsUpdatesAndDeletesAreTracked() = runBlocking {
        db.ensureSeeded()
        val foods = FoodRepository(db, OpenFoodFactsClient())
        val plan = PlanRepository(db, foods)
        val food = foods.createCustom("Skyr", null, Nutrients.of(Nutrient.ENERGY to 63.0), emptyList())
        val g = foods.get(food)!!.gramUnit.id
        val entry = plan.addSingle(LocalDate(2026, 11, 30), MealSlot.LUNCH, PortionDraft(food, g, 150.0))

        val rows = meta()
        assertTrue(rows.any { it[0] == "meal_slot" && it[1] == MealSlot.BREAKFAST }, "seeded slots: $rows")
        assertTrue(rows.any { it[0] == "food" && it[1] == food && it[2] == "0" && it[3] == "1" })
        assertTrue(rows.any { it[0] == "plan_entry" && it[1] == entry })
        val stamps = rows.map { it[4].toLong() }
        assertEquals(stamps.distinct().size, stamps.size, "hybrid clock gives every change its own stamp")

        plan.deleteEntry(entry)
        val after = meta()
        assertTrue(after.any { it[0] == "plan_entry" && it[1] == entry && it[2] == "1" }, "tombstone: $after")
        assertTrue(after.any { it[0] == "entry_ingredient" && it[2] == "1" }, "cascade delete leaves a tombstone too")
    }

    @Test fun rowsFromTheServerAreNotMarkedAsLocalChanges() = runBlocking {
        db.openHelper.writableDatabase // opens and installs the triggers
        sql.execSQL("UPDATE sync_state SET applyingRemote = 1")
        sql.execSQL("INSERT INTO phase(id, name, startDate, startingMaintenance, scaleHistoryOnly) VALUES ('p', 'P', 1, 2500.0, 0)")
        sql.execSQL("UPDATE sync_state SET applyingRemote = 0")
        assertTrue(meta().none { it[0] == "phase" })
    }
}
