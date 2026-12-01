package dev.jandoant.fuel.core.food

import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.model.FoodQuality
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.UnitSource
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuiltInFoodsTest {
    private val all = BuiltInFoods.all

    @Test fun `keys names and row ids are unique`() {
        assertTrue(all.size >= 150, "${all.size} foods")
        assertEquals(all.size, all.map { it.key }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
        assertEquals(all.size, all.map { it.fdcId }.toSet().size)
        val unitIds = all.flatMap { f -> f.units.map { it.id } }
        assertEquals(unitIds.size, unitIds.toSet().size)
    }

    @Test fun `every food has energy and all macros and passes the plausibility check`() {
        for (f in all) {
            assertTrue(FoodQuality.isComplete(f.per100g), "${f.key} incomplete")
            assertEquals(emptyList(), FoodQuality.issues(f.per100g), f.key)
        }
        // USDA has no fibre value for lamb's lettuce; it stays unknown rather than 0. Every other food has one.
        assertEquals(listOf("lambslettuce"), all.filter { !it.per100g.has(Nutrient.FIBER) }.map { it.key })
    }

    @Test fun `units are the locked gram unit plus at most one default portion`() {
        for (f in all) {
            val u = f.units
            assertTrue(u.first().isGrams && u.first().source == UnitSource.BUILT_IN, f.key)
            assertEquals(1, u.count { it.isDefault }, f.key)
            assertTrue(u.drop(1).all { it.grams > 0 && it.source == UnitSource.REFERENCE }, f.key)
        }
    }

    @Test fun `apple matches USDA SR Legacy with carbohydrates net of fibre`() {
        val apple = assertNotNull(BuiltInFoods.byKey("apple"))
        assertEquals("Apfel, mit Schale, roh", apple.name)
        assertEquals(171688, apple.fdcId)
        val n = apple.per100g
        assertEquals(52.0, n.kcal)
        assertEquals(2.4, n.fiber)
        // USDA: 13.81 g carbohydrate by difference, which includes the 2.4 g fibre (EU labels list it separately).
        assertTrue(abs(n.carbs - 11.41) < 1e-9)
        assertEquals("piece (182 g)", apple.units.first { it.isDefault }.name)
    }

    @Test fun `salt comes from sodium`() {
        val feta = assertNotNull(BuiltInFoods.byKey("feta"))
        // USDA feta: 1,139 mg sodium → 2.85 g salt.
        assertTrue(abs(feta.per100g[Nutrient.SALT] - 2.848) < 0.01, "${feta.per100g[Nutrient.SALT]}")
    }

    @Test fun `carbohydrates are never below the sugars`() {
        // Kale: 4.42 g carbohydrate by difference − 4.1 g fibre = 0.32 g, but 0.99 g sugars were measured.
        val kale = assertNotNull(BuiltInFoods.byKey("kale")).per100g
        assertEquals(kale[Nutrient.SUGAR], kale.carbs)
    }

    @Test fun `unknown values stay unknown`() {
        val pollock = assertNotNull(BuiltInFoods.byKey("pollock"))
        assertTrue(!pollock.per100g.has(Nutrient.VITAMIN_C))
    }

    @Test fun `german search finds the plain food first`() {
        assertEquals("apple", BuiltInFoods.search("Apfel").first().key)
        assertEquals("banana", BuiltInFoods.search("Banane").first().key)
        assertEquals("carrot", BuiltInFoods.search("Möhre").first().key)
        assertEquals("egg", BuiltInFoods.search("Eier").first().key)
        assertEquals("chickenbreast", BuiltInFoods.search("hähnchenbrust").first().key)
        assertEquals("oats", BuiltInFoods.search("Haferflocken").first().key)
        assertTrue(BuiltInFoods.search("Kartoffel").take(2).map { it.key }.containsAll(listOf("potato", "potato_boiled")))
        assertTrue(BuiltInFoods.search("").isEmpty())
    }

    @Test fun `ids round trip and the food is marked trusted`() {
        val f = assertNotNull(BuiltInFoods.byFoodId("builtin-apple")).toFood()
        assertEquals("builtin-apple", f.id)
        assertEquals(FoodSource.BUILT_IN, f.source)
        assertTrue(f.isTrusted)
        assertNull(BuiltInFoods.byFoodId("00000000-0000-0000-0000-000000000012"))
    }
}
