package dev.jandoant.fuel.core.domain

import dev.jandoant.fuel.core.time.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/**
 * Which meal slot a quick add (home screen widget) goes to, by time of day (decision #44).
 *
 * Fixed windows: 04:00–10:29 Breakfast, 10:30–14:29 Lunch, 14:30–17:29 Snacks, 17:30–21:29 Dinner, otherwise Snacks.
 * The optional Extra slot is never picked automatically (its time depends on the day); it is reachable by
 * cycling through the slots on the widget.
 */
object SlotForTime {
    private val BREAKFAST_FROM = localTime(4, 0)
    private val LUNCH_FROM = localTime(10, 30)
    private val SNACKS_FROM = localTime(14, 30)
    private val DINNER_FROM = localTime(17, 30)
    private val LATE_FROM = localTime(21, 30)

    /** Slot id for [time] by the fixed windows, ignoring which slots exist. */
    fun windowSlot(time: LocalTime): String = when {
        time < BREAKFAST_FROM -> MealSlot.SNACKS
        time < LUNCH_FROM -> MealSlot.BREAKFAST
        time < SNACKS_FROM -> MealSlot.LUNCH
        time < DINNER_FROM -> MealSlot.SNACKS
        time < LATE_FROM -> MealSlot.DINNER
        else -> MealSlot.SNACKS
    }

    /** The enabled slot for [time]; falls back to the first enabled slot if the window's slot is missing. */
    fun pick(time: LocalTime, slots: List<MealSlot>): MealSlot? {
        val enabled = slots.filter { it.enabled }.sortedBy { it.order }
        val id = windowSlot(time)
        return enabled.firstOrNull { it.id == id } ?: enabled.firstOrNull()
    }

    /** The enabled slot after [currentId] in display order, wrapping around. */
    fun next(currentId: String?, slots: List<MealSlot>): MealSlot? {
        val enabled = slots.filter { it.enabled }.sortedBy { it.order }
        if (enabled.isEmpty()) return null
        val i = enabled.indexOfFirst { it.id == currentId }
        return enabled[(i + 1).mod(enabled.size)]
    }
}

/**
 * A slot the user picked by hand on the widget. It holds only while the time-based slot is still the one it was
 * picked against, on the same day — so a manual "Lunch" at 14:20 does not stick into the evening.
 */
data class SlotOverride(val slotId: String, val autoSlotId: String, val date: LocalDate) {
    fun isValid(now: LocalDate, autoNow: String?): Boolean = now == date && autoNow == autoSlotId

    companion object {
        /** The slot the widget shows: a still-valid override, else the time-based slot. */
        fun resolve(override: SlotOverride?, date: LocalDate, time: LocalTime, slots: List<MealSlot>): MealSlot? {
            val auto = SlotForTime.pick(time, slots)
            val manual = override?.takeIf { it.isValid(date, auto?.id) }
                ?.let { o -> slots.firstOrNull { it.id == o.slotId && it.enabled } }
            return manual ?: auto
        }
    }
}
