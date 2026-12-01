package dev.jandoant.fuel.core.food

import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.FuzzySearch
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.core.model.UnitSource

/*
 * Built-in basic foods (decision #62): about 190 whole foods (fruit, vegetables, meat, fish, eggs, dairy, grains,
 * legumes, nuts, oils) with values from USDA FoodData Central SR Legacy (public domain), bundled with the app so
 * search does not depend on Open Food Facts. Names are German first (Jan searches in German) with the state spelled
 * out: raw or cooked, peeled or with skin, dried or canned. Values are per 100 g of the edible part in that state.
 *
 * A built-in food becomes a normal synced food row the first time it is used, with fixed ids ([foodId],
 * [unitId]), so the phone and the web create the same rows and sync merges them instead of duplicating.
 */

enum class BuiltInCategory(val label: String) {
    FRUIT("Fruit"), VEGETABLE("Vegetables"), MEAT("Meat"), FISH("Fish & seafood"), EGG("Eggs"), DAIRY("Dairy"),
    GRAIN("Grains & pasta"), LEGUME("Legumes"), NUT("Nuts & seeds"), FAT("Oils"), OTHER("Other"),
}

/** A typical portion; [grams] is the edible weight (USDA portion weights, or a common German pack size). */
data class BuiltInUnit(val name: String, val grams: Double, val isDefault: Boolean)

class BuiltInFood(
    /** Stable key, part of the row ids; never rename one that shipped. */
    val key: String,
    /** German name with its state ("Apfel, mit Schale, roh"). */
    val name: String,
    val nameEn: String,
    /** Extra German search words ("Möhre" for Karotte). */
    val aliases: List<String>,
    val category: BuiltInCategory,
    /** USDA FoodData Central id and description the values come from. */
    val fdcId: Int,
    val sourceDescription: String,
    values: DoubleArray,
    val portions: List<BuiltInUnit>,
) {
    /** Per 100 g; a nutrient the source does not list stays unknown (never 0). */
    val per100g: Nutrients = Nutrients(
        Nutrient.entries.mapIndexedNotNull { i, n -> values.getOrNull(i)?.takeUnless { it.isNaN() }?.let { n to it } }.toMap(),
    )

    val foodId: String get() = BuiltInFoods.foodId(key)

    /** Text the search matches: German name, English name and the aliases. */
    val searchText: String get() = (listOf(name, nameEn) + aliases).joinToString(" ")

    /** Gram unit first, then the portions; a marked portion is the default, else grams. */
    val units: List<ServingUnit> get() {
        val grams = ServingUnit.grams(BuiltInFoods.unitId(key, 0), isDefault = portions.none { it.isDefault })
        return listOf(grams) + portions.mapIndexed { i, p ->
            val step = Amounts.suggestedStep(p.grams)
            ServingUnit(
                BuiltInFoods.unitId(key, i + 1), "${p.name} (${Amounts.formatNumber(p.grams)} ${if (p.name == "glass") "ml" else "g"})",
                p.grams, step, step, 20.0, p.isDefault, UnitSource.REFERENCE,
            )
        }
    }

    /** The food as the app sees it before it is stored. */
    fun toFood(): Food = Food(
        id = foodId, name = name, brand = null, barcode = null, source = FoodSource.BUILT_IN,
        sourcePer100g = per100g, overrides = Nutrients(), favourite = false, units = units,
    )

    override fun toString() = "BuiltInFood($key, $name)"
}

object BuiltInFoods {
    const val ID_PREFIX = "builtin-"
    const val SOURCE = "USDA FoodData Central, SR Legacy (public domain)"

    val all: List<BuiltInFood> get() = BUILT_IN_FOOD_DATA

    private val byKey: Map<String, BuiltInFood> by lazy { all.associateBy { it.key } }

    fun foodId(key: String) = "$ID_PREFIX$key"
    fun unitId(key: String, index: Int) = "$ID_PREFIX$key-u$index"

    fun byKey(key: String): BuiltInFood? = byKey[key]
    fun byFoodId(id: String): BuiltInFood? = if (id.startsWith(ID_PREFIX)) byKey[id.removePrefix(ID_PREFIX)] else null
    fun isBuiltInId(id: String): Boolean = byFoodId(id) != null

    /** Best matches first (same typo-tolerant search as My foods). */
    fun search(query: String, limit: Int = 20): List<BuiltInFood> =
        if (query.isBlank()) emptyList() else FuzzySearch.filter(all, query) { it.searchText }.take(limit)
}
