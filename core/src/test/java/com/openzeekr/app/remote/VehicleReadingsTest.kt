package com.openzeekr.app.remote

import com.openzeekr.app.net.model.AdditionalStatusVo
import com.openzeekr.app.net.model.DrivingSafetyStatusVo
import com.openzeekr.app.net.model.VehicleStatusBean
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VehicleReadingsTest {
    @Test fun chargeLimitReadsConfiguredSocInTenthsOnly() {
        fun reported(json: String) = parseChargeLimitTenths(Json.parseToJsonElement(json).jsonObject)

        assertEquals(803, reported("""{"soc":"803","socTime":"1796658680000"}"""))
        assertEquals(1000, reported("""{"soc":1000}"""))
        assertNull(reported("""{"soc":0}"""))
        assertNull(reported("""{"soc":"1001"}"""))
        assertNull(reported("""{"soc":null,"stateOfCharge":"74"}"""))
        assertNull(reported("""{"soc":{"setting":800}}"""))
        assertNull(parseChargeLimitTenths(null))
    }

    @Test fun missingAndUnrecognizedLockStatesRemainUnknown() {
        fun locked(value: String?) = VehicleSnapshot(
            vin = "fixture",
            status = VehicleStatusBean(
                additionalVehicleStatus = AdditionalStatusVo(
                    drivingSafetyStatus = DrivingSafetyStatusVo(centralLockingStatus = value),
                ),
            ),
        ).locked

        assertEquals(true, locked("1"))
        assertEquals(false, locked("0"))
        assertNull(locked(null))
        assertNull(locked("2"))
        assertNull(VehicleSnapshot("fixture").locked)
    }
}
