package com.openzeekr.app.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** GATT link diagnostics + Zeekr X-only setup-failure policy ([DkLinkDiag]), issue #3. */
class DkLinkDiagTest {

    private val xVin = "L6TBX1E00RA000001"     // platform code "BX" at index 3..4 -> Zeekr X
    private val v3Vin = "L6T7944Z0RN000001"    // any other Zeekr

    @Test fun statusNames() {
        assertEquals("257 GATT_FAILURE", DkLinkDiag.statusName(257))
        assertEquals("133 GATT_ERROR", DkLinkDiag.statusName(133))
        assertEquals("19 REMOTE_USER_TERMINATED", DkLinkDiag.statusName(19))
        assertEquals("8 CONN_TIMEOUT", DkLinkDiag.statusName(8))
        assertEquals("0 SUCCESS", DkLinkDiag.statusName(0))
        assertEquals("99 (0x63)", DkLinkDiag.statusName(99))
    }

    @Test fun stageFormat() {
        assertEquals("sent 0x103, awaiting 0x104", DkLinkDiag.stage(0x0103, 0x0104))
        assertEquals("sent 0x101, awaiting 0x102", DkLinkDiag.stage(DkProtocol.CMD_A2V_CONNECT_CONFIRM, DkProtocol.CMD_V2A_DK_STATUS))
    }

    @Test fun disconnectMessageBare() {
        assertEquals("disconnected (status=257 GATT_FAILURE)", DkLinkDiag.disconnectMessage(257, null, null))
        assertEquals("disconnected (status=257 GATT_FAILURE)", DkLinkDiag.disconnectMessage(257, "", " "))
    }

    @Test fun disconnectMessageKeepsStageAndPriorError() {
        val msg = DkLinkDiag.disconnectMessage(257, "sent 0x103, awaiting 0x104", "DK handshake: stalled")
        assertEquals(
            "disconnected (status=257 GATT_FAILURE) during DK handshake (sent 0x103, awaiting 0x104) after: DK handshake: stalled",
            msg)
    }

    @Test fun closeOnSetupFailureOnlyForZeekrX() {
        assertTrue(DkLinkDiag.closeLinkOnSetupFailure(xVin))
        assertFalse(DkLinkDiag.closeLinkOnSetupFailure(v3Vin))
        assertFalse(DkLinkDiag.closeLinkOnSetupFailure(null))
        assertFalse(DkLinkDiag.closeLinkOnSetupFailure("L6T"))
    }

    @Test fun setupWatchdog() {
        // Fires only for the X, on the same still-CONNECTED link, when setup never launched.
        assertTrue(DkLinkDiag.setupStalled(isZeekrX = true, stillSameLink = true, stillConnected = true, setupLaunched = false))
        assertFalse(DkLinkDiag.setupStalled(isZeekrX = false, stillSameLink = true, stillConnected = true, setupLaunched = false))
        assertFalse(DkLinkDiag.setupStalled(isZeekrX = true, stillSameLink = false, stillConnected = true, setupLaunched = false))
        assertFalse(DkLinkDiag.setupStalled(isZeekrX = true, stillSameLink = true, stillConnected = false, setupLaunched = false))
        assertFalse(DkLinkDiag.setupStalled(isZeekrX = true, stillSameLink = true, stillConnected = true, setupLaunched = true))
    }
}
