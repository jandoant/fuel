package dev.jandoant.fuel.core.domain

import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.core.model.UnitSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FuzzySearchTest {
    private val names = listOf("Skyr natur (Arla)", "Haferflocken zart (Kölln)", "Jogurt mild 3,5 %", "Müsli Schoko", "Chicken breast", "Banana")

    private fun find(q: String) = FuzzySearch.filter(names, q) { it }

    @Test fun `blank query keeps everything in order`() = assertEquals(names, find("  "))

    @Test fun `prefix and substring match, case insensitive`() {
        assertEquals(listOf("Skyr natur (Arla)"), find("SKY"))
        assertEquals(listOf("Haferflocken zart (Kölln)"), find("flocken"))
    }

    @Test fun `words match in any order, all must match`() {
        assertEquals(listOf("Skyr natur (Arla)"), find("arla skyr"))
        assertEquals(emptyList(), find("skyr banana"))
    }

    @Test fun `typos are tolerated by word length`() {
        assertEquals(listOf("Skyr natur (Arla)"), find("skir"))
        assertEquals(listOf("Haferflocken zart (Kölln)"), find("haferflokcen"))
        assertEquals(listOf("Jogurt mild 3,5 %"), find("joghurt"))
        assertEquals(listOf("Banana"), find("banan"))
    }

    @Test fun `umlauts and accents are folded`() {
        assertEquals(listOf("Müsli Schoko"), find("musli"))
        assertEquals(listOf("Haferflocken zart (Kölln)"), find("kolln"))
    }

    @Test fun `letters in order inside one word match`() = assertEquals(listOf("Chicken breast"), find("chkn"))

    @Test fun `a typo in the first letter does not match the start of a longer word`() {
        // "gurke" is one letter off "turke…" but must not find turkey (decision #66).
        assertNull(FuzzySearch.score("gurke", "Putenbrust, ohne Haut, roh Turkey breast, skinless, raw Pute"))
        assertNull(FuzzySearch.score("gurke", "Ground turkey (93% lean), raw"))
        assertEquals(true, FuzzySearch.score("gurke", "Gurke, mit Schale, roh") != null)
        // A typo later in the word still counts while typing.
        assertEquals(true, FuzzySearch.score("gurkn", "Gurken") != null)
    }

    @Test fun `short queries need an exact prefix or substring`() {
        assertNull(FuzzySearch.score("sxy", "Skyr"))
        assertEquals(emptyList(), find("xyz"))
    }

    @Test fun `better matches rank first`() {
        val list = listOf("Rice cakes", "Rice", "Brown rice", "Ricotta")
        // Ricotta is only a typo away from "rice", so it is left out next to real matches (decision #66).
        assertEquals(listOf("Rice", "Rice cakes", "Brown rice"), FuzzySearch.filter(list, "rice") { it })
        assertEquals(listOf("Ricotta"), FuzzySearch.filter(listOf("Ricotta", "Pasta"), "rice") { it })
        val typo = FuzzySearch.score("skyr", "Skir")!!
        val exact = FuzzySearch.score("skyr", "Skyr")!!
        assertTrue(exact > typo)
    }

    @Test fun `edit distance counts swapped neighbours as one`() {
        assertEquals(1, FuzzySearch.distance("skyr", "skry"))
        assertEquals(1, FuzzySearch.distance("skyr", "skir"))
        assertEquals(4, FuzzySearch.distance("", "skyr"))
    }
}

class CreatedByYouTest {
    private val g = ServingUnit.grams("1", isDefault = true).copy(source = UnitSource.BUILT_IN)
    private fun food(source: FoodSource, overrides: Nutrients = Nutrients.ZERO, units: List<ServingUnit> = listOf(g)) =
        Food("1", "X", null, null, source, Nutrients.ZERO, overrides, false, units)

    @Test fun `own foods are created by you`() = assertTrue(food(FoodSource.CUSTOM).createdByYou)

    @Test fun `untouched Open Food Facts products are not`() {
        val f = food(FoodSource.OPEN_FOOD_FACTS, units = listOf(g, ServingUnit("2", "serving (30 g)", 30.0, 0.5, 0.5, 10.0, source = UnitSource.OPEN_FOOD_FACTS)))
        assertFalse(f.isEditedByYou)
        assertFalse(f.createdByYou)
    }

    @Test fun `Open Food Facts products with filled-in values or own units are`() {
        val filled = food(FoodSource.OPEN_FOOD_FACTS, overrides = Nutrients.of(dev.jandoant.fuel.core.model.Nutrient.FIBER to 3.0))
        val ownUnit = food(FoodSource.OPEN_FOOD_FACTS, units = listOf(g, ServingUnit("3", "cup", 90.0, 0.5, 0.5, 4.0, source = UnitSource.USER)))
        assertTrue(filled.isEditedByYou && filled.createdByYou)
        assertTrue(ownUnit.isEditedByYou && ownUnit.createdByYou)
    }
}
