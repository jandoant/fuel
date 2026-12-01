package dev.jandoant.fuel.web

import androidx.compose.foundation.clickable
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
import dev.jandoant.fuel.core.domain.FuzzySearch

/** Recipe templates with their ingredients. Plan one from the Plan tab ("+ Add"). */
@Composable
fun RecipesScreen(state: AppState) {
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    Field(query, { query = it }, "", placeholder = "Search recipes")
    val recipes = FuzzySearch.filter(state.db.recipes, query) { it.name }
    if (recipes.isEmpty()) T("No recipes yet. Make them in the phone app, or import your phone's backup.", color = C.Muted)
    recipes.forEach { r ->
        Card(padding = 14.dp) {
            Row(Modifier.fillMaxWidth().clickable { open = if (open == r.id) null else r.id }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T((if (r.favourite) "★ " else "") + r.name, weight = FontWeight.Bold)
                    T(r.tags.joinToString { it.label }.ifEmpty { "${r.ingredients.size} ingredients" }, size = 12, color = C.Muted)
                }
                T("${r.numbers.kcal} kcal", weight = FontWeight.Bold, color = C.Recipe)
            }
            Macros(r.numbers, Modifier.padding(top = 4.dp))
            if (open == r.id) Column(Modifier.padding(top = 8.dp)) {
                r.ingredients.forEach { p -> T("${p.label}  ${p.food.displayName}  ·  ${p.numbers.kcal} kcal", size = 13, color = C.Muted) }
            }
        }
    }
}
