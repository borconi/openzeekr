package com.openzeekr.wear

import com.openzeekr.wear.WearLockLogic.Route
import com.openzeekr.wear.WearLockLogic.Shown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearLockLogicTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    // ------------------------------------------------------------------------------------------ route

    @Test
    fun `phone holding the link with proximity on relays instead of refusing (#101)`() {
        assertEquals(Route.RELAY_TO_PHONE, WearLockLogic.route(phonePresent = true, phoneConnected = true, proximityEnabled = true))
    }

    @Test
    fun `no phone means the watch connects itself`() {
        assertEquals(Route.DIRECT, WearLockLogic.route(phonePresent = false, phoneConnected = false, proximityEnabled = false))
        // A stale "connected" from an absent phone can't happen through PhoneLink, but must not relay either.
        assertEquals(Route.DIRECT, WearLockLogic.route(phonePresent = false, phoneConnected = true, proximityEnabled = true))
    }

    @Test
    fun `proximity armed but not holding the link still hands over (Jan Compen)`() {
        assertEquals(Route.HANDOVER, WearLockLogic.route(phonePresent = true, phoneConnected = false, proximityEnabled = true))
    }

    @Test
    fun `phone holding the link without proximity hands over as before`() {
        assertEquals(Route.HANDOVER, WearLockLogic.route(phonePresent = true, phoneConnected = true, proximityEnabled = false))
        assertEquals(Route.HANDOVER, WearLockLogic.route(phonePresent = true, phoneConnected = false, proximityEnabled = false))
    }

    // ------------------------------------------------------------------------------------------ shown

    @Test
    fun `fresh snapshot is shown as is`() {
        assertEquals(Shown.LOCKED, WearLockLogic.shown(true, now - 20_000, null, 0L, now))
        assertEquals(Shown.UNLOCKED, WearLockLogic.shown(false, now - 20_000, null, 0L, now))
    }

    @Test
    fun `hour-old unlocked snapshot is unknown, not unlocked (#101)`() {
        assertEquals(Shown.UNKNOWN, WearLockLogic.shown(false, now - 60 * minute, null, 0L, now))
    }

    @Test
    fun `snapshot just past the stale limit is unknown, just inside is shown`() {
        val limit = WearLockLogic.SNAPSHOT_STALE_MS
        assertEquals(Shown.LOCKED, WearLockLogic.shown(true, now - limit, null, 0L, now))
        assertEquals(Shown.UNKNOWN, WearLockLogic.shown(true, now - limit - 1, null, 0L, now))
    }

    @Test
    fun `no snapshot, unknown lock, or unknown fetch time is unknown`() {
        assertEquals(Shown.UNKNOWN, WearLockLogic.shown(null, 0L, null, 0L, now))
        assertEquals(Shown.UNKNOWN, WearLockLogic.shown(null, now, null, 0L, now))
        assertEquals(Shown.UNKNOWN, WearLockLogic.shown(true, 0L, null, 0L, now))
    }

    @Test
    fun `phone clock slightly ahead still counts as fresh`() {
        assertEquals(Shown.UNLOCKED, WearLockLogic.shown(false, now + 5_000, null, 0L, now))
    }

    @Test
    fun `the watch's own result wins over the snapshot while it is recent`() {
        // Watch just unlocked; the cloud still says locked.
        assertEquals(Shown.UNLOCKED, WearLockLogic.shown(true, now - 10_000, false, now - 5_000, now))
        // Even over a stale or missing snapshot.
        assertEquals(Shown.LOCKED, WearLockLogic.shown(null, 0L, true, now - 5_000, now))
    }

    @Test
    fun `the watch's own result expires so a later lock shows (#101)`() {
        val ttl = WearLockLogic.OVERRIDE_TTL_MS
        // Watch unlocked 2+ minutes ago; the car has since locked itself and a fresh snapshot says so.
        assertEquals(Shown.LOCKED, WearLockLogic.shown(true, now - 10_000, false, now - ttl, now))
        // Expired override over a stale snapshot: unknown, not the old override.
        assertEquals(Shown.UNKNOWN, WearLockLogic.shown(true, now - 60 * minute, false, now - ttl, now))
        // Just inside the TTL it still wins.
        assertEquals(Shown.UNLOCKED, WearLockLogic.shown(true, now - 10_000, false, now - ttl + 1, now))
    }

    @Test
    fun `override from the future (clock moved back) is ignored`() {
        assertEquals(Shown.LOCKED, WearLockLogic.shown(true, now - 10_000, false, now + minute, now))
    }

    // -------------------------------------------------------------------------------- overrideConfirmed

    @Test
    fun `fresh agreeing snapshot confirms the override`() {
        assertTrue(WearLockLogic.overrideConfirmed(true, true, now - 5_000, now))
    }

    @Test
    fun `stale agreeing snapshot does not confirm the override`() {
        assertFalse(WearLockLogic.overrideConfirmed(false, false, now - 60 * minute, now))
    }

    @Test
    fun `disagreeing or missing snapshot does not confirm, nor does a missing override`() {
        assertFalse(WearLockLogic.overrideConfirmed(true, false, now - 5_000, now))
        assertFalse(WearLockLogic.overrideConfirmed(true, null, now - 5_000, now))
        assertFalse(WearLockLogic.overrideConfirmed(null, true, now - 5_000, now))
    }
}
