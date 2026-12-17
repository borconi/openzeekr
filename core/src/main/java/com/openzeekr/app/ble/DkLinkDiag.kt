package com.openzeekr.app.ble

/**
 * Pure (Android-free, unit-tested) helpers for the GATT link state machine in [DkBleManager]:
 * readable GATT status names, the user-facing disconnect message, and the Zeekr X-only policy of
 * closing a link whose setup failed. Kept separate so the decisions can be tested on the JVM.
 *
 * Background (GitHub issue #3): a Zeekr X tester only ever saw "status 257". 257 = 0x101 =
 * BluetoothGatt.GATT_FAILURE, which the Android stack reports when the link goes away for a reason
 * it does not map to an HCI code. It says nothing about WHY. The useful facts are what the DK
 * handshake was waiting for when the link dropped, and what failed before it. Those are now added
 * to the message instead of being overwritten by the bare status.
 */
object DkLinkDiag {

    /** "257 GATT_FAILURE" etc. Unknown codes print as "N (0xNN)". */
    fun statusName(status: Int): String {
        val name = when (status) {
            0 -> "SUCCESS"
            8 -> "CONN_TIMEOUT"                // 0x08 supervision timeout (out of range / car went quiet)
            19 -> "REMOTE_USER_TERMINATED"     // 0x13 the car closed the link
            22 -> "LOCAL_HOST_TERMINATED"      // 0x16 our stack closed it (e.g. removeBond on a live link)
            34 -> "LMP_RESPONSE_TIMEOUT"       // 0x22
            62 -> "CONN_FAILED_ESTABLISHMENT"  // 0x3E
            133 -> "GATT_ERROR"                // 0x85 generic, often a second client or a stale address
            147 -> "GATT_CONNECTION_TIMEOUT"   // 0x93
            257 -> "GATT_FAILURE"              // 0x101 stack-generated, no HCI reason
            else -> null
        }
        return if (name != null) "$status $name" else "$status (0x%X)".format(status)
    }

    /** What an in-flight handshake step is waiting for, e.g. "sent 0x103, awaiting 0x104". */
    fun stage(sentCmd: Int, expectCmd: Int): String =
        "sent 0x%x, awaiting 0x%x".format(sentCmd, expectCmd)

    /**
     * Build the message for an unexpected link drop. [handshakeStage] = the step the DK handshake
     * was blocked on (null if none). [priorError] = a setup error already reported on this link
     * (null if none). Without these the user only sees "status=257" and the real cause is lost.
     */
    fun disconnectMessage(status: Int, handshakeStage: String?, priorError: String?): String {
        val sb = StringBuilder("disconnected (status=").append(statusName(status)).append(')')
        if (!handshakeStage.isNullOrBlank()) sb.append(" during DK handshake (").append(handshakeStage).append(')')
        if (!priorError.isNullOrBlank()) sb.append(" after: ").append(priorError)
        return sb.toString()
    }

    /**
     * Zeekr X only: when GATT setup fails (discovery, notify-enable or DK handshake), close the link
     * at once instead of leaving it open in ERROR. The open GATT made the next connect() a silent no-op
     * ("a GATT client is already active") that left the state stuck in CONNECTING with no watchdog,
     * until the car dropped the orphaned link, and that drop was then reported as "connect failed
     * (status=257)". Other models keep their current behaviour.
     */
    fun closeLinkOnSetupFailure(vin: String?): Boolean = DkProtocol.isZeekrX(vin)

    /**
     * Zeekr X only: give up on a CONNECTED link whose MTU exchange or service discovery never
     * completed (no setup coroutine was launched) within [DkBleManager]'s setup watchdog. Without
     * this the state sits in CONNECTED forever, and connect() ignores every later call.
     */
    fun setupStalled(isZeekrX: Boolean, stillSameLink: Boolean, stillConnected: Boolean, setupLaunched: Boolean): Boolean =
        isZeekrX && stillSameLink && stillConnected && !setupLaunched
}
