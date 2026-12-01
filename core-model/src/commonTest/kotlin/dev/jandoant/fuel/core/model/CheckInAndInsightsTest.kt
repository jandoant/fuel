package dev.jandoant.fuel.core.model

import dev.jandoant.fuel.core.time.plusDays
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CheckInAndInsightsTest {
    private val zone = CalorieZone(2380.0, 2600.0, 2490.0)
    private val targets = MacroTargets(GramRange(141, 157), GramRange(39, 63), GramRange(30, null))
    private val goal = GoalRange.LOSE_0_2_TO_0_5

    private fun week(kcal: Int, logged: Int = 7) = (0 until 7).map { i ->
        val m = MacroNumbers(kcal, 150, 58, 345, 26)
        CheckInDay(day(i), planned = m, eaten = if (i < logged) m else null, zone = zone, targets = targets)
    }

    /** Six weeks of data: A weeks at 2500 kcal, B weeks at 2300 kcal, losing 0.05 kg/day. */
    private fun sixWeeks(): Pair<ModelRun, Map<kotlinx.datetime.LocalDate, DayIntake>> {
        val food = (0..41).associate { day(it) to if ((it / 7) % 2 == 0) 2500.0 else 2300.0 }
        val settings = ModelSettings(day(0), 2600.0, goal)
        val run = TargetsEngine.run(linearWeights(0..41, 85.0, -0.05, noise = 0.2).asReadings(), food, settings, day(41))
        val days = food.mapValues { (_, k) -> MacroNumbers(k.toInt(), 160, 60, 280, 30).let { DayIntake(it, it) } }
        return run to days
    }

    @Test fun `check-ins and reviews alternate every Sunday, newest first`() {
        val (run, days) = sixWeeks()
        val list = CheckInModel.build(run, days, goal, 75.0, day(0), day(41))
        assertEquals(listOf(day(41), day(34), day(27), day(20), day(13), day(6)), list.map { it.date })
        assertEquals(listOf(CheckInKind.CYCLE, CheckInKind.REVIEW), list.take(2).map { it.kind })
        assertTrue(list.filter { it.kind == CheckInKind.REVIEW }.all { it.update == null && it.review.isNotEmpty() })
    }

    @Test fun `cycle check-in carries the numbers the screen draws`() {
        val (run, days) = sixWeeks()
        val c = CheckInModel.build(run, days, goal, 75.0, day(0), day(41)).first()
        assertEquals(day(27), c.windowStart)
        assertEquals(day(40), c.windowEnd)
        assertEquals(14, c.loggedDays)
        // Window: Sunday day 27 (B), A week 28–34, B week 35–40.
        assertEquals(2500.0, c.aWeekAvgKcal!!, 1e-9)
        assertEquals(2300.0, c.bWeekAvgKcal!!, 1e-9)
        assertEquals(-0.7, c.weightChangeKg!!, 0.05)
        val u = assertNotNull(c.update)
        assertEquals(u.posterior.kcal, c.steering.last().estimateKcal)
        assertEquals(3, c.steering.size)
        val t = assertNotNull(c.target)
        assertEquals(c.zone, t.before)
        assertTrue(c.goalDeltaLowKcal!! < c.goalDeltaHighKcal!!)
        assertNotNull(c.forecast)
        assertEquals((t.after!!.target - u.posterior.kcal) * 14 / 7700, c.nextForecastKg!!, 1e-9)
        assertEquals(day(55), c.nextCheckIn)
    }

    @Test fun `review gives on-track feedback from the week and the 28-day trend`() {
        val (run, days) = sixWeeks()
        val r = CheckInModel.build(run, days, goal, 75.0, day(0), day(41))[1]
        assertEquals(CheckInKind.REVIEW, r.kind)
        assertEquals(day(27), r.windowStart)
        assertEquals(day(33), r.windowEnd)
        assertEquals(day(41), r.nextCheckIn)
        val rate = r.review.first { it.topic == ReviewTopic.RATE }
        assertEquals(r.rate!!.actualPctPerWeek, rate.value)
        assertEquals(r.ateOnTarget == true, r.review.first { it.topic == ReviewTopic.CALORIES }.ok)
    }

    @Test fun `diagnosis matrix`() {
        val on = GoalRate.check(-0.31, goal)
        val off = GoalRate.check(-0.1, goal)
        assertEquals(Diagnosis.ON_TRACK, CheckInModel.diagnose(true, true, on))
        assertEquals(Diagnosis.ESTIMATE_WRONG, CheckInModel.diagnose(true, true, off))
        assertEquals(Diagnosis.EXECUTION, CheckInModel.diagnose(true, false, off))
        assertEquals(Diagnosis.NOT_ENOUGH_DATA, CheckInModel.diagnose(false, true, on))
        assertEquals(Diagnosis.NOT_ENOUGH_DATA, CheckInModel.diagnose(true, true, null))
    }

    @Test fun `unlogged days are excluded from averages and day counts`() {
        val days = week(2490, logged = 5)
        val cal = CheckInModel.nutrientWeek(CheckInNutrient.CALORIES, days)
        assertEquals(5, cal.loggedDays)
        assertEquals(2490.0, cal.actualAvg!!, 1e-9)
        assertEquals(5, cal.daysInRange)
        val fiber = CheckInModel.nutrientWeek(CheckInNutrient.FIBER, days)
        assertEquals(0, fiber.daysInRange) // 26 g < 30 g minimum
        assertNull(fiber.bandHigh)
    }

    @Test fun `carb band follows each day's planned protein and fat`() {
        val carbs = CheckInModel.nutrientWeek(CheckInNutrient.CARBS, week(2490))
        // (2380 − 150×4 − 58×9)/4 = 314.5 → 315 ; (2600 − 600 − 522)/4 = 369.5 → 370
        assertEquals(315.0, carbs.bandLow!!, 1e-9)
        assertEquals(370.0, carbs.bandHigh!!, 1e-9)
    }

    @Test fun `forecast hit tolerance is 0_2 kg per cycle`() {
        assertEquals(true, Forecast(day(13), -0.6, -0.45).hit)
        assertEquals(false, Forecast(day(13), -0.6, -1.0).hit)
        assertNull(Forecast(day(13), -0.6, null).hit)
    }

    @Test fun `garmin calibration recovers the factor`() {
        // real = 2000 + 0.8 × active, exactly
        val weeks = (0 until 10).map { i ->
            val active = 400.0 + i * 50
            GarminWeek(day(7 * i + 6), 2000 + 0.8 * active, active, 2100 + active)
        }
        val c = GarminCalibrationModel.calibrate(weeks)!!
        assertEquals(0.8, c.factor, 1e-9)
        assertEquals(2000.0, c.intercept, 1e-6)
        assertEquals(0.0, c.factorSe, 1e-9)
        assertNull(GarminCalibrationModel.calibrate(weeks.take(5)))
    }

    @Test fun `garmin weeks skip weeks with few logged days`() {
        val daily = linearWeights(0..27, 80.0, -0.05)
        val intake = intake(0..27, 2400.0).filterKeys { it != day(26) && it != day(25) && it != day(24) }
        val garmin = (0..27).associate { day(it) to (2800.0 to 600.0) }
        val w = GarminCalibrationModel.weeks(intake, daily, garmin, listOf(day(20), day(27)))
        assertEquals(listOf(day(20)), w.map { it.weekEnd })
        assertEquals(2400.0 + 0.05 * 7700, w.first().realExpenditure, 1e-6)
    }

    @Test fun `aggregation leaves gaps for unlogged buckets`() {
        val values = mapOf(day(0) to 2000.0, day(1) to 2200.0, day(9) to 2500.0)
        val weeks = Aggregation.average(values, day(0), day(20), Bucket.WEEK)
        assertEquals(3, weeks.size)
        assertEquals(2100.0, weeks[0].value!!, 1e-9)
        assertEquals(2500.0, weeks[1].value!!, 1e-9)
        assertNull(weeks[2].value)
    }

    @Test fun `composition trend smooths with a band`() {
        val pts = CompositionTrend.smooth(linearWeights(0..20, 20.0, -0.01, noise = 0.3))
        assertEquals(21, pts.size)
        assertTrue(pts.last().band > 0)
    }

    // Regression: Aggregation.daysBetween called itself and overflowed the stack (Trends crashed).
    @Test fun `weekly buckets average logged days without recursing`() {
        val from = kotlinx.datetime.LocalDate(2026, 11, 2)
        val values = (0..13).associate { from.plusDays(it) to 2000.0 + it }
        val weeks = Aggregation.average(values, from, from.plusDays(13), Bucket.WEEK)
        assertEquals(2, weeks.size)
        assertEquals(2003.0, weeks.first().value)
        assertEquals(13L, Aggregation.daysBetween(from, from.plusDays(13)))
    }
}
