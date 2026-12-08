package com.openzeekr.app.net.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class ClimateSeat {
    DRIVER, PASSENGER, REAR_LEFT, REAR_RIGHT,
}

data class ClimateCapabilities(
    private val heatPositions: Set<String>? = null,
    private val ventPositions: Set<String>? = null,
    val steeringHeat: Boolean = false,
) {
    fun canHeat(seat: ClimateSeat, rightHandDrive: Boolean, level: Int?): Boolean =
        supports(heatPositions, seat, rightHandDrive, level)

    fun canVent(seat: ClimateSeat, rightHandDrive: Boolean, level: Int?): Boolean =
        supports(ventPositions, seat, rightHandDrive, level)

    private fun supports(
        positions: Set<String>?,
        seat: ClimateSeat,
        rightHandDrive: Boolean,
        level: Int?,
    ): Boolean {
        // A reported active level can establish support when older firmware omits seat positions.
        if (positions == null) return level != null && level > 0
        val (current, legacy) = when (seat) {
            ClimateSeat.DRIVER -> "main_driver_seat" to if (rightHandDrive) "right_front" else "left_front"
            ClimateSeat.PASSENGER -> "copilot_seat" to if (rightHandDrive) "left_front" else "right_front"
            ClimateSeat.REAR_LEFT -> "second_row_left" to "left_back"
            ClimateSeat.REAR_RIGHT -> "second_row_right" to "right_back"
        }
        return current in positions || legacy in positions
    }

    internal companion object {
        fun parse(beans: List<JsonObject>): ClimateCapabilities {
            fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.trim()
            fun JsonObject.enabled() = !field("paramValueUse").equals("N", ignoreCase = true)
            fun positions(vararg keys: String): Set<String>? {
                val rows = beans.filter { it.field("paramCode") in keys }
                if (rows.isEmpty()) return null
                return rows.asSequence().filter { it.enabled() }.mapNotNull { it.field("paramValueCode") }.toSet()
            }
            val wheelHeat = beans.any {
                it.enabled() && (it.field("functionCode") == "steering_wheel_heating" ||
                    it.field("paramValueCode") == "steering_wheel_heating")
            }
            return ClimateCapabilities(
                heatPositions = positions("new_seat_heating_position", "seat_heating_position"),
                ventPositions = positions("new_seat_ventilation_position", "seat_ventilation_position"),
                steeringHeat = wheelHeat,
            )
        }
    }
}

fun climateSeatLevel(value: String?): Int? {
    val level = value?.trim()?.toIntOrNull() ?: return null
    return when (level) {
        in 0..3 -> level
        7 -> 0
        else -> null
    }
}
