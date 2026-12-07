package com.openzeekr.app.net.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class DepartureScheduleTest {
    private val mondayMorning = LocalDateTime.of(2026, 12, 7, 7, 0)
    private val time = LocalTime.of(7, 30)

    @Test
    fun onceUsesTheNextOccurrenceWithEveryWeekdayDisabled() {
        val today = newDepartureSchedule("Airport", time, emptySet(), false, true, mondayMorning)
        val tomorrow = newDepartureSchedule("Airport", time, emptySet(), false, true, mondayMorning.plusHours(1))

        assertEquals(1, today.bookingType)
        assertEquals("2026:12:07:07:30:00", today.temporaryTime)
        assertEquals("2026:12:08:07:30:00", tomorrow.temporaryTime)
        assertEquals((1..7).toList(), today.cycleTimes.map { it.day })
        assertTrue(today.cycleTimes.all { it.sts == 0 && it.time == "07:30:00" })
        assertFalse(today.isCycleDeparture)
    }

    @Test
    fun cycleUsesTheSelectedWeekdaysAndNextFutureDate() {
        val schedule = newDepartureSchedule("Work", time, setOf(1, 3), true, true, mondayMorning.plusHours(1))

        assertEquals(0, schedule.bookingType)
        assertEquals("2026:12:09:07:30:00", schedule.temporaryTime)
        assertEquals(listOf(1, 3), schedule.cycleTimes.filter { it.sts == 1 }.map { it.day })
        assertTrue(schedule.isCycleDeparture)
    }

    @Test
    fun writingAnOlderRecurringSchedulePreservesItsWeekdaysAndFixesTheBookingType() {
        val legacy = newDepartureSchedule("Work", time, setOf(1, 5), true, true, mondayMorning)
            .copy(bookingType = 1, btId = 4, sts = 0)
        val written = legacy.prepareDepartureForWrite(mondayMorning.plusHours(1))

        assertTrue(legacy.isCycleDeparture)
        assertEquals(0, written.bookingType)
        assertEquals("2026:12:11:07:30:00", written.temporaryTime)
        assertEquals(4, written.btId)
        assertEquals(0, written.sts)
        assertEquals(legacy.cycleTimes, written.cycleTimes)
    }
}
