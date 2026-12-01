package dev.jandoant.fuel.core.model

import kotlin.math.abs
import kotlin.math.max

/** Something about a food's label values (per 100 g) that can't be right. Shown as a hint, never fixed silently. */
enum class ValueIssue(val label: String) {
    ENERGY_MISMATCH("Calories don't match the macros"),
    TOO_MUCH_ENERGY("More than 900 kcal per 100 g"),
    MACROS_OVER_100G("Macros add up to more than 100 g"),
    SUGAR_OVER_CARBS("More sugar than carbohydrates"),
    SAT_FAT_OVER_FAT("More saturated fat than fat"),
}

/**
 * Plausibility of a food's values (decision #61). Open Food Facts is edited by anyone, so entries can be incomplete
 * or wrong: kJ typed into the kcal field, per-serving values in the per-100 g fields, a missing digit. These checks
 * only flag; the user decides and can correct the food (the correction is kept as their own override).
 */
object FoodQuality {
    /** Values a search hit needs to be useful for Fuel: energy and the three macros. */
    val CORE: List<Nutrient> = listOf(Nutrient.ENERGY, Nutrient.PROTEIN, Nutrient.FAT, Nutrient.CARBS)

    /** Energy may differ from the macro sum by this much, or [TOLERANCE_SHARE] of it, whichever is larger. */
    const val TOLERANCE_KCAL = 20.0
    const val TOLERANCE_SHARE = 0.15

    /** Pure fat (9 kcal/g × 100 g) plus a margin for rounding; anything above is impossible. */
    const val MAX_KCAL = 900.0

    fun isComplete(per100g: Nutrients): Boolean = CORE.all { per100g.has(it) }

    /**
     * Energy from the macros: protein and carbohydrates 4 kcal/g, fat 9 kcal/g, fibre 2 kcal/g (EU labels list
     * fibre outside carbohydrates). Null while protein, fat or carbohydrates are unknown.
     */
    fun macroKcal(per100g: Nutrients): Double? {
        if (!per100g.has(Nutrient.PROTEIN) || !per100g.has(Nutrient.FAT) || !per100g.has(Nutrient.CARBS)) return null
        return 4 * per100g.protein + 4 * per100g.carbs + 9 * per100g.fat + 2 * per100g.fiber
    }

    /** Issues of [per100g]; empty when the values look right or are too incomplete to judge. */
    fun issues(per100g: Nutrients): List<ValueIssue> = buildList {
        val kcal = if (per100g.has(Nutrient.ENERGY)) per100g.kcal else null
        val fromMacros = macroKcal(per100g)
        if (kcal != null && kcal > MAX_KCAL) add(ValueIssue.TOO_MUCH_ENERGY)
        if (kcal != null && fromMacros != null) {
            val allowed = max(TOLERANCE_KCAL, TOLERANCE_SHARE * max(kcal, fromMacros))
            if (abs(kcal - fromMacros) > allowed) add(ValueIssue.ENERGY_MISMATCH)
        }
        val grams = listOf(Nutrient.PROTEIN, Nutrient.FAT, Nutrient.CARBS, Nutrient.FIBER).sumOf { per100g[it] }
        if (grams > 102.0) add(ValueIssue.MACROS_OVER_100G)
        if (per100g.has(Nutrient.SUGAR) && per100g.has(Nutrient.CARBS) && per100g[Nutrient.SUGAR] > per100g.carbs + 0.5) {
            add(ValueIssue.SUGAR_OVER_CARBS)
        }
        if (per100g.has(Nutrient.SAT_FAT) && per100g.has(Nutrient.FAT) && per100g[Nutrient.SAT_FAT] > per100g.fat + 0.5) {
            add(ValueIssue.SAT_FAT_OVER_FAT)
        }
    }
}
