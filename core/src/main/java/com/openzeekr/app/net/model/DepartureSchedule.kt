package com.openzeekr.app.net.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private const val BOOKING_TYPE_CYCLE = 0
private const val BOOKING_TYPE_ONCE = 1
private const val TRAVEL_TEMP_PLACEHOLDER = "2099:12:12:08:00:00"
private val WEEKDAYS = 1..7
private val DEPARTURE_SLOTS = 1..5
private val TRAVEL_TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
private val TRAVEL_DATE_TIME = DateTimeFormatter.ofPattern("uuuu:MM:dd:HH:mm:ss", Locale.ROOT)
private val HEAT_LOCATIONS = listOf(1, 2, 3, 5)
private val VENTILATION_LOCATIONS = listOf(1, 2)
const val DEFAULT_DEPARTURE_TEMPERATURE = 22.0f
const val MIN_DEPARTURE_TEMPERATURE = 16.0f
const val MAX_DEPARTURE_TEMPERATURE = 28.0f

enum class DepartureSeat(val leftHandDriveLocation: Int, val rightHandDriveLocation: Int) {
    FRONT_LEFT(1, 2),
    FRONT_RIGHT(2, 1),
    REAR_LEFT(3, 3),
    REAR_RIGHT(5, 5),
    THIRD_LEFT(6, 6),
    THIRD_RIGHT(8, 8);

    fun location(rightHandDrive: Boolean) = if (rightHandDrive) rightHandDriveLocation else leftHandDriveLocation
}

data class DepartureCapabilities(
    val supported: Boolean = false,
    val climate: Boolean = false,
    val ventilatedSeats: Set<DepartureSeat> = emptySet(),
    val rightHandDrive: Boolean = false,
    val heatedSeats: Set<DepartureSeat> = emptySet(),
    val steeringHeat: Boolean = false,
)

data class DepartureComfort(
    val climateEnabled: Boolean,
    val temperature: Float,
    val ventilationLevels: Map<DepartureSeat, Int>,
    val batteryMaintenance: Boolean,
    val heatingLevels: Map<DepartureSeat, Int> = emptyMap(),
    val steeringHeat: Boolean = false,
)

enum class DeparturePreset {
    SUMMER, WINTER, CUSTOM;

    fun availableOn(equipment: DepartureCapabilities): Boolean = when (this) {
        SUMMER -> equipment.climate || equipment.ventilatedSeats.isNotEmpty()
        WINTER -> equipment.climate || equipment.heatedSeats.isNotEmpty() || equipment.steeringHeat
        CUSTOM -> true
    }

    fun comfortFor(equipment: DepartureCapabilities): DepartureComfort = DepartureComfort(
        climateEnabled = this != CUSTOM && equipment.climate,
        temperature = if (this == CUSTOM) DEFAULT_DEPARTURE_TEMPERATURE else 22.5f,
        ventilationLevels = equipment.ventilatedSeats.associateWith { if (this == SUMMER) 3 else 0 },
        batteryMaintenance = false,
        heatingLevels = equipment.heatedSeats.associateWith { if (this == WINTER) 3 else 0 },
        steeringHeat = this == WINTER && equipment.steeringHeat,
    )
}

/** Read supported controls into the editor without assigning fallback levels to unknown seats. */
fun BookingTravelSetting.departureComfort(equipment: DepartureCapabilities): DepartureComfort {
    fun levels(seats: Set<DepartureSeat>, saved: List<TravelSeatSetting>) = seats.associateWith { seat ->
        saved.firstOrNull { it.location == seat.location(equipment.rightHandDrive) && it.sts == 1 }
            ?.level?.takeIf { it in 1..3 } ?: 0
    }
    return DepartureComfort(
        climateEnabled = equipment.climate && csSetting?.sts == 1,
        temperature = csSetting?.temp?.toFloatOrNull()
            ?.takeIf { it in MIN_DEPARTURE_TEMPERATURE..MAX_DEPARTURE_TEMPERATURE } ?: DEFAULT_DEPARTURE_TEMPERATURE,
        ventilationLevels = levels(equipment.ventilatedSeats, ventiSettings),
        batteryMaintenance = preHeatSts == 1,
        heatingLevels = levels(equipment.heatedSeats, heatSettings),
        steeringHeat = equipment.steeringHeat && whlSetting?.sts == 1,
    )
}

