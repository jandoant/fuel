package dev.jandoant.fuel.core.domain

import dev.jandoant.fuel.core.time.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SlotForTimeTest {
    private val defaults = MealSlot.DEFAULTS
    private val withExtra = defaults.map { if (it.isExtra) it.copy(enabled = true) else it }
    private fun t(h: Int, m: Int = 0) = localTime(h, m)

    @Test fun `windows by time of day`() {
        assertEquals(MealSlot.SNACKS, SlotForTime.pick(t(2), defaults)?.id)
        assertEquals(MealSlot.BREAKFAST, SlotForTime.pick(t(4), defaults)?.id)
        assertEquals(MealSlot.BREAKFAST, SlotForTime.pick(t(10, 29), defaults)?.id)
        assertEquals(MealSlot.LUNCH, SlotForTime.pick(t(10, 30), defaults)?.id)
        assertEquals(MealSlot.LUNCH, SlotForTime.pick(t(14, 29), defaults)?.id)
        assertEquals(MealSlot.SNACKS, SlotForTime.pick(t(14, 30), defaults)?.id)
        assertEquals(MealSlot.DINNER, SlotForTime.pick(t(17, 30), defaults)?.id)
        assertEquals(MealSlot.DINNER, SlotForTime.pick(t(21, 29), defaults)?.id)
        assertEquals(MealSlot.SNACKS, SlotForTime.pick(t(21, 30), defaults)?.id)
    }

    @Test fun `extra slot is never picked automatically`() {
        for (h in 0..23) assertEquals(false, SlotForTime.pick(t(h), withExtra)?.isExtra)
    }

    @Test fun `missing slot falls back to the first enabled one`() {
        val noSnacks = defaults.map { if (it.id == MealSlot.SNACKS) it.copy(enabled = false) else it }
        assertEquals(MealSlot.BREAKFAST, SlotForTime.pick(t(15), noSnacks)?.id)
        assertNull(SlotForTime.pick(t(15), emptyList()))
    }

    @Test fun `next cycles through enabled slots in display order`() {
        // Display order: Breakfast, Lunch, Dinner, Extra (after dinner), Snacks.
        val ids = generateSequence(MealSlot.BREAKFAST) { SlotForTime.next(it, withExtra)?.id }.take(6).toList()
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER, MealSlot.EXTRA, MealSlot.SNACKS, MealSlot.BREAKFAST), ids)
        assertEquals(MealSlot.LUNCH, SlotForTime.next(MealSlot.BREAKFAST, defaults)?.id)
        assertEquals(MealSlot.BREAKFAST, SlotForTime.next("unknown", defaults)?.id)
    }

    @Test fun `override holds only while the time window and day are unchanged`() {
        val day = LocalDate(2026, 11, 30)
        val o = SlotOverride(MealSlot.LUNCH, autoSlotId = MealSlot.SNACKS, date = day)
        assertEquals(MealSlot.LUNCH, SlotOverride.resolve(o, day, t(15), defaults)?.id)
        // Window moved on to dinner: back to automatic.
        assertEquals(MealSlot.DINNER, SlotOverride.resolve(o, day, t(18), defaults)?.id)
        // Next day, same window: automatic again.
        assertEquals(MealSlot.SNACKS, SlotOverride.resolve(o, day.plusDays(1), t(15), defaults)?.id)
        // Overridden slot was disabled meanwhile.
        val extra = SlotOverride(MealSlot.EXTRA, MealSlot.SNACKS, day)
        assertEquals(MealSlot.SNACKS, SlotOverride.resolve(extra, day, t(15), defaults)?.id)
        assertEquals(MealSlot.EXTRA, SlotOverride.resolve(extra, day, t(15), withExtra)?.id)
    }
}
