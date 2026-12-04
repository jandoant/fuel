package dev.jandoant.fuel.ui

import dev.jandoant.fuel.core.time.*
import dev.jandoant.fuel.core.domain.EntryKind
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.ui.addfood.FoodItem
import dev.jandoant.fuel.ui.plan.TransferRequest
import kotlinx.datetime.LocalDate
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Decision #64: copy entries and meals, and recent foods at their last amount. */
class CopyAndRecentTest {
    private val today = LocalDate.of(2026, 12, 4)
    private val g = ServingUnit.grams("g", isDefault = true)
    private val cup = ServingUnit("cup", "Becher (150 g)", 150.0, 0.5, 0.5, 10.0, false, dev.jandoant.fuel.core.model.UnitSource.USER)
    private val skyr = Food("1", "Skyr", null, null, FoodSource.CUSTOM, Nutrients.of(Nutrient.ENERGY to 60.0), Nutrients.ZERO, false, listOf(g, cup))

    private fun entry(id: String, date: LocalDate, slot: String = "breakfast", eaten: Boolean = false) =
        PlanEntry(id, date, slot, EntryKind.SINGLE, "Skyr", null, listOf(Portion("p$id", skyr, g, 250.0)), eaten, 0, null)

    @Test fun `moving starts on the entry's own day`() {
        val r = TransferRequest.moving(entry("1", today.minusDays(2)))
        assertFalse(r.copy)
        assertEquals(today.minusDays(2), TransferRequest.initialDate(r, today))
    }

    @Test fun `copying from another day starts on today`() {
        val r = TransferRequest.copying(listOf(entry("1", today.minusDays(1))), "Skyr")
        assertEquals(today, TransferRequest.initialDate(r, today))
    }

    @Test fun `copying from today starts on tomorrow`() {
        val r = TransferRequest.copying(listOf(entry("1", today)), "Skyr")
        assertEquals(today.plusDays(1), TransferRequest.initialDate(r, today))
    }

    @Test fun `a meal copy keeps every entry and its slot`() {
        val meal = listOf(entry("1", today, "lunch", eaten = true), entry("2", today, "lunch"))
        val r = TransferRequest.copying(meal, "Lunch")
        assertTrue(r.copy)
        assertEquals(2, r.entries.size)
        assertEquals("lunch", r.fromSlot)
        assertEquals("Lunch", r.title)
    }

    @Test fun `a food without history starts at its default serving`() {
        val p = FoodItem.Single(skyr).defaultPortion
        assertEquals(g, p.unit)
        assertEquals("100 g", p.label)
    }

    @Test fun `a recent food starts at the amount it was last added with`() {
        val p = FoodItem.Single(skyr, Portion("old", skyr, cup, 1.5)).defaultPortion
        assertEquals(cup, p.unit)
        assertEquals(1.5, p.amount)
        assertEquals("1.5 Becher", p.label)
        assertEquals(dev.jandoant.fuel.core.sync.Ids.NEW, p.id)
    }
}
