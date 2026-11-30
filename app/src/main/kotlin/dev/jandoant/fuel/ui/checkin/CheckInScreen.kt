package dev.jandoant.fuel.ui.checkin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jandoant.fuel.core.model.CalorieZone
import dev.jandoant.fuel.core.model.CheckInKind
import dev.jandoant.fuel.core.model.CheckInNutrient
import dev.jandoant.fuel.core.model.CheckInResult
import dev.jandoant.fuel.core.model.GoalRange
import dev.jandoant.fuel.core.model.MaintenanceOutcome
import dev.jandoant.fuel.core.model.NutrientWeek
import dev.jandoant.fuel.core.model.RateStatus
import dev.jandoant.fuel.core.model.ReviewTopic
import dev.jandoant.fuel.core.model.SteeringPoint
import dev.jandoant.fuel.core.model.WeekType
import dev.jandoant.fuel.core.model.WeightEvidence
import dev.jandoant.fuel.data.repo.ModelState
import dev.jandoant.fuel.ui.components.FuelCard
import dev.jandoant.fuel.ui.components.FuelIcons
import dev.jandoant.fuel.ui.components.IconButton44
import dev.jandoant.fuel.ui.components.MainScreenHeader
import dev.jandoant.fuel.ui.components.StatusChip
import dev.jandoant.fuel.ui.components.Tone
import dev.jandoant.fuel.ui.components.fmt
import dev.jandoant.fuel.ui.components.fmt1
import dev.jandoant.fuel.ui.energy.goalLabel
import dev.jandoant.fuel.ui.nav.Navigator
import dev.jandoant.fuel.ui.nav.appContainer
import dev.jandoant.fuel.ui.theme.FuelColors
import dev.jandoant.fuel.ui.theme.FuelType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private fun kcal10(v: Double) = fmt((v / 10).roundToInt() * 10)
private fun pct(v: Double) = String.format(Locale.US, "%.2f", abs(v)) + " %/wk"
private fun signedKg(v: Double) = (if (v > 0.005) "+" else if (v < -0.005) "−" else "±") + fmt1(abs(v)) + " kg"

/**
 * Check-in (PRD §6.7, §7.9, decision #40; prototype `CheckIn.dc.html` and `CheckInReview.dc.html`).
 * Every second Sunday a cycle check-in sets the targets for the next two weeks; the Sunday in between is a
 * review that only says whether you are on track.
 */
