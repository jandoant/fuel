package dev.jandoant.fuel.web

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.model.MacroNumbers
import dev.jandoant.fuel.core.time.daysBetween
import dev.jandoant.fuel.core.time.plusDays
import dev.jandoant.fuel.core.time.minusDays
import dev.jandoant.fuel.core.time.today
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

fun dayLabel(d: LocalDate, now: LocalDate = today()): String {
    val plain = "${WEEKDAYS[d.dayOfWeek.ordinal]}, ${d.day} ${MONTHS[d.month.number - 1]}"
    return when (daysBetween(now, d)) {
        0L -> "Today · $plain"
        1L -> "Tomorrow · $plain"
        -1L -> "Yesterday · $plain"
        else -> plain
    }
}

@Composable
fun PlanScreen(
    state: AppState,
    date: LocalDate,
    onDate: (LocalDate) -> Unit,
    onAdd: (LocalDate, String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val db = state.db
    val entries = db.entries(date)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button("‹", { onDate(date.minusDays(1)) })
        T(dayLabel(date), size = 17, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (date != today()) Button("Today", { onDate(today()) })
        Button("›", { onDate(date.plusDays(1)) })
    }
    DayTotals(entries)
    db.slots.forEach { slot ->
        val inSlot = entries.filter { it.slotId == slot.id }.sortedBy { it.sortOrder }
        Card(padding = 14.dp) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                T(slot.name, size = 16, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (inSlot.isNotEmpty()) T("${MacroNumbers.sum(inSlot.map { it.numbers }).kcal} kcal", size = 13, weight = FontWeight.SemiBold, color = C.Muted)
            }
            inSlot.forEach { e -> EntryRow(e, { state.write(state.db.setEaten(e.id, !e.eaten, state.now())) }) { onOpen(e.id) } }
            Column(Modifier.padding(top = 6.dp)) { DashedRow("+ Add to ${slot.name}") { onAdd(date, slot.id) } }
        }
    }
    entries.filter { e -> db.slots.none { it.id == e.slotId } }.takeIf { it.isNotEmpty() }?.let { other ->
        Card(padding = 14.dp) {
            T("Other", size = 16, weight = FontWeight.Bold)
            other.forEach { e -> EntryRow(e, { state.write(state.db.setEaten(e.id, !e.eaten, state.now())) }) { onOpen(e.id) } }
        }
    }
}

@Composable
private fun DayTotals(entries: List<PlanEntry>) {
    val eaten = MacroNumbers.sum(entries.filter { it.eaten }.map { it.numbers })
    val planned = MacroNumbers.sum(entries.map { it.numbers })
    Card {
        Row(verticalAlignment = Alignment.Bottom) {
            T("${eaten.kcal}", size = 28, weight = FontWeight.ExtraBold, color = C.Accent)
            T(" kcal eaten", size = 14, weight = FontWeight.SemiBold, color = C.Muted, modifier = Modifier.padding(bottom = 4.dp))
            T("   ${planned.kcal} planned", size = 14, weight = FontWeight.SemiBold, color = C.Subtle, modifier = Modifier.padding(bottom = 4.dp))
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MacroTotal("Protein", eaten.protein, planned.protein, C.Protein)
            MacroTotal("Fat", eaten.fat, planned.fat, C.Fat)
            MacroTotal("Carbs", eaten.carbs, planned.carbs, C.Carbs)
            MacroTotal("Fiber", eaten.fiber, planned.fiber, C.Fiber)
        }
    }
}

@Composable
private fun MacroTotal(label: String, eaten: Int, planned: Int, color: androidx.compose.ui.graphics.Color) {
    Column {
        T(label, size = 12, weight = FontWeight.SemiBold, color = C.Muted)
        Row(verticalAlignment = Alignment.Bottom) {
            T("$eaten", size = 16, weight = FontWeight.ExtraBold, color = color)
            T(" / $planned g", size = 12, weight = FontWeight.SemiBold, color = C.Subtle)
        }
    }
}

@Composable
fun EntryRow(e: PlanEntry, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        EatenBox(e.eaten, onToggle)
        Column(Modifier.weight(1f).padding(start = 10.dp).clickable(onClick = onOpen)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.isRecipe) T("Recipe  ", size = 11, weight = FontWeight.Bold, color = C.Recipe)
                T((if (e.estimate) "~ " else "") + e.title, weight = FontWeight.SemiBold, maxLines = 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                T(e.amountText, size = 12, color = C.Muted)
                Macros(e.numbers, size = 11)
            }
        }
        T(if (e.hasMissingValues) "? kcal" else "${e.numbers.kcal} kcal", size = 14, weight = FontWeight.Bold,
            color = if (e.eaten) C.Ink else C.Muted, modifier = Modifier.clickable(onClick = onOpen))
    }
}
