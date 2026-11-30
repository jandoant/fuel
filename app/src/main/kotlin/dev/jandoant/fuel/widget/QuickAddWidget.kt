package dev.jandoant.fuel.widget

import dev.jandoant.fuel.core.time.*
import kotlinx.datetime.toKotlinLocalTime
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.jandoant.fuel.AppContainer
import dev.jandoant.fuel.FuelApp
import dev.jandoant.fuel.R
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.SlotForTime
import dev.jandoant.fuel.core.domain.SlotOverride
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * Home screen widget "Add food" (decision #44): one tap opens Add food for today with the meal slot picked by time
 * of day; the mic starts German voice entry; recent foods open their portion sheet. Every path ends in the app's
 * confirm step, the widget never logs anything by itself. Tapping the slot chip cycles through the enabled slots.
 */
class QuickAddWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition

    override val sizeMode = SizeMode.Responsive(setOf(COMPACT, WIDE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = container(context)
        val slotsFlow = c.plan.slots
        val recentFlow = c.foods.recent.map { list -> list.filter { it.hasEnergy }.take(MAX_RECENT) }
        val initialSlots = slotsFlow.first()
        val initialRecent = recentFlow.first()
        provideContent {
            // Collected inside the session so changes while it runs are shown too.
            val slots by slotsFlow.collectAsState(initialSlots)
            val recent by recentFlow.collectAsState(initialRecent)
            val prefs = currentState<Preferences>()
            val today = LocalDate.now()
            val now = java.time.LocalTime.now().toKotlinLocalTime()
            val override = prefs.override()
            val slot = SlotOverride.resolve(override, today, now, slots)
            val manual = slot != null && override != null && override.slotId == slot.id && override.isValid(today, SlotForTime.pick(now, slots)?.id)
            QuickAddContent(slot, manual, recent)
        }
    }

    companion object {
        internal val WIDE_MIN = 250.dp
        internal val TALL_MIN = 130.dp
        private val COMPACT = DpSize(110.dp, 48.dp)
        private val WIDE = DpSize(WIDE_MIN, 48.dp)
        private val TALL = DpSize(WIDE_MIN, TALL_MIN)
        private const val MAX_RECENT = 3

        internal val KEY_SLOT = stringPreferencesKey("override_slot")
        internal val KEY_AUTO = stringPreferencesKey("override_auto")
        internal val KEY_DATE = longPreferencesKey("override_date")

        internal fun container(context: Context): AppContainer = (context.applicationContext as FuelApp).container

        /** Redraws the widget whenever recent foods or the meal slots change (called once from [FuelApp]). */
        fun observe(context: Context, scope: CoroutineScope, c: AppContainer) {
            scope.launch {
                combine(c.foods.recent, c.plan.slots) { recent, slots ->
                    recent.filter { it.hasEnergy }.take(MAX_RECENT).map { it.id to it.name } to slots
                }.distinctUntilChanged().drop(1).collect {
                    runCatching { QuickAddWidget().updateAll(context) }
                }
            }
        }
    }
}

private fun Preferences.override(): SlotOverride? {
    val slot = this[QuickAddWidget.KEY_SLOT] ?: return null
    val auto = this[QuickAddWidget.KEY_AUTO] ?: return null
    val date = this[QuickAddWidget.KEY_DATE] ?: return null
    return SlotOverride(slot, auto, LocalDate.ofEpochDay(date))
}

/** Slot chip tap: move to the next enabled slot, remembered until the time window or day changes. */
class CycleSlotAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val slots = QuickAddWidget.container(context).plan.slots.first()
        val today = LocalDate.now()
        val now = java.time.LocalTime.now().toKotlinLocalTime()
        val auto = SlotForTime.pick(now, slots)?.id ?: return
        updateAppWidgetState(context, glanceId) { prefs ->
            val shown = SlotOverride.resolve(prefs.override(), today, now, slots)
            val next = SlotForTime.next(shown?.id, slots) ?: return@updateAppWidgetState
            prefs[QuickAddWidget.KEY_SLOT] = next.id
            prefs[QuickAddWidget.KEY_AUTO] = auto
            prefs[QuickAddWidget.KEY_DATE] = today.toEpochDay()
        }
        QuickAddWidget().update(context, glanceId)
    }
}

class QuickAddWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickAddWidget()
}

// --- UI ---

