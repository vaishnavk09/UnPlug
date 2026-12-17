package com.unplug.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleTest {
    private val zone = ZoneId.systemDefault()

    // 2026-12-14 is a Monday.
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone)

    private val work = Schedule(1, "Work", Schedule.WEEKDAYS, 9 * 60, 17 * 60)
    private val night = Schedule(2, "Night", 1 shl 4, 23 * 60, 7 * 60) // Fridays 23:00 to Sat 07:00

    @Test
    fun daytimeWindow() {
        assertTrue(work.activeAt(at(14, 9)))          // Monday 9:00, start is inclusive
        assertTrue(work.activeAt(at(18, 16, 59)))     // Friday
        assertFalse(work.activeAt(at(14, 17)))        // end is exclusive
        assertFalse(work.activeAt(at(14, 8, 59)))
        assertFalse(work.activeAt(at(19, 12)))        // Saturday
    }

    @Test
    fun overnightWindowBelongsToTheStartDay() {
        assertTrue(night.activeAt(at(18, 23, 30)))    // Friday night
        assertTrue(night.activeAt(at(19, 6, 59)))     // early Saturday, still Friday's window
        assertFalse(night.activeAt(at(19, 7)))
        assertFalse(night.activeAt(at(19, 23, 30)))   // Saturday night isn't selected
        assertFalse(night.activeAt(at(18, 6)))        // early Friday belongs to Thursday
    }

    @Test
    fun disabledOrEmptyNeverActive() {
        assertFalse(work.copy(enabled = false).activeAt(at(14, 10)))
        assertFalse(work.copy(days = 0).activeAt(at(14, 10)))
        assertFalse(work.copy(endMin = work.startMin).activeAt(at(14, 9)))
    }

    @Test
    fun endAfterHandlesMidnight() {
        val fridayNight = at(18, 23, 30).toInstant().toEpochMilli()
        assertEquals(at(19, 7).toInstant().toEpochMilli(), night.endAfter(fridayNight))
        val monday10 = at(14, 10).toInstant().toEpochMilli()
        assertEquals(at(14, 17).toInstant().toEpochMilli(), work.endAfter(monday10))
    }

    @Test
    fun blockReasonsInPriorityOrder() {
        val ig = "com.instagram.android"
        val monday10 = at(14, 10).toInstant().toEpochMilli()
        val base = AppState(blocked = setOf(ig), schedules = listOf(work))

        assertEquals(BlockReason.SCHEDULE, base.blockFor(ig, monday10)?.reason)
        assertNull(base.blockFor("com.other", monday10))

        val unlocked = base.copy(unlocks = mapOf(ig to monday10 + 60_000))
        assertNull(unlocked.blockFor(ig, monday10))

        val strict = unlocked.copy(sessionStart = monday10, sessionEnd = monday10 + 600_000, strict = true)
        assertEquals(BlockReason.STRICT_SESSION, strict.blockFor(ig, monday10)?.reason)
        assertFalse(strict.copy(pauseEnabled = true).canPause(strict.blockFor(ig, monday10)!!))
    }
}