@Composable
fun CheckInScreen(nav: Navigator, index: Int) {
    val model by appContainer().model.state.collectAsStateWithLifecycle()
    var i by rememberSaveable { mutableIntStateOf(index) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val m = model
        val list = m?.checkIns.orEmpty()
        if (m == null || list.isEmpty()) {
            MainScreenHeader("Check-in", nav.openDrawer)
            FuelCard {
                Text("The first review appears on the Sunday that ends your first A week; targets change at the check-in a week later.", style = FuelType.Small, color = FuelColors.Ink2)
                m?.let { Text("Next check-in ${it.nextCheckIn.format(DAY)}. Log your food and weigh in daily (at least 10 logged days and 8 weigh-ins per two weeks).", style = FuelType.Meta, color = FuelColors.Muted, modifier = Modifier.padding(top = 6.dp)) }
            }
            return@Column
        }
        val idx = i.coerceIn(0, list.lastIndex)
        val c = list[idx]
        val title = if (c.kind == CheckInKind.CYCLE) "Check-in" else "Review"
        MainScreenHeader("$title · ${c.date.format(SHORT)}", nav.openDrawer) {
            IconButton44(FuelIcons.BACK, "Previous", { i = idx + 1 }, enabled = idx < list.lastIndex, iconSize = 20.dp)
            IconButton44(FuelIcons.FORWARD, "Next", { i = idx - 1 }, enabled = idx > 0, iconSize = 20.dp)
        }
        val weeks = if (c.kind == CheckInKind.CYCLE) "A + B" else "${m.run.schedule.weekType(c.windowEnd).name} week"
        Text(
            "$weeks · ${c.windowStart.format(SHORT)} – ${c.windowEnd.format(SHORT)} · ${c.loggedDays}/${c.windowDays} logged · ${c.weighIns}/${c.windowDays} weigh-ins",
            style = FuelType.Meta, color = FuelColors.Muted,
        )
        if (c.kind == CheckInKind.CYCLE) CycleCheckIn(c, m) else Review(c, m)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Cycle check-in

@Composable
private fun ColumnScope.CycleCheckIn(c: CheckInResult, m: ModelState) {
    val goal = m.settings.goal
    val u = c.update!!
    val t = c.target
    // 1 · New targets
    Card(border = FuelColors.Accent) {
        val after = t?.after
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("Your target for the next two weeks", style = FuelType.MetaStrong, color = FuelColors.Muted)
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)) { append(after?.let { kcal10(it.target) } ?: "—") }
                    append("  kcal/day")
                }, style = FuelType.BodyStrong, color = FuelColors.Ink)
            }
            val delta = if (after != null && t.before != null) after.target - t.before!!.target else null
            when {
                u.outcome == MaintenanceOutcome.FROZEN_WEIGHT_GAP -> StatusChip("Held", Tone.NEUTRAL)
                delta != null && abs(delta) >= 5 -> StatusChip((if (delta > 0) "▲ " else "▼ ") + "${kcal10(abs(delta))} kcal", Tone.OK)
                delta != null -> StatusChip("No change", Tone.NEUTRAL)
            }
        }
        if (after != null) ZoneCompare(t.before, after)
        t?.macrosAfter?.let { mt ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MacroTarget(FuelColors.Protein, "Protein", "${mt.protein.min}–${mt.protein.max} g")
                MacroTarget(FuelColors.Fat, "Fat", "${mt.fat.min}–${mt.fat.max} g")
                MacroTarget(FuelColors.Carbs, "Carbs", "from plan")
                MacroTarget(FuelColors.Fiber, "Fiber", "≥ ${mt.fiber.min} g")
            }
        }
        if (t?.capped == true) Meta("Capped: a check-in moves the target by at most ${fmt(m.settings.maxChangePerCheckInKcal)} kcal.")
        Meta(buildAnnotatedString {
            append(when (u.outcome) {
                MaintenanceOutcome.FROZEN_WEIGHT_GAP -> "No weigh-in for 7 days or more, so the targets are held. "
                MaintenanceOutcome.SKIPPED_MISSING_LOGS -> "Only ${u.loggedDays} days were logged, so maintenance was not adapted. "
                MaintenanceOutcome.SKIPPED_NO_WEIGHT_TREND -> "Too few weigh-ins to measure a change, so maintenance was not adapted. "
                MaintenanceOutcome.SKIPPED_TOO_EARLY -> "The phase only just started, so maintenance was not adapted yet. "
                else -> ""
            })
            append("Stays the same every day until the next check-in on ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = FuelColors.Ink)) { append(c.nextCheckIn.format(DAY)) }
            append(".")
        })
    }

    // 2 · Weight
    val rate = c.rate
    Card(title = "Weight", chip = rateChip(rate?.status)) {
        Row(Modifier.fillMaxWidth()) {
            Stat("Previous 2 weeks", c.prevAvgWeightKg?.let { "${fmt1(it)} kg" } ?: "—", Modifier.weight(1f))
            Stat("These 2 weeks", c.avgWeightKg?.let { "${fmt1(it)} kg" } ?: "—", Modifier.weight(1f), FuelColors.AccentText)
            Stat("Change", c.weightChangeKg?.let { signedKg(it) } ?: "—", Modifier.weight(1f), sub = u.kgPerDay?.let { signedKg(it * 7) + "/week" })
        }
        WeightChart(c, m)
        if (rate != null) RateGauge(rate.actualPctPerWeek, goal, rate.status)
        Meta(
            if (u.evidence == WeightEvidence.REGRESSION) "First check-in of the phase: the change comes from the weigh-ins of these two weeks alone."
            else "Each average holds one A week and one B week, so the difference between your weeks cancels out.",
        )
    }

    // 3 · What you ate
    Card(title = "What you ate", chip = when (c.ateOnTarget) {
        true -> "In zone" to Tone.OK
        false -> (if ((c.avgIntakeKcal ?: 0.0) < (c.zone?.low ?: 0.0)) "Below zone" else "Above zone") to Tone.WARNING
        null -> null
    }) {
        Row(Modifier.fillMaxWidth()) {
            Stat("Average", c.avgIntakeKcal?.let { "${kcal10(it)} kcal" } ?: "—", Modifier.weight(1f), sub = c.zone?.let { "target ${kcal10(it.target)}" })
            Stat("A week", c.aWeekAvgKcal?.let { kcal10(it) } ?: "—", Modifier.weight(1f))
            Stat("B week", c.bWeekAvgKcal?.let { kcal10(it) } ?: "—", Modifier.weight(1f))
        }
        c.nutrients.forEach { NutrientRow(it) }
        NutrientLegend()
        Meta("${c.loggedDays} of ${c.windowDays} days logged. Days without a log are left out, never counted as 0.")
        if (c.estimateDays > 0) EstimateDaysNote(c.estimateDays, c.loggedDays)
    }

    // 4 · Your real maintenance
    if (u.observedKcal != null && c.avgIntakeKcal != null) {
        Card(title = "Your real maintenance") {
            Steering(c.avgIntakeKcal!!, u.observedKcal!!, u.observedSd ?: 0.0, u.prior.kcal, u.posterior.kcal, u.gain ?: 0.0)
            val fromBody = u.observedKcal!! - c.avgIntakeKcal!!
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Line("You ate", kcal10(c.avgIntakeKcal!!))
                Line(if (fromBody >= 0) "+ From your body (${c.weightChangeKg?.let { signedKg(it) } ?: ""})" else "− Stored in your body (${c.weightChangeKg?.let { signedKg(it) } ?: ""})", (if (fromBody >= 0) "+" else "−") + kcal10(abs(fromBody)))
                Line("= Measured these 2 weeks", kcal10(u.observedKcal!!), FuelColors.WarningText, bold = true)
                Line("Previous estimate", kcal10(u.prior.kcal), FuelColors.Muted)
                Line("New estimate · ${((u.gain ?: 0.0) * 100).roundToInt()} % of the gap", kcal10(u.posterior.kcal), FuelColors.AccentText, bold = true)
            }
            Meta("Includes your training. The scale sees everything you burn, so watch calories are not added on top.")
            if (u.estimateDays > 0) Meta("${u.estimateDays} ${if (u.estimateDays == 1) "day" else "days"} had uncertain entries (about ±${kcal10(u.estimateSdKcal)} kcal on the average), so this check-in moves the estimate a little less.")
            Meta("1 kg of body weight is about 7,700 kcal. Two weeks of scale data can be off by about ±${kcal10(u.observedSd ?: 0.0)} kcal, so the estimate only moves part of the way. If the next check-in measures the same, it moves further.")
            if (c.steering.size >= 2) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Last ${c.steering.size} check-ins", style = FuelType.MetaStrong, color = FuelColors.Ink, modifier = Modifier.weight(1f))
                    LegendItem(FuelColors.Fat, "measured", hollow = true)
                    Spacer(Modifier.width(10.dp))
                    LegendItem(FuelColors.Accent, "estimate")
                }
                SteeringHistory(c.steering)
            }
        }
    }

    // 5 · How the new target is set
    val after = t?.after
    if (after != null && c.goalDeltaLowKcal != null && t.weightKg != null) {
        Card(title = "How the new target is set") {
            val lo = minOf(abs(c.goalDeltaLowKcal!!), abs(c.goalDeltaHighKcal!!))
            val hi = maxOf(abs(c.goalDeltaLowKcal!!), abs(c.goalDeltaHighKcal!!))
            val minus = goal.highPct <= 0
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tile("Maintenance", kcal10(u.posterior.kcal), "estimate", Modifier.weight(0.9f))
                Op(if (goal.isMaintain) "±" else if (minus) "−" else "+")
                Tile("Goal", if (goal.isMaintain) "0" else "${kcal10(lo)}–${kcal10(hi)}", "${goalLabel(goal).substringAfter(' ')} of ${fmt1(t.weightKg!!)} kg", Modifier.weight(0.9f))
                Op("=")
                Tile("Zone", "${kcal10(after.low)}–${kcal10(after.high)}", "target ${kcal10(after.target)}", Modifier.weight(1.25f), FuelColors.AccentBg, FuelColors.AccentText)
            }
            val w = t.weightKg!!
            if (!goal.isMaintain) Meta(
                "${goalLabel(goal).substringAfter(' ')} of ${fmt1(w)} kg is ${String.format(Locale.US, "%.2f–%.2f", abs(goal.lowPct) / 100 * w, abs(goal.highPct) / 100 * w)} kg a week. " +
                    "At 7,700 kcal per kg that is ${kcal10(lo)}–${kcal10(hi)} kcal a day ${if (minus) "below" else "above"} maintenance. The target is the middle.",
            )
        }
    }

    // 6 · Forecast
    ForecastCard(c, m)

    c.composition?.let { comp ->
        fun word(v: Double) = when { v < -0.2 -> "tending down"; v > 0.2 -> "tending up"; else -> "steady" }
        Text(
            "Composition (${comp.weeks} weeks, low confidence): fat mass ${word(comp.fatMassChangeKg)} (${String.format(Locale.US, "%+.1f", comp.fatMassChangeKg)} kg), lean mass ${word(comp.leanMassChangeKg)} (${String.format(Locale.US, "%+.1f", comp.leanMassChangeKg)} kg).",
            style = FuelType.Meta, color = FuelColors.Muted, modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun ForecastCard(c: CheckInResult, m: ModelState) {
    val history = m.checkIns.filter { it.kind == CheckInKind.CYCLE && !it.date.isAfter(c.date) }.mapNotNull { it.forecast }.filter { it.hit != null }.take(6).reversed()
    val f = c.forecast
    Card(title = "Forecast", chip = if (history.isNotEmpty()) "${history.count { it.hit == true }} of ${history.size} hit" to Tone.NEUTRAL else null) {
        if (f != null) Row(Modifier.fillMaxWidth()) {
            Stat("Expected last cycle", signedKg(f.expectedKg), Modifier.weight(1f), sub = c.zone?.let { "at ${kcal10(it.target)} kcal" })
            Stat("Actual", f.actualKg?.let { signedKg(it) } ?: "—", Modifier.weight(1f), if (f.hit == false) FuelColors.WarningText else FuelColors.Ink, sub = when (f.hit) { true -> "within ±0.2 kg"; false -> "outside ±0.2 kg"; null -> null })
        }
        if (history.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
            history.forEach { h ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val hit = h.hit == true
                    Box(Modifier.size(40.dp, 22.dp).background(if (hit) FuelColors.AccentBg else Color(0xFFFBEBDD), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                        Text(if (hit) "✓" else "✗", style = FuelType.TinyStrong, color = if (hit) FuelColors.AccentDeep else FuelColors.WarningText)
                    }
                    Text(h.checkIn.format(SHORT), style = FuelType.Micro, color = FuelColors.Subtle)
                }
            }
        }
        val next = c.nextForecastKg
        val target = c.target?.after?.target
        if (next != null && target != null) Box(Modifier.fillMaxWidth().padding(top = 6.dp).background(FuelColors.Background, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(buildAnnotatedString {
                append("Next: eating ")
                withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(kcal10(target)) }
                append(" on average should bring about ")
                withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(signedKg(next)) }
                append(" by ${c.nextCheckIn.format(DAY)}.")
            }, style = FuelType.Small, color = FuelColors.Ink)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Weekly review (no target change)

@Composable
private fun ColumnScope.Review(c: CheckInResult, m: ModelState) {
    val goal = m.settings.goal
    val points = c.review.associateBy { it.topic }
    val zone = c.zone
    Card(border = if (c.onTrack) FuelColors.Accent else FuelColors.CardBorder) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Halfway through this cycle", style = FuelType.MetaStrong, color = FuelColors.Muted, modifier = Modifier.weight(1f))
            StatusChip(
                when {
                    c.diagnosis == dev.jandoant.fuel.core.model.Diagnosis.NOT_ENOUGH_DATA -> "Not enough data"
                    c.onTrack -> "On track"
                    else -> "Off track"
                },
                when {
                    c.diagnosis == dev.jandoant.fuel.core.model.Diagnosis.NOT_ENOUGH_DATA -> Tone.NEUTRAL
                    c.onTrack -> Tone.OK
                    else -> Tone.WARNING
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            points[ReviewTopic.CALORIES]?.let { p ->
                val avg = p.value
                val title = when {
                    avg == null || zone == null -> "Calories: no log yet"
                    p.ok -> "Calories in your zone"
                    avg < zone.low -> "Calories below your zone"
                    else -> "Calories above your zone"
                }
                val est = if (c.estimateDays > 0) " · ${c.estimateDays} with uncertain entries" else ""
                CheckRow(p.ok, title, if (avg != null && zone != null) "Average ${kcal10(avg)} kcal · inside ${kcal10(zone.low)}–${kcal10(zone.high)} on ${p.daysInRange} of ${p.loggedDays} logged days$est" else "Log your meals to get feedback")
            }
            points[ReviewTopic.RATE]?.let { p ->
                val title = when (c.rate?.status) {
                    null -> "Weight: not enough weigh-ins"
                    RateStatus.ON_TRACK -> if (goal.isMaintain) "Weight stable" else "Losing at your goal rate".let { if (goal.highPct > 0) "Gaining at your goal rate" else it }
                    RateStatus.FASTER_THAN_GOAL -> "Faster than your goal"
                    RateStatus.SLOWER_THAN_GOAL -> "Slower than your goal"
                    RateStatus.LOSING -> "Weight drifting down"
                    RateStatus.GAINING -> "Weight drifting up"
                }
                CheckRow(p.ok, title, p.value?.let { "${(if (it < 0) "−" else "+")}${pct(it)} over the last 4 weeks · goal ${goalLabel(goal)}" } ?: "Weigh in most mornings")
            }
            listOf(ReviewTopic.PROTEIN to "Protein", ReviewTopic.FAT to "Fat", ReviewTopic.FIBER to "Fiber").forEach { (topic, name) ->
                val p = points[topic]
                if (p != null && !p.ok && p.loggedDays > 0) CheckRow(false, "$name off on some days", "In range on ${p.daysInRange} of ${p.loggedDays} logged days")
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(FuelColors.Line))
        Spacer(Modifier.height(10.dp))
        val cycleStart = c.nextCheckIn.minusDays(14)
        CycleProgress(ChronoUnit.DAYS.between(cycleStart, c.date).toInt().coerceIn(0, 14), m.run.schedule.weekType(cycleStart))
        Spacer(Modifier.height(6.dp))
        Text(buildAnnotatedString {
            append("No target change today. Keep ")
            withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(zone?.let { kcal10(it.target) + " kcal" } ?: "your target") }
            append(" until the check-in on ")
            withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(c.nextCheckIn.format(DAY)) }
            append(".")
        }, style = FuelType.Small, color = FuelColors.Ink)
    }
    c.rate?.let { r ->
        Card(title = "Weight trend") {
            RateGauge(r.actualPctPerWeek, goal, r.status)
            Meta("From the last 4 weeks of weigh-ins (two A weeks and two B weeks). A single week would mostly show water from training.")
        }
    }
    val week = m.run.schedule.weekType(c.windowEnd)
    Card(title = "This ${week.name} week", chip = points[ReviewTopic.CALORIES]?.takeIf { it.loggedDays > 0 }?.let { "${it.daysInRange} of ${it.loggedDays} in zone" to if (it.ok) Tone.OK else Tone.WARNING }) {
        c.nutrients.forEach { NutrientRow(it) }
        NutrientLegend()
        if (c.windowEnd == m.today.minusDays(1) || c.date == m.today) Meta("Today is not counted yet.")
    }
}

@Composable
private fun CheckRow(ok: Boolean, title: String, detail: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(26.dp).background(if (ok) FuelColors.Accent else FuelColors.WarningBg, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
            if (ok) Canvas(Modifier.size(14.dp)) {
                val p = Path().apply { moveTo(size.width * 0.2f, size.height * 0.52f); lineTo(size.width * 0.42f, size.height * 0.72f); lineTo(size.width * 0.8f, size.height * 0.3f) }
                drawPath(p, Color.White, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            } else Text("!", style = FuelType.BodyStrong, color = FuelColors.WarningText)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = FuelType.BodyStrong.copy(fontWeight = FontWeight.ExtraBold), color = FuelColors.Ink)
            Text(detail, style = FuelType.Meta, color = FuelColors.Muted)
        }
    }
}

@Composable
private fun CycleProgress(daysDone: Int, firstWeek: WeekType) {
    Row(Modifier.fillMaxWidth().semantics { contentDescription = "$daysDone of 14 days of this cycle done" }, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(14) { k -> Box(Modifier.weight(1f).height(8.dp).background(if (k < daysDone) FuelColors.Accent else FuelColors.TrackStrong, RoundedCornerShape(4.dp))) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
        Text("${firstWeek.name} WEEK", style = FuelType.Micro, color = FuelColors.Subtle, modifier = Modifier.weight(1f))
        Text("${(if (firstWeek == WeekType.A) WeekType.B else WeekType.A).name} WEEK", style = FuelType.Micro, color = FuelColors.Subtle)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Building blocks

@Composable
private fun Card(title: String? = null, chip: Pair<String, Tone>? = null, border: Color = FuelColors.CardBorder, content: @Composable ColumnScope.() -> Unit) {
    FuelCard(border = border) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = FuelType.SectionHeading, color = FuelColors.Ink, modifier = Modifier.weight(1f))
                chip?.let { StatusChip(it.first, it.second) }
            }
            Spacer(Modifier.height(8.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

private fun rateChip(s: RateStatus?): Pair<String, Tone>? = when (s) {
    null -> null
    RateStatus.ON_TRACK -> "On goal" to Tone.OK
    RateStatus.FASTER_THAN_GOAL -> "Faster than goal" to Tone.WARNING
    RateStatus.SLOWER_THAN_GOAL -> "Slower than goal" to Tone.WARNING
    RateStatus.LOSING -> "Losing" to Tone.WARNING
    RateStatus.GAINING -> "Gaining" to Tone.WARNING
}

@Composable
private fun Meta(text: String) = Text(text, style = FuelType.Meta, color = FuelColors.Muted)

/** "~ 3 of 12" pill plus a bar of logged days, estimated ones in the warning colour (decision #43). */
@Composable
private fun EstimateDaysNote(estimateDays: Int, loggedDays: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "~ $estimateDays of $loggedDays", style = FuelType.MetaStrong, color = FuelColors.WarningText,
            modifier = Modifier.background(FuelColors.WarningBg, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(loggedDays) { i ->
                Box(Modifier.weight(1f).height(8.dp).background(if (i < estimateDays) FuelColors.Warning else FuelColors.Line2, RoundedCornerShape(2.dp)))
            }
        }
    }
    Meta("logged days had uncertain entries. They count in full, but the check-in trusts them a little less.")
}

@Composable
private fun Meta(text: androidx.compose.ui.text.AnnotatedString) = Text(text, style = FuelType.Meta, color = FuelColors.Muted)

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = FuelColors.Ink, sub: String? = null) {
    Column(modifier) {
        Text(label, style = FuelType.TinyStrong, color = FuelColors.Muted)
        Text(value, style = FuelType.NumberSmall, color = color, maxLines = 1)
        sub?.let { Text(it, style = FuelType.Tiny, color = FuelColors.Muted) }
    }
}

@Composable
private fun Line(label: String, value: String, color: Color = FuelColors.Ink, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = FuelType.Small.copy(fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold), color = if (color == FuelColors.Ink) FuelColors.Muted else color, modifier = Modifier.weight(1f))
        Text(value, style = FuelType.BodyStrong, color = color)
    }
}

@Composable
private fun Tile(label: String, value: String, sub: String, modifier: Modifier, bg: Color = FuelColors.Background, color: Color = FuelColors.Ink) {
    Column(modifier.background(bg, RoundedCornerShape(12.dp)).padding(horizontal = 7.dp, vertical = 8.dp)) {
        Text(label, style = FuelType.Micro, color = FuelColors.Muted)
        Text(value, style = FuelType.BodyStrong.copy(fontWeight = FontWeight.ExtraBold), color = color, maxLines = 1)
        Text(sub, style = FuelType.Micro.copy(fontWeight = FontWeight.SemiBold), color = FuelColors.Muted)
    }
}

@Composable
private fun Op(s: String) = Text(s, style = FuelType.NumberSmall, color = FuelColors.Muted)

@Composable
private fun androidx.compose.foundation.layout.RowScope.MacroTarget(color: Color, name: String, value: String) {
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(color, RoundedCornerShape(4.dp)))
            Spacer(Modifier.width(5.dp))
            Text(name, style = FuelType.TinyStrong, color = FuelColors.Muted)
        }
        Text(value, style = FuelType.Small.copy(fontWeight = FontWeight.ExtraBold), color = FuelColors.Ink, maxLines = 1)
    }
}

