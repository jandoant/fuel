package dev.jandoant.fuel.web

import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.sync.Ids
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DbTest {
    private val day = LocalDate(2026, 12, 1)
    private var clock = 1_000_000L

    private fun Db.write(drafts: List<Draft>): Db =
        apply(drafts.mapIndexed { i, d -> Row(d.tbl, d.id, clock++ + i, "web", d.data == null, d.data ?: columns()) })

    private fun withFood(): Pair<Db, String> {
        val db = Db().write(Db().createFood("Skyr", null, Nutrients.of(Nutrient.ENERGY to 63.0, Nutrient.PROTEIN to 11.0), "cup" to 150.0, clock))
        return db to db.visibleFoods.single().id
    }

    @Test
    fun createdFoodHasGramAndDefaultServingUnit() {
        val (db, id) = withFood()
        val food = db.catalog.getValue(id)
        assertEquals(listOf("g", "cup"), food.units.map { it.name })
        assertEquals("cup", food.defaultUnit.name)
        assertEquals(63.0, food.per100g.kcal)
        // Booleans travel as 0/1, like the phone's SQLite columns.
        assertEquals("0", db.row(Tables.FOOD, id)!!.data["hidden"].toString())
    }

    @Test
    fun singleEntryNumbersAndEatenToggle() {
        val (db0, id) = withFood()
        val food = db0.catalog.getValue(id)
        var db = db0.write(db0.addSingle(day, "breakfast", food, food.defaultUnit, 1.0, eaten = false, now = clock))
        val e = db.entries(day).single()
        assertEquals(95, e.numbers.kcal) // 150 g × 63 kcal / 100 g = 94.5 → 95
        assertFalse(e.eaten)
        db = db.write(db.setEaten(e.id, true, clock))
        assertTrue(db.entries(day).single().eaten)
        assertNotNull(db.catalog.getValue(id).lastUsed)
    }

    @Test
    fun recipeIsPlannedAsIndependentCopy() {
        val (db0, id) = withFood()
        val food = db0.catalog.getValue(id)
        val recipeId = Ids.newId(clock)
        var db = db0.apply(listOf(
            Row(Tables.RECIPE, recipeId, clock++, "phone", false, columns("id" to recipeId, "name" to "Bowl", "tags" to "BREAKFAST", "favourite" to 0, "createdAt" to 1L)),
            Row(Tables.RECIPE_INGREDIENT, "ri1", clock++, "phone", false, columns("id" to "ri1", "recipeId" to recipeId, "foodId" to id, "unitId" to food.gramUnit.id, "amount" to 200.0, "sortOrder" to 0)),
        ))
        val template = db.recipes.single()
        db = db.write(db.addRecipe(day, "lunch", template, eaten = false, now = clock))
        val entry = db.entries(day).single()
        assertTrue(entry.isRecipe)
        assertEquals(126, entry.numbers.kcal)
        assertFalse(entry.edited)
        assertTrue(entry.portions.single().id != "ri1")
        // Changing the planned copy never changes the template.
        db = db.write(db.updatePortion(entry.id, entry.portions.single().id, food.gramUnit, 100.0, clock))
        assertEquals(200.0, db.recipes.single().ingredients.single().amount)
        assertTrue(db.entries(day).single().edited)
    }

    @Test
    fun deleteRemovesEntryAndIngredientsAndOlderCopyCannotComeBack() {
        val (db0, id) = withFood()
        val food = db0.catalog.getValue(id)
        var db = db0.write(db0.addSingle(day, "dinner", food, food.gramUnit, 100.0, eaten = true, now = clock))
        val e = db.entries(day).single()
        val old = db.row(Tables.ENTRY, e.id)!!
        db = db.write(db.deleteEntry(e.id))
        assertTrue(db.entries(day).isEmpty())
        assertTrue(db.live(Tables.ENTRY_INGREDIENT).isEmpty())
        db = db.apply(listOf(old))
        assertNull(db.entry(e.id))
    }

    @Test
    fun lastWriteWinsWithDeviceTieBreak() {
        val a = Row(Tables.FOOD, "f", 10, "a", false, columns("name" to "A"))
        val b = Row(Tables.FOOD, "f", 10, "b", false, columns("name" to "B"))
        assertEquals("B", Db().apply(listOf(a)).apply(listOf(b)).row(Tables.FOOD, "f")!!.data.str("name"))
        assertEquals("B", Db().apply(listOf(b)).apply(listOf(a)).row(Tables.FOOD, "f")!!.data.str("name"))
    }

    @Test
    fun openFoodFactsEditsBecomeOverrides() {
        val db0 = Db().apply(listOf(Row(Tables.FOOD, "off", 1, "phone", false, columns(
            "id" to "off", "name" to "Oats", "source" to "OPEN_FOOD_FACTS", "nutrientsJson" to """{"ENERGY":370.0,"PROTEIN":13.0}""",
            "overridesJson" to "{}", "favourite" to 0, "createdAt" to 1L, "hidden" to 0,
        ))))
        val db = db0.write(db0.updateFood("off", "ignored", null, Nutrients.of(Nutrient.ENERGY to 370.0, Nutrient.PROTEIN to 13.0, Nutrient.FIBER to 10.0)))
        val food = db.catalog.getValue("off")
        assertEquals("Oats", food.name)
        assertEquals(mapOf(Nutrient.FIBER to 10.0), food.overrides.values)
        assertEquals(10.0, food.per100g.fiber)
    }

    @Test
    fun formatOneBackupGetsLegacyIdsAndSqliteBooleans() {
        val text = """{"format":1,"createdAt":5000,"settings":{},
            "foods":[{"id":12,"name":"Egg","source":"CUSTOM","nutrientsJson":"{\"ENERGY\":155.0}","favourite":true,"createdAt":1}],
            "units":[{"id":3,"foodId":12,"name":"g","grams":1.0,"step":10.0,"min":1.0,"max":2000.0,"isDefault":true,"source":"BUILT_IN","sortOrder":0}],
            "recipes":[],"recipeIngredients":[],"slots":[],
            "entries":[{"id":7,"date":20423,"slotId":"breakfast","kind":"RECIPE","name":"Eggs","templateId":4,"eaten":true,"sortOrder":0,
                        "templateSnapshotJson":"[{\"f\":12,\"u\":3,\"a\":2.0}]","updatedAt":1}],
            "entryIngredients":[{"id":9,"entryId":7,"foodId":12,"unitId":3,"amount":120.0,"sortOrder":0}],
            "measurements":[],"garmin":[{"date":20423,"totalKcal":2500.0,"activeKcal":500.0,"origin":"garmin"}],
            "phases":[],"snapshots":[{"date":1}],"forecasts":[]}"""
        val r = BackupImport.parse(text, "web")
        val byTbl = r.rows.groupBy { it.tbl }
        val food = byTbl.getValue(Tables.FOOD).single()
        assertEquals(Ids.legacyId(12), food.id)
        assertEquals("1", food.data["favourite"].toString())
        assertEquals("0", food.data["hidden"].toString())
        assertEquals(5000L, food.updatedAt)
        val entry = byTbl.getValue(Tables.ENTRY).single()
        assertEquals(Ids.legacyId(4), entry.data.str("templateId"))
        assertEquals(Ids.legacyId(12), Db.decodeKeys(entry.data.str("templateSnapshotJson")!!)!!.single().foodId)
        assertEquals("0", entry.data["estimate"].toString())
        assertEquals(Ids.legacyId(7), byTbl.getValue(Tables.ENTRY_INGREDIENT).single().data.str("entryId"))
        assertEquals("20423", byTbl.getValue(Tables.GARMIN).single().id)
        assertNull(byTbl["model_snapshot"])
        // The imported rows read back as a working plan.
        val db = Db().apply(r.rows)
        assertEquals(186, db.entries(LocalDate.fromEpochDays(20423)).single().numbers.kcal)
    }
}
