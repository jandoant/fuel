package dev.jandoant.fuel.core.model

import dev.jandoant.fuel.core.time.*

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Day 0 is a Monday of an A week, so the cycle check-ins fall on day 13, 27, 41, … (Sundays ending a B week). */
class MaintenanceTest {
    private val defaults = ModelDefaults()
    private val prior = MaintenanceModel.initial(2500.0)

    private fun update(intake: Map<kotlinx.datetime.LocalDate, Double>, weights: List<DailyWeight>, checkIn: Int, phaseStart: Int = 0, p: MaintenanceEstimate = prior) =
        MaintenanceModel.cycleUpdate(p, intake, weights, day(checkIn), day(phaseStart))

    @Test fun `observation is average intake minus the change of the cycle averages`() {
        // Eating 2400 while losing 0.05 kg/day (−385 kcal/day) → maintenance ≈ 2785.
        val u = update(intake(0..27, 2400.0), linearWeights(0..27, 80.0, -0.05), 27)
        assertEquals(MaintenanceOutcome.UPDATED, u.outcome)
        assertEquals(WeightEvidence.CYCLE_AVERAGES, u.evidence)
        assertEquals(day(13), u.windowStart)
        assertEquals(day(26), u.windowEnd)
        assertEquals(-0.05, u.kgPerDay!!, 1e-9)
        assertEquals(-0.7, u.cycleChangeKg()!!, 1e-9)
        assertEquals(2785.0, u.observedKcal!!, 1e-6)
        assertTrue(u.posterior.kcal > prior.kcal && u.posterior.kcal < 2785.0)
        assertTrue(u.posterior.variance < prior.variance)
        assertEquals(u.gain!!, (u.posterior.kcal - 2500.0) / (2785.0 - 2500.0), 1e-9)
    }

    @Test fun `the check-in day itself is not part of the evidence`() {
        val food = intake(0..26, 2400.0) + (day(27) to 9000.0)
        assertEquals(2785.0, update(food, linearWeights(0..27, 80.0, -0.05), 27).observedKcal!!, 1e-6)
    }

    @Test fun `missing log days are excluded, not counted as zero`() {
        // Weekends missing: 10 of 14 logged, average stays 2400.
        val logged = intake(0..27, 2400.0).filterKeys { it.dayOfWeek.value !in setOf(6, 7) }
        val u = update(logged, linearWeights(0..27, 80.0, -0.05), 27)
        assertEquals(MaintenanceOutcome.UPDATED, u.outcome)
        assertEquals(10, u.loggedDays)
        assertEquals(2785.0, u.observedKcal!!, 1e-6)
    }

    @Test fun `fewer than 10 of 14 logged days does not adapt`() {
        val u = update(intake(0..21, 2400.0), linearWeights(0..27, 80.0, -0.05), 27) // 9 logged
        assertEquals(MaintenanceOutcome.SKIPPED_MISSING_LOGS, u.outcome)
        assertEquals(prior.kcal, u.posterior.kcal)
        assertTrue(u.posterior.variance > prior.variance) // we know a bit less
    }

    @Test fun `weight gap of 7 days or more freezes maintenance`() {
        val u = update(intake(0..27, 2400.0), linearWeights(0..19, 80.0, -0.05), 27)
        assertEquals(MaintenanceOutcome.FROZEN_WEIGHT_GAP, u.outcome)
        assertEquals(prior, u.posterior)
        assertEquals(7, u.longestWeightGapDays)
    }

    @Test fun `weight gap of 2 to 6 days adapts cautiously`() {
        val all = linearWeights(0..27, 80.0, -0.05)
        val gappy = all.filter { it.date !in setOf(day(23), day(24), day(25)) }
        val normal = update(intake(0..27, 2400.0), all, 27)
        val cautious = update(intake(0..27, 2400.0), gappy, 27)
        assertEquals(MaintenanceOutcome.UPDATED_CAUTIOUSLY, cautious.outcome)
        assertEquals(3, cautious.longestWeightGapDays)
        assertTrue(cautious.gain!! < normal.gain!!)
    }

