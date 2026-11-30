package dev.jandoant.fuel.core.model

import dev.jandoant.fuel.core.time.*

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetsEngineTest {
    private val settings = ModelSettings(phaseStart = day(0), startingMaintenanceKcal = 2500.0, goal = GoalRange.LOSE_0_2_TO_0_5)

    @Test fun `no zone before the first weigh-in`() {
        val run = TargetsEngine.run(emptyList(), emptyMap(), settings, day(3))
        assertNull(run.today.zone)
        assertEquals(2500.0, run.today.maintenance.kcal)
        assertEquals(day(13), run.nextCheckIn)
    }

    @Test fun `first zone is set at the first weigh-in and held until the check-in`() {
        val weights = linearWeights(2..12, 85.0, -0.06, noise = 0.3).asReadings()
        val run = TargetsEngine.run(weights, intake(0..12, 2300.0), settings, day(12))
        assertNull(run.days[1].zone)
        val first = assertNotNull(run.days[2].zone)
        run.days.drop(2).forEach { assertEquals(first, it.zone); assertEquals(run.days[2].macroTargets, it.macroTargets) }
    }

    @Test fun `targets only change on cycle check-in Sundays`() {
        val weights = linearWeights(0..55, 85.0, -0.06, noise = 0.3).asReadings()
        val run = TargetsEngine.run(weights, intake(0..55, 2300.0), settings, day(55))
        assertEquals(listOf(day(13), day(27), day(41), day(55)), run.updates.map { it.checkIn })
        run.days.zipWithNext().forEach { (a, b) ->
            if (a.zone != b.zone || a.macroTargets != b.macroTargets) assertTrue(settings.schedule.isCycleCheckIn(b.date), "changed on ${b.date}")
        }
        val targets = run.days.mapNotNull { it.zone?.target }.distinct()
        assertTrue(targets.size > 1)
        targets.zipWithNext().forEach { (a, b) -> assertTrue(abs(b - a) <= 200.0 + 1e-9, "$a → $b") }
    }

    @Test fun `a different A week moves the check-ins`() {
        val s = settings.copy(schedule = CycleSchedule.withWeek(day(0), WeekType.B))
        val run = TargetsEngine.run(linearWeights(0..30, 85.0, -0.05).asReadings(), intake(0..30, 2400.0), s, day(30))
        assertEquals(listOf(day(6), day(20)), run.updates.map { it.checkIn })
        assertEquals(day(34), run.nextCheckIn)
    }

    @Test fun `maintenance learns from intake and weight trend`() {
        // Truth: 2900 kcal maintenance; eats 2400 → −500 kcal/day.
        val weights = linearWeights(0..83, 90.0, -500.0 / 7700, noise = 0.25).asReadings()
        val run = TargetsEngine.run(weights, intake(0..83, 2400.0), settings, day(83))
        assertEquals(day(83), run.updates.last().checkIn)
        assertEquals(2900.0, run.today.maintenance.kcal, 80.0)
        val zone = assertNotNull(run.today.zone)
        val change = run.targetChanges.last()
        val expected = CalorieZoneModel.rawZone(run.today.maintenance.kcal, change.weightKg!!, settings.goal)
        assertEquals(expected.target, zone.target, 1e-6)
        assertEquals(run.updates.last().avgWeightKg, change.weightKg)
        assertNotNull(run.balance)
        assertNotNull(run.rate)
        assertNotNull(run.today.macroTargets)
    }

    @Test fun `weight gap of a week holds the target`() {
        val weights = linearWeights(0..20, 85.0, -0.05).asReadings() // nothing after day 20
        val run = TargetsEngine.run(weights, intake(0..41, 2400.0), settings, day(41))
        assertEquals(MaintenanceOutcome.FROZEN_WEIGHT_GAP, run.updates.last().outcome)
        assertEquals(run.days.first { it.date == day(40) }.zone, run.today.zone)
        assertTrue(run.days.filter { !it.date.isBefore(day(27)) }.all { it.targetHeld })
        assertTrue(run.days.filter { it.date.isBefore(day(27)) }.none { it.targetHeld })
    }

    @Test fun `data before the phase is ignored`() {
        val old = linearWeights(0..27, 100.0, 0.2).asReadings()
        val recent = linearWeights(28..55, 85.0, 0.0).asReadings()
        val run = TargetsEngine.run(old + recent, intake(0..55, 2600.0), settings.copy(phaseStart = day(28)), day(55))
        assertEquals(day(28), run.days.first().date)
        assertEquals(85.0, run.today.trendKg!!, 1e-9)
    }

    @Test fun `the floor holds even for aggressive goals`() {
        val s = settings.copy(startingMaintenanceKcal = 1900.0, goal = GoalRange.LOSE_0_5_TO_1_0)
        val run = TargetsEngine.run(linearWeights(0..20, 60.0, 0.0).asReadings(), intake(0..20, 1900.0), s, day(20))
        assertTrue(run.days.mapNotNull { it.zone }.all { it.target >= 1800.0 && it.low >= 1800.0 })
    }
}
