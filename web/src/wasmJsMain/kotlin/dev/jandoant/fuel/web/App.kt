package dev.jandoant.fuel.web

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jandoant.fuel.core.time.today
import kotlinx.datetime.LocalDate

enum class Tab(val label: String) { PLAN("Plan"), RECIPES("Recipes"), FOODS("My foods"), IMPORT("Data") }

/** What covers the tab content: adding food to a slot, editing an entry, or editing a food. */
sealed interface Overlay {
    data class Add(val date: LocalDate, val slotId: String) : Overlay
    data class EditEntry(val entryId: String) : Overlay
    data class EditFood(val foodId: String?) : Overlay
}

@Composable
fun App() {
    val scope = rememberCoroutineScope()
    val state = remember { AppState(scope) }
    LaunchedEffect(Unit) { state.start() }
    var tab by remember { mutableStateOf(Tab.PLAN) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var date by remember { mutableStateOf(today()) }

    FuelTheme {
        Box(Modifier.fillMaxSize().background(C.Bg), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Header(state)
                when (state.connection) {
                    Connection.NO_KEY, Connection.KEY_REJECTED -> SetupScreen(state)
                    else -> {
                        if (overlay == null) Tabs(tab) { tab = it }
                        if (!state.loaded) T("Loading your data…", color = C.Muted)
                        else when (val o = overlay) {
                            is Overlay.Add -> AddScreen(state, o.date, o.slotId) { overlay = null }
                            is Overlay.EditEntry -> EntryScreen(state, o.entryId) { overlay = null }
                            is Overlay.EditFood -> FoodEditor(state, o.foodId) { overlay = null }
                            null -> when (tab) {
                                Tab.PLAN -> PlanScreen(state, date, { date = it }, { d, s -> overlay = Overlay.Add(d, s) }, { overlay = Overlay.EditEntry(it) })
                                Tab.RECIPES -> RecipesScreen(state)
                                Tab.FOODS -> FoodsScreen(state) { overlay = Overlay.EditFood(it) }
                                Tab.IMPORT -> { ImportScreen(state); ResetCard(state) }
                            }
                        }
                    }
                }
                Spacer(Modifier.size(40.dp))
            }
        }
    }
}

@Composable
private fun Header(state: AppState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        T("Fuel", size = 26, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        val (text, color) = when {
            state.pendingCount > 0 && state.connection != Connection.ONLINE -> "${state.pendingCount} not saved yet" to C.Warning
            state.connection == Connection.ONLINE -> "Synced" to C.AccentText
            state.connection == Connection.LOADING -> "Connecting…" to C.Muted
            state.connection == Connection.OFFLINE -> "Offline" to C.Warning
            else -> "Not set up" to C.Muted
        }
        Row(
            Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)).background(C.Surface)
                .clickable { state.refresh() }.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            T(text, size = 13, weight = FontWeight.SemiBold, color = color, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun Tabs(selected: Tab, onSelect: (Tab) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tab.entries.forEach { Chip(it.label, it == selected) { onSelect(it) } }
    }
}

@Composable
private fun SetupScreen(state: AppState) {
    var key by remember { mutableStateOf(state.key) }
    Card {
        T("Connect to your Fuel server", size = 17, weight = FontWeight.Bold)
        T(
            if (state.connection == Connection.KEY_REJECTED) "The server doesn't accept the saved sync key. Paste the key you put into Cloudflare as SYNC_KEY."
            else "Paste your sync key. If you don't have one yet, make it on the setup page first.",
            color = C.Muted, size = 14, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        Field(key, { key = it.trim() }, "Sync key", placeholder = "at least 32 characters")
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Save", { state.saveKey(key) }, primary = true, enabled = key.length >= AppState.MIN_KEY)
            Button("Open setup page", { openUrl("/setup.html") })
        }
        state.lastError?.let { T(it, size = 13, color = C.Warning, modifier = Modifier.padding(top = 8.dp)) }
    }
}
