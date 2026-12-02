package dev.jandoant.fuel.core.domain

import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalFoodSearchTest {
    private val g = ServingUnit.grams("g", isDefault = true)
    private fun food(id: String, name: String, source: FoodSource = FoodSource.CUSTOM, verified: Boolean = false) =
        Food(id, name, null, null, source, Nutrients.ZERO, Nutrients.ZERO, false, listOf(g), verified = verified)

    private fun rank(own: List<Food>, builtIn: List<Food>, q: String) = LocalFoodSearch.rank(own, builtIn, q) { it.name }.map { it.id }

    @Test fun `verified foods are trusted like built-in foods`() {
        assertTrue(food("1", "Skyr", verified = true).isTrusted)
        assertTrue(food("2", "Skyr", FoodSource.OPEN_FOOD_FACTS, verified = true).isTrusted)
        assertTrue(food("3", "Apfel", FoodSource.BUILT_IN).isTrusted)
        assertFalse(food("4", "Skyr").isTrusted)
        assertFalse(food("5", "Skyr", FoodSource.OPEN_FOOD_FACTS).isTrusted)
    }

    @Test fun `only built-in foods can't be marked, they are verified already`() {
        assertTrue(food("1", "Skyr", FoodSource.OPEN_FOOD_FACTS).canBeVerified)
        assertTrue(food("2", "Skyr").canBeVerified)
        assertFalse(food("3", "Apfel", FoodSource.BUILT_IN).canBeVerified)
    }

    @Test fun `on a tie verified own foods come first, then built-in, then other own foods`() {
        val own = listOf(food("plain", "Apfel"), food("mine", "Apfel", FoodSource.OPEN_FOOD_FACTS, verified = true))
        val builtIn = listOf(food("usda", "Apfel", FoodSource.BUILT_IN))
        assertEquals(listOf("mine", "usda", "plain"), rank(own, builtIn, "apfel"))
    }

    @Test fun `a better match still wins over trust`() {
        val own = listOf(food("exact", "Apfel"))
        val builtIn = listOf(food("usda", "Apfelmus", FoodSource.BUILT_IN))
        assertEquals(listOf("exact", "usda"), rank(own, builtIn, "apfel"))
    }

    @Test fun `blank query keeps the trusted-first order`() {
        val own = listOf(food("a", "A"), food("b", "B", verified = true))
        assertEquals(listOf("b", "u", "a"), rank(own, listOf(food("u", "U", FoodSource.BUILT_IN)), " "))
    }
}
