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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.ui.components.FuelIcons
import dev.jandoant.fuel.ui.components.IconButton44
import dev.jandoant.fuel.ui.theme.FuelColors
import dev.jandoant.fuel.ui.theme.FuelShapes
import dev.jandoant.fuel.ui.theme.FuelType
import kotlinx.datetime.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

fun dayLabel(d: LocalDate, today: LocalDate): String = when (d) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    today.minusDays(1) -> "Yesterday"
    else -> d.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))
}

/** What the move/copy dialog acts on: one entry, or every entry of a meal (copy only). */
data class TransferRequest(val entries: List<PlanEntry>, val copy: Boolean, val title: String) {
    val fromDate: LocalDate get() = entries.first().date
    val fromSlot: String get() = entries.first().slotId

    companion object {
        fun moving(entry: PlanEntry) = TransferRequest(listOf(entry), copy = false, title = entry.title)
        fun copying(entries: List<PlanEntry>, title: String) = TransferRequest(entries, copy = true, title = title)

        /** Copies start on today when copying from another day, else on the next day; moves start on the same day. */
        fun initialDate(request: TransferRequest, today: LocalDate): LocalDate = when {
            !request.copy -> request.fromDate
            request.fromDate != today -> today
            else -> today.plusDays(1)
        }
    }
}

/** Move an entry, or copy an entry or a whole meal, to another day and/or meal slot. */
@Composable
fun MoveDialog(request: TransferRequest, slots: List<MealSlot>, today: LocalDate, onConfirm: (LocalDate, String) -> Unit, onDismiss: () -> Unit) {
    var date by remember(request) { mutableStateOf(TransferRequest.initialDate(request, today)) }
    var slot by remember(request) { mutableStateOf(request.fromSlot) }
    val verb = if (request.copy) "Copy" else "Move"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FuelColors.Surface,
        title = { Text("$verb ${request.title}", style = FuelType.SectionHeading) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton44(FuelIcons.BACK, "Previous day", { date = date.minusDays(1) })
                    Text(dayLabel(date, today), style = FuelType.BodyStrong, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    IconButton44(FuelIcons.FORWARD, "Next day", { date = date.plusDays(1) })
                }
                if (request.copy) Text("Copies are planned, not eaten. Tick them when you eat them.", style = FuelType.Meta, color = FuelColors.Muted)
                slots.filter { it.enabled || it.id == request.fromSlot }.forEach { s ->
                    val on = s.id == slot
                    Text(
                        s.name, style = FuelType.Body, color = if (on) FuelColors.AccentDeep else FuelColors.Ink,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(FuelShapes.Item)
                            .background(if (on) FuelColors.AccentBg else Color.Transparent)
                            .clickable(role = Role.RadioButton) { slot = s.id }.padding(horizontal = 12.dp, vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton({ onConfirm(date, slot) }) { Text(verb, color = FuelColors.AccentText, style = FuelType.BodyStrong) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = FuelColors.Muted, style = FuelType.Body) } },
    )
}