@Composable
private fun LegendItem(color: Color, label: String, hollow: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).then(if (hollow) Modifier.border(2.dp, color, RoundedCornerShape(4.dp)) else Modifier.background(color, RoundedCornerShape(4.dp))))
        Spacer(Modifier.width(4.dp))
        Text(label, style = FuelType.Tiny, color = FuelColors.Muted)
    }
}

private fun DrawScope.label(
    tm: TextMeasurer, text: String, x: Float, y: Float, color: Color,
    size: Float = 10f, bold: Boolean = false, align: TextAlign = TextAlign.Center,
) {
    val l = tm.measure(text, TextStyle(fontSize = size.sp, fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold, color = color))
    val left = when (align) { TextAlign.Start -> x; TextAlign.End -> x - l.size.width; else -> x - l.size.width / 2f }
    drawText(l, topLeft = Offset(left.coerceIn(0f, this.size.width - l.size.width), y - l.size.height / 2f))
}

private fun DrawScope.hatch(left: Float, top: Float, width: Float, height: Float, back: Color) {
    drawRoundRect(back, Offset(left, top), Size(width, height), CornerRadius(height / 2))
    clipRect(left, top, left + width, top + height) {
        var x = left - height
        while (x < left + width + height) {
            drawLine(Color.White, Offset(x, top + height), Offset(x + height, top), strokeWidth = 2.dp.toPx())
            x += 6.dp.toPx()
        }
    }
}