    @Test fun `first cycle of a phase falls back to a regression and is trusted less`() {
        val first = update(intake(0..13, 2400.0), linearWeights(0..13, 80.0, -0.05), 13)
        assertEquals(WeightEvidence.REGRESSION, first.evidence)
        assertEquals(13, first.windowDays)
        assertNull(first.prevAvgWeightKg)
        assertEquals(2785.0, first.observedKcal!!, 1e-6)
        val later = update(intake(0..27, 2400.0), linearWeights(0..27, 80.0, -0.05), 27)
        assertTrue(first.gain!! < later.gain!!)
    }

    @Test fun `a phase that just started does not adapt`() {
        val u = update(intake(0..20, 2400.0), linearWeights(0..20, 80.0, -0.05), 13, phaseStart = 9)
        assertEquals(MaintenanceOutcome.SKIPPED_TOO_EARLY, u.outcome)
        assertEquals(prior, u.posterior)
    }

    @Test fun `weigh-ins before the phase are ignored`() {
        val old = linearWeights(0..13, 100.0, 0.0)
        val recent = linearWeights(14..27, 80.0, -0.05).map { DailyWeight(it.date, it.kg + 0.7) }
        val u = update(intake(0..27, 2400.0), old + recent, 27, phaseStart = 14)
        assertEquals(WeightEvidence.REGRESSION, u.evidence)
        assertEquals(2785.0, u.observedKcal!!, 1e-6)
    }

    @Test fun `A and B weeks with different activity cancel out within a cycle`() {
        // True maintenance 3100 in A weeks and 2500 in B weeks (mean 2800); intake always 2400.
        var kg = 85.0
        val weights = (0..111).map { i ->
            val w = DailyWeight(day(i), kg)
            val maint = if ((i / 7) % 2 == 0) 3100.0 else 2500.0
            kg += (2400.0 - maint) / defaults.kcalPerKg
            w
        }
        // From the third check-in on, both compared cycles are complete (the first one starts at the phase start).
        val observed = (3..7).map { c -> update(intake(0..111, 2400.0), weights, 14 * c - 1).observedKcal!! }
        observed.forEach { assertEquals(2800.0, it, 1.0) }
    }

    @Test fun `repeated cycles converge on the true maintenance`() {
        // Truth 2800: eating 2400 → −400 kcal/day.
        val weights = linearWeights(0..195, 85.0, -400.0 / defaults.kcalPerKg, noise = 0.3)
        val food = intake(0..195, 2400.0)
        var m = prior
        for (c in 1..14) m = update(food, weights, 14 * c - 1, p = m).posterior
        assertEquals(2800.0, m.kcal, 40.0)
        assertTrue(m.sd < 150)
    }

    @Test fun `steady state applies roughly 40 percent of the gap per cycle`() {
        val weights = linearWeights(0..195, 85.0, -400.0 / defaults.kcalPerKg, noise = 0.5)
        val food = intake(0..195, 2400.0)
        var m = prior
        var last: MaintenanceUpdate? = null
        for (c in 1..14) { last = update(food, weights, 14 * c - 1, p = m); m = last.posterior }
        assertTrue(abs(last!!.gain!! - 0.4) < 0.12, "gain ${last.gain}")
    }

    @Test fun `longest gap counts a gap that started before the window`() {
        val dates = listOf(day(0), day(10))
        assertEquals(9, MaintenanceModel.longestWeightGap(dates, day(7), day(13)))
        assertEquals(2, MaintenanceModel.longestWeightGap(listOf(day(10), day(13)), day(11), day(13)))
        assertEquals(0, MaintenanceModel.longestWeightGap((0..13).map { day(it) }, day(7), day(13)))
    }
}
