package com.openzeekr.app.remote

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * One app-wide stream of "the car was just locked / unlocked" (#96, #98).
 *
 * Before 0.3.3 each lock path did its own follow-up: only the walk-away lock and the Controls-screen
 * button armed Sentry, and the home-screen widget only redrew after its own taps. Locks from the widget,
 * the watch, the lock-screen panel, the key fob or the car's own auto-lock were invisible to both.
 *
 * Every lock path now reports here:
 *  - the BLE key ([com.openzeekr.app.ble.DkLockController] and [VehicleControl]'s BLE path),
 *  - the cloud command ([RemoteControlRepository.send] for LOCK / UNLOCK),
 *  - the car's own reported state changing between status polls ([VehicleStatusHolder]) - this is
 *    what catches the fob and the car's auto-lock while the app is polling.
 * Listeners: Sentry auto-arm (Deps) and the widget (App). The same lock can be reported more than once
 * (command accepted, then the poll sees it): listeners must be idempotent - see [SentryArmGate].
 */
object LockEvents {
    data class Event(val locked: Boolean, val source: String)

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<Event> = _events.asSharedFlow()

    fun report(locked: Boolean, source: String) {
        _events.tryEmit(Event(locked, source))
    }
}

/**
 * Arm Sentry at most once per lock (#96). The same lock is usually reported two or three times (command
 * accepted, BLE confirm, then the status poll), so the first report claims the arm and later ones within
 * [cooldownMs] are ignored. An unlock re-opens the gate at once, so lock -> unlock -> lock arms again.
 * The cooldown also covers an unlock we never saw (fob unlock while the app wasn't polling).
 */
class SentryArmGate(
    private val clock: () -> Long,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
) {
    private var claimedAtMs: Long? = null

    /** True if this lock report should try to arm; false if a recent report already did. */
    @Synchronized fun tryClaim(): Boolean {
        val now = clock()
        val at = claimedAtMs
        if (at != null && now - at in 0 until cooldownMs) return false
        claimedAtMs = now
        return true
    }

    @Synchronized fun onUnlocked() { claimedAtMs = null }

    companion object { const val DEFAULT_COOLDOWN_MS = 5 * 60_000L }
}

/**
 * Wait until the car itself REPORTS locked before arming Sentry (#96).
 *
 * SENTINEL_ON is a `requiresLocked` command: [RemoteControlRepository.send] refuses it while the car's
 * status says unlocked. Auto-arm ran the moment a lock was ACCEPTED, but the car's reported state lags the
 * command by seconds, so the arm was refused ("The car must be locked") and Sentry silently never armed.
 *
 * Polls [readLocked] after each delay in [delaysMs]. Returns true as soon as it reads locked; false if the
 * car still reads unlocked after the last try (it really didn't lock, e.g. a door open); null if the state
 * could never be read (the caller may try anyway: the send guard fails open on an unknown state too).
 */
suspend fun awaitCarReportsLocked(
    readLocked: suspend () -> Boolean?,
    delaysMs: List<Long> = LOCK_READBACK_DELAYS_MS,
    sleep: suspend (Long) -> Unit = { delay(it) },
): Boolean? {
    var last: Boolean? = null
    for (d in delaysMs) {
        sleep(d)
        val v = readLocked()
        if (v == true) return true
        if (v != null) last = v
    }
    return last
}

/** ~30 s in total: long enough for the car to report a lock, short enough to arm before you're far away. */
val LOCK_READBACK_DELAYS_MS = listOf(0L, 2_000L, 3_000L, 5_000L, 8_000L, 12_000L)
