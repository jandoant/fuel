package dev.jandoant.fuel.web

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FuzzySearch
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.domain.RecipeTemplate
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.ServingUnit
import kotlinx.datetime.LocalDate

/** Search My foods and recipes, then add one to [slotId] on [date] as planned or eaten. */
@Composable
fun AddScreen(state: AppState, date: LocalDate, slotId: String, onDone: () -> Unit) {
    val db = state.db
    val slotName = db.slots.firstOrNull { it.id == slotId }?.name ?: slotId
    var query by remember { mutableStateOf("") }
    var food by remember { mutableStateOf<Food?>(null) }
    var recipe by remember { mutableStateOf<RecipeTemplate?>(null) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        T("Add to $slotName", size = 18, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        Button("Close", onDone)
    }
    T(dayLabel(date), size = 13, color = C.Muted)

    val f = food
    val r = recipe
    when {
        f != null -> AmountCard(f, null, null, onBack = { food = null }) { unit, amount, eaten ->
            state.write(state.db.addSingle(date, slotId, f, unit, amount, eaten, state.now()))
            onDone()
        }
        r != null -> Card {
            T(r.name, size = 17, weight = FontWeight.Bold)
            T("${r.numbers.kcal} kcal per portion", size = 14, weight = FontWeight.SemiBold, color = C.Muted)
            Macros(r.numbers, Modifier.padding(vertical = 6.dp))
            r.ingredients.forEach { p -> T("${p.label}  ${p.food.displayName}", size = 13, color = C.Muted) }
            T("Planning copies the ingredients; changing them later never changes the recipe.", size = 12, color = C.Subtle, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button("Back", { recipe = null })
                Button("Add planned", { state.write(state.db.addRecipe(date, slotId, r, false, state.now())); onDone() })
                Button("Add eaten", { state.write(state.db.addRecipe(date, slotId, r, true, state.now())); onDone() }, primary = true)
            }
        }
        else -> {
            Field(query, { query = it }, "", placeholder = "Search your foods and recipes")
            val recipes = FuzzySearch.filter(db.recipes, query) { it.name }.take(if (query.isBlank()) 5 else 10)
            val foods = FuzzySearch.filter(db.visibleFoods, query) { it.displayName }.take(if (query.isBlank()) 15 else 30)
            if (recipes.isNotEmpty()) Card(padding = 10.dp) {
                T("Recipes", size = 12, weight = FontWeight.Bold, color = C.Recipe, modifier = Modifier.padding(4.dp))
                recipes.forEach { t -> ResultRow(t.name, "${t.ingredients.size} ingredients", "${t.numbers.kcal} kcal") { recipe = t } }
            }
            Card(padding = 10.dp) {
                T(if (query.isBlank()) "Recent foods" else "Foods", size = 12, weight = FontWeight.Bold, color = C.Muted, modifier = Modifier.padding(4.dp))
                if (foods.isEmpty()) T("No food matches. Add it under My foods.", size = 14, color = C.Muted, modifier = Modifier.padding(4.dp))
                foods.forEach { fd ->
                    val kcal = if (fd.hasEnergy) "${fd.per100g.kcal.toInt()} kcal/100 g" else "kcal missing"
                    ResultRow(fd.displayName, fd.defaultUnit.name, kcal) { food = fd }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(title: String, sub: String, right: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title, weight = FontWeight.SemiBold, maxLines = 1)
            T(sub, size = 12, color = C.Muted, maxLines = 1)
        }
        T(right, size = 13, weight = FontWeight.SemiBold, color = C.Muted)
    }
}

/**
 * Unit chips, a stepper and the live numbers (PRD §7.13 amount input, maths from core-model [Amounts]).
 * With [initialUnit]/[initialAmount] it edits an existing portion; [onSave] gets (unit, amount, eaten).
 */
@Composable
fun AmountCard(
    food: Food,
    initialUnit: ServingUnit?,
    initialAmount: Double?,
    onBack: () -> Unit,
    editing: Boolean = false,
    onSave: (ServingUnit, Double, Boolean) -> Unit,
) {
    var unit by remember(food.id) { mutableStateOf(initialUnit ?: food.defaultUnit) }
    var amount by remember(food.id) { mutableStateOf(initialAmount ?: defaultAmount(initialUnit ?: food.defaultUnit)) }
    var text by remember(food.id) { mutableStateOf(Amounts.formatNumber(amount)) }
    val portion = Portion("", food, unit, amount)

    Card {
        T(food.displayName, size = 17, weight = FontWeight.Bold)
        if (!food.hasEnergy) T("This food has no energy value yet. Fill it in under My foods.", size = 13, color = C.Warning)
        if (food.units.size > 1) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            food.units.forEach { u ->
                Chip(u.name, u.id == unit.id) {
                    amount = Amounts.convert(amount, unit, u); unit = u; text = Amounts.formatNumber(amount)
                }
            }
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("−", { amount = Amounts.decrement(amount, unit); text = Amounts.formatNumber(amount) }, enabled = Amounts.canDecrement(amount, unit))
            Field(text, { t -> text = t; Amounts.acceptTyped(t, unit)?.let { amount = it } }, "", Modifier.width(110.dp), number = true)
            Button("+", { amount = Amounts.increment(amount, unit); text = Amounts.formatNumber(amount) }, enabled = Amounts.canIncrement(amount, unit))
            T(unit.shortName + "  " + Amounts.gramsHint(amount, unit), size = 14, color = C.Muted)
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            T("${portion.numbers.kcal} kcal", size = 20, weight = FontWeight.ExtraBold, color = C.Accent)
            Macros(portion.numbers, Modifier.padding(start = 12.dp), size = 13)
        }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Back", onBack)
            if (editing) Button("Save", { onSave(unit, amount, false) }, primary = true)
            else {
                Button("Add planned", { onSave(unit, amount, false) })
                Button("Add eaten", { onSave(unit, amount, true) }, primary = true)
            }
        }
    }
}

/** 1 of a serving unit, 100 g for grams, clamped to the unit's range. */
private fun defaultAmount(u: ServingUnit): Double = Amounts.clamp(if (u.isGrams) 100.0 else 1.0, u)
