package dev.jandoant.fuel.ui.energy

import dev.jandoant.fuel.core.time.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jandoant.fuel.core.model.ActivityLevel
import dev.jandoant.fuel.core.model.MethodEstimate
import dev.jandoant.fuel.core.model.Sex
import dev.jandoant.fuel.core.model.StartingAnswers
import dev.jandoant.fuel.core.model.StartingEstimate
import dev.jandoant.fuel.core.model.StartingEstimateModel
import dev.jandoant.fuel.core.model.StartingMethod
import dev.jandoant.fuel.core.model.WeekType
import dev.jandoant.fuel.data.repo.MeasuredMaintenance
import dev.jandoant.fuel.ui.components.FuelCard
import dev.jandoant.fuel.ui.components.FuelIcons
import dev.jandoant.fuel.ui.components.IconButton44
import dev.jandoant.fuel.ui.components.NumberField
import dev.jandoant.fuel.ui.components.PrimaryButton
import dev.jandoant.fuel.ui.components.SecondaryButton
import dev.jandoant.fuel.ui.components.SegmentedTabs
import dev.jandoant.fuel.ui.components.StatusChip
import dev.jandoant.fuel.ui.components.TextLink
import dev.jandoant.fuel.ui.components.Tone
import dev.jandoant.fuel.ui.components.fmt
import dev.jandoant.fuel.ui.nav.Navigator
import dev.jandoant.fuel.ui.nav.appContainer
import dev.jandoant.fuel.ui.theme.FuelColors
import dev.jandoant.fuel.ui.theme.FuelType
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private fun kcal10(v: Double) = fmt((v / 10).roundToInt() * 10)

/** Labels of the activity levels; they describe a whole week (daily life plus training). */
private val ActivityLevel.title: String get() = when (this) {
    ActivityLevel.SEDENTARY -> "Sedentary"
    ActivityLevel.LIGHT -> "Light"
    ActivityLevel.MODERATE -> "Moderate"
    ActivityLevel.VERY -> "Very active"
    ActivityLevel.EXTRA -> "Extra active"
}
private val ActivityLevel.hint: String get() = when (this) {
    ActivityLevel.SEDENTARY -> "Desk job, little walking, no training"
    ActivityLevel.LIGHT -> "Desk job with daily walks or 1–2 easy sessions"
    ActivityLevel.MODERATE -> "On your feet part of the day or 3–4 sessions"
    ActivityLevel.VERY -> "Physical job or 5–6 hard sessions"
    ActivityLevel.EXTRA -> "Physical job plus daily hard training"
}
private fun factorLabel(f: Double) = "×" + String.format(Locale.US, "%.3f", f).trimEnd('0').trimEnd('.')

/**
 * Starting-calories questionnaire (decision #41, prototype `StartingCalories.dc.html`). Three steps: about you,
 * activity per A/B week, result. Formulas only seed the starting maintenance of a phase; from the first check-in
 * on, only intake and the weight trend move it.
 *
 * [freshStart] = opened from "Start fresh from today": the result starts a new phase. Otherwise (from Energy) it
 * sets the current phase's starting maintenance.
 */
