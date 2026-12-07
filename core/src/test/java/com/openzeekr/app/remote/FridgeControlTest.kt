package com.openzeekr.app.remote

import com.openzeekr.app.net.model.FridgeProtocol
import com.openzeekr.app.net.model.ServiceParameter
import com.openzeekr.app.net.model.VehicleCapabilityParse
import com.openzeekr.app.net.model.VehicleGarage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class FridgeControlTest {
    @Test fun advancedFridgeRequiresTheRefrigeratorParameterOnItsOwnCapability() {
        val capabilities = VehicleCapabilityParse.parse(Json.parseToJsonElement("""
            [
              {"functionCode":"ZK_remote_fridge_control","paramValueUse":"Y"},
              {"functionCode":"ZK_remote_fridge_control_Advancer","paramCode":"thermostatic_switch"},
              {"functionCode":"other","paramCode":"refrigerator"}
            ]
        """.trimIndent()))
        assertEquals(FridgeProtocol.ZAE, capabilities.fridgeProtocol)

        val advanced = VehicleCapabilityParse.parse(Json.parseToJsonElement("""
            [{"functionCode":"ZK_remote_fridge_control_Advancer","paramCode":"refrigerator"}]
        """.trimIndent()))
        assertEquals(FridgeProtocol.ZAJ, advanced.fridgeProtocol)
        assertFalse(advanced.fridgeThermostat)
        val mpv = requireNotNull(VehicleGarage.parse(Json.parseToJsonElement("""[{"appInnerCode":"EF1E-M-R"}]""")))
        val zeekrX = requireNotNull(VehicleGarage.parse(Json.parseToJsonElement("""[{"appInnerCode":"BX1E-A2-EU"}]""")))
        assertEquals(FridgeProtocol.ZAJ, advanced.fridgeProtocolFor(mpv))
        assertEquals(FridgeProtocol.ZAE, advanced.fridgeProtocolFor(zeekrX))

        val alarmsOnly = VehicleCapabilityParse.parse(Json.parseToJsonElement("""
            [{"functionCode":"ZK_fridge_fault_alarm"}]
        """.trimIndent()))
        assertNull(alarmsOnly.fridgeProtocol)
        assertNull(VehicleCapabilityParse.parse(null).fridgeProtocol)
    }

    @Test fun advancedPowerCommandsUseVtmSettingsAndTheLegacyCommandKeepsItsParameters() {
        val state = FridgeStatus.fromVtm(Json.parseToJsonElement("""
            {"activeStatus":"0","vtmTsActive":false,"vtmModel":{"setting":[{"temp":"5.0","duration":"90"}]}}
        """.trimIndent()).jsonObject)
        assertEquals(FridgeStatus(false, 5.0, 90, false, null), state)

        for (on in listOf(true, false)) {
            val (command, parameters) = FridgeProtocol.ZAJ.command(on, 5.0, false, state.durationMinutes)
            val request = command.toRequest(parameters)
            assertEquals("ZAJ", request.serviceId)
            assertEquals(if (on) "start" else "stop", request.command)
            assertEquals(listOf(
                ServiceParameter("temp", "5.0"),
                ServiceParameter("duration", "90"),
                ServiceParameter("zaj.ts", "false"),
            ), request.setting.serviceParameters)
        }

        val (legacy, parameters) = FridgeProtocol.ZAE.command(true, 4.0, true, null)
        assertEquals(listOf(
            ServiceParameter("operation", "1"),
            ServiceParameter("zae.model", "1"),
            ServiceParameter("zae.temp", "4.0"),
        ), legacy.toRequest(parameters).setting.serviceParameters)
        assertEquals("60", FridgeProtocol.ZAJ.command(true, 5.0, false, null).second[1].value)
    }

    @Test fun fridgeCurrentTemperatureIsIndependentOfTheTarget() {
        val state = FridgeStatus.fromVtm(Json.parseToJsonElement("""
            {"currentTemperature":"4","vtmModel":{"setting":[{"temp":"1.0"}]}}
        """.trimIndent()).jsonObject)
        assertEquals(4.0, state.currentTemperature)
        assertEquals(1.0, state.targetTemperature)
        assertNull(FridgeStatus.fromVtm(Json.parseToJsonElement("""
            {"currentTemperature":"NaN"}
        """.trimIndent()).jsonObject).currentTemperature)
    }
}