/** Old zone (dashed) above the new zone (hatched, design-system goal zone), target marked. */
@Composable
private fun ZoneCompare(before: CalorieZone?, after: CalorieZone) {
    val tm = rememberTextMeasurer()
    val lo = minOf(after.low, before?.low ?: after.low) - 120
    val hi = maxOf(after.high, before?.high ?: after.high) + 60
    Canvas(Modifier.fillMaxWidth().height(70.dp).semantics {
        contentDescription = "New calorie zone ${kcal10(after.low)} to ${kcal10(after.high)}, target ${kcal10(after.target)}" + (before?.let { ", last cycle ${kcal10(it.low)} to ${kcal10(it.high)}" } ?: "")
    }) {
        val x = { v: Double -> ((v - lo) / (hi - lo) * size.width).toFloat() }
        val dp = 1.dp.toPx()
        before?.let { b ->
            drawRoundRect(FuelColors.Subtle, Offset(x(b.low), 8 * dp), Size(x(b.high) - x(b.low), 14 * dp), CornerRadius(7 * dp), style = Stroke(1.5f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * dp, 3 * dp))))
            drawLine(FuelColors.Subtle, Offset(x(b.target), 5 * dp), Offset(x(b.target), 25 * dp), 2 * dp)
            label(tm, "last cycle", x(b.low) - 6 * dp, 15 * dp, FuelColors.Subtle, 9.5f, align = TextAlign.End)
        }
        hatch(x(after.low), 32 * dp, x(after.high) - x(after.low), 16 * dp, FuelColors.AccentSoft)
        drawCircle(FuelColors.Accent, 2 * dp, Offset(x(after.low), 28 * dp))
        drawCircle(FuelColors.Accent, 2 * dp, Offset(x(after.high), 28 * dp))
        drawLine(FuelColors.Ink, Offset(x(after.target), 29 * dp), Offset(x(after.target), 51 * dp), 2.5f * dp)
        label(tm, "new", x(after.low) - 6 * dp, 40 * dp, FuelColors.AccentText, 9.5f, bold = true, align = TextAlign.End)
        label(tm, kcal10(after.low), x(after.low), 62 * dp, FuelColors.Muted, 9.5f)
        label(tm, kcal10(after.target), x(after.target), 62 * dp, FuelColors.Ink, 10.5f, bold = true)
        label(tm, kcal10(after.high), x(after.high), 62 * dp, FuelColors.Muted, 9.5f)
    }
}

