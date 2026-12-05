package dev.jandoant.fuel.ui.plan

import dev.jandoant.fuel.core.time.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.model.MacroNumbers
import dev.jandoant.fuel.ui.components.FuelIcons
import dev.jandoant.fuel.ui.components.IconButton44
import dev.jandoant.fuel.ui.theme.FuelColors
import dev.jandoant.fuel.ui.theme.FuelShapes
import dev.jandoant.fuel.ui.theme.FuelType
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

/** "Copy a meal from another day" into one meal of [toDate] (decision #67). */
data class CopyFromRequest(val toDate: LocalDate, val slotId: String, val slotName: String) {
    /** The source day starts on the day before the target day, like the "Other days" tab of Add food. */
    val initialSourceDate: LocalDate get() = toDate.minusDays(1)
}

/** One meal of the source day that can be copied: a slot that has entries on that day. */
data class SourceMeal(val slot: MealSlot, val entries: List<PlanEntry>) {
    val numbers: MacroNumbers get() = MacroNumbers.sum(entries.map { it.numbers })

    companion object {
        /** Meals with entries, in slot order (a slot that is switched off still shows if it has entries). */
        fun of(entries: List<PlanEntry>, slots: List<MealSlot>): List<SourceMeal> {
            val order = slots.withIndex().associate { (i, s) -> s.id to i }
            return entries.groupBy { it.slotId }
                .map { (id, es) -> SourceMeal(slots.firstOrNull { it.id == id } ?: MealSlot(id, id, 99, enabled = false, isExtra = false), es.sortedBy { it.sortOrder }) }
                .sortedBy { order[it.slot.id] ?: 99 }
        }

        /** The same meal as the target when the source day has it, else the first meal of that day. */
        fun defaultSlot(meals: List<SourceMeal>, targetSlot: String): String? =
            (meals.firstOrNull { it.slot.id == targetSlot } ?: meals.firstOrNull())?.slot?.id
    }
}

/**
 * Pick a day and one of its meals, and copy every entry of it into the meal that was tapped. Copies are planned,
 * not eaten, and are written at once with Undo, like copying a whole meal to another day (decisions #64, #65).
 */
@Composable
fun CopyMealFromDialog(
    request: CopyFromRequest,
    slots: List<MealSlot>,
    today: LocalDate,
    observeDay: (LocalDate) -> Flow<List<PlanEntry>>,
    onConfirm: (SourceMeal, LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    var date by remember(request) { mutableStateOf(request.initialSourceDate) }
    val dayEntries by remember(date) { observeDay(date) }.collectAsState(initial = null)
    val meals = remember(dayEntries, slots) { dayEntries?.let { SourceMeal.of(it, slots) } }
    var picked by remember(request, date) { mutableStateOf<String?>(null) }
    val selected = meals?.firstOrNull { it.slot.id == (picked ?: SourceMeal.defaultSlot(meals, request.slotId)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FuelColors.Surface,
        title = { Text("Copy into ${request.slotName}", style = FuelType.SectionHeading) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${dayLabel(request.toDate, today)} · pick a meal from another day", style = FuelType.Meta, color = FuelColors.Muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton44(FuelIcons.BACK, "Previous day", { date = date.minusDays(1) })
                    Text(dayLabel(date, today), style = FuelType.BodyStrong, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    IconButton44(FuelIcons.FORWARD, "Next day", { date = date.plusDays(1) })
                }
                if (meals != null && meals.isEmpty()) Text("Nothing planned on that day.", style = FuelType.Small, color = FuelColors.Muted, modifier = Modifier.padding(vertical = 8.dp))
                meals?.forEach { m ->
                    val on = m.slot.id == selected?.slot?.id
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(FuelShapes.Item)
                            .background(if (on) FuelColors.AccentBg else Color.Transparent)
                            .clickable(role = Role.RadioButton) { picked = m.slot.id }.padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.slot.name, style = FuelType.BodyStrong, color = if (on) FuelColors.AccentDeep else FuelColors.Ink, modifier = Modifier.weight(1f))
                            Text("${m.numbers.kcal} kcal", style = FuelType.Small, color = FuelColors.Ink)
                        }
                        Text(m.entries.joinToString { it.title }, style = FuelType.Meta, color = FuelColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text("Copies are planned, not eaten. Tick them when you eat them.", style = FuelType.Meta, color = FuelColors.Muted)
            }
        },
        confirmButton = {
            TextButton({ selected?.let { onConfirm(it, date) } }, enabled = selected != null) {
                Text(if (selected != null) "Copy · ${selected.numbers.kcal} kcal" else "Copy", color = if (selected != null) FuelColors.AccentText else FuelColors.Muted, style = FuelType.BodyStrong)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = FuelColors.Muted, style = FuelType.Body) } },
    )
}
