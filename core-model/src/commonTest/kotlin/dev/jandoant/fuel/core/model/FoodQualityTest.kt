package dev.jandoant.fuel.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoodQualityTest {
    private fun n(kcal: Double?, p: Double?, f: Double?, c: Double?, fib: Double? = null, sugar: Double? = null, sat: Double? = null) =
        Nutrients(buildMap {
            kcal?.let { put(Nutrient.ENERGY, it) }; p?.let { put(Nutrient.PROTEIN, it) }; f?.let { put(Nutrient.FAT, it) }
            c?.let { put(Nutrient.CARBS, it) }; fib?.let { put(Nutrient.FIBER, it) }; sugar?.let { put(Nutrient.SUGAR, it) }
            sat?.let { put(Nutrient.SAT_FAT, it) }
        })

    @Test fun `skyr label values are plausible`() {
        // Arla Skyr natur: 63 kcal, 11 g protein, 0.2 g fat, 4 g carbs → 62 kcal from macros.
        assertEquals(emptyList(), FoodQuality.issues(n(63.0, 11.0, 0.2, 4.0, sugar = 4.0, sat = 0.1)))
    }

    @Test fun `oats with fibre are plausible`() {
        // 372 kcal, 13.5 P, 7 F, 58.7 C, 10 fibre → 54 + 234.8 + 63 + 20 = 371.8
        assertEquals(emptyList(), FoodQuality.issues(n(372.0, 13.5, 7.0, 58.7, fib = 10.0)))
    }

    @Test fun `kilojoules typed as kcal are flagged twice`() {
        val issues = FoodQuality.issues(n(1550.0, 13.5, 7.0, 58.7))
        assertTrue(ValueIssue.TOO_MUCH_ENERGY in issues)
        assertTrue(ValueIssue.ENERGY_MISMATCH in issues)
    }

    @Test fun `per serving values in the 100 g fields are flagged`() {
        // A 30 g serving of a 400 kcal/100 g cereal entered as kcal, macros left per 100 g.
        assertEquals(listOf(ValueIssue.ENERGY_MISMATCH), FoodQuality.issues(n(120.0, 8.0, 2.0, 80.0)))
    }

    @Test fun `small absolute differences pass for low calorie foods`() {
        // Cucumber 12 kcal vs 4×0.6 + 4×1.8 + 9×0.1 = 10.5
        assertEquals(emptyList(), FoodQuality.issues(n(12.0, 0.6, 0.1, 1.8)))
        // 20 kcal off on a 30 kcal food is still within the absolute tolerance
        assertEquals(emptyList(), FoodQuality.issues(n(30.0, 1.0, 0.0, 1.5)))
        assertEquals(listOf(ValueIssue.ENERGY_MISMATCH), FoodQuality.issues(n(60.0, 1.0, 0.0, 1.5)))
    }

    @Test fun `impossible amounts are flagged`() {
        assertTrue(ValueIssue.MACROS_OVER_100G in FoodQuality.issues(n(600.0, 50.0, 30.0, 40.0)))
        assertTrue(ValueIssue.SUGAR_OVER_CARBS in FoodQuality.issues(n(400.0, 0.0, 0.0, 50.0, sugar = 90.0)))
        assertTrue(ValueIssue.SAT_FAT_OVER_FAT in FoodQuality.issues(n(90.0, 0.0, 10.0, 0.0, sat = 12.0)))
    }

    @Test fun `incomplete values are not judged`() {
        assertEquals(emptyList(), FoodQuality.issues(n(250.0, null, 10.0, null)))
        assertNull(FoodQuality.macroKcal(n(250.0, 10.0, null, 30.0)))
    }

    @Test fun `complete means energy and the three macros`() {
        assertTrue(FoodQuality.isComplete(n(100.0, 0.0, 0.0, 25.0)))
        assertFalse(FoodQuality.isComplete(n(100.0, 1.0, 1.0, null)))
        assertFalse(FoodQuality.isComplete(n(null, 1.0, 1.0, 20.0)))
    }
}