/** Daily weigh-ins of both compared cycles, A weeks shaded, each cycle's average as a line. */
@Composable
private fun WeightChart(c: CheckInResult, m: ModelState) {
    val tm = rememberTextMeasurer()
    val from = c.windowStart.minusDays(14)
    val to = c.windowEnd
    val pts = m.dailyWeights.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
    if (pts.size < 2) return
    val values = pts.map { it.kg } + listOfNotNull(c.avgWeightKg, c.prevAvgWeightKg)
    val lo = values.min() - 0.3
    val hi = values.max() + 0.3
    val sched = m.run.schedule
    Canvas(Modifier.fillMaxWidth().height(132.dp).semantics {
        contentDescription = "Daily weigh-ins over four weeks" + (c.avgWeightKg?.let { ", average ${fmt1(it)} kg these two weeks" } ?: "") + (c.prevAvgWeightKg?.let { ", ${fmt1(it)} kg before" } ?: "")
    }) {
        val dp = 1.dp.toPx()
        val l = 30 * dp; val top = 16 * dp; val bottom = size.height - 18 * dp
        val w = size.width - l
        val dayW = w / 28f
        val x = { d: LocalDate -> l + (ChronoUnit.DAYS.between(from, d) + 0.5f) * dayW }
        val y = { v: Double -> (top + (hi - v) / (hi - lo) * (bottom - top)).toFloat() }
        var k = 0
        while (k < 28) {
            val d = from.plusDays(k.toLong())
            var j = k
            while (j < 28 && sched.weekType(from.plusDays(j.toLong())) == sched.weekType(d)) j++
            if (sched.weekType(d) == WeekType.A) drawRect(FuelColors.Background, Offset(l + k * dayW, top), Size((j - k) * dayW, bottom - top))
            if (j - k >= 3) label(tm, "${sched.weekType(d).name} WEEK", l + (k + j) / 2f * dayW, top - 7 * dp, FuelColors.Subtle, 8.5f, bold = true)
            k = j
        }
        val step = if (hi - lo > 3) 1.0 else 0.5
        var g = Math.ceil(lo / step) * step
        while (g <= hi) {
            drawLine(FuelColors.Line, Offset(l, y(g)), Offset(size.width, y(g)), 1 * dp)
            label(tm, if (step < 1) fmt1(g) else g.roundToInt().toString(), l - 5 * dp, y(g), FuelColors.Subtle, 9f, align = TextAlign.End)
            g += step
        }
        val mid = l + 14 * dayW
        drawLine(FuelColors.InputBorder, Offset(mid, top), Offset(mid, bottom), 1 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * dp, 3 * dp)))
        pts.forEach { p ->
            val current = !p.date.isBefore(c.windowStart)
            drawCircle(Color.White, 3.6f * dp, Offset(x(p.date), y(p.kg)))
            drawCircle(if (current) FuelColors.Ink else FuelColors.Subtle, 2.6f * dp, Offset(x(p.date), y(p.kg)))
        }
        c.prevAvgWeightKg?.let {
            drawLine(FuelColors.Muted, Offset(l + 2 * dp, y(it)), Offset(mid - 2 * dp, y(it)), 2.5f * dp, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(5 * dp, 4 * dp)))
            label(tm, "avg ${fmt1(it)}", l + 4 * dp, y(it) - 9 * dp, FuelColors.Muted, 10f, bold = true, align = TextAlign.Start)
        }
        c.avgWeightKg?.let {
            drawLine(FuelColors.Accent, Offset(mid + 2 * dp, y(it)), Offset(size.width - 2 * dp, y(it)), 3 * dp, StrokeCap.Round)
            label(tm, "avg ${fmt1(it)}", size.width - 4 * dp, y(it) + 11 * dp, FuelColors.AccentText, 10f, bold = true, align = TextAlign.End)
        }
        label(tm, from.format(SHORT), l, size.height - 6 * dp, FuelColors.Subtle, 9f, align = TextAlign.Start)
        label(tm, c.windowStart.format(SHORT), mid, size.height - 6 * dp, FuelColors.Subtle, 9f)
        label(tm, to.format(SHORT), size.width, size.height - 6 * dp, FuelColors.Subtle, 9f, align = TextAlign.End)
    }
}