internal fun parseDepartureCapabilities(beans: List<JsonObject>): DepartureCapabilities {
    fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.trim()
    val enabled = beans.filterNot { it.field("paramValueUse").equals("N", ignoreCase = true) }
    val functions = enabled.mapNotNull { it.field("functionCode") }.toSet()
    fun seats(current: String, legacy: String, functionPrefix: String): Set<DepartureSeat> {
        val positionRows = beans.filter { it.field("paramCode") == current }
            .ifEmpty { beans.filter { it.field("paramCode") == legacy } }
        if (positionRows.isEmpty()) {
            return DepartureSeat.entries.take(4).filterIndexed { index, _ ->
                "${functionPrefix}_${index + 1}" in functions
            }.toSet()
        }
        return positionRows.asSequence().filter { it in enabled }.mapNotNull { row ->
            when (row.field("paramValueCode")) {
                "main_driver_seat", "left_front" -> DepartureSeat.FRONT_LEFT
                "copilot_seat", "right_front" -> DepartureSeat.FRONT_RIGHT
                "second_row_left", "left_back" -> DepartureSeat.REAR_LEFT
                "second_row_right", "right_back" -> DepartureSeat.REAR_RIGHT
                "third_row_left" -> DepartureSeat.THIRD_LEFT
                "third_row_right" -> DepartureSeat.THIRD_RIGHT
                else -> null
            }
        }.toSet()
    }
    fun climateDevice(name: String): Boolean = name in functions || enabled.any { row ->
        row.field("functionCode") in setOf("remote_climate_control", "remote_climate_control_25") &&
            (row.field("paramCode") == name ||
                (row.field("paramCode") == "control_device" && row.field("paramValueCode") == name))
    }

    return DepartureCapabilities(
        supported = "C_ZAO_1" in functions,
        climate = climateDevice("air_conditioner"),
        ventilatedSeats = seats("new_seat_ventilation_position", "seat_ventilation_position", "C_PAA_2"),
        rightHandDrive = enabled.any {
            it.field("paramCode") == "Vehicle_Direction" && it.field("paramValueCode") == "Right_Rudder_Car"
        },
        heatedSeats = seats("new_seat_heating_position", "seat_heating_position", "C_PAA_5"),
        steeringHeat = climateDevice("steering_wheel_heating") || "C_PAA_6" in functions,
    )
}

// Older OpenZeekr builds used the Once code even when they sent active weekdays.
val BookingTravelSetting.isCycleDeparture: Boolean
    get() = bookingType == BOOKING_TYPE_CYCLE || cycleTimes.any { it.sts == 1 && it.day in WEEKDAYS }

/** Disabled trips still occupy a slot. Only deleted slots can be reused. */
internal fun nextDepartureSlot(plans: List<BookingTravelSetting>, pendingSlots: Set<Int>): Int? {
    val occupied = plans.filter { it.displaySts == 1 }.mapTo(mutableSetOf()) { it.btId }
    return DEPARTURE_SLOTS.firstOrNull { it !in occupied && it !in pendingSlots }
}

/** Empty [repeatDays] means Once. The official app sends all seven entries in both modes. */
fun newDepartureSchedule(
    name: String,
    time: LocalTime,
    repeatDays: Set<Int>,
    preheat: Boolean,
    cabin: Boolean,
    now: LocalDateTime = LocalDateTime.now(),
): BookingTravelSetting {
    require(repeatDays.all { it in WEEKDAYS })
    return BookingTravelSetting(
        btId = 0, // The repository assigns a free slot before sending.
        name = name.trim(),
        sts = 1,
        displaySts = 1,
        bookingType = if (repeatDays.isEmpty()) BOOKING_TYPE_ONCE else BOOKING_TYPE_CYCLE,
        temporaryTime = nextDepartureAnchor(repeatDays, time, now),
        cycleTimes = WEEKDAYS.map { CycleTime(day = it, sts = if (it in repeatDays) 1 else 0, time = time.format(TRAVEL_TIME)) },
        preHeatSts = if (preheat) 1 else 0,
        csSetting = TravelClimateSetting(duration = 10, sts = if (cabin) 1 else 0, temp = "22.0"),
        ventiSettings = disabledSeats(VENTILATION_LOCATIONS),
        heatSettings = disabledSeats(HEAT_LOCATIONS),
        whlSetting = TravelWheelSetting(duration = 10, level = 2, sts = 0),
    )
}

/** Change the exposed settings while retaining fields and unedited timing from existing plans. */
fun saveDepartureSchedule(
    existing: BookingTravelSetting?,
    name: String,
    time: LocalTime,
    repeatDays: Set<Int>,
    comfort: DepartureComfort,
    equipment: DepartureCapabilities,
    now: LocalDateTime = LocalDateTime.now(),
): BookingTravelSetting {
    require(equipment.supported)
    val plan = newDepartureSchedule(name, time, repeatDays, comfort.batteryMaintenance, false, now)
    val timingUnchanged = existing?.departureTime == time && existing.departureDays == repeatDays
    val base = existing?.copy(
        name = plan.name,
        bookingType = plan.bookingType,
        temporaryTime = if (timingUnchanged) existing.temporaryTime else plan.temporaryTime,
        cycleTimes = if (timingUnchanged) existing.cycleTimes else plan.cycleTimes,
        preHeatSts = plan.preHeatSts,
    ) ?: plan
    val climate = if (equipment.climate) {
        require(comfort.temperature in MIN_DEPARTURE_TEMPERATURE..MAX_DEPARTURE_TEMPERATURE)
        TravelClimateSetting(
            duration = base.csSetting?.duration ?: 10,
            sts = if (comfort.climateEnabled) 1 else 0,
            temp = String.format(Locale.ROOT, "%.1f", comfort.temperature),
        )
    } else base.csSetting
    val ventilation = updateDepartureSeats(
        existing?.ventiSettings.orEmpty(), equipment.ventilatedSeats, equipment.rightHandDrive, comfort.ventilationLevels,
    )
    val heating = updateDepartureSeats(
        existing?.heatSettings.orEmpty(), equipment.heatedSeats, equipment.rightHandDrive, comfort.heatingLevels,
    )
    val wheel = if (equipment.steeringHeat) {
        TravelWheelSetting(
            duration = base.whlSetting?.duration ?: 10,
            level = base.whlSetting?.level ?: 2,
            sts = if (comfort.steeringHeat) 1 else 0,
        )
    } else base.whlSetting
    return base.copy(csSetting = climate, ventiSettings = ventilation, heatSettings = heating, whlSetting = wheel)
        .prepareDepartureForWrite(now)
}

