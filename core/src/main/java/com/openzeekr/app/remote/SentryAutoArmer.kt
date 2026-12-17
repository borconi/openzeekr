package com.openzeekr.app.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.openzeekr.app.config.ConfigStore
import com.openzeekr.app.config.GeoZone
import com.openzeekr.app.util.Logx
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Auto-arm Sentry (serviceId RSM = 6) when the car locks, with user-defined geofenced EXCLUSION zones.
 *
 * Flow (see [armIfLockedOutsideZones]):
 *  1. Do nothing unless the user opted in ([com.openzeekr.app.config.SecretsConfig.autoSentryOnLock]).
 *  2. Get the phone's current location via the FusedLocationProviderClient (play-services-location,
 *     already a dependency for MotionMonitor's ActivityRecognition).
 *  3. If that location falls inside ANY [com.openzeekr.app.config.SecretsConfig.sentryExclusionZones]
 *     circle (e.g. "Home"), SKIP - the user doesn't want Sentry recording there.
 *  4. Otherwise fire [Command.SENTINEL_ON] through the normal remote-control path (lowercase "rsm"=6,
 *     System A gateway - the exact call the Security screen's Sentry toggle uses).
 *
 * FAIL-CLOSED DEFAULT: if the location is unavailable (permission not granted, no fix, Play Services
 * missing, or it times out) we CANNOT prove we're OUTSIDE an exclusion zone, so we do NOT arm Sentry. A
 * false Sentry trigger at a trusted spot (home) is worse than a missed auto-arm, and the user can always
 * arm manually from the Security screen. (Chosen by the owner over the opposite fail-open behaviour.)
 */
class SentryAutoArmer(
    private val appCtx: Context,
    private val store: ConfigStore,
    private val control: RemoteControlRepository,
) {
    /** #96: one arm per lock, however many times the lock is reported (see [LockEvents]). */
    private val gate = SentryArmGate(clock = { SystemClock.elapsedRealtime() })

    /** The car was unlocked: the next lock may arm again. */
    fun onUnlocked() = gate.onUnlocked()

    /**
     * Called when the car has (just) locked. No-op unless auto-Sentry is enabled; otherwise arms Sentry
     * unless the phone is inside an exclusion zone. [trigger] is only for logging (e.g. "walk-away",
     * "manual lock"). Safe to call fire-and-forget.
     */
    suspend fun armIfLockedOutsideZones(trigger: String) {
        val cfg = store.current()
        if (!cfg.autoSentryOnLock) return
        if (cfg.vin.isBlank()) { Logx.d("sentry", "auto-arm ($trigger): no VIN - skip"); return }
        if (!gate.tryClaim()) { Logx.d("sentry", "auto-arm ($trigger): already handled for this lock - skip"); return }

        val loc = currentLocation()
        if (loc == null) {
            // Fail-CLOSED: can't geofence -> can't prove we're outside an exclusion zone, so do NOT arm.
            // A false arm at home is worse than a missed one; the user can arm from the Security screen.
            Logx.d("sentry", "auto-arm ($trigger): location unavailable - NOT arming (fail-closed)")
            return
        }
        val zone = enclosingZone(loc, cfg.sentryExclusionZones)
        if (zone != null) {
            Logx.d("sentry", "auto-arm ($trigger): inside exclusion zone \"${zone.name}\" - NOT arming Sentry")
            return
        }
        // #96: SENTINEL_ON is refused while the car still REPORTS unlocked, and that report lags the lock
        // command by seconds. Wait for the car to say locked first (bounded), instead of firing straight
        // into "The car must be locked".
        when (awaitCarReportsLocked(readLocked = ::readCarLocked)) {
            false -> {
                Logx.d("sentry", "auto-arm ($trigger): car still reports UNLOCKED after the lock - NOT arming")
                return
            }
            null -> Logx.d("sentry", "auto-arm ($trigger): lock state unreadable - trying anyway")
            true -> {}
        }
        Logx.d("sentry", "auto-arm ($trigger): outside all ${cfg.sentryExclusionZones.size} exclusion zone(s) - arming Sentry")
        fire(trigger)
    }

    /** The first exclusion zone whose circle contains [loc], or null if none. */
    private fun enclosingZone(loc: Location, zones: List<GeoZone>): GeoZone? =
        zones.firstOrNull { z ->
            val out = FloatArray(1)
            Location.distanceBetween(loc.latitude, loc.longitude, z.lat, z.lng, out)
            out[0] <= z.radiusMeters
        }

    /** Is the given WGS-84 point inside any of [zones]? Pure math on a supplied point - no location
     *  permission or GPS fix needed. Used for the car-position-based auto-lock exclusion (#42): the
     *  zone is about where the car is parked, so we test the car's reported position, not the phone's. */
    fun isPointInAnyZone(lat: Double, lng: Double, zones: List<GeoZone>): Boolean =
        zones.any { z ->
            val out = FloatArray(1)
            Location.distanceBetween(lat, lng, z.lat, z.lng, out)
            out[0] <= z.radiusMeters
        }

    private suspend fun readCarLocked(): Boolean? =
        (control.status() as? CallResult.Ok)?.value
            ?.additionalVehicleStatus?.drivingSafetyStatus?.centralLockingStatus
            ?.let { when (it) { "1" -> true; "0" -> false; else -> null } }

    private suspend fun fire(trigger: String) {
        when (val r = control.send(Command.SENTINEL_ON)) {
            is CallResult.Ok -> Logx.d("sentry", "auto-arm ($trigger): Sentry ON ok")
            is CallResult.Err -> Logx.w("sentry", "auto-arm ($trigger): Sentry ON failed - ${r.message}")
        }
    }

    /**
     * Best-effort current location: a fresh fix via getCurrentLocation, falling back to the cached
     * lastLocation. Returns null (never throws) when permission is missing, no fix is available, or it
     * times out. Guarded against the SecurityException a revoked permission would still throw.
     */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(timeoutMs: Long = LOCATION_TIMEOUT_MS): Location? {
        if (!hasLocationPermission()) { Logx.d("sentry", "location: ACCESS_FINE/COARSE_LOCATION not granted"); return null }
        val client = runCatching { LocationServices.getFusedLocationProviderClient(appCtx) }.getOrNull() ?: return null
        return withTimeoutOrNull(timeoutMs) {
            val fresh = runCatching {
                val req = CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                    .setMaxUpdateAgeMillis(LOCATION_MAX_AGE_MS)
                    .build()
                awaitLocation { client.getCurrentLocation(req, null) }
            }.getOrNull()
            fresh ?: runCatching { awaitLocation { client.lastLocation } }.getOrNull()
        }
    }

    /**
     * Fast "is the phone inside one of [zones]" test using ONLY the cached last location (no fresh-fix
     * wait), for the latency-sensitive proximity path (issue #42): approach-unlock must stay instant, so we
     * never block on a GPS fix. Returns false when zones are empty, permission is missing, there's no
     * cached fix, or the phone is outside every zone. "Am I at home" tolerates a slightly stale fix.
     */
    @SuppressLint("MissingPermission")
    suspend fun isInsideAnyZoneFast(zones: List<GeoZone>): Boolean =
        phoneZoneStateFast(zones) == true

    /**
     * Tri-state cached-location zone test for the OFFLINE-FIRST proximity gate (#42, 0.2.7). Same fast
     * cached-only path as [isInsideAnyZoneFast] (never blocks on a fresh GPS fix, so approach-unlock stays
     * instant), but DISTINGUISHES "outside" from "unknown":
     *   - true  = the phone is inside one of [zones],
     *   - false = the phone is outside every zone (or [zones] is empty),
     *   - null  = no usable location (permission missing, Play Services absent, or no cached fix).
     * The caller treats null as "ask the car's cloud position instead" - NOT as "outside". The phone is
     * next to the car at the moment you walk away, so its own location is the connectivity-free PRIMARY
     * source (the car's cloud position is null exactly when the car is offline/asleep, which is when the
     * walk-away lock must still work).
     */
    @SuppressLint("MissingPermission")
    suspend fun phoneZoneStateFast(zones: List<GeoZone>, maxAgeMs: Long? = null): Boolean? {
        if (zones.isEmpty()) return false
        if (!hasLocationPermission()) return null
        val client = runCatching { LocationServices.getFusedLocationProviderClient(appCtx) }.getOrNull() ?: return null
        val loc = withTimeoutOrNull(FAST_LOCATION_TIMEOUT_MS) {
            runCatching { awaitLocation { client.lastLocation } }.getOrNull()
        } ?: return null
        // #42: an optional age bound lets a latency-insensitive caller (the LOCK gate) reject a FROZEN
        // cached fix. Aggressive OEM battery management can leave lastLocation parked on a pre-arrival
        // position for hours; without this, that stale fix reads as "outside" and the car gets locked
        // inside a trusted zone. Returning null here routes the caller to the car's own position instead.
        // maxAgeMs == null keeps the as-is behaviour (the sentry "am I home" path tolerates a stale fix).
        if (maxAgeMs != null) {
            val ageMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L
            if (ageMs > maxAgeMs) return null
        }
        return enclosingZone(loc, zones) != null
    }

    /** The phone's cached last location as a resolver fix with its real age (#114), or null when there is
     *  no permission / no cached fix. Never blocks on a new GPS fix. */
    @SuppressLint("MissingPermission")
    suspend fun cachedPhoneFix(): ExclusionZoneResolver.Fix? {
        if (!hasLocationPermission()) return null
        val client = runCatching { LocationServices.getFusedLocationProviderClient(appCtx) }.getOrNull() ?: return null
        val loc = withTimeoutOrNull(FAST_LOCATION_TIMEOUT_MS) {
            runCatching { awaitLocation { client.lastLocation } }.getOrNull()
        } ?: return null
        return loc.toFix()
    }

    /** A FRESH phone fix (bounded wait), for when neither the car snapshot nor the cached fix is fresh. */
    suspend fun freshPhoneFix(timeoutMs: Long): ExclusionZoneResolver.Fix? = currentLocation(timeoutMs)?.toFix()

    private fun Location.toFix() = ExclusionZoneResolver.Fix(
        lat = latitude, lng = longitude,
        ageMs = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000L,
    )

    /** Bridge a Play-services Task<Location> into a suspend result (null on failure/cancel). */
    private suspend fun awaitLocation(task: () -> com.google.android.gms.tasks.Task<Location>): Location? =
        suspendCancellableCoroutine { cont ->
            task()
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                .addOnCanceledListener { if (cont.isActive) cont.resume(null) }
        }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val LOCATION_TIMEOUT_MS = 8_000L
        const val LOCATION_MAX_AGE_MS = 60_000L   // a fix up to a minute old is fine for a home/away test
        const val FAST_LOCATION_TIMEOUT_MS = 1_500L   // cached-only lookup for the latency-sensitive proximity gate
    }
}
