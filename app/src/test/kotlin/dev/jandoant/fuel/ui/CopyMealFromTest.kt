package dev.jandoant.fuel.ui

import dev.jandoant.fuel.core.time.*
import dev.jandoant.fuel.core.domain.EntryKind
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.ui.plan.CopyFromRequest
import dev.jandoant.fuel.ui.plan.SourceMeal
import kotlinx.datetime.LocalDate
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Decision #67: copy a meal from another day into the meal whose icon was tapped. */
class CopyMealFromTest {
    private val day = LocalDate.of(2026, 12, 5)
    private val g = ServingUnit.grams("g", isDefault = true)
    private val skyr = Food("1", "Skyr", null, null, FoodSource.CUSTOM, Nutrients.of(Nutrient.ENERGY to 60.0), Nutrients.ZERO, false, listOf(g))
    private val slots = listOf(
        MealSlot("breakfast", "Breakfast", 0, true, false),
        MealSlot("lunch", "Lunch", 1, true, false),
        MealSlot("extra", "Pre-workout", 2, false, true),
        MealSlot("dinner", "Dinner", 3, true, false),
    )

    private fun entry(id: String, slot: String, order: Int = 0, grams: Double = 100.0) =
        PlanEntry(id, day.minusDays(1), slot, EntryKind.SINGLE, "Skyr", null, listOf(Portion("p$id", skyr, g, grams)), false, order, null)

    @Test fun `the source day starts on the day before the target day`() {
        assertEquals(day.minusDays(1), CopyFromRequest(day, "lunch", "Lunch").initialSourceDate)
    }

    @Test fun `only meals with entries are offered, in slot order, switched-off slots included`() {
        val meals = SourceMeal.of(listOf(entry("1", "dinner"), entry("2", "extra"), entry("3", "breakfast")), slots)
        assertEquals(listOf("breakfast", "extra", "dinner"), meals.map { it.slot.id })
    }

    @Test fun `a meal keeps all its entries in their order and sums their calories`() {
        val meal = SourceMeal.of(listOf(entry("b", "lunch", 1, 200.0), entry("a", "lunch", 0, 100.0)), slots).single()
        assertEquals(listOf("a", "b"), meal.entries.map { it.id })
        assertEquals(180, meal.numbers.kcal)
    }

    @Test fun `the same meal is picked by default, else the first one of that day`() {
        val meals = SourceMeal.of(listOf(entry("1", "breakfast"), entry("2", "dinner")), slots)
        assertEquals("dinner", SourceMeal.defaultSlot(meals, "dinner"))
        assertEquals("breakfast", SourceMeal.defaultSlot(meals, "lunch"))
        assertNull(SourceMeal.defaultSlot(emptyList(), "lunch"))
    }
}