private fun updateDepartureSeats(
    existing: List<TravelSeatSetting>,
    seats: Set<DepartureSeat>,
    rightHandDrive: Boolean,
    levels: Map<DepartureSeat, Int>,
): List<TravelSeatSetting> {
    if (seats.isEmpty()) return existing
    val locations = seats.map { it.location(rightHandDrive) }.toSet()
    val preserved = existing.filterNot { it.location in locations }
    return preserved + seats.sorted().map { seat ->
        val location = seat.location(rightHandDrive)
        val level = levels[seat] ?: 0
        require(level in 0..3)
        TravelSeatSetting(
            duration = existing.firstOrNull { it.location == location }?.duration ?: 10,
            level = if (level == 0) 10 else level,
            location = location,
            sts = if (level == 0) 0 else 1,
        )
    }
}

val BookingTravelSetting.departureDays: Set<Int>
    get() = cycleTimes.filter { it.sts == 1 && it.day in WEEKDAYS }.mapTo(mutableSetOf()) { it.day }

val BookingTravelSetting.departureTime: LocalTime?
    get() = cycleTimes.firstOrNull { it.sts == 1 && it.day in WEEKDAYS }?.time
        ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        ?: runCatching { LocalDateTime.parse(temporaryTime, TRAVEL_DATE_TIME).toLocalTime() }.getOrNull()

/** Keeps existing comfort settings and fills the blocks required by the write API. */
fun BookingTravelSetting.prepareDepartureForWrite(now: LocalDateTime = LocalDateTime.now()): BookingTravelSetting {
    val enabledDays = cycleTimes.filter { it.sts == 1 && it.day in WEEKDAYS }
    val anchor = enabledDays.mapNotNull { day ->
        val time = runCatching { LocalTime.parse(day.time) }.getOrNull() ?: return@mapNotNull null
        nextWeeklyDeparture(day.day, time, now)
    }.minOrNull()?.format(TRAVEL_DATE_TIME) ?: if (sts == 1 && !isCycleDeparture) {
        val once = runCatching { LocalDateTime.parse(temporaryTime, TRAVEL_DATE_TIME) }.getOrNull()
        if (once != null && !once.isAfter(now)) {
            nextDepartureAnchor(emptySet(), once.toLocalTime(), now)
        } else {
            temporaryTime.ifBlank { TRAVEL_TEMP_PLACEHOLDER }
        }
    } else {
        temporaryTime.ifBlank { TRAVEL_TEMP_PLACEHOLDER }
    }
    return copy(
        bookingType = if (enabledDays.isNotEmpty()) BOOKING_TYPE_CYCLE else bookingType,
        temporaryTime = anchor,
        csSetting = csSetting ?: TravelClimateSetting(duration = 10, sts = 0, temp = "22.0"),
        ventiSettings = ventiSettings.ifEmpty { disabledSeats(VENTILATION_LOCATIONS) },
        heatSettings = heatSettings.ifEmpty { disabledSeats(HEAT_LOCATIONS) },
        whlSetting = whlSetting ?: TravelWheelSetting(duration = 10, level = 2, sts = 0),
    )
}

private fun disabledSeats(locations: List<Int>): List<TravelSeatSetting> =
    locations.map { TravelSeatSetting(duration = 10, level = 1, location = it, sts = 0) }

/** A real upcoming date also avoids the vehicle rejecting a recurring plan as past or too close. */
private fun nextDepartureAnchor(days: Set<Int>, time: LocalTime, now: LocalDateTime): String {
    val date = now.toLocalDate()
    val departure = if (days.isEmpty()) {
        val today = date.atTime(time)
        if (today.isAfter(now)) today else today.plusDays(1)
    } else {
        days.minOf { day -> nextWeeklyDeparture(day, time, now) }
    }
    return departure.format(TRAVEL_DATE_TIME)
}

private fun nextWeeklyDeparture(day: Int, time: LocalTime, now: LocalDateTime): LocalDateTime {
    val candidate = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.of(day))).atTime(time)
    return if (candidate.isAfter(now)) candidate else candidate.plusWeeks(1)
}
