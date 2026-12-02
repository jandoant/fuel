package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.food.BuiltInFoods
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.domain.RecipeTemplate
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.CalorieLine
import dev.jandoant.fuel.core.model.CalorieZone
import dev.jandoant.fuel.core.model.DaySummary
import dev.jandoant.fuel.core.model.DisplayZone
import dev.jandoant.fuel.core.model.FoodQuality
import dev.jandoant.fuel.core.model.GramRange
import dev.jandoant.fuel.core.model.MacroNumbers
import dev.jandoant.fuel.core.model.MacroTargets
import dev.jandoant.fuel.core.model.MicroReport
import dev.jandoant.fuel.core.model.MicroRow
import dev.jandoant.fuel.core.model.MicroScope
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.NutrientLine
import dev.jandoant.fuel.core.model.NutrientStatus
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.core.model.StatusTone
import dev.jandoant.fuel.core.model.tone
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/*
 * What the React app receives: plain JSON objects (dates as ISO "YYYY-MM-DD"), with the status wording of the phone
 * (app/ui/components/StatusText.kt) already applied, so both apps say the same thing.
 */

fun fmt(n: Int): String {
    val s = abs(n).toString().reversed().chunked(3).joinToString(",").reversed()
    return if (n < 0) "-$s" else s
}

fun fmt(v: Double): String = fmt(v.roundToInt())

@Serializable data class NumbersDto(val kcal: Int, val p: Int, val f: Int, val c: Int, val fib: Int)
@Serializable data class RangeDto(val min: Int, val max: Int?, val text: String)
@Serializable data class ZoneDto(val low: Int, val high: Int, val target: Int)
@Serializable data class TargetsDto(val protein: RangeDto, val fat: RangeDto, val fiber: RangeDto)

@Serializable
data class StatusDto(
    /** fits | short | over | eatenOver | none */
    val kind: String,
    val amount: Int? = null,
    /** ok | warning | danger | none */
    val tone: String,
    /** "fits", "11 g short", "eaten 3 g over" (macro chip). */
    val short: String,
)

@Serializable data class LineDto(val eaten: Int, val planned: Int, val stillPlanned: Int, val range: RangeDto?, val status: StatusDto)

@Serializable
data class CalorieLineDto(
    val eaten: Int,
    val planned: Int,
    val stillPlanned: Int,
    val zone: ZoneDto?,
    val status: StatusDto,
    /** Status line on Today ("fits · 120 spare"). */
    val text: String,
    /** Plan-day chip ("Fits target", "140 kcal short", "Empty"). */
    val planDay: String,
    val headline: Int?,
    val overGoal: Boolean,
)

@Serializable data class SummaryDto(val calories: CalorieLineDto, val protein: LineDto, val fat: LineDto, val carbs: LineDto, val fiber: LineDto)

@Serializable
data class UnitDto(
    val id: String, val name: String, val shortName: String, val grams: Double, val step: Double, val min: Double,
    val max: Double?, val isDefault: Boolean, val isGrams: Boolean, val source: String,
)

@Serializable
data class PortionDto(
    val id: String, val foodId: String, val name: String, val brand: String?, val unitId: String, val amount: Double,
    /** Stepper text ("150", "1.5"). */
    val amountText: String,
    /** "150 g", "1.5 cup". */
    val label: String,
    val gramsHint: String,
    val grams: Double,
    val numbers: NumbersDto,
    val hasEnergy: Boolean,
    val units: List<UnitDto>,
)

@Serializable
data class EntryDto(
    val id: String, val date: String, val slotId: String, val kind: String, val title: String, val name: String,
    val templateId: String?, val eaten: Boolean, val estimate: Boolean, val edited: Boolean, val amountText: String,
    val numbers: NumbersDto, val missingValues: Boolean, val portions: List<PortionDto>,
)

@Serializable data class SlotDto(val id: String, val name: String, val order: Int, val enabled: Boolean, val isExtra: Boolean)
@Serializable data class SectionDto(val slot: SlotDto, val entries: List<EntryDto>, val kcal: Int, val complete: Boolean, val estimate: Boolean)