private object W {
    val Surface = ColorProvider(Color(0xFFF6F3EE))
    val Card = ColorProvider(Color(0xFFFFFFFF))
    val Ink = ColorProvider(Color(0xFF1E1B18))
    val Muted = ColorProvider(Color(0xFF776E65))
    val Accent = ColorProvider(Color(0xFF22A06B))
    val AccentBg = ColorProvider(Color(0xFFE6F5EC))
    val AccentDeep = ColorProvider(Color(0xFF136A45))
    val OnAccent = ColorProvider(Color(0xFFFFFFFF))
}

private fun slotIcon(id: String?) = when (id) {
    MealSlot.BREAKFAST -> R.drawable.ic_widget_breakfast
    MealSlot.LUNCH -> R.drawable.ic_widget_lunch
    MealSlot.DINNER -> R.drawable.ic_widget_dinner
    MealSlot.SNACKS -> R.drawable.ic_widget_snacks
    else -> R.drawable.ic_widget_extra
}

@Composable
private fun QuickAddContent(slot: MealSlot?, manual: Boolean, recent: List<Food>) {
    val context = LocalContext.current
    val size = LocalSize.current
    // A slot picked by hand travels with the tap; otherwise the app picks by time when it opens.
    val slotArg = if (manual) slot?.id else null
    fun launch(l: QuickAddLaunch): Action = actionStartActivity(l.intent(context))

    Column(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(W.Surface).padding(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Too narrow for the chip: the app picks the slot by time of day.
            if (size.width >= QuickAddWidget.WIDE_MIN) {
                SlotChip(slot, manual)
                Spacer(GlanceModifier.width(8.dp))
            }
            AddButton(
                showLabel = size.width >= 180.dp,
                onClick = launch(QuickAddLaunch(slotArg)),
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(GlanceModifier.width(8.dp))
            RoundIcon(R.drawable.ic_widget_mic, context.getString(R.string.widget_voice), launch(QuickAddLaunch(slotArg, voice = true)))
        }
        if (size.height >= QuickAddWidget.TALL_MIN && recent.isNotEmpty()) {
            Spacer(GlanceModifier.defaultWeight())
            Text(context.getString(R.string.widget_recent), style = TextStyle(color = W.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.padding(start = 4.dp))
            Spacer(GlanceModifier.height(6.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                recent.forEachIndexed { i, food ->
                    if (i > 0) Spacer(GlanceModifier.width(6.dp))
                    FoodChip(food.name, launch(QuickAddLaunch(slotArg, foodId = food.id)), GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

@Composable
private fun SlotChip(slot: MealSlot?, manual: Boolean) {
    val context = LocalContext.current
    val name = slot?.name ?: "—"
    Row(
        GlanceModifier
            .height(44.dp)
            .cornerRadius(22.dp)
            .background(if (manual) W.AccentBg else W.Card)
            .padding(horizontal = 12.dp)
            .clickable(actionRunCallback<CycleSlotAction>())
            .semantics { contentDescription = context.getString(R.string.widget_slot_cd, name) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(ImageProvider(slotIcon(slot?.id)), null, GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(W.AccentDeep))
        Spacer(GlanceModifier.width(6.dp))
        Text(name, style = TextStyle(color = W.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        Spacer(GlanceModifier.width(4.dp))
        Image(ImageProvider(R.drawable.ic_widget_chevron), null, GlanceModifier.size(14.dp), colorFilter = ColorFilter.tint(W.Muted))
    }
}

@Composable
private fun AddButton(showLabel: Boolean, onClick: Action, modifier: GlanceModifier) {
    val context = LocalContext.current
    Row(
        modifier
            .height(44.dp)
            .cornerRadius(22.dp)
            .background(W.Accent)
            .padding(horizontal = 14.dp)
            .clickable(onClick)
            .semantics { contentDescription = context.getString(R.string.widget_add_food) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(ImageProvider(R.drawable.ic_widget_plus), null, GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(W.OnAccent))
        if (showLabel) {
            Spacer(GlanceModifier.width(6.dp))
            Text(context.getString(R.string.widget_add_food), style = TextStyle(color = W.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold), maxLines = 1)
        }
    }
}

@Composable
private fun RoundIcon(icon: Int, description: String, onClick: Action) {
    Box(
        GlanceModifier
            .size(44.dp)
            .cornerRadius(22.dp)
            .background(W.Card)
            .clickable(onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Image(ImageProvider(icon), null, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(W.AccentDeep))
    }
}

@Composable
private fun FoodChip(name: String, onClick: Action, modifier: GlanceModifier) {
    Box(
        modifier.height(40.dp).cornerRadius(14.dp).background(W.Card).padding(horizontal = 10.dp).clickable(onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(name, style = TextStyle(color = W.Ink, fontSize = 13.sp), maxLines = 1)
    }
}
