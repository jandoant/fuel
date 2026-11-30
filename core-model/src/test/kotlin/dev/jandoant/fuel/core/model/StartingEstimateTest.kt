package dev.jandoant.fuel.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StartingEstimateTest {
    private val jan = StartingAnswers(Sex.MALE, 35, 185.0, 85.0, ActivityLevel.VERY, ActivityLevel.LIGHT)

    @Test fun `formulas match their published coefficients`() {
        // Mifflin: 850 + 1156.25 − 175 + 5
        assertEquals(1836.25, StartingEstimateModel.mifflinStJeor(jan), 1e-9)
        // Revised Harris-Benedict: 88.362 + 1138.745 + 887.815 − 198.695
        assertEquals(1916.227, StartingEstimateModel.harrisBenedict(jan), 1e-9)
        val f = jan.copy(sex = Sex.FEMALE)
        assertEquals(1836.25 - 166, StartingEstimateModel.mifflinStJeor(f), 1e-9)
    }

    @Test fun `A and B week activity is averaged`() {
        assertEquals((1.725 + 1.375) / 2, StartingEstimateModel.activityFactor(jan), 1e-12)
    }

    @Test fun `formula methods are averaged`() {
        val e = StartingEstimateModel.estimate(jan)
        val pal = 1.55
        assertEquals((1836.25 + 1916.227) / 2 * pal, e.formulaAverageKcal, 1e-6)
        assertEquals(e.formulaAverageKcal, e.suggestedKcal)
        assertEquals(StartingEstimateModel.FORMULA_SD, e.suggestedSd)
        assertEquals(2, e.methods.size)
    }

    @Test fun `own data from a previous phase outweighs the formulas`() {
        val own = MaintenanceEstimate(3000.0, 100.0 * 100.0)
        val e = StartingEstimateModel.estimate(jan, own)
        assertEquals(3, e.methods.size)
        // Weights 1/300² and 1/100²: own data counts 9 times as much.
        assertEquals((e.formulaAverageKcal + 9 * 3000.0) / 10, e.suggestedKcal, 1e-6)
        assertTrue(e.suggestedSd < 100.0)
    }

    @Test fun `implausible answers are rejected`() {
        assertFailsWith<IllegalArgumentException> { StartingEstimateModel.estimate(jan.copy(heightCm = 18.5)) }
    }
}
