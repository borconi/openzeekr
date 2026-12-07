package com.openzeekr.app.remote

import com.openzeekr.app.net.model.FridgeProtocol
import com.openzeekr.app.net.model.ServiceParameter
import com.openzeekr.app.net.model.VehicleInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

const val DEFAULT_FRIDGE_DURATION_MINUTES = 60

/** Limits used by the Zeekr Global 1.6.8 refrigeration screen, in degrees Celsius. */
class FridgeTemperatureLimits private constructor(val cooling: ClosedFloatingPointRange<Double>) {
    val heating = 35.0..50.0

    fun rangeFor(temperature: Double): ClosedFloatingPointRange<Double> =
        if (temperature >= heating.start) heating else cooling

    fun allows(temperature: Double): Boolean = temperature in rangeFor(temperature)

    /** Keep older saved setpoints usable when they were entered with the continuous picker. */
    fun normalize(temperature: Double): Double {
        val target = temperature.takeIf { it.isFinite() } ?: 5.0
        return target.coerceIn(rangeFor(target))
    }

    companion object {
        private val default = FridgeTemperatureLimits(-6.0..15.0)
        private val zeekrX = FridgeTemperatureLimits(-6.0..20.0)
        private val original7x = FridgeTemperatureLimits(-15.0..20.0)

        private val original7xCodes = setOf("CX1E", "CX1E-M", "CX1E-M-R", "CX1E-EU")
        private val original7xYearCodes = setOf(
            "1077", "1079", "1080", "1198", "1199", "1200", "1207", "1212", "1213", "1214",
            "1216", "1217", "1219", "1221", "1223", "1225", "1228", "1229", "1230", "1232",
            "1235", "1236", "1241", "1247",
        )
        private val revised7xYearCodes = setOf(
            "1909", "1910", "1911", "1940", "1947", "1956", "2001", "2010", "2024", "2043", "2044", "2045",
        )
        private val revisedXYearCodes = setOf("1629", "1630", "1631")

        fun forVehicle(vehicle: VehicleInfo?): FridgeTemperatureLimits {
            val platform = (vehicle?.appInnerCode ?: vehicle?.appModelCode ?: vehicle?.model).normalizedCode()
            val year = vehicle?.appYearCode.normalizedCode()
            return when {
                platform.isFamily("CX1E-A1") || year.isFamily("CX1E-A1") || year in revised7xYearCodes -> zeekrX
                platform in original7xCodes || year in original7xCodes || year in original7xYearCodes -> original7x
                platform.isFamily("BX1E") || year.isFamily("BX1E") || year in revisedXYearCodes ||
                    platform == "X" || platform == "ZEEKR X" -> zeekrX
                else -> default
            }
        }

        private fun String?.normalizedCode() = this?.trim()?.uppercase(Locale.ROOT)?.removeSuffix("-TEST")

        private fun String?.isFamily(code: String) = this == code || this?.startsWith("$code-") == true
    }
}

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
