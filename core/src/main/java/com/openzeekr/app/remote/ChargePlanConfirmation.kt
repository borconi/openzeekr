package com.openzeekr.app.remote

import com.openzeekr.app.net.model.ChargingPlanV1
import com.openzeekr.app.net.model.ChargingPlanV1Request
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.ZonedDateTime

/** A write accepted by the service, with its read-back when the vehicle has confirmed it. */
data class ChargePlanConfirmation(
    val request: ChargingPlanV1Request,
    val confirmedPlan: ChargingPlanV1?,
)

internal fun chargePlanRequest(
    enabled: Boolean,
    startTime: String,
    endTime: String,
    keepCharging: Boolean,
    previous: ChargingPlanV1?,
    now: ZonedDateTime = ZonedDateTime.now(),
): ChargingPlanV1Request {
    val start = requireNotNull(chargePlanTime(startTime)) { "Invalid charging schedule start time" }
    val end = if (enabled) requireNotNull(chargePlanTime(endTime)) { "Invalid charging schedule end time" } else null
    // Keep the existing trigger for an unchanged start or a disable. Editing the start also moves its trigger.
    val previousTrigger = previous?.scheduledTime?.takeIf { it.toLongOrNull()?.let { ms -> ms > 0 } == true }
    val trigger = previousTrigger?.takeIf { !enabled || chargePlanTime(previous?.startTime) == start }
        ?: nextChargeStart(start, now).toInstant().toEpochMilli().toString()
    return ChargingPlanV1Request(
        bcCycleActive = false,
        bcTempActive = false,
        command = if (enabled) "start" else "stop",
        startTime = start.toString().takeIf { enabled },
        endTime = end?.toString(),
        scheduledTime = trigger,
        target = if (keepCharging) "1" else "2",
        timerId = previous?.timerId?.trim()?.takeIf { it.isNotEmpty() } ?: "2",
    )
}

private fun nextChargeStart(start: LocalTime, now: ZonedDateTime): ZonedDateTime {
    val today = now.toLocalDate().atTime(start).atZone(now.zone)
    return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(start).atZone(now.zone)
}

private fun chargePlanTime(value: String?): LocalTime? {
    val parts = value?.trim()?.split(':') ?: return null
    if (parts.size !in 2..3 || (parts.size == 3 && parts[2].toIntOrNull() != 0)) return null
    val hour = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
    val minute = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    return LocalTime.of(hour, minute)
}

internal fun ChargingPlanV1.confirms(request: ChargingPlanV1Request): Boolean {
    if (!command?.trim().equals(request.command, ignoreCase = true)) return false
    val reportedTimer = timerId?.trim()?.takeIf { it.isNotEmpty() }
    if (reportedTimer != null && reportedTimer != request.timerId) return false
    // Disabled plans can omit the times and keep-charging setting.
    if (request.command == "stop") return true
    val start = chargePlanTime(startTime) ?: return false
    val end = chargePlanTime(endTime) ?: return false
    return start == chargePlanTime(request.startTime) &&
        end == chargePlanTime(request.endTime) &&
        target?.trim() == request.target
}

internal suspend fun awaitChargePlan(
    request: ChargingPlanV1Request,
    attempts: Int = 8,
    delayMs: Long = 2_000,
    read: suspend () -> ChargingPlanV1?,
): ChargingPlanV1? {
    repeat(attempts) { attempt ->
        val plan = try {
            read()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A transient read failure can occur while the write is being relayed.
            null
        }
        if (plan?.confirms(request) == true) return plan
        if (attempt < attempts - 1) delay(delayMs)
    }
    return null
}
