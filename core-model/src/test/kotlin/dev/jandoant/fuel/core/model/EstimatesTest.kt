package dev.jandoant.fuel.core.model

import dev.jandoant.fuel.core.domain.EntryKind
import dev.jandoant.fuel.core.domain.Estimates
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.domain.Portion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Decision #43: entries marked as estimates make intake uncertain, and uncertain cycles move maintenance less. */
class EstimatesTest {
    private val grams = ServingUnit(1, "g", 1.0, 1.0, 1.0, null, isDefault = true)

    private fun entry(id: Long, kcal: Int, eaten: Boolean = true, estimate: Boolean = false, pct: Int? = null): PlanEntry {
        // 100 g of a food with [kcal] per 100 g.
        val food = Food(id, "Food $id", null, null, FoodSource.CUSTOM, Nutrients(mapOf(Nutrient.ENERGY to kcal.toDouble())), Nutrients(emptyMap()), false, listOf(grams))
        return PlanEntry(id, day(0), "lunch", EntryKind.SINGLE, food.name, null, listOf(Portion(id, food, grams, 100.0)), eaten, 0, null, estimate, pct)
    }

    @Test fun `exact entries add no uncertainty`() {
        assertEquals(0.0, Estimates.eatenSd(listOf(entry(1, 800), entry(2, 600))))
        assertEquals(0.0, entry(1, 800).uncertaintyFraction)
    }

    @Test fun `estimate uses the default 30 percent unless a range is set`() {
        assertEquals(300.0, Estimates.eatenSd(listOf(entry(1, 1000, estimate = true))), 1e-9)
        assertEquals(500.0, Estimates.eatenSd(listOf(entry(1, 1000, estimate = true, pct = 50))), 1e-9)
    }

    @Test fun `estimates on one day add up linearly and only eaten ones count`() {
        val sd = Estimates.eatenSd(listOf(entry(1, 1000, estimate = true), entry(2, 500, estimate = true, pct = 50), entry(3, 900, eaten = false, estimate = true)))
        assertEquals(550.0, sd, 1e-9)
        assertTrue(Estimates.anyEstimate(listOf(entry(1, 100), entry(2, 100, eaten = false, estimate = true))))
        assertEquals(550, Estimates.roundedRange(547.0))
    }

    @Test fun `estimates shrink the maintenance step and are counted`() {
        val weights = linearWeights(0..27, 80.0, -0.05, noise = 0.2)
        val intake = intake(0..27, 2400.0)
        val prior = MaintenanceModel.initial(2500.0)
        val exact = MaintenanceModel.cycleUpdate(prior, intake, weights, day(27), day(0))
        // Restaurant dinner of ~1000 kcal ±30 % on 6 of the 14 days.
        val sd = listOf(14, 16, 18, 20, 22, 24).associate { day(it) to 300.0 }
        val unsure = MaintenanceModel.cycleUpdate(prior, intake, weights, day(27), day(0), ModelDefaults(), sd)
        assertEquals(0, exact.estimateDays)
        assertEquals(6, unsure.estimateDays)
        assertEquals(6 * 300.0 / 14, unsure.estimateSdKcal, 1e-9)
        assertTrue(unsure.gain!! < exact.gain!!, "gain ${unsure.gain} should be below ${exact.gain}")
        assertTrue(unsure.observedSd!! > exact.observedSd!!)
        // Same observation, smaller step.
        assertEquals(exact.observedKcal!!, unsure.observedKcal!!, 1e-9)
        assertTrue(kotlin.math.abs(unsure.posterior.kcal - 2500) < kotlin.math.abs(exact.posterior.kcal - 2500))
    }

    @Test fun `estimates outside the window or on unlogged days are ignored`() {
        val weights = linearWeights(0..27, 80.0, -0.05)
        val intake = intake(14..26, 2400.0) // day 13 not logged
        val prior = MaintenanceModel.initial(2500.0)
        val u = MaintenanceModel.cycleUpdate(prior, intake, weights, day(27), day(0), ModelDefaults(), mapOf(day(3) to 300.0, day(13) to 300.0, day(15) to 0.0))
        assertEquals(0, u.estimateDays)
        assertEquals(0.0, u.estimateSdKcal)
    }

    @Test fun `engine passes estimates through to the cycle check-in`() {
        val weights = linearWeights(0..41, 80.0, -0.05)
        val settings = ModelSettings(day(0), 2500.0, GoalRange.LOSE_0_2_TO_0_5)
        val sd = mapOf(day(30) to 250.0)
        val run = TargetsEngine.run(weights.asReadings(), intake(0..41, 2400.0), settings, day(41), sd)
        assertEquals(1, run.updates.last().estimateDays)
        val result = CheckInModel.build(run, intake(0..41, 2400.0).mapValues { (d, k) ->
            DayIntake(null, MacroNumbers(k.toInt(), 0, 0, 0, 0), sd[d] ?: 0.0)
        }, GoalRange.LOSE_0_2_TO_0_5, null, day(0), day(41))
        assertEquals(1, result.first { it.kind == CheckInKind.CYCLE }.estimateDays)
    }
}
