package com.openzeekr.app.remote

import com.openzeekr.app.config.GeoZone
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure decision logic for "is the car parked inside one of the user's proximity safe (exclusion) zones?"
 * (#42, #114). Kept free of Android types so it is unit-tested on the JVM.
 *
 * #114 (0.3.2 regression): the gate trusted the app's cached car position with NO freshness check. That
 * snapshot is only refreshed while the app is in the foreground, so after a drive it still held the
 * position from the last time the app was open. Away from home it said "car at home" (walk-away lock
 * never fired) and at home it said "car away" (the car locked in the driveway): the logic looked inverted.
 *
 * Now every position carries its age and a stale one is never used:
 *  1. a trusted, non-zero CAR fix the app fetched within [CAR_FIX_MAX_AGE_MS],
 *  2. otherwise a PHONE fix no older than [PHONE_FIX_MAX_AGE_MS] (the phone is next to the car when you
 *     walk away or arrive),
 *  3. otherwise unknown (`inZone = null`). The caller may fetch a fresh phone fix and ask again; if it is
 *     still unknown it must fail TOWARD acting (lock/unlock as if there were no zone), never silently
 *     suppress the walk-away lock.
 */
object ExclusionZoneResolver {

    /** A position plus how old it is, in ms, at the moment of the decision. */
    data class Fix(val lat: Double, val lng: Double, val ageMs: Long, val trusted: Boolean = true)

    enum class Source { NO_ZONES, CAR, PHONE, NONE }

    /** [inZone] = true/false when decided, null when no fresh, trusted position is available. */
    data class Decision(val inZone: Boolean?, val source: Source, val detail: String)

    /** A car snapshot older than this (measured from when the APP fetched it) is not used. Five minutes
     *  covers the 20 s parked poll many times over, yet is far shorter than any drive that moves the car. */
    const val CAR_FIX_MAX_AGE_MS = 5 * 60_000L

    /** A cached phone fix older than this is not used (OEM battery savers can freeze it for hours). */
    const val PHONE_FIX_MAX_AGE_MS = 3 * 60_000L

    fun decide(
        zones: List<GeoZone>,
        car: Fix?,
        phone: Fix?,
        carMaxAgeMs: Long = CAR_FIX_MAX_AGE_MS,
        phoneMaxAgeMs: Long = PHONE_FIX_MAX_AGE_MS,
    ): Decision {
        if (zones.isEmpty()) return Decision(false, Source.NO_ZONES, "no safe zones configured")
        val carUsable = car != null && car.trusted && !isNullIsland(car) && car.ageMs in 0..carMaxAgeMs
        if (carUsable) {
            val inside = isPointInAnyZone(car!!.lat, car.lng, zones)
            return Decision(inside, Source.CAR, "car fix ${car.ageMs / 1000}s old -> ${if (inside) "inside" else "outside"}")
        }
        val phoneUsable = phone != null && !isNullIsland(phone) && phone.ageMs in 0..phoneMaxAgeMs
        if (phoneUsable) {
            val inside = isPointInAnyZone(phone!!.lat, phone.lng, zones)
            return Decision(inside, Source.PHONE, "phone fix ${phone.ageMs / 1000}s old -> ${if (inside) "inside" else "outside"}" +
                " (car fix ${describeRejected(car, carMaxAgeMs)})")
        }
        return Decision(null, Source.NONE,
            "car fix ${describeRejected(car, carMaxAgeMs)}, phone fix ${describeRejected(phone, phoneMaxAgeMs)}")
    }

    fun isPointInAnyZone(lat: Double, lng: Double, zones: List<GeoZone>): Boolean =
        zones.any { z -> distanceMeters(lat, lng, z.lat, z.lng) <= z.radiusMeters }

    /** Great-circle (haversine) distance in metres. Accurate to well under a metre at safe-zone scales. */
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun isNullIsland(f: Fix) = f.lat == 0.0 && f.lng == 0.0

    private fun describeRejected(f: Fix?, maxAgeMs: Long): String = when {
        f == null -> "missing"
        !f.trusted -> "untrusted"
        isNullIsland(f) -> "zero"
        f.ageMs < 0 -> "bad age"
        f.ageMs > maxAgeMs -> "stale (${f.ageMs / 1000}s)"
        else -> "ok"
    }

    private const val EARTH_RADIUS_M = 6_371_008.8
}