/** Actual rate (%/week) as a marker on an axis with the hatched goal band. */
@Composable
private fun RateGauge(actualPct: Double, goal: GoalRange, status: RateStatus) {
    val tm = rememberTextMeasurer()
    // Axis in "goal direction": for a loss goal, more loss is to the right.
    val sign = if (goal.highPct <= 0 && !goal.isMaintain) -1.0 else 1.0
    val a = actualPct * sign
    val g1 = minOf(goal.lowPct * sign, goal.highPct * sign)
    val g2 = maxOf(goal.lowPct * sign, goal.highPct * sign)
    val lo = minOf(0.0, a, g1 - 0.1).let { if (goal.isMaintain) minOf(it, -0.5) else it }
    val hi = maxOf(1.0, a + 0.1, g2 + 0.2)
    val col = if (status == RateStatus.ON_TRACK) FuelColors.Accent else FuelColors.Warning
    Canvas(Modifier.fillMaxWidth().height(54.dp).semantics { contentDescription = "Rate ${pct(actualPct)} against goal ${goalLabel(goal)} per week" }) {
        val dp = 1.dp.toPx()
        val pad = 8 * dp
        val x = { v: Double -> (pad + (v - lo) / (hi - lo) * (size.width - 2 * pad)).toFloat() }
        drawRoundRect(FuelColors.TrackStrong, Offset(pad, 20 * dp), Size(size.width - 2 * pad, 10 * dp), CornerRadius(5 * dp))
        val gw = maxOf(x(g2) - x(g1), 4 * dp)
        hatch(x(g1), 20 * dp, gw, 10 * dp, FuelColors.AccentSoft)
        drawCircle(FuelColors.Accent, 2 * dp, Offset(x(g1), 15 * dp))
        drawCircle(FuelColors.Accent, 2 * dp, Offset(x(g2), 15 * dp))
        label(tm, "goal ${goalLabel(goal).substringAfter(' ')}", (x(g1) + x(g2)) / 2, 8 * dp, FuelColors.AccentText, 9.5f, bold = true)
        val xa = x(a)
        drawPath(Path().apply { moveTo(xa - 6 * dp, 38 * dp); lineTo(xa + 6 * dp, 38 * dp); lineTo(xa, 30 * dp); close() }, col)
        label(tm, pct(actualPct), xa, 47 * dp, if (status == RateStatus.ON_TRACK) FuelColors.AccentText else FuelColors.WarningText, 10.5f, bold = true)
        label(tm, "0", x(0.0), 47 * dp, FuelColors.Subtle, 9f)
    }
}

