package dev.jandoant.fuel.ui.myfoods

import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.FuzzySearch
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.ServingUnit

/** Tabs of the My foods screen; the "Created by you" chip filters inside each tab. */
enum class MyFoodsTab(val label: String, val searchHint: String, val empty: String) {
    RECENT("Recent", "Search recent foods", "Foods you add to a day show up here, newest first, with the amount you last added."),
    FAVORITES("Favorites", "Search favorites", "Star a food on its details page to keep it here."),
    FOOD_FACTS("Food Facts", "Search Food Facts products", "Products you scan or find on Open Food Facts are kept here and work offline."),
}

/** One row: the food at the amount to show ("last added" amount on Recent, default amount elsewhere). */
data class MyFoodsRow(val food: Food, val unit: ServingUnit, val amount: Double)

/**
 * What one tab shows. [rows] are the tab's items; on Recent, [notAddedYet] holds your own (or edited) foods that
 * have never been added to a day, so a newly created food is never invisible.
 */
data class MyFoodsList(val rows: List<MyFoodsRow>, val notAddedYet: List<MyFoodsRow> = emptyList()) {
    val isEmpty: Boolean get() = rows.isEmpty() && notAddedYet.isEmpty()
}

object MyFoodsLists {
    /**
     * @param visible every visible food, sorted by name.
     * @param lastAdded every visible food ever added to a day, most recently added first, at its last amount.
     */
    fun build(tab: MyFoodsTab, query: String, createdByYou: Boolean, visible: List<Food>, lastAdded: List<Portion>): MyFoodsList {
        fun keep(f: Food) = !createdByYou || f.createdByYou
        fun search(rows: List<MyFoodsRow>) = FuzzySearch.filter(rows, query) { it.food.displayName }
        fun atDefault(f: Food) = MyFoodsRow(f, f.defaultUnit, Amounts.defaultAmount(f.defaultUnit))

        return when (tab) {
            MyFoodsTab.RECENT -> {
                val used = lastAdded.filter { keep(it.food) }.map { MyFoodsRow(it.food, it.unit, it.amount) }
                val usedIds = lastAdded.map { it.food.id }.toSet()
                val fresh = visible.filter { it.createdByYou && it.id !in usedIds }
                    .sortedByDescending { it.createdAt }
                    .map(::atDefault)
                MyFoodsList(search(used), search(fresh))
            }
            MyFoodsTab.FAVORITES -> MyFoodsList(search(visible.filter { it.favourite && keep(it) }.map(::atDefault)))
            MyFoodsTab.FOOD_FACTS -> MyFoodsList(search(visible.filter { it.source == FoodSource.OPEN_FOOD_FACTS && keep(it) }.map(::atDefault)))
        }
    }
}
