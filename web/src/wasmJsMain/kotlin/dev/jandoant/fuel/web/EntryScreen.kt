package dev.jandoant.fuel.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One plan entry: change the amount of a single food, see a recipe copy's ingredients, tick it, or delete it. */
@Composable
fun EntryScreen(state: AppState, entryId: String, onDone: () -> Unit) {
    val e = state.db.entry(entryId)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        T(e?.title ?: "Entry", size = 18, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), maxLines = 1)
        Button("Close", onDone)
    }
    if (e == null) { T("This entry was deleted.", color = C.Muted); return }
    T(dayLabel(e.date) + " · " + (state.db.slots.firstOrNull { it.id == e.slotId }?.name ?: e.slotId), size = 13, color = C.Muted)

    val single = !e.isRecipe && e.portions.size == 1
    if (single) {
        val p = e.portions.first()
        AmountCard(p.food, p.unit, p.amount, onBack = onDone, editing = true) { unit, amount, _ ->
            state.write(state.db.updatePortion(e.id, p.id, unit, amount, state.now()))
            onDone()
        }
    } else Card {
        T("${e.numbers.kcal} kcal", size = 20, weight = FontWeight.ExtraBold, color = C.Accent)
        Macros(e.numbers, Modifier.padding(vertical = 6.dp), size = 13)
        if (e.edited) T("Changed from the recipe", size = 12, weight = FontWeight.Bold, color = C.Recipe)
        e.portions.forEach { p -> T("${p.label}  ${p.food.displayName}  ·  ${p.numbers.kcal} kcal", size = 13, color = C.Muted) }
        T("Ingredients of planned recipes can be changed in the phone app for now.", size = 12, color = C.Subtle, modifier = Modifier.padding(top = 8.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(if (e.eaten) "Mark as planned" else "Mark as eaten", { state.write(state.db.setEaten(e.id, !e.eaten, state.now())) }, primary = !e.eaten)
        Button("Delete", { state.write(state.db.deleteEntry(e.id)); onDone() })
    }
}
