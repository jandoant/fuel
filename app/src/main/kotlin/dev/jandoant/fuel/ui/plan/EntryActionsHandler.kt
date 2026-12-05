package dev.jandoant.fuel.ui.plan

import dev.jandoant.fuel.core.time.*
import dev.jandoant.fuel.UiMessages
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.data.repo.PlanRepository
import dev.jandoant.fuel.data.repo.toDraft
import dev.jandoant.fuel.ui.components.EntryActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * Shared implementation of [EntryActions] for every screen that shows plan entries. Navigation-type actions
 * (adding an ingredient) are forwarded to [onAddIngredient]; "Move" and "Copy" (one entry or a whole meal) open a
 * dialog via [transfer].
 */
class EntryActionsHandler(
    private val plan: PlanRepository,
    private val messages: UiMessages,
    private val scope: CoroutineScope,
    private val onAddIngredient: (PlanEntry) -> Unit,
) : EntryActions {

    val transfer = MutableStateFlow<TransferRequest?>(null)

    /** "Copy a meal from another day" into a meal of the shown day (decision #67). */
    val copyFrom = MutableStateFlow<CopyFromRequest?>(null)

    override fun toggleEaten(entry: PlanEntry) {
        scope.launch { plan.setEaten(entry.id, !entry.eaten) }
    }

    override fun changePortion(entry: PlanEntry, portion: Portion, unit: ServingUnit, amount: Double) {
        scope.launch { plan.updatePortion(portion.id, entry.id, unit, amount) }
    }

    override fun addIngredient(entry: PlanEntry) = onAddIngredient(entry)

    override fun removeIngredient(entry: PlanEntry, portion: Portion) {
        scope.launch {
            plan.removeIngredient(entry.id, portion.id)
            messages.show("Removed ${portion.food.name}", "Undo") { plan.addIngredient(entry.id, portion.toDraft()) }
        }
    }

    override fun saveToTemplate(entry: PlanEntry) {
        scope.launch {
            plan.saveEntryToTemplate(entry.id)
            messages.show("Template “${entry.name}” updated. Other planned entries keep their own amounts.")
        }
    }

    override fun delete(entry: PlanEntry) {
        scope.launch {
            plan.deleteEntry(entry.id)
            messages.show("Removed ${entry.title}", "Undo") {
                val ids = plan.copy(listOf(entry), entry.date)
                if (entry.eaten) ids.forEach { plan.setEaten(it, true) }
            }
        }
    }

    override fun move(entry: PlanEntry) { transfer.value = TransferRequest.moving(entry) }

    override fun copy(entry: PlanEntry) { transfer.value = TransferRequest.copying(listOf(entry), entry.title) }

    /** "Copy" on a meal header: every entry of that meal (decision #64). */
    fun copyMeal(slotName: String, entries: List<PlanEntry>) {
        if (entries.isNotEmpty()) transfer.value = TransferRequest.copying(entries, slotName)
    }

    /** Meal icon → "Copy a meal from another day": pick a day and meal, its entries come into [slot] of [toDate]. */
    fun copyMealFrom(toDate: LocalDate, slot: MealSlot) { copyFrom.value = CopyFromRequest(toDate, slot.id, slot.name) }

    fun dismissCopyFrom() { copyFrom.value = null }

    fun observeDay(date: LocalDate) = plan.observeDay(date)

    /** Copies every entry of [meal] (from [fromDate]) into the requested meal at once, planned, with Undo. */
    fun confirmCopyFrom(request: CopyFromRequest, meal: SourceMeal, fromDate: LocalDate, today: LocalDate) {
        copyFrom.value = null
        scope.launch {
            val ids = plan.copy(meal.entries, request.toDate, request.slotId)
            messages.show("Copied ${meal.slot.name.lowercase()} of ${dayLabel(fromDate, today).lowercase()} to ${request.slotName.lowercase()}", "Undo") { plan.deleteEntries(ids) }
        }
    }

    override fun setEstimate(entry: PlanEntry, estimate: Boolean) {
        scope.launch { plan.setEstimate(entry.id, estimate) }
    }

    fun dismissTransfer() { transfer.value = null }

    /**
     * Copies are new planned (not eaten) entries with their own ingredient copies, so nothing reaches Health
     * Connect until they are ticked. Undo deletes the copies. A single entry goes to the copy preview instead
     * ([openCopyPreview]: the add sheet for that day and meal with the amounts prefilled, decision #65).
     */
    fun confirmTransfer(request: TransferRequest, date: LocalDate, slotId: String, today: LocalDate, openCopyPreview: (PlanEntry, LocalDate, String) -> Unit) {
        transfer.value = null
        if (request.copy && request.entries.size == 1) { openCopyPreview(request.entries.single(), date, slotId); return }
        scope.launch {
            if (request.copy) {
                val ids = plan.copy(request.entries, date, slotId)
                messages.show("Copied ${request.title} to ${dayLabel(date, today).lowercase()}", "Undo") { plan.deleteEntries(ids) }
            } else request.entries.forEach { plan.moveEntry(it.id, date, slotId) }
        }
    }
}
