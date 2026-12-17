package com.openzeekr.app.remote

import com.openzeekr.app.config.GeoZone
import com.openzeekr.app.remote.ExclusionZoneResolver.Fix
import com.openzeekr.app.remote.ExclusionZoneResolver.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExclusionZoneResolverTest {

    // A "Home" zone (Sydney-ish coordinates, synthetic) with a 150 m radius.
    private val home = GeoZone("Home", lat = -33.8000, lng = 151.2000, radiusMeters = 150.0)
    private val zones = listOf(home)

    // ~1.5 km north of home: clearly outside.
    private val awayLat = -33.7865
    private val awayLng = 151.2000

    private val min = 60_000L

    @Test fun `no zones never suppresses`() {
        val d = ExclusionZoneResolver.decide(emptyList(), Fix(home.lat, home.lng, 0), null)
        assertEquals(false, d.inZone)
        assertEquals(Source.NO_ZONES, d.source)
    }

    @Test fun `fresh car fix inside zone suppresses`() {
        val d = ExclusionZoneResolver.decide(zones, Fix(home.lat, home.lng, 30_000), null)
        assertEquals(true, d.inZone)
        assertEquals(Source.CAR, d.source)
    }

    @Test fun `fresh car fix outside zone does not suppress`() {
        val d = ExclusionZoneResolver.decide(zones, Fix(awayLat, awayLng, 30_000), null)
        assertEquals(false, d.inZone)
    }

    // #114 scenario 1: last opened the app at home, drove 1.5 km away, walked off. The cached car position is
    // still "home" but hours old - it must NOT suppress the walk-away lock. The fresh phone fix decides.
    @Test fun `stale home car fix away from home is ignored - phone says outside`() {
        val d = ExclusionZoneResolver.decide(
            zones,
            car = Fix(home.lat, home.lng, ageMs = 3 * 60 * min),
            phone = Fix(awayLat, awayLng, ageMs = 10_000),
        )
        assertEquals(false, d.inZone)
        assertEquals(Source.PHONE, d.source)
    }

    // #114 scenario 2: last opened the app away from home, drove home. The stale car position says "away" -
    // it must NOT let the car lock in the driveway. The fresh phone fix says home.
    @Test fun `stale away car fix at home is ignored - phone says inside`() {
        val d = ExclusionZoneResolver.decide(
            zones,
            car = Fix(awayLat, awayLng, ageMs = 45 * min),
            phone = Fix(home.lat + 0.0005, home.lng, ageMs = 20_000), // ~55 m from centre
        )
        assertEquals(true, d.inZone)
        assertEquals(Source.PHONE, d.source)
    }

    @Test fun `both stale is unknown so caller fails toward acting`() {
        val d = ExclusionZoneResolver.decide(
            zones,
            car = Fix(home.lat, home.lng, ageMs = 10 * min),
            phone = Fix(home.lat, home.lng, ageMs = 10 * min),
        )
        assertNull(d.inZone)
        assertEquals(Source.NONE, d.source)
        assertTrue(d.detail.contains("stale"))
    }

    @Test fun `untrusted or zero car fix falls back to phone`() {
        val phone = Fix(awayLat, awayLng, ageMs = 5_000)
        val untrusted = ExclusionZoneResolver.decide(zones, Fix(home.lat, home.lng, 1_000, trusted = false), phone)
        assertEquals(Source.PHONE, untrusted.source)
        assertEquals(false, untrusted.inZone)
        val zero = ExclusionZoneResolver.decide(zones, Fix(0.0, 0.0, 1_000), phone)
        assertEquals(Source.PHONE, zero.source)
    }

    @Test fun `zero phone fix is not used`() {
        val d = ExclusionZoneResolver.decide(zones, null, Fix(0.0, 0.0, 1_000))
        assertNull(d.inZone)
    }

    @Test fun `car fix exactly at max age is still used, one ms later is not`() {
        val atLimit = ExclusionZoneResolver.decide(zones, Fix(home.lat, home.lng, ExclusionZoneResolver.CAR_FIX_MAX_AGE_MS), null)
        assertEquals(Source.CAR, atLimit.source)
        val over = ExclusionZoneResolver.decide(zones, Fix(home.lat, home.lng, ExclusionZoneResolver.CAR_FIX_MAX_AGE_MS + 1), null)
        assertNull(over.inZone)
    }

    @Test fun `negative age is rejected`() {
        val d = ExclusionZoneResolver.decide(zones, Fix(home.lat, home.lng, -1), null)
        assertNull(d.inZone)
    }

    @Test fun `zone radius boundary`() {
        // 0.0013 deg latitude ~= 144.6 m (inside 150 m); 0.0014 deg ~= 155.7 m (outside).
        assertTrue(ExclusionZoneResolver.isPointInAnyZone(home.lat + 0.0013, home.lng, zones))
        assertEquals(false, ExclusionZoneResolver.isPointInAnyZone(home.lat + 0.0014, home.lng, zones))
    }

    @Test fun `haversine distance sanity`() {
        // 1 degree of latitude ~= 111.2 km
        val d = ExclusionZoneResolver.distanceMeters(0.0, 0.0, 1.0, 0.0)
        assertEquals(111_195.0, d, 50.0)
    }

    @Test fun `any of several zones matches`() {
        val work = GeoZone("Work", lat = awayLat, lng = awayLng, radiusMeters = 100.0)
        val d = ExclusionZoneResolver.decide(listOf(home, work), Fix(awayLat, awayLng, 1_000), null)
        assertEquals(true, d.inZone)
    }
}
