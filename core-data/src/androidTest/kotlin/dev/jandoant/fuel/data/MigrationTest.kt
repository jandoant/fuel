package dev.jandoant.fuel.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jandoant.fuel.core.domain.PortionKey
import dev.jandoant.fuel.core.sync.Ids
import dev.jandoant.fuel.data.db.DbJson
import dev.jandoant.fuel.data.db.FuelDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

/** v2 → v3 (milestone S2): numbers become legacy text ids everywhere, nothing is lost. v3 → v4: verified foods. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), FuelDatabase::class.java)

    @Test fun textIdsKeepEveryRowAndReference() {
        helper.createDatabase(name, 2).apply {
            execSQL("INSERT INTO food(id, name, source, nutrientsJson, overridesJson, favourite, createdAt, hidden) VALUES (5, 'Skyr', 'CUSTOM', '{\"ENERGY\":63.0}', '{}', 0, 1, 0)")
            execSQL("INSERT INTO serving_unit(id, foodId, name, grams, step, min, max, isDefault, source, sortOrder) VALUES (9, 5, 'g', 1.0, 10.0, 1.0, 2000.0, 1, 'BUILT_IN', 0)")
            execSQL("INSERT INTO recipe(id, name, tags, favourite, createdAt) VALUES (2, 'Bowl', '', 0, 1)")
            execSQL("INSERT INTO recipe_ingredient(id, recipeId, foodId, unitId, amount, sortOrder) VALUES (3, 2, 5, 9, 150.0, 0)")
            execSQL("INSERT INTO plan_entry(id, date, slotId, kind, name, templateId, eaten, sortOrder, templateSnapshotJson, updatedAt, estimate) VALUES (40, 20000, 'lunch', 'RECIPE', 'Bowl', 2, 1, 0, '[{\"f\":5,\"u\":9,\"a\":150.0}]', 1, 0)")
            execSQL("INSERT INTO entry_ingredient(id, entryId, foodId, unitId, amount, sortOrder) VALUES (41, 40, 5, 9, 150.0, 0)")
            execSQL("INSERT INTO measurement(id, time, type, value, origin) VALUES (7, 1000, 'WEIGHT', 78.4, 'x')")
            execSQL("INSERT INTO garmin_energy(date, totalKcal, activeKcal, origin) VALUES (20000, 2700.0, 500.0, 'g')")
            execSQL("INSERT INTO phase(id, name, startDate, startingMaintenance, scaleHistoryOnly) VALUES (1, 'Phase 1', 20000, 2600.0, 0)")
            execSQL("INSERT INTO model_snapshot(date, phaseId, maintenance, maintenanceSd, targetHeld) VALUES (20000, 1, 2600.0, 100.0, 0)")
            close()
        }

        val db = helper.runMigrationsAndValidate(name, 3, true)

        fun one(sql: String): List<String?> = db.query(sql).use { c ->
            c.moveToFirst()
            (0 until c.columnCount).map { c.getString(it) }
        }
        val L = Ids::legacyId
        assertEquals(listOf(L(5)), one("SELECT id FROM food"))
        assertEquals(listOf(L(9), L(5)), one("SELECT id, foodId FROM serving_unit"))
        assertEquals(listOf(L(3), L(2), L(5), L(9)), one("SELECT id, recipeId, foodId, unitId FROM recipe_ingredient"))
        assertEquals(listOf(L(40), L(2)), one("SELECT id, templateId FROM plan_entry"))
        assertEquals(listOf(L(41), L(40), L(5), L(9)), one("SELECT id, entryId, foodId, unitId FROM entry_ingredient"))
        assertEquals(listOf(L(7)), one("SELECT id FROM measurement"))
        assertEquals(listOf("20000"), one("SELECT date FROM garmin_energy"))
        assertEquals(listOf(L(1)), one("SELECT phaseId FROM model_snapshot"))
        assertEquals(
            listOf(PortionKey(L(5), L(9), 150.0)),
            DbJson.decodeKeys(one("SELECT templateSnapshotJson FROM plan_entry").single()!!),
        )
        assertEquals(listOf("0"), one("SELECT COUNT(*) FROM pragma_foreign_key_check"))
        db.close()
    }

    @Test fun verifiedFlagStartsOffForExistingFoods() {
        helper.createDatabase(name, 3).apply {
            execSQL("INSERT INTO food(id, name, source, nutrientsJson, overridesJson, favourite, createdAt, hidden) VALUES ('a', 'Skyr', 'CUSTOM', '{}', '{}', 0, 1, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, FuelDatabase.MIGRATION_3_4)
        db.query("SELECT verified FROM food WHERE id = 'a'").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.close()
    }
}