@Serializable
data class MicroRowDto(
    val key: String, val name: String, val value: Double, val reference: Double, val unit: String, val isLimit: Boolean,
    val low: Boolean, val over: Boolean, val ratio: Double,
)

@Serializable
data class MicrosDto(
    val scope: String, val scopeLabel: String, val summary: String, val lowCount: Int, val overCount: Int,
    val limits: List<MicroRowDto>, val vitamins: List<MicroRowDto>, val coverage: String,
)

@Serializable
data class DayDto(
    val date: String, val isToday: Boolean, val isPast: Boolean, val sections: List<SectionDto>, val summary: SummaryDto,
    val micros: MicrosDto, val hasEstimates: Boolean, val eatenHasEstimates: Boolean, val zone: ZoneDto?, val targets: TargetsDto?,
    val trendKg: Double?,
)

@Serializable
data class FoodDto(
    val id: String, val name: String, val brand: String?, val displayName: String, val barcode: String?,
    /** OPEN_FOOD_FACTS | CUSTOM */
    val source: String, val sourceLabel: String, val favourite: Boolean, val hidden: Boolean, val editedByYou: Boolean,
    val createdByYou: Boolean, val hasEnergy: Boolean, val missing: List<String>, val per100: NumbersDto,
    val defaultUnitId: String, val defaultAmount: Double, val defaultLabel: String, val defaultNumbers: NumbersDto,
    val units: List<UnitDto>,
    /** Values that can't be right (FoodQuality, decision #61), as labels; empty when they look fine. */
    val issues: List<String> = emptyList(),
    /** Energy computed from the macros, for the "doesn't add up" hint; null while a macro is missing. */
    val macroKcal: Int? = null,
    /** Verified: a built-in basic food with curated values (decision #62) or a food the user verified (#63). */
    val trusted: Boolean = false,
    /** The user marked this food as verified themselves (decision #63). */
    val verified: Boolean = false,
)

@Serializable data class NutrientRowDto(val key: String, val label: String, val unit: String, val per100: Double?, val perServing: Double?, val overridden: Boolean, val indent: Boolean)

@Serializable
data class FoodDetailDto(
    val food: FoodDto, val nutrients: List<NutrientRowDto>, val servingLabel: String, val servingGrams: Double,
    val usedInEntries: Int, val usedInRecipes: Int, val sourceValues: Map<String, Double>, val values: Map<String, Double>,
    /** Where a built-in food's values come from ("USDA FoodData Central … #171688: Apples, raw, with skin"). */
    val sourceNote: String? = null,
)

@Serializable
data class RecipeDto(
    val id: String, val name: String, val tags: List<String>, val favourite: Boolean, val usage: Int,
    val numbers: NumbersDto, val ingredientCount: Int, val ingredients: List<PortionDto>, val missingValues: Boolean,
)

/** An item of the Add food lists: a food (with the portion it would be added with) or a recipe. */
@Serializable
data class ListItemDto(
    val kind: String, val id: String, val name: String, val brand: String?, val favourite: Boolean,
    val amountLabel: String, val numbers: NumbersDto, val hasEnergy: Boolean,
    val unitId: String?, val amount: Double?, val ingredientCount: Int, val custom: Boolean,
    /** Shown with a "Verified" badge: a built-in basic food (decision #62) or a food the user verified (#63). */
    val trusted: Boolean = false,
    /** The user marked this food as verified themselves (decision #63). */
    val verified: Boolean = false,
)

object Views {
    fun numbers(m: MacroNumbers) = NumbersDto(m.kcal, m.protein, m.fat, m.carbs, m.fiber)

    fun range(r: GramRange?): RangeDto? = r?.let { RangeDto(it.min, it.max, if (it.max == null) "≥${it.min}" else "${it.min}–${it.max}") }
    fun zone(z: DisplayZone?) = z?.let { ZoneDto(it.low, it.high, it.target) }
    fun zone(z: CalorieZone?) = zone(z?.display())
    fun targets(t: MacroTargets?) = t?.let { TargetsDto(range(it.protein)!!, range(it.fat)!!, range(it.fiber)!!) }

