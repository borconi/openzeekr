package com.openzeekr.wear

/**
 * The watch's lock decisions, kept free of Android types so they run as plain JVM tests (see
 * WearLockLogicTest). Issue #101.
 */
internal object WearLockLogic {

    /** How a lock / unlock tap on the watch is carried out. */
    enum class Route {
        /**
         * The phone has Proximity unlock on AND holds the car's BLE link. The watch must not start its own
         * BLE hand-over (it would only fight the phone for the car's single peer slot), so it asks the
         * phone to send the command over the link it already holds (cloud as the phone's fallback).
         * Before #101 the watch refused the tap here, which left it useless at home, where a safe zone
         * deliberately keeps the phone from unlocking on approach.
         */
        RELAY_TO_PHONE,

        /** No phone reachable: nothing else can hold the link, so the watch connects itself. */
        DIRECT,

        /** Phone reachable but not holding the link with proximity on: have it stand down, act, hand back. */
        HANDOVER,
    }

    fun route(phonePresent: Boolean, phoneConnected: Boolean, proximityEnabled: Boolean): Route = when {
        phonePresent && proximityEnabled && phoneConnected -> Route.RELAY_TO_PHONE
        !phonePresent -> Route.DIRECT
        else -> Route.HANDOVER
    }

    /** What the lock control shows. [UNKNOWN] offers both Lock and Unlock instead of one toggle. */
    enum class Shown { LOCKED, UNLOCKED, UNKNOWN }

    /**
     * A snapshot's lock state older than this is not trusted. The phone refreshes its cloud status when
     * the watch asks and the cached one is over ~30 s old, so a snapshot older than this means the phone
     * could not refresh (offline, signed out) and the lock state may be hours out of date (#101).
     */
    const val SNAPSHOT_STALE_MS = 3 * 60_000L

    /**
     * How long the result of the watch's own lock / unlock wins over the snapshot. The cloud takes up to
     * ~20 s to reflect a BLE command, so the result is shown at once; but it must not stick for the life
     * of the screen, or a later walk-away lock would never show (#101: "unlocked an hour after it locked").
     */
    const val OVERRIDE_TTL_MS = 2 * 60_000L

    /**
     * @param snapLocked the phone snapshot's lock state, null = unknown or no snapshot.
     * @param snapDataAtMs wall-clock time the phone fetched that car status, 0 = unknown.
     * @param override the result of the watch's last lock / unlock, null = none.
     * @param overrideAtMs wall-clock time of that result.
     * @param nowMs the watch's wall clock.
     */
    fun shown(snapLocked: Boolean?, snapDataAtMs: Long, override: Boolean?, overrideAtMs: Long, nowMs: Long): Shown {
        if (override != null && nowMs - overrideAtMs in 0 until OVERRIDE_TTL_MS) return of(override)
        if (snapLocked == null || !isFresh(snapDataAtMs, nowMs)) return Shown.UNKNOWN
        return of(snapLocked)
    }

    /**
     * True once the snapshot agrees with the watch's own result and is fresh, so the override can go. A
     * stale snapshot that merely happens to agree must not clear it: the lock would then drop to [Shown.UNKNOWN].
     */
    fun overrideConfirmed(override: Boolean?, snapLocked: Boolean?, snapDataAtMs: Long, nowMs: Long): Boolean =
        override != null && snapLocked == override && isFresh(snapDataAtMs, nowMs)

    /** True if car data fetched at [dataAtMs] is recent enough to show. A time slightly in the future (the
     *  phone's clock ahead of the watch's) counts as fresh. */
    fun isFresh(dataAtMs: Long, nowMs: Long): Boolean = dataAtMs > 0L && nowMs - dataAtMs <= SNAPSHOT_STALE_MS

    private fun of(locked: Boolean) = if (locked) Shown.LOCKED else Shown.UNLOCKED
}
