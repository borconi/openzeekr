package com.openzeekr.app.net.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClimateCapabilitiesTest {
    @Test fun usesEachAdvertisedPositionAndHonorsDisabledRows() {
        val capabilities = capabilities(
            """
                {"paramCode":"new_seat_heating_position","paramValueCode":"main_driver_seat"},
                {"paramCode":"new_seat_heating_position","paramValueCode":"copilot_seat","paramValueUse":"N"},
                {"paramCode":"new_seat_ventilation_position","paramValueCode":"second_row_right","paramValueUse":"Y"},
                {"functionCode":"remote_climate_control","paramCode":"control_device","paramValueCode":"steering_wheel_heating"}
            """,
        )
        assertTrue(capabilities.canHeat(ClimateSeat.DRIVER, rightHandDrive = true, level = null))
        assertFalse(capabilities.canHeat(ClimateSeat.PASSENGER, rightHandDrive = true, level = 3))
        assertTrue(capabilities.canVent(ClimateSeat.REAR_RIGHT, rightHandDrive = true, level = null))
        assertFalse(capabilities.canVent(ClimateSeat.REAR_LEFT, rightHandDrive = true, level = 0))
        assertTrue(capabilities.steeringHeat)
    }

    @Test fun mapsLegacyFrontPositionsBySteeringSide() {
        val capabilities = capabilities(
            """{"paramCode":"seat_ventilation_position","paramValueCode":"right_front"}""",
        )
        assertTrue(capabilities.canVent(ClimateSeat.DRIVER, rightHandDrive = true, level = null))
        assertFalse(capabilities.canVent(ClimateSeat.DRIVER, rightHandDrive = false, level = null))
        assertTrue(capabilities.canVent(ClimateSeat.PASSENGER, rightHandDrive = false, level = null))
    }

    @Test fun olderResponsesRequireAnActiveLevelWhenNoPositionsAreAdvertised() {
        val caps = VehicleCapabilities.UNKNOWN.climateControls
        assertTrue(caps.canVent(ClimateSeat.DRIVER, rightHandDrive = true, level = 2))
        assertFalse(caps.canVent(ClimateSeat.PASSENGER, rightHandDrive = true, level = 0))
        assertFalse(caps.canHeat(ClimateSeat.REAR_LEFT, rightHandDrive = true, level = null))
        assertFalse(caps.steeringHeat)
    }

    @Test fun decodesReportedSwitchStatesAndKeepsMissingStatesUnknown() {
        fun climate(json: String) = VehicleStatus.parse(
            Json.parseToJsonElement("""{"additionalVehicleStatus":{"climateStatus":$json}}""").jsonObject,
        ).additionalVehicleStatus?.climateStatus

        val readings = climate("""{"steerWhlHeatingSts":1,"airBlowerActive":"2"}""")
        assertEquals(true, readings?.steeringHeatOn)
        assertEquals(false, readings?.cabinVentilationOn)
        assertEquals(null, climate("""{"steerWhlHeatingSts":"7"}""")?.steeringHeatOn)
        assertEquals(null, climate("""{}""")?.cabinVentilationOn)
        assertEquals(0, climateSeatLevel("7"))
        assertEquals(null, climateSeatLevel("15"))
    }

    private fun capabilities(entries: String) =
        VehicleCapabilityParse.parse(Json.parseToJsonElement("[$entries]")).climateControls
}
