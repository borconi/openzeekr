package com.openzeekr.app.net.model

import com.openzeekr.app.remote.CapabilityHolder
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class DepartureScheduleTest {
    private val mondayMorning = LocalDateTime.of(2026, 12, 7, 7, 0)
    private val time = LocalTime.of(7, 30)

    @Test
    fun aDisabledPlanAndAQueuedCreateBothOccupySlots() {
        val draft = newDepartureSchedule("Airport", time, emptySet(), false, true, mondayMorning)
        val disabled = draft.copy(btId = 1, sts = 0)
        val deleted = draft.copy(btId = 2, displaySts = 0)

        assertEquals(2, nextDepartureSlot(listOf(disabled, deleted), emptySet()))
        assertEquals(3, nextDepartureSlot(listOf(disabled, deleted), setOf(2)))
        assertNull(nextDepartureSlot(listOf(disabled), setOf(2, 3, 4, 5)))
    }

    @Test
    fun anExpiredOncePlanMovesToTheNextOccurrenceOnlyWhenEnabled() {
        val past = newDepartureSchedule("Airport", time, emptySet(), false, true, mondayMorning)
        val afterDeparture = mondayMorning.plusHours(1)

        assertEquals("2026:12:08:07:30:00", past.prepareDepartureForWrite(afterDeparture).temporaryTime)
        assertEquals(past.temporaryTime, past.prepareDepartureForWrite(mondayMorning).temporaryTime)
        assertEquals(past.temporaryTime, past.copy(sts = 0).prepareDepartureForWrite(afterDeparture).temporaryTime)
    }

    @Test
    fun onceUsesTheNextOccurrenceWithEveryWeekdayDisabled() {
        val today = newDepartureSchedule("Airport", time, emptySet(), false, true, mondayMorning)
        val tomorrow = newDepartureSchedule("Airport", time, emptySet(), false, true, mondayMorning.plusHours(1))

        assertEquals(1, today.bookingType)
        assertEquals("2026:12:07:07:30:00", today.temporaryTime)
        assertEquals("2026:12:08:07:30:00", tomorrow.temporaryTime)
        assertEquals((1..7).toList(), today.cycleTimes.map { it.day })
        assertTrue(today.cycleTimes.all { it.sts == 0 && it.time == "07:30:00" })
        assertFalse(today.isCycleDeparture)
    }

    @Test
    fun cycleUsesTheSelectedWeekdaysAndNextFutureDate() {
        val schedule = newDepartureSchedule("Work", time, setOf(1, 3), true, true, mondayMorning.plusHours(1))

        assertEquals(0, schedule.bookingType)
        assertEquals("2026:12:09:07:30:00", schedule.temporaryTime)
        assertEquals(listOf(1, 3), schedule.cycleTimes.filter { it.sts == 1 }.map { it.day })
        assertTrue(schedule.isCycleDeparture)
    }

    @Test
    fun writingAnOlderRecurringSchedulePreservesItsWeekdaysAndFixesTheBookingType() {
        val legacy = newDepartureSchedule("Work", time, setOf(1, 5), true, true, mondayMorning)
            .copy(bookingType = 1, btId = 4, sts = 0)
        val written = legacy.prepareDepartureForWrite(mondayMorning.plusHours(1))

        assertTrue(legacy.isCycleDeparture)
        assertEquals(0, written.bookingType)
        assertEquals("2026:12:11:07:30:00", written.temporaryTime)
        assertEquals(4, written.btId)
        assertEquals(0, written.sts)
        assertEquals(legacy.cycleTimes, written.cycleTimes)
    }

    @Test
    fun tripCapabilitiesUseTheSupportedScheduleTypeAndIndividualSeatPositions() {
        val capabilities = VehicleCapabilityParse.parse(Json.parseToJsonElement("""
            [
              {"functionCode":"C_ZAO_1"},
              {"functionCode":"remote_climate_control","paramCode":"control_device","paramValueCode":"air_conditioner"},
              {"paramCode":"Vehicle_Direction","paramValueCode":"Right_Rudder_Car"},
              {"paramCode":"new_seat_ventilation_position","paramValueCode":"main_driver_seat"},
              {"paramCode":"new_seat_ventilation_position","paramValueCode":"second_row_right"},
              {"paramCode":"new_seat_ventilation_position","paramValueCode":"third_row_left"}
            ]
        """.trimIndent())).departure
        assertTrue(capabilities.supported)
        assertTrue(capabilities.climate)
        assertTrue(capabilities.rightHandDrive)
        assertEquals(
            setOf(DepartureSeat.FRONT_LEFT, DepartureSeat.REAR_RIGHT, DepartureSeat.THIRD_LEFT),
            capabilities.ventilatedSeats,
        )
    }

    @Test
    fun genericVentilationAndLegacyTravelDoNotEnableUnconfirmedOptions() {
        val capabilities = VehicleCapabilityParse.parse(Json.parseToJsonElement("""
            [
              {"functionCode":"booking_travel_2"},
              {"functionCode":"remote_climate_control","paramCode":"control_device","paramValueCode":"seat_ventilation"}
            ]
        """.trimIndent())).departure
        assertFalse(capabilities.supported)
        assertFalse(capabilities.climate)
        assertTrue(capabilities.ventilatedSeats.isEmpty())
        assertFalse(VehicleCapabilities.UNKNOWN.departure.supported)
    }

    @Test
    fun aCapabilitySnapshotCannotEnableOptionsForAnotherCar() {
        val capabilities = VehicleCapabilities(setOf("C_ZAO_1"), departure = DepartureCapabilities(supported = true))
        val snapshot = CapabilityHolder.Snapshot("first", capabilities)
        assertTrue(snapshot.forVehicle("first").departure.supported)
        assertFalse(snapshot.forVehicle("second").departure.supported)
    }

    @Test
    fun creatingAScheduleSendsTheSelectedTemperatureAndOnlyConfirmedSeats() {
        val comfort = DepartureComfort(true, 22.5f, mapOf(
            DepartureSeat.FRONT_LEFT to 2, DepartureSeat.REAR_LEFT to 3,
        ), false)
        val equipment = DepartureCapabilities(
            supported = true, climate = true,
            ventilatedSeats = setOf(DepartureSeat.FRONT_LEFT, DepartureSeat.REAR_RIGHT),
            rightHandDrive = true,
        )
        val schedule = saveDepartureSchedule(null, "Work", time, emptySet(), comfort, equipment, mondayMorning)
        assertEquals(TravelClimateSetting(10, 1, "22.5"), schedule.csSetting)
        assertEquals(0, schedule.preHeatSts)
        assertEquals(listOf(
            TravelSeatSetting(duration = 10, level = 2, location = 2, sts = 1),
            TravelSeatSetting(duration = 10, level = 10, location = 5, sts = 0),
        ), schedule.ventiSettings)
    }

    @Test
    fun editingAnExistingPlanPreservesUnexposedOptionsAndIndependentWeekdayTimes() {
        val original = newDepartureSchedule("Work", time, setOf(1, 3), false, true, mondayMorning).copy(
            btId = 4, sts = 0,
            cycleTimes = listOf(CycleTime(1, 1, "07:30:00"), CycleTime(3, 1, "08:05:00")),
            heatSettings = listOf(TravelSeatSetting(duration = 12, level = 2, location = 1, sts = 1)),
        )
        val updated = saveDepartureSchedule(
            original, "New name", time, setOf(1, 3),
            DepartureComfort(false, 24f, emptyMap(), true),
            DepartureCapabilities(supported = true),
            mondayMorning.plusHours(1),
        )
        assertEquals("2026:12:09:08:05:00", updated.temporaryTime)
        assertEquals(original.cycleTimes, updated.cycleTimes)
        assertEquals(original.csSetting, updated.csSetting)
        assertEquals(original.heatSettings, updated.heatSettings)
        assertEquals(original.btId, updated.btId)
        assertEquals(original.sts, updated.sts)
        assertEquals(1, updated.preHeatSts)
    }

    @Test
    fun heatingSupportUsesExplicitPositionsAndTheLegacyScheduleCapabilities() {
        val explicit = VehicleCapabilityParse.parse(Json.parseToJsonElement(
            """
            [
              {"functionCode":"C_ZAO_1"},
              {"functionCode":"C_PAA_5_2"},
              {"paramCode":"new_seat_heating_position","paramValueCode":"second_row_left"},
              {"paramCode":"new_seat_heating_position","paramValueCode":"third_row_right"},
              {"paramCode":"new_seat_heating_position","paramValueCode":"copilot_seat","paramValueUse":"N"},
              {"functionCode":"remote_climate_control","paramCode":"control_device","paramValueCode":"steering_wheel_heating"}
            ]
            """,
        )).departure
        assertTrue(explicit.steeringHeat)
        assertEquals(setOf(DepartureSeat.REAR_LEFT, DepartureSeat.THIRD_RIGHT), explicit.heatedSeats)
        val legacy = VehicleCapabilityParse.parse(Json.parseToJsonElement(
            """[{"functionCode":"C_ZAO_1"},{"functionCode":"C_PAA_5_2"},{"functionCode":"C_PAA_6"}]""",
        )).departure
        assertTrue(legacy.steeringHeat)
        assertEquals(setOf(DepartureSeat.FRONT_RIGHT), legacy.heatedSeats)
    }

    @Test
    fun seasonalPresetsRespectEquipmentAndLeaveBatteryMaintenanceOff() {
        val equipment = DepartureCapabilities(
            supported = true,
            climate = true,
            ventilatedSeats = setOf(DepartureSeat.FRONT_RIGHT),
            heatedSeats = setOf(DepartureSeat.FRONT_LEFT, DepartureSeat.THIRD_RIGHT),
            steeringHeat = true,
            rightHandDrive = true,
        )
        val summer = DeparturePreset.SUMMER.comfortFor(equipment)
        val winter = DeparturePreset.WINTER.comfortFor(equipment)
        val custom = DeparturePreset.CUSTOM.comfortFor(equipment)
        assertTrue(summer.climateEnabled)
        assertEquals(22.5f, summer.temperature)
        assertEquals(mapOf(DepartureSeat.FRONT_RIGHT to 3), summer.ventilationLevels)
        assertFalse(summer.steeringHeat)
        assertEquals(22.5f, winter.temperature)
        assertEquals(mapOf(DepartureSeat.FRONT_LEFT to 3, DepartureSeat.THIRD_RIGHT to 3), winter.heatingLevels)
        assertTrue(winter.steeringHeat)
        assertFalse(winter.batteryMaintenance)
        assertFalse(custom.climateEnabled)
        assertTrue(custom.heatingLevels.values.all { it == 0 })
        assertFalse(DeparturePreset.SUMMER.availableOn(DepartureCapabilities()))
        assertFalse(DeparturePreset.WINTER.availableOn(DepartureCapabilities()))
        assertTrue(DeparturePreset.CUSTOM.availableOn(DepartureCapabilities()))
    }

    @Test
    fun winterPayloadRoundTripsItsPreferredSeatsAndSteeringWheel() {
        val equipment = DepartureCapabilities(
            supported = true, climate = true, rightHandDrive = true,
            heatedSeats = setOf(DepartureSeat.FRONT_LEFT, DepartureSeat.THIRD_RIGHT),
            steeringHeat = true,
        )
        val winter = DeparturePreset.WINTER.comfortFor(equipment)
        val saved = saveDepartureSchedule(null, "Winter trip", time, emptySet(), winter, equipment, mondayMorning)

        assertEquals(TravelClimateSetting(10, 1, "22.5"), saved.csSetting)
        assertEquals(listOf(TravelSeatSetting(10, 3, 2, 1), TravelSeatSetting(10, 3, 8, 1)), saved.heatSettings)
        assertEquals(TravelWheelSetting(10, 2, 1), saved.whlSetting)
        assertEquals(winter, saved.departureComfort(equipment))

        val off = saved.departureComfort(equipment).copy(
            heatingLevels = mapOf(DepartureSeat.FRONT_LEFT to 2, DepartureSeat.THIRD_RIGHT to 0),
            steeringHeat = false,
        )
        val edited = saveDepartureSchedule(saved, "Winter trip", time, emptySet(), off, equipment, mondayMorning)
        assertEquals(listOf(TravelSeatSetting(10, 2, 2, 1), TravelSeatSetting(10, 10, 8, 0)), edited.heatSettings)
        assertEquals(TravelWheelSetting(10, 2, 0), edited.whlSetting)
        assertEquals(off, edited.departureComfort(equipment))
    }

}