@Composable
fun StartingCaloriesScreen(nav: Navigator, freshStart: Boolean) {
    val c = appContainer()
    val model by c.model.state.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle(null)
    val m = model
    val s = settings
    if (m == null || s == null) return Box(Modifier.fillMaxSize())
    val scope = rememberCoroutineScope()

    var step by rememberSaveable { mutableIntStateOf(0) }
    var sex by rememberSaveable { mutableStateOf(s.profileSex ?: Sex.MALE) }
    var birthYear by rememberSaveable { mutableStateOf(s.birthYear) }
    var height by rememberSaveable { mutableStateOf(s.heightCm) }
    var weight by rememberSaveable { mutableStateOf((m.trendToday ?: m.dailyWeights.lastOrNull()?.kg)?.let { (it * 10).roundToInt() / 10.0 }) }
    var aWeek by rememberSaveable { mutableStateOf(s.aWeekActivity) }
    var bWeek by rememberSaveable { mutableStateOf(s.bWeekActivity) }

    val year = m.today.year
    val age = birthYear?.let { year - it }
    val aboutValid = age != null && age in 14..100 && (height ?: 0.0) in 120.0..230.0 && (weight ?: 0.0) in 30.0..300.0
    val answers = if (aboutValid && aWeek != null && bWeek != null) StartingAnswers(sex, age!!, height!!, weight!!, aWeek!!, bWeek!!) else null
    val own = m.measuredMaintenance(freshStart)

    fun finish(kcal: Double) = scope.launch {
        c.settings.update { it.copy(profileSex = sex, birthYear = birthYear, heightCm = height, aWeekActivity = aWeek, bWeekActivity = bWeek) }
        if (freshStart) {
            c.model.startFresh(kcal)
            c.messages.show("New phase started today at ${fmt(kcal)} kcal. Nothing was deleted.")
        } else {
            c.model.setStartingMaintenance(m.phase.id, kcal)
            c.messages.show("Starting maintenance set to ${fmt(kcal)} kcal.")
        }
        nav.back()
    }

    val titles = listOf("About you", "How active are your weeks?", "Your starting estimate")
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton44(FuelIcons.CLOSE, "Close", { nav.back() }, iconSize = 20.dp)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text("Starting calories · step ${step + 1} of 3", style = FuelType.Meta, color = FuelColors.Muted)
                Text(titles[step], style = FuelType.PageTitle, color = FuelColors.Ink)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { i -> Box(Modifier.weight(1f).height(4.dp).background(if (i <= step) FuelColors.Accent else FuelColors.Line, RoundedCornerShape(2.dp))) }
        }

        when (step) {
            0 -> {
                FuelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Sex", style = FuelType.BodyStrong, color = FuelColors.Ink)
                        SegmentedTabs(listOf("Male", "Female"), if (sex == Sex.MALE) 0 else 1, { sex = if (it == 0) Sex.MALE else Sex.FEMALE })
                        FieldRow("Birth year", age?.takeIf { it in 14..100 }?.let { "$it years" }) {
                            NumberField(birthYear?.toDouble(), { v -> birthYear = v?.toInt() }, "Birth year", width = 80.dp, allowEmpty = true)
                        }
                        FieldRow("Height", null, unit = "cm") {
                            NumberField(height, { height = it }, "Height in centimetres", width = 80.dp, allowEmpty = true)
                        }
                        FieldRow("Weight", if (m.trendToday != null) "From your weight trend · edit if needed" else null, unit = "kg") {
                            NumberField(weight, { weight = it }, "Weight in kilograms", width = 80.dp, allowEmpty = true)
                        }
                    }
                }
                Text(
                    "These only seed your starting maintenance. From the first check-in on, only what you eat and what the scale shows move it.",
                    style = FuelType.Meta, color = FuelColors.Muted,
                )
                PrimaryButton("Next", { step = 1 }, Modifier.fillMaxWidth(), enabled = aboutValid)
                if (freshStart) {
                    val keep = m.snapshotToday.maintenance.kcal
                    TextLink("Skip and start at ${kcal10(keep)} kcal (current estimate)", { finish((keep / 10).roundToInt() * 10.0) }, Modifier.align(Alignment.CenterHorizontally), color = FuelColors.Muted, style = FuelType.Meta)
                }
            }
            1 -> {
                ActivityCard(WeekType.A, aWeek) { aWeek = it }
                ActivityCard(WeekType.B, bWeek) { bWeek = it }
                if (aWeek != null && bWeek != null) {
                    Text(
                        "A and B weeks alternate, so your two-week burn uses the average: ${factorLabel((aWeek!!.factor + bWeek!!.factor) / 2)}.",
                        style = FuelType.Meta, color = FuelColors.Muted,
                    )
                }
                PrimaryButton("See estimate", { step = 2 }, Modifier.fillMaxWidth(), enabled = answers != null)
                SecondaryButton("Back", { step = 0 }, Modifier.fillMaxWidth())
            }
            else -> {
                val a = answers ?: run {
                    SecondaryButton("Back", { step = 0 }, Modifier.fillMaxWidth())
                    return@Column
                }
                val est = StartingEstimateModel.estimate(a, own?.estimate)
                val kcal = (est.suggestedKcal / 10).roundToInt() * 10.0
                ResultCard(est, a, own)
                FuelCard {
                    Text("What happens next", style = FuelType.SectionHeading, color = FuelColors.Ink)
                    Spacer(Modifier.height(8.dp))
                    val next = if (freshStart) s.schedule(m.today).nextCycleCheckIn(m.today) else m.nextCheckIn
                    Text(buildAnnotatedString {
                        if (freshStart) {
                            append("New phase starts today at ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("${fmt(kcal)} kcal") }
                            append(" maintenance. Your first target follows from your goal at the first weigh-in.")
                        } else {
                            append("Your current phase uses ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("${fmt(kcal)} kcal") }
                            append(" as its starting maintenance and is recalculated from its start.")
                        }
                        append(" From the check-in on ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(next.format(DAY)) }
                        append(", only what you eat and what the scale shows move the estimate.")
                    }, style = FuelType.Small, color = FuelColors.Ink2)
                }
                PrimaryButton(
                    if (freshStart) "Start new phase at ${fmt(kcal)} kcal" else "Use ${fmt(kcal)} kcal",
                    { finish(kcal) }, Modifier.fillMaxWidth(),
                )
                SecondaryButton("Back", { step = 1 }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun FieldRow(label: String, sub: String?, unit: String? = null, field: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = FuelType.BodyStrong, color = FuelColors.Ink)
            if (sub != null) Text(sub, style = FuelType.Tiny, color = FuelColors.Muted)
        }
        field()
        Text(unit?.let { " $it" } ?: "", style = FuelType.Meta, color = FuelColors.Muted, modifier = Modifier.width(30.dp))
    }
}

@Composable
private fun ActivityCard(week: WeekType, selected: ActivityLevel?, onPick: (ActivityLevel) -> Unit) {
    FuelCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${week.name} WEEK", style = FuelType.Micro.copy(fontWeight = FontWeight.ExtraBold), color = FuelColors.Ink,
                modifier = Modifier.background(FuelColors.Line2, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            Text("a typical ${week.name} week", style = FuelType.Meta, color = FuelColors.Muted)
        }
        Spacer(Modifier.height(6.dp))
        ActivityLevel.entries.forEach { level ->
            val on = level == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .heightIn(min = 52.dp)
                    .background(if (on) FuelColors.AccentBg else Color.Transparent, RoundedCornerShape(12.dp))
                    .border(1.dp, if (on) FuelColors.Accent else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable(role = Role.RadioButton, onClick = { onPick(level) })
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(20.dp).border(2.dp, if (on) FuelColors.Accent else FuelColors.CheckOutline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (on) Box(Modifier.size(10.dp).background(FuelColors.Accent, CircleShape)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(level.title, style = FuelType.BodyStrong, color = FuelColors.Ink)
                    Text(level.hint, style = FuelType.Tiny, color = FuelColors.Muted)
                }
                Text(factorLabel(level.factor), style = FuelType.Meta, color = FuelColors.Muted)
            }
        }
    }
}

/** Big number plus one range bar per method on a shared kcal axis; dashed line = the suggested value. */
@Composable
private fun ResultCard(est: StartingEstimate, a: StartingAnswers, own: MeasuredMaintenance?) {
    val rows = buildList<Triple<String, String?, MethodEstimate>> {
        est.methods.filter { it.method != StartingMethod.OWN_DATA }.forEach { me ->
            val bmr = if (me.method == StartingMethod.MIFFLIN_ST_JEOR) StartingEstimateModel.mifflinStJeor(a) else StartingEstimateModel.harrisBenedict(a)
            val name = if (me.method == StartingMethod.MIFFLIN_ST_JEOR) "Mifflin-St Jeor" else "Harris-Benedict"
            add(Triple(name, "BMR ${fmt(bmr)} ${factorLabel(est.activityFactor)}", me))
        }
        add(Triple("Formula average", null, MethodEstimate(StartingMethod.MIFFLIN_ST_JEOR, est.formulaAverageKcal, StartingEstimateModel.FORMULA_SD)))
        est.methods.firstOrNull { it.method == StartingMethod.OWN_DATA }?.let { me ->
            add(Triple("Your last phase", own?.let { "measured, ${it.from.format(SHORT)} – ${it.to.format(SHORT)}" }, me))
        }
    }
    val lo = floor(rows.minOf { it.third.kcal - it.third.sd } / 100) * 100
    val hi = ceil(rows.maxOf { it.third.kcal + it.third.sd } / 100) * 100
    FuelCard(border = FuelColors.Accent) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("Starting maintenance", style = FuelType.MetaStrong, color = FuelColors.Muted)
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)) { append(kcal10(est.suggestedKcal)) }
                    append("  kcal/day")
                }, style = FuelType.BodyStrong, color = FuelColors.Ink)
            }
            StatusChip("±${kcal10(est.suggestedSd)}", Tone.OK)
        }
        Spacer(Modifier.height(8.dp))
        rows.forEachIndexed { i, (name, sub, me) ->
            val ownRow = name == "Your last phase"
            val avgRow = name == "Formula average"
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = FuelColors.Ink)) { append(name) }
                        if (sub != null) append("  $sub")
                    }, style = FuelType.Meta, color = FuelColors.Muted, modifier = Modifier.weight(1f))
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = if (ownRow) FuelColors.Fat else FuelColors.Ink)) { append(kcal10(me.kcal)) }
                        append(" ±${kcal10(me.sd)}")
                    }, style = FuelType.Meta, color = FuelColors.Muted)
                }
                RangeBar(me.kcal, me.sd, est.suggestedKcal, lo, hi, color = when { ownRow -> FuelColors.Fat; avgRow -> FuelColors.Ink; else -> FuelColors.Subtle }, label = "$name ${kcal10(me.kcal)} plus or minus ${kcal10(me.sd)} kcal")
            }
            if (i == rows.lastIndex) {
                Row(Modifier.fillMaxWidth()) {
                    Text(fmt(lo), style = FuelType.Micro, color = FuelColors.Muted)
                    Spacer(Modifier.weight(1f))
                    Text(fmt((lo + hi) / 2), style = FuelType.Micro, color = FuelColors.Muted)
                    Spacer(Modifier.weight(1f))
                    Text(fmt(hi), style = FuelType.Micro, color = FuelColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val ownMe = est.methods.firstOrNull { it.method == StartingMethod.OWN_DATA }
        Text(
            buildAnnotatedString {
                if (ownMe != null) {
                    val ratio = (StartingEstimateModel.FORMULA_SD / ownMe.sd).roundToInt().coerceAtLeast(1)
                    append("The two formulas are averaged. Your last phase measured your real burn")
                    append(if (ratio >= 2) ", which is about $ratio× more precise, so it counts more: " else ", and it is combined with them: ")
                } else {
                    append("The two formulas are averaged: ")
                }
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = FuelColors.Ink)) { append(kcal10(est.suggestedKcal)) }
                append(" (dashed line).")
                if (ownMe == null) append(" Formulas can be off by ±300 kcal for one person, so the first check-ins will correct it.")
            },
            style = FuelType.Meta, color = FuelColors.Muted,
        )
    }
}

@Composable
private fun RangeBar(kcal: Double, sd: Double, suggested: Double, lo: Double, hi: Double, color: Color, label: String) {
    Canvas(Modifier.fillMaxWidth().height(18.dp).semantics { contentDescription = label }) {
        fun x(v: Double) = ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f) * size.width
        val cy = size.height / 2
        drawLine(FuelColors.Line2, Offset(0f, cy), Offset(size.width, cy), strokeWidth = 1.dp.toPx())
        val h = 8.dp.toPx()
        drawRoundRect(color.copy(alpha = 0.22f), Offset(x(kcal - sd), cy - h / 2), Size(x(kcal + sd) - x(kcal - sd), h), CornerRadius(h / 2))
        drawCircle(color, 5.dp.toPx(), Offset(x(kcal), cy))
        val sx = x(suggested)
        drawLine(
            FuelColors.Accent, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
        )
    }
}
