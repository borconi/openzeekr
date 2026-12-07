package com.openzeekr.app.net.model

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
private val TRAVEL_TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
private val TRAVEL_DATE_TIME = DateTimeFormatter.ofPattern("uuuu:MM:dd:HH:mm:ss", Locale.ROOT)
private val HEAT_LOCATIONS = listOf(1, 2, 3, 5)
private val VENTILATION_LOCATIONS = listOf(1, 2)
const val DEFAULT_DEPARTURE_TEMPERATURE = 22.0f
const val MIN_DEPARTURE_TEMPERATURE = 16.0f
const val MAX_DEPARTURE_TEMPERATURE = 28.0f

enum class DepartureSeat(val leftHandDriveLocation: Int, val rightHandDriveLocation: Int) {
    FRONT_LEFT(1, 2), FRONT_RIGHT(2, 1), REAR_LEFT(3, 3), REAR_RIGHT(5, 5);

    fun location(rightHandDrive: Boolean) = if (rightHandDrive) rightHandDriveLocation else leftHandDriveLocation
}

data class DepartureCapabilities(
    val supported: Boolean = false,
    val climate: Boolean = false,
    val ventilatedSeats: Set<DepartureSeat> = emptySet(),
    val rightHandDrive: Boolean = false,
)

data class DepartureComfort(
    val climateEnabled: Boolean,
    val temperature: Float,
    val ventilationLevels: Map<DepartureSeat, Int>,
    val batteryMaintenance: Boolean,
)

// Older OpenZeekr builds used the Once code even when they sent active weekdays.
val BookingTravelSetting.isCycleDeparture: Boolean
    get() = bookingType == BOOKING_TYPE_CYCLE || cycleTimes.any { it.sts == 1 && it.day in WEEKDAYS }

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
        btId = 1,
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
    val ventilation = if (equipment.ventilatedSeats.isEmpty()) base.ventiSettings else {
        val locations = equipment.ventilatedSeats.map { it.location(equipment.rightHandDrive) }.toSet()
        val preserved = existing?.ventiSettings.orEmpty().filterNot { it.location in locations }
        preserved + equipment.ventilatedSeats.map { seat ->
            val location = seat.location(equipment.rightHandDrive)
            val level = comfort.ventilationLevels[seat] ?: 0
            require(level in 0..3)
            TravelSeatSetting(
                duration = existing?.ventiSettings?.firstOrNull { it.location == location }?.duration ?: 10,
                level = if (level == 0) 10 else level,
                location = location,
                sts = if (level == 0) 0 else 1,
            )
        }
    }
    return base.copy(csSetting = climate, ventiSettings = ventilation).prepareDepartureForWrite(now)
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
    }.minOrNull()?.format(TRAVEL_DATE_TIME)
        ?: temporaryTime.ifBlank { TRAVEL_TEMP_PLACEHOLDER }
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
