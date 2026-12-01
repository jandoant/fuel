package dev.jandoant.fuel.web

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.FuzzySearch
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients

@Composable
fun FoodsScreen(state: AppState, onEdit: (String?) -> Unit) {
    var query by remember { mutableStateOf("") }
    var favouritesOnly by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(query, { query = it }, "", Modifier.weight(1f), placeholder = "Search my foods")
        Button("New food", { onEdit(null) }, primary = true)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("All", !favouritesOnly) { favouritesOnly = false }
        Chip("Favourites", favouritesOnly) { favouritesOnly = true }
    }
    val foods = FuzzySearch.filter(state.db.visibleFoods.filter { !favouritesOnly || it.favourite }, query) { it.displayName }
    Card(padding = 10.dp) {
        if (foods.isEmpty()) T("No foods yet. Add one, or import your phone's backup.", color = C.Muted, modifier = Modifier.padding(6.dp))
        foods.take(200).forEach { f ->
            Row(Modifier.fillMaxWidth().clickable { onEdit(f.id) }.padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                T(if (f.favourite) "★" else "☆", color = if (f.favourite) C.Fat else C.Outline, size = 18,
                    modifier = Modifier.clickable { state.write(state.db.setFavourite(f.id, !f.favourite)) }.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    T(f.displayName, weight = FontWeight.SemiBold, maxLines = 1)
                    val missing = f.missing.take(3).joinToString { it.label }
                    T(if (missing.isEmpty()) f.source.label else "${f.source.label} · missing: $missing", size = 12, color = if (missing.isEmpty()) C.Muted else C.Warning, maxLines = 1)
                }
                T(if (f.hasEnergy) "${f.per100g.kcal.toInt()} kcal" else "? kcal", size = 13, weight = FontWeight.SemiBold, color = C.Muted)
            }
        }
        if (foods.size > 200) T("Showing 200 of ${foods.size}. Search to narrow it down.", size = 12, color = C.Subtle, modifier = Modifier.padding(6.dp))
    }
}

private val EDITABLE = listOf(Nutrient.ENERGY, Nutrient.PROTEIN, Nutrient.FAT, Nutrient.SAT_FAT, Nutrient.CARBS, Nutrient.SUGAR, Nutrient.FIBER, Nutrient.SALT)

/** Create an own food, or edit one. Open Food Facts values are kept; edits to them are stored as local fixes. */
@Composable
fun FoodEditor(state: AppState, foodId: String?, onDone: () -> Unit) {
    val food = foodId?.let { state.db.catalog[it] }
    val isOff = food?.source == FoodSource.OPEN_FOOD_FACTS
    var name by remember { mutableStateOf(food?.name.orEmpty()) }
    var brand by remember { mutableStateOf(food?.brand.orEmpty()) }
    val values = remember {
        EDITABLE.associateWith { n -> mutableStateOf(food?.per100g?.values?.get(n)?.let(Amounts::formatNumber).orEmpty()) }
    }
    var servingName by remember { mutableStateOf("") }
    var servingGrams by remember { mutableStateOf("") }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        T(if (food == null) "New food" else "Edit food", size = 18, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        Button("Close", onDone)
    }
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isOff) T("From Open Food Facts. Changed values are kept as your own fixes.", size = 13, color = C.Muted)
            else {
                Field(name, { name = it }, "Name")
                Field(brand, { brand = it }, "Brand (optional)")
            }
            T("Per 100 g", size = 14, weight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            EDITABLE.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { n ->
                        val s = values.getValue(n)
                        Field(s.value, { s.value = it }, "${n.label} (${n.unit.symbol})", Modifier.weight(1f), number = true)
                    }
                }
            }
            if (food == null) {
                T("Serving (optional)", size = 14, weight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(servingName, { servingName = it }, "Name", Modifier.weight(1f), placeholder = "e.g. slice")
                    Field(servingGrams, { servingGrams = it }, "Grams", Modifier.weight(1f), number = true)
                }
            }
        }
    }
    val per100g = Nutrients(EDITABLE.mapNotNull { n -> Amounts.parse(values.getValue(n).value)?.let { n to it } }.toMap())
    val serving = Amounts.parse(servingGrams)?.takeIf { it > 0 && servingName.isNotBlank() }?.let { servingName to it }
    val canSave = (isOff || name.isNotBlank()) && per100g.has(Nutrient.ENERGY)
    if (!per100g.has(Nutrient.ENERGY)) T("Energy is needed; leave other values empty if you don't know them (empty means unknown, not 0).", size = 12, color = C.Muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button("Save", {
            val drafts = if (food == null) state.db.createFood(name, brand, per100g, serving, state.now())
            else state.db.updateFood(food.id, name, brand, per100g)
            state.write(drafts)
            onDone()
        }, primary = true, enabled = canSave)
        if (food != null) {
            Button(if (food.favourite) "Remove favourite" else "Favourite", { state.write(state.db.setFavourite(food.id, !food.favourite)) })
            Button("Delete", { state.write(state.db.hideFood(food.id)); onDone() })
        }
    }
}
