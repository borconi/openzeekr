package com.openzeekr.app.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #96: one Sentry arm per lock, and only once the car reports locked. */
class SentryAutoArmLogicTest {

    private var now = 1_000_000L
    private val gate = SentryArmGate(clock = { now }, cooldownMs = 5 * 60_000L)

    @Test fun `first lock report claims the arm, duplicates of the same lock do not`() {
        assertTrue(gate.tryClaim())          // e.g. "key lock"
        now += 3_000
        assertFalse(gate.tryClaim())         // "cloud lock" echo
        now += 20_000
        assertFalse(gate.tryClaim())         // "car status" poll sees it
    }

    @Test fun `unlock reopens the gate immediately`() {
        assertTrue(gate.tryClaim())
        gate.onUnlocked()
        now += 1_000
        assertTrue(gate.tryClaim())          // lock -> unlock -> lock arms again
    }

    @Test fun `cooldown expiry reopens the gate when the unlock was never seen`() {
        assertTrue(gate.tryClaim())
        now += 5 * 60_000L - 1
        assertFalse(gate.tryClaim())
        now += 1
        assertTrue(gate.tryClaim())
    }

    @Test fun `clock going backwards does not wedge the gate`() {
        assertTrue(gate.tryClaim())
        now -= 10_000                        // negative elapsed -> not "within cooldown"
        assertTrue(gate.tryClaim())
    }

    private fun readings(vararg v: Boolean?): Pair<suspend () -> Boolean?, () -> Int> {
        var i = 0
        val read: suspend () -> Boolean? = { v.getOrNull(i++) }
        return read to { i }
    }

    private val noSleep: suspend (Long) -> Unit = {}

    @Test fun `returns true as soon as the car reports locked`() = runBlocking {
        val (read, count) = readings(false, false, true, false)
        assertEquals(true, awaitCarReportsLocked(read, delaysMs = listOf(0, 1, 1, 1, 1), sleep = noSleep))
        assertEquals(3, count())             // stopped polling after the first "locked"
    }

    @Test fun `still unlocked after every try means do not arm`() = runBlocking {
        val (read, _) = readings(false, false, false)
        assertEquals(false, awaitCarReportsLocked(read, delaysMs = listOf(0, 1, 1), sleep = noSleep))
    }

    @Test fun `never readable is unknown`() = runBlocking {
        val (read, _) = readings(null, null, null)
        assertNull(awaitCarReportsLocked(read, delaysMs = listOf(0, 1, 1), sleep = noSleep))
    }

    @Test fun `an unreadable last poll keeps the last real reading`() = runBlocking {
        val (read, _) = readings(false, null)
        assertEquals(false, awaitCarReportsLocked(read, delaysMs = listOf(0, 1), sleep = noSleep))
    }

    @Test fun `sleeps the configured delays in order`() = runBlocking {
        val slept = mutableListOf<Long>()
        val (read, _) = readings(null, null, true)
        awaitCarReportsLocked(read, delaysMs = listOf(0, 2_000, 3_000, 5_000), sleep = { slept += it })
        assertEquals(listOf(0L, 2_000L, 3_000L), slept)
    }

    @Test fun `default readback budget is about thirty seconds`() {
        assertEquals(30_000L, LOCK_READBACK_DELAYS_MS.sum())
    }
}