    fun status(s: NutrientStatus, unit: String = "g"): StatusDto {
        val tone = when (s.tone) { StatusTone.OK -> "ok"; StatusTone.WARNING -> "warning"; StatusTone.DANGER -> "danger"; StatusTone.NONE -> "none" }
        return when (s) {
            is NutrientStatus.Fits -> StatusDto("fits", s.vsTarget, tone, "fits")
            is NutrientStatus.Short -> StatusDto("short", s.amount, tone, "${fmt(s.amount)} $unit short")
            is NutrientStatus.Over -> StatusDto("over", s.amount, tone, "${fmt(s.amount)} $unit over")
            is NutrientStatus.EatenOver -> StatusDto("eatenOver", s.amount, tone, "eaten ${fmt(s.amount)} $unit over")
            NutrientStatus.NoTarget -> StatusDto("none", null, tone, "no target")
        }
    }

    private fun calorieText(line: CalorieLine): String = when (val s = line.status) {
        is NutrientStatus.Fits -> { val v = s.vsTarget ?: 0; if (v >= 0) "fits · ${fmt(v)} spare" else "fits · ${fmt(-v)} above target" }
        is NutrientStatus.Short -> "plan ${fmt(s.amount)} short"
        is NutrientStatus.Over -> "plan ${fmt(s.amount)} over"
        is NutrientStatus.EatenOver -> "eaten ${fmt(s.amount)} over goal"
        NutrientStatus.NoTarget -> "weigh in to get a target"
    }

    private fun planDay(line: CalorieLine): String = if (line.planned == 0) "Empty" else when (val s = line.status) {
        is NutrientStatus.Fits -> "Fits target"
        is NutrientStatus.Short -> "${fmt(s.amount)} kcal short"
        is NutrientStatus.Over -> "${fmt(s.amount)} kcal over"
        is NutrientStatus.EatenOver -> "eaten ${fmt(s.amount)} over"
        NutrientStatus.NoTarget -> "No target yet"
    }

    fun line(l: NutrientLine) = LineDto(l.eaten, l.planned, l.stillPlanned, range(l.range), status(l.status))

    fun summary(s: DaySummary) = SummaryDto(
        calories = CalorieLineDto(
            s.calories.eaten, s.calories.planned, s.calories.stillPlanned, zone(s.calories.zone), status(s.calories.status, "kcal"),
            calorieText(s.calories), planDay(s.calories), s.calories.headline?.value, s.calories.headline?.overGoal ?: false,
        ),
        protein = line(s.protein), fat = line(s.fat), carbs = line(s.carbs), fiber = line(s.fiber),
    )

    fun unit(u: ServingUnit) = UnitDto(u.id, u.name, u.shortName, u.grams, u.step, u.min, u.max, u.isDefault, u.isGrams, u.source.name)

    fun portion(p: Portion) = PortionDto(
        p.id, p.food.id, p.food.name, p.food.brand, p.unit.id, p.amount, Amounts.format(p.amount, p.unit), p.label,
        Amounts.gramsHint(p.amount, p.unit), p.grams, numbers(p.numbers), p.food.hasEnergy, p.food.units.map(::unit),
    )

    fun entry(e: PlanEntry) = EntryDto(
        e.id, e.date.toString(), e.slotId, e.kind.name, e.title, e.name, e.templateId, e.eaten, e.estimate, e.edited,
        e.amountText, numbers(e.numbers), e.hasMissingValues, e.portions.map(::portion),
    )

    fun slot(s: MealSlot) = SlotDto(s.id, s.name, s.order, s.enabled, s.isExtra)

    fun microRow(r: MicroRow) = MicroRowDto(r.nutrient.name, r.name, r.value, r.reference, r.nutrient.unit.symbol, r.isLimit, r.low, r.over, r.ratio)

