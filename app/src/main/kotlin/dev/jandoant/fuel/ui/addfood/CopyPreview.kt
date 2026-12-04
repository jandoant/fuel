package dev.jandoant.fuel.ui.addfood

import dev.jandoant.fuel.core.sync.Ids
import dev.jandoant.fuel.core.time.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.jandoant.fuel.AppContainer
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.DaySummaries
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.ui.nav.fuelViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** Which entry to copy, and where to (decision #65). */
data class CopyTarget(val entryId: String, val date: LocalDate, val slotId: String)

/** Keeps an open copy preview across rotation. */
val CopyTargetSaver: androidx.compose.runtime.saveable.Saver<CopyTarget?, Any> = androidx.compose.runtime.saveable.listSaver(
    save = { t -> if (t == null) emptyList() else listOf(t.entryId, t.date.toEpochDay().toString(), t.slotId) },
    restore = { l -> if (l.size == 3) CopyTarget(l[0] as String, LocalDate.ofEpochDay((l[1] as String).toLong()), l[2] as String) else null },
)

/**
 * Copy preview shown straight over the current screen (Today, Plan, Calendar): the entry's foods with the copied
 * amounts prefilled and editable, and the effect on the target day. Nothing is written until "Copy".
 */
@Composable
fun CopyPreviewSheet(target: CopyTarget, onDismiss: () -> Unit, onFillIn: (String) -> Unit) {
    val vm = fuelViewModel(key = "copy-$target") { c -> CopyPreviewViewModel(c, target) }
    val s by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val st = s ?: return
    AddSheetContent(
        st.sheet, busy, st.destination, st.effect, null,
        onChange = vm::changePortion,
        onAdd = { vm.copy(onDismiss) },
        onClose = onDismiss,
        onFillIn = { id -> onDismiss(); onFillIn(id) },
    )
}

data class CopyPreviewState(val sheet: AddSheet, val destination: String, val effect: Pair<dev.jandoant.fuel.core.model.DaySummary, dev.jandoant.fuel.core.model.DaySummary>?)

@OptIn(ExperimentalCoroutinesApi::class)
class CopyPreviewViewModel(private val c: AppContainer, private val target: CopyTarget) : ViewModel() {
    private val sheet = MutableStateFlow<AddSheet?>(null)
    private val destination = MutableStateFlow("")
    val busy = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            val e = c.plan.entry(target.entryId) ?: return@launch
            val slot = c.plan.slots.first().firstOrNull { it.id == target.slotId }
            destination.value = "${slot?.name ?: "Plan"} · ${AddFoodViewModel.dayWord(target.date, LocalDate.now())}"
            sheet.value = AddSheet(e.title, null, e.portions.map { it.copy(id = Ids.NEW) }, copyOf = e)
        }
    }

    val state: StateFlow<CopyPreviewState?> = combine(sheet, destination, c.plan.observeDay(target.date), c.model.state) { sh, dest, entries, model ->
        sh ?: return@combine null
        val effect = DaySummaries.effect(entries.map { it.plannedItem }, sh.numbers, model?.zoneFor(target.date), model?.targetsFor(target.date))
        CopyPreviewState(sh, dest, effect)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun changePortion(index: Int, unit: ServingUnit, amount: Double) {
        val s = sheet.value ?: return
        sheet.value = s.copy(portions = s.portions.mapIndexed { i, p -> if (i == index) p.copy(unit = unit, amount = Amounts.clamp(amount, unit)) else p })
    }

    /** A copy keeps the entry's kind, name, template link and "Uncertain" tag; only the amounts may change. */
    fun copy(onDone: () -> Unit) {
        val s = sheet.value ?: return
        val source = s.copyOf ?: return
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            val ids = c.plan.copy(listOf(source.copy(portions = s.portions)), target.date, target.slotId)
            busy.value = false
            c.messages.show("Copied ${s.title} to ${destination.value}", "Undo") { c.plan.deleteEntries(ids) }
            onDone()
        }
    }
}
