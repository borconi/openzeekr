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

/** Keeps existing comfort settings and fills the blocks required by the write API. */
fun BookingTravelSetting.prepareDepartureForWrite(now: LocalDateTime = LocalDateTime.now()): BookingTravelSetting {
    val enabledDays = cycleTimes.filter { it.sts == 1 && it.day in WEEKDAYS }
    val repeatTime = enabledDays.firstOrNull()?.time?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
    val anchor = repeatTime?.let { nextDepartureAnchor(enabledDays.map { day -> day.day }.toSet(), it, now) }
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
        days.minOf { day ->
            val candidate = date.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(day))).atTime(time)
            if (candidate.isAfter(now)) candidate else candidate.plusWeeks(1)
        }
    }
    return departure.format(TRAVEL_DATE_TIME)
}