    fun micros(r: MicroReport, scope: MicroScope) = MicrosDto(
        scope.name, scope.label, r.summary(scope), r.lowCount, r.overCount, r.limits.map(::microRow), r.vitamins.map(::microRow), r.coverageText,
    )

    fun food(f: Food, hidden: Boolean): FoodDto {
        val unit = f.defaultUnit
        val amount = Amounts.defaultAmount(unit)
        val p = Portion("", f, unit, amount)
        return FoodDto(
            f.id, f.name, f.brand, f.displayName, f.barcode, f.source.name, f.source.label, f.favourite, hidden, f.isEditedByYou,
            f.createdByYou, f.hasEnergy, f.missing.map { it.label }, numbers(f.per100g.macros()), unit.id, amount, p.label,
            numbers(p.numbers), f.units.map(::unit), FoodQuality.issues(f.per100g).map { it.label },
            FoodQuality.macroKcal(f.per100g)?.roundToInt(), f.isTrusted, f.verified,
        )
    }

    fun foodDetail(f: Food, hidden: Boolean, entries: Int, recipes: Int): FoodDetailDto {
        val serving = f.defaultUnit.takeIf { !it.isGrams } ?: f.units.firstOrNull { !it.isGrams }
        val servingGrams = serving?.grams ?: 100.0
        val per100 = f.per100g
        val rows = Nutrient.entries.map { n ->
            val v = if (per100.has(n)) per100[n] else null
            NutrientRowDto(
                n.name, n.label, n.unit.symbol, v, v?.let { it * servingGrams / 100.0 }, f.overrides.has(n),
                n == Nutrient.SAT_FAT || n == Nutrient.SUGAR,
            )
        }
        return FoodDetailDto(
            food(f, hidden), rows, serving?.let { "${it.shortName} (${Amounts.formatNumber(it.grams)} g)" } ?: "100 g", servingGrams,
            entries, recipes, f.sourcePer100g.values.mapKeys { it.key.name }, per100.values.mapKeys { it.key.name },
            BuiltInFoods.byFoodId(f.id)?.takeIf { f.source == FoodSource.BUILT_IN }?.let { "${BuiltInFoods.SOURCE}, FDC ${it.fdcId}: ${it.sourceDescription}" },
        )
    }

    fun recipe(r: RecipeTemplate) = RecipeDto(
        r.id, r.name, r.tags.map { it.name }, r.favourite, r.usageCount, numbers(r.numbers), r.ingredients.size,
        r.ingredients.map(::portion), r.ingredients.any { !it.food.hasEnergy },
    )

    fun foodItem(p: Portion) = ListItemDto(
        "food", p.food.id, p.food.name, p.food.brand, p.food.favourite, p.label, numbers(p.numbers), p.food.hasEnergy,
        p.unit.id, p.amount, 0, p.food.createdByYou, p.food.isTrusted, p.food.verified,
    )

    fun foodItem(f: Food) = foodItem(Portion("", f, f.defaultUnit, Amounts.defaultAmount(f.defaultUnit)))

    fun recipeItem(r: RecipeTemplate) = ListItemDto(
        "recipe", r.id, r.name, null, r.favourite, "${r.ingredients.size} ingr.", numbers(r.numbers),
        r.ingredients.all { it.food.hasEnergy }, null, null, r.ingredients.size, true,
    )

    /** Grams and labels for the stepper, so the browser shows what the phone shows. */
    @Serializable
    data class AmountDto(
        val amount: Double, val text: String, val label: String, val gramsHint: String, val grams: Double,
        val canInc: Boolean, val canDec: Boolean, val numbers: NumbersDto?,
    )

    fun amount(a: Double, u: ServingUnit, food: Food?): AmountDto = AmountDto(
        a, Amounts.format(a, u), Amounts.label(a, u), Amounts.gramsHint(a, u), Amounts.grams(a, u),
        Amounts.canIncrement(a, u), Amounts.canDecrement(a, u),
        food?.let { numbers(Nutrients.forGrams(it.per100g, Amounts.grams(a, u)).macros()) },
    )

    fun round1(v: Double): Double = (v * 10).roundToLong() / 10.0

}