/** What you ate → what the scale implies → the estimate moving part of the way. */
@Composable
private fun Steering(ate: Double, observed: Double, observedSd: Double, prior: Double, posterior: Double, gain: Double) {
    val tm = rememberTextMeasurer()
    val lo = minOf(ate, observed - observedSd, prior) - 80
    val hi = maxOf(ate, observed + observedSd, prior) + 120
    Canvas(Modifier.fillMaxWidth().height(112.dp).semantics {
        contentDescription = "You ate ${kcal10(ate)} kcal. Measured maintenance ${kcal10(observed)}. Estimate moves from ${kcal10(prior)} to ${kcal10(posterior)}."
    }) {
        val dp = 1.dp.toPx()
        val pad = 10 * dp
        val x = { v: Double -> (pad + (v - lo) / (hi - lo) * (size.width - 2 * pad)).toFloat() }
        val ay = 56 * dp
        drawLine(FuelColors.TrackStrong, Offset(pad, ay), Offset(size.width - pad, ay), 2 * dp)
        var t = Math.ceil(lo / 100) * 100
        while (t <= hi) { drawLine(FuelColors.InputBorder, Offset(x(t), ay - 3 * dp), Offset(x(t), ay + 3 * dp), 1 * dp); t += 100 }
        val xa = x(ate); val xm = x(observed); val xo = x(prior); val xn = x(posterior)
        val balance = observed - ate
        drawPath(Path().apply { moveTo(xa, 26 * dp); lineTo(xa, 20 * dp); lineTo(xm, 20 * dp); lineTo(xm, 26 * dp) }, FuelColors.Fat, style = Stroke(1.5f * dp))
        label(tm, "${if (balance >= 0) "−" else "+"}${kcal10(abs(balance))} kcal/day from the scale", (xa + xm) / 2, 12 * dp, FuelColors.WarningText, 10.5f, bold = true)
        label(tm, "you ate", xa, 40 * dp, FuelColors.Muted, 10f, bold = true)
        label(tm, "measured", xm, 40 * dp, FuelColors.WarningText, 10f, bold = true)
        drawRoundRect(FuelColors.FatTint, Offset(x(observed - observedSd), ay - 5 * dp), Size(x(observed + observedSd) - x(observed - observedSd), 10 * dp), CornerRadius(5 * dp))
        drawCircle(FuelColors.Subtle, 6 * dp, Offset(xa, ay))
        drawCircle(Color.White, 5 * dp, Offset(xo, ay))
        drawCircle(FuelColors.Subtle, 5 * dp, Offset(xo, ay), style = Stroke(2 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * dp, 2 * dp))))
        drawCircle(Color.White, 6 * dp, Offset(xm, ay))
        drawCircle(FuelColors.Fat, 6 * dp, Offset(xm, ay), style = Stroke(2.5f * dp))
        drawRoundRect(FuelColors.Accent, Offset(xn - 3 * dp, ay - 9 * dp), Size(6 * dp, 18 * dp), CornerRadius(3 * dp))
        label(tm, kcal10(ate), xa, ay + 20 * dp, FuelColors.Ink, 10.5f, bold = true)
        val priorLeft = xo <= xn
        label(tm, kcal10(prior), if (priorLeft) xo - 3 * dp else xo + 3 * dp, ay + 20 * dp, FuelColors.Subtle, 10f, bold = true, align = if (priorLeft) TextAlign.End else TextAlign.Start)
        label(tm, kcal10(posterior), if (priorLeft) xn + 2 * dp else xn - 2 * dp, ay + 20 * dp, FuelColors.AccentText, 10.5f, bold = true, align = if (priorLeft) TextAlign.Start else TextAlign.End)
        label(tm, kcal10(observed), xm + 8 * dp, ay, FuelColors.WarningText, 10.5f, bold = true, align = TextAlign.Start)
        val ry = ay + 34 * dp
        drawLine(FuelColors.TrackStrong, Offset(xo, ry), Offset(xm, ry), 4 * dp, StrokeCap.Round)
        drawLine(FuelColors.Accent, Offset(xo, ry), Offset(xn, ry), 4 * dp, StrokeCap.Round)
        val text = "estimate moves ${(gain * 100).roundToInt()} % of the gap"
        if (xm >= xo) label(tm, text, minOf(xo, xm) - 8 * dp, ry, FuelColors.AccentText, 10.5f, bold = true, align = TextAlign.End)
        else label(tm, text, maxOf(xo, xm) + 8 * dp, ry, FuelColors.AccentText, 10.5f, bold = true, align = TextAlign.Start)
    }
}

/** Estimate line with its likely range, measured cycles as hollow dots. */
@Composable
private fun SteeringHistory(points: List<SteeringPoint>) {
    val tm = rememberTextMeasurer()
    val vals = points.flatMap { listOfNotNull(it.observedKcal, it.estimateKcal + it.estimateSd, it.estimateKcal - it.estimateSd) }
    val lo = (vals.min() / 100).toInt() * 100.0
    val hi = (vals.max() / 100 + 1).toInt() * 100.0
    Canvas(Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = "Maintenance estimate over the last ${points.size} check-ins, moving part of the way towards each measurement" }) {
        val dp = 1.dp.toPx()
        val l = 34 * dp; val r = 8 * dp; val top = 8 * dp; val bottom = size.height - 16 * dp
        val n = points.size
        val x = { k: Int -> l + k * (size.width - l - r) / maxOf(1, n - 1) }
        val y = { v: Double -> (top + (hi - v) / (hi - lo) * (bottom - top)).toFloat() }
        val step = if (hi - lo > 600) 200.0 else 100.0
        var g = lo
        while (g <= hi) { drawLine(FuelColors.Line, Offset(l, y(g)), Offset(size.width - r, y(g)), 1 * dp); label(tm, fmt(g), l - 5 * dp, y(g), FuelColors.Subtle, 9f, align = TextAlign.End); g += step }
        val band = Path().apply {
            points.forEachIndexed { k, p -> if (k == 0) moveTo(x(k), y(p.estimateKcal + p.estimateSd)) else lineTo(x(k), y(p.estimateKcal + p.estimateSd)) }
            for (k in n - 1 downTo 0) lineTo(x(k), y(points[k].estimateKcal - points[k].estimateSd))
            close()
        }
        drawPath(band, FuelColors.AccentBg)
        val line = Path().apply { points.forEachIndexed { k, p -> if (k == 0) moveTo(x(k), y(p.estimateKcal)) else lineTo(x(k), y(p.estimateKcal)) } }
        drawPath(line, FuelColors.Accent, style = Stroke(2.5f * dp))
        points.forEachIndexed { k, p ->
            p.observedKcal?.let { o ->
                drawLine(FuelColors.Fat, Offset(x(k), y(o)), Offset(x(k), y(p.estimateKcal)), 1 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * dp, 2 * dp)))
                drawCircle(Color.White, 3.5f * dp, Offset(x(k), y(o)))
                drawCircle(FuelColors.Fat, 3.5f * dp, Offset(x(k), y(o)), style = Stroke(2 * dp))
            }
            drawCircle(FuelColors.Accent, (if (k == n - 1) 4f else 3f) * dp, Offset(x(k), y(p.estimateKcal)))
            label(tm, p.checkIn.format(SHORT), x(k), size.height - 5 * dp, FuelColors.Subtle, 9f, align = if (k == 0) TextAlign.Start else if (k == n - 1) TextAlign.End else TextAlign.Center)
        }
    }
}

