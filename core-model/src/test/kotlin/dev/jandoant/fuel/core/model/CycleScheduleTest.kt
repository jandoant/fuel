package dev.jandoant.fuel.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CycleScheduleTest {
    private val s = CycleSchedule(day(0)) // week of day 0–6 is A

    @Test fun `weeks alternate A and B, also before the anchor`() {
        assertEquals(WeekType.A, s.weekType(day(0)))
        assertEquals(WeekType.A, s.weekType(day(6)))
        assertEquals(WeekType.B, s.weekType(day(7)))
        assertEquals(WeekType.A, s.weekType(day(14)))
        assertEquals(WeekType.B, s.weekType(day(-1)))
        assertEquals(WeekType.A, s.weekType(day(-8)))
    }

    @Test fun `check-in on the Sunday ending a B week, review on the Sunday ending an A week`() {
        assertTrue(s.isWeeklyReview(day(6)))
        assertTrue(s.isCycleCheckIn(day(13)))
        assertFalse(s.isCycleCheckIn(day(6)))
        assertFalse(s.isCycleCheckIn(day(12)))
        assertEquals(day(13), s.nextCycleCheckIn(day(0)))
        assertEquals(day(27), s.nextCycleCheckIn(day(13)))
        assertEquals(day(13), s.lastCycleCheckIn(day(13)))
        assertEquals(day(13), s.lastCycleCheckIn(day(26)))
    }

    @Test fun `this week can be set to A or B`() {
        assertEquals(WeekType.B, CycleSchedule.withWeek(day(9), WeekType.B).weekType(day(9)))
        assertEquals(WeekType.A, CycleSchedule.withWeek(day(9), WeekType.B).weekType(day(16)))
        assertEquals(CycleSchedule(day(7)), CycleSchedule.withWeek(day(9), WeekType.A))
    }
}
