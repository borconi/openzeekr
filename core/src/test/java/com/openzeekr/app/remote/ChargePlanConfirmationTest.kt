package com.openzeekr.app.remote

import com.openzeekr.app.net.model.ChargingPlanV1
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.ZonedDateTime

class ChargePlanConfirmationTest {
    private val now = ZonedDateTime.parse("2026-12-08T21:00:00+08:00[Asia/Singapore]")
    private val previous = ChargingPlanV1(
        timerId = "2",
        target = "2",
        startTime = "22:00",
        endTime = "06:00",
        command = "start",
        scheduledTime = now.plusHours(1).toInstant().toEpochMilli().toString(),
        dataSource = "APP",
    )
    private val request = chargePlanRequest(true, "23:00", "07:00", true, previous, now)
    private val applied = previous.copy(startTime = "23:00", endTime = "7:00:00", target = "1")

    @Test fun activeScheduleRequiresTheWholeRequestedWindow() {
        assertFalse(previous.confirms(request))
        assertFalse(applied.copy(startTime = "22:00").confirms(request))
        assertFalse(applied.copy(endTime = "06:00").confirms(request))
        assertFalse(applied.copy(target = "2").confirms(request))
        assertFalse(applied.copy(target = null).confirms(request))
        assertFalse(applied.copy(timerId = "3").confirms(request))
        assertFalse(applied.copy(command = "stop").confirms(request))
        assertFalse(applied.copy(endTime = "07:00:59").confirms(request))
        assertTrue(applied.confirms(request))
        assertTrue(applied.copy(dataSource = "DHU").confirms(request))
    }

    @Test fun disableRequiresAnExplicitStopAndAllowsSparseReadback() {
        val stop = chargePlanRequest(false, "22:00", "06:00", false, previous, now)
        assertNull(stop.startTime)
        assertNull(stop.endTime)
        assertFalse(previous.confirms(stop))
        assertFalse(ChargingPlanV1().confirms(stop))
        assertFalse(ChargingPlanV1(command = "stop", timerId = "3").confirms(stop))
        assertTrue(ChargingPlanV1(command = "stop").confirms(stop))
    }

    @Test fun movesTheTriggerOnlyWhenTheStartChanges() {
        assertEquals(now.plusHours(2).toInstant().toEpochMilli().toString(), request.scheduledTime)
        val changeEnd = chargePlanRequest(true, "22:00", "08:00", false, previous, now)
        assertEquals(previous.scheduledTime, changeEnd.scheduledTime)
        val tomorrow = chargePlanRequest(true, "20:00", "06:00", false, previous, now)
        assertEquals(now.plusHours(23).toInstant().toEpochMilli().toString(), tomorrow.scheduledTime)
        assertEquals("06:00", tomorrow.endTime)
    }

    @Test fun retriesStaleAndFailedReadsUntilItSeesTheNewWindow() = runBlocking {
        val reports = listOf(previous, applied.copy(target = "2"), null, applied).iterator()
        var reads = 0
        val plan = awaitChargePlan(request, delayMs = 0) {
            if (++reads == 2) throw IOException("transient")
            reports.next()
        }
        assertEquals(applied, plan)
        assertEquals(5, reads)
    }

    @Test fun leavesAnAcceptedWriteUnconfirmedWhenEveryReadIsStale() = runBlocking {
        var reads = 0
        assertNull(awaitChargePlan(request, attempts = 3, delayMs = 0) {
            reads++
            previous
        })
        assertEquals(3, reads)
    }

    @Test fun stopsPollingOnCancellation() = runBlocking {
        var reads = 0
        val result = runCatching {
            awaitChargePlan(request, delayMs = 0) {
                reads++
                throw CancellationException("screen left")
            }
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(1, reads)
    }
}