private data class Style(val name: String, val unit: String, val band: Color, val dot: Color)

private fun style(n: CheckInNutrient) = when (n) {
    CheckInNutrient.CALORIES -> Style("Calories", "kcal", FuelColors.Line, FuelColors.Subtle)
    CheckInNutrient.PROTEIN -> Style("Protein", "g", Color(0xFFDCDDFB), FuelColors.Protein)
    CheckInNutrient.FAT -> Style("Fat", "g", Color(0xFFFBE0D0), FuelColors.Fat)
    CheckInNutrient.CARBS -> Style("Carbs", "g", FuelColors.CarbsSoft, FuelColors.Carbs)
    CheckInNutrient.FIBER -> Style("Fiber", "g", FuelColors.FiberSoft, FuelColors.Fiber)
}

private val DOT_Y = listOf(0.3f, 0.62f, 0.42f, 0.7f, 0.36f, 0.58f, 0.5f, 0.33f, 0.66f, 0.45f, 0.54f, 0.26f, 0.74f, 0.5f)

@Composable
private fun NutrientRow(n: NutrientWeek) {
    val st = style(n.nutrient)
    fun f(v: Double?) = v?.let { if (n.nutrient == CheckInNutrient.CALORIES) kcal10(it) else fmt(it) } ?: "—"
    val ref = n.bandHigh?.let { (n.bandLow!! + it) / 2 } ?: n.bandLow ?: n.actualAvg ?: 1.0
    val good = n.loggedDays > 0 && n.daysInRange * 7 >= n.loggedDays * 5
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(116.dp)) {
            Text(buildAnnotatedString { append("${st.name} "); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(f(n.actualAvg)) }; withStyle(SpanStyle(color = FuelColors.Muted)) { append(" ${st.unit}") } }, style = FuelType.Meta, color = FuelColors.Ink, maxLines = 1)
            Text("plan ${f(n.plannedAvg)} ${st.unit}", style = FuelType.Tiny, color = FuelColors.Muted)
        }
        Canvas(Modifier.weight(1f).height(24.dp).semantics { contentDescription = "${st.name}: ${n.loggedDays} daily values against the target range, average ${f(n.actualAvg)}" }) {
            val w = size.width
            fun x(v: Double) = (((v / ref) - 0.6) / 0.8 * w).toFloat().coerceIn(2f, w - 2f)
            drawRect(FuelColors.Line2, Offset(0f, size.height / 2 - 1), Size(w, 2f))
            n.bandLow?.let { lo ->
                val bx = x(lo)
                val bw = (n.bandHigh?.let { x(it) } ?: w) - bx
                drawRoundRect(st.band, Offset(bx, size.height * 0.17f), Size(bw, size.height * 0.66f), CornerRadius(5.dp.toPx()))
            }
            n.dailyEaten.forEachIndexed { k, v ->
                drawCircle(Color.White, 3.6f * density / 1.5f * 1.5f, Offset(x(v), size.height * DOT_Y[k % DOT_Y.size]))
                drawCircle(st.dot, 2.6f * density, Offset(x(v), size.height * DOT_Y[k % DOT_Y.size]))
            }
            n.plannedAvg?.let { p -> drawRoundRect(Color.White, Offset(x(p) - 2 * density, 3f), Size(4 * density, size.height - 6f), CornerRadius(2 * density)); drawRoundRect(FuelColors.Muted, Offset(x(p) - 2 * density, 3f), Size(4 * density, size.height - 6f), CornerRadius(2 * density), style = Stroke(1.5f * density)) }
            n.actualAvg?.let { a -> drawRoundRect(FuelColors.Ink, Offset(x(a) - 1.5f * density, 2f), Size(3 * density, size.height - 4f), CornerRadius(1.5f * density)) }
        }
        Text("${n.daysInRange}/${n.loggedDays}", style = FuelType.MetaStrong, color = if (good) FuelColors.AccentDeep else FuelColors.WarningText, textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
    }
}

@Composable
private fun NutrientLegend() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Legend(Color(0xFFDCDDFB), "target")
        Legend(FuelColors.Protein, "day", round = true)
        Legend(FuelColors.Ink, "average", thin = true)
        Legend(FuelColors.Surface, "plan", thin = true, outlined = true)
    }
}

@Composable
private fun Legend(color: Color, label: String, round: Boolean = false, thin: Boolean = false, outlined: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(if (round) 3.dp else 2.dp)
        Box(
            Modifier.size(if (thin) 4.dp else if (round) 6.dp else 12.dp, if (thin) 10.dp else if (round) 6.dp else 8.dp)
                .background(color, shape).then(if (outlined) Modifier.border(1.5.dp, FuelColors.Muted, shape) else Modifier),
        )
        Spacer(Modifier.width(4.dp))
        Text(label, style = FuelType.Tiny, color = FuelColors.Muted)
    }
}
