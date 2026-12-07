package com.openzeekr.app.remote

import com.openzeekr.app.net.model.FridgeProtocol
import com.openzeekr.app.net.model.ServiceParameter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

const val DEFAULT_FRIDGE_DURATION_MINUTES = 60

data class FridgeStatus(
    val on: Boolean?,
    val targetTemperature: Double?,
    val durationMinutes: Int?,
    val thermostat: Boolean?,
    val currentTemperature: Double?,
) {
    companion object {
        internal fun fromVtm(data: JsonObject): FridgeStatus {
            val settings = (data["vtmModel"] as? JsonObject)?.get("setting") as? JsonArray
            val setting = settings?.firstOrNull() as? JsonObject
            fun JsonObject.read(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
            return FridgeStatus(
                on = when (data.read("activeStatus")) {
                    "1" -> true
                    "0" -> false
                    else -> null
                },
                targetTemperature = setting?.read("temp")?.toDoubleOrNull()?.takeIf { it.isFinite() },
                durationMinutes = setting?.read("duration")?.toIntOrNull()?.takeIf { it > 0 },
                thermostat = data.read("vtmTsActive")?.toBooleanStrictOrNull(),
                currentTemperature = data.read("currentTemperature")?.toDoubleOrNull()?.takeIf { it.isFinite() },
            )
        }
    }
}

internal fun FridgeProtocol.command(
    on: Boolean,
    temperature: Double,
    thermostat: Boolean,
    durationMinutes: Int?,
): Pair<Command, List<ServiceParameter>> {
    val temp = String.format(Locale.US, "%.1f", temperature)
    return when (this) {
        FridgeProtocol.ZAE -> if (on) {
            Command.FRIDGE_ON to listOf(
                ServiceParameter("zae.model", if (thermostat) "1" else "0"),
                ServiceParameter("zae.temp", temp),
            )
        } else {
            Command.FRIDGE_OFF to emptyList()
        }
        FridgeProtocol.ZAJ -> {
            val command = if (on) Command.FRIDGE_ADVANCED_ON else Command.FRIDGE_ADVANCED_OFF
            // Stock uses one hour when the fridge has no saved duration.
            val duration = durationMinutes?.takeIf { it > 0 } ?: DEFAULT_FRIDGE_DURATION_MINUTES
            command to listOf(
                ServiceParameter("temp", temp),
                ServiceParameter("duration", duration.toString()),
                ServiceParameter("zaj.ts", thermostat.toString()),
            )
        }
    }
}
