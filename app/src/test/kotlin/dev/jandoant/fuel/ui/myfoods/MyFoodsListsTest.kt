package dev.jandoant.fuel.ui.myfoods

import dev.jandoant.fuel.core.time.*
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import kotlin.time.Instant
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class MyFoodsListsTest {
    private val g = ServingUnit.grams("1", isDefault = true)
    private fun food(id: Long, name: String, source: FoodSource, fav: Boolean = false, edited: Boolean = false, created: Long = 0) =
        Food(id.toString(), name, null, null, source, Nutrients.of(Nutrient.ENERGY to 100.0),
            if (edited) Nutrients.of(Nutrient.FIBER to 2.0) else Nutrients.ZERO, fav, listOf(g), createdAt = Instant.fromEpochSeconds(created))

    private val skyr = food(1, "Skyr", FoodSource.OPEN_FOOD_FACTS, fav = true)
    private val oats = food(2, "Oats", FoodSource.OPEN_FOOD_FACTS, edited = true)
    private val bar = food(3, "Protein bar", FoodSource.CUSTOM)
    private val shake = food(4, "Shake", FoodSource.CUSTOM, created = 10)
    private val soup = food(5, "Soup", FoodSource.CUSTOM, created = 20)
    private val apple = food(6, "Apple", FoodSource.OPEN_FOOD_FACTS)
    private val visible = listOf(apple, oats, bar, shake, skyr, soup)
    // Most recently added first, each at the amount last added.
    private val lastAdded = listOf(Portion("30", oats, g, 60.0), Portion("20", skyr, g, 250.0), Portion("10", bar, g, 45.0))

    private fun build(tab: MyFoodsTab, query: String = "", mine: Boolean = false) = MyFoodsLists.build(tab, query, mine, visible, lastAdded)

    @Test fun `recent lists every added food newest first with the last amount`() {
        val l = build(MyFoodsTab.RECENT)
        assertEquals(listOf("Oats" to 60.0, "Skyr" to 250.0, "Protein bar" to 45.0), l.rows.map { it.food.name to it.amount })
        // Own foods never added to a day stay reachable, newest created first.
        assertEquals(listOf("Soup", "Shake"), l.notAddedYet.map { it.food.name })
    }

    @Test fun `created by you chip keeps own and edited foods in every tab`() {
        assertEquals(listOf("Oats", "Protein bar"), build(MyFoodsTab.RECENT, mine = true).rows.map { it.food.name })
        assertEquals(listOf("Oats"), build(MyFoodsTab.FOOD_FACTS, mine = true).rows.map { it.food.name })
        assertEquals(emptyList(), build(MyFoodsTab.FAVORITES, mine = true).rows)
    }

    @Test fun `food facts tab holds only Open Food Facts products`() =
        assertEquals(listOf("Apple", "Oats", "Skyr"), build(MyFoodsTab.FOOD_FACTS).rows.map { it.food.name })

    @Test fun `search only looks at the current tab`() {
        assertEquals(listOf("Skyr"), build(MyFoodsTab.FAVORITES, "skir").rows.map { it.food.name })
        assertEquals(emptyList(), build(MyFoodsTab.FAVORITES, "oats").rows)
        assertEquals(emptyList(), build(MyFoodsTab.FOOD_FACTS, "soup").rows)
        assertEquals(listOf("Soup"), build(MyFoodsTab.RECENT, "soop").notAddedYet.map { it.food.name })
    }
}
