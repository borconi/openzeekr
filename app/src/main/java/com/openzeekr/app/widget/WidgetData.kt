package com.openzeekr.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.core.content.edit
import com.openzeekr.app.Deps
import com.openzeekr.app.config.SecretsConfig
import com.openzeekr.app.net.model.VehicleStatusBean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.MessageDigest

internal enum class Tile { LOCK, TRUNK, PORT, FLASH, SENTRY }

internal fun visibleTiles(selected: Set<String>?, wide: Boolean, full: Boolean): List<Tile> {
    val enabled = Tile.entries.filter { selected == null || it.name in selected }.ifEmpty { Tile.entries }
    return when {
        full -> enabled
        !wide -> enabled.take(2)
        enabled.size <= 4 -> enabled
        else -> enabled - Tile.FLASH
    }
}

internal fun SecretsConfig.widgetOwner(): String {
    if (accessToken.isBlank() || vin.isBlank()) return ""
    val digest = MessageDigest.getInstance("SHA-256").digest("$userId:$vin".toByteArray())
    return android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP)
}

internal data class Readings(
    val owner: String = "",
    val battery: Int? = null,
    val rangeKm: Double? = null,
    val charging: Boolean = false,
    val locked: Boolean? = null,
    val sentry: Boolean = false,
    val updated: Long = 0,
) {
    fun withStatus(status: VehicleStatusBean, now: Long): Readings {
        val ev = status.additionalVehicleStatus?.electricVehicleStatus
        val soc = ev?.stateOfCharge?.takeIf { it.isNotBlank() } ?: ev?.chargeLevel
        val range = ev?.distanceToEmptyOnBatteryOnly?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
            ?: status.basicVehicleStatus?.distanceToEmpty?.toDoubleOrNull()
        return copy(
            battery = soc?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.toInt(),
            rangeKm = range?.takeIf { it.isFinite() && it >= 0 },
            charging = ev?.chargingActive == true,
            locked = when (status.additionalVehicleStatus?.drivingSafetyStatus?.centralLockingStatus) {
                "1" -> true
                "0" -> false
                else -> null
            },
            // The header shows minute precision. Avoid redrawing for every speed/position change.
            updated = (status.updateTime?.takeIf { it > 0 } ?: now) / 60000 * 60000,
        )
    }
}

/** One small snapshot shared by all placements. No credentials, vehicle identifiers or location. */
internal object WidgetData {
    private val current = MutableStateFlow(Readings())
    val readings = current.asStateFlow()

    fun onLockCommand(owner: String, locked: Boolean) {
        current.update { if (it.owner == owner) it.copy(locked = locked) else it }
    }

    fun start(context: Context, deps: Deps) {
        val manager = AppWidgetManager.getInstance(context)
        val receiver = ComponentName(context, QuickActionWidgetReceiver::class.java)
        val cache = context.getSharedPreferences("widget_readings", Context.MODE_PRIVATE)
        val owner = deps.config.current().widgetOwner()
        if (owner.isNotEmpty() && cache.getString("owner", null) == owner) {
            current.value = Readings(
                owner, cache.getString("battery", null)?.toIntOrNull(),
                cache.getString("range", null)?.toDoubleOrNull(), cache.getBoolean("charging", false),
                cache.getString("locked", null)?.toBooleanStrictOrNull(), cache.getBoolean("sentry", false),
                cache.getLong("updated", 0),
            )
        } else {
            cache.edit { clear() }
            current.value = Readings(owner)
        }

        deps.appScope.launch {
            deps.config.config.map { Triple(it.widgetOwner(), it.carNickname, it.distanceUnit) }
                .distinctUntilChanged().drop(1).collect { (key, _, _) ->
                    if (key != current.value.owner) current.value = Readings(key)
                    QuickActionWidget.refreshAll(context)
                }
        }
        deps.appScope.launch {
            deps.proximity.approachUnlocked.collect { event ->
                val cfg = deps.config.current()
                if (cfg.vin == event.vin && cfg.userId == event.userId && cfg.accessToken.isNotBlank()) {
                    onLockCommand(cfg.widgetOwner(), locked = false)
                }
            }
        }
        deps.appScope.launch {
            deps.control.vehicleUpdates.collect { event ->
                val cfg = deps.config.current()
                val key = cfg.widgetOwner()
                if (event.vin != cfg.vin || event.userId != cfg.userId || key.isEmpty()) return@collect
                val previous = current.value.takeIf { it.owner == key } ?: Readings(key)
                current.value = when {
                    event.status != null -> previous.withStatus(requireNotNull(event.status), System.currentTimeMillis())
                    event.sentry != null -> previous.copy(sentry = event.sentry == true)
                    else -> previous
                }
            }
        }
        deps.appScope.launch {
            readings.collect { data ->
                if (manager.getAppWidgetIds(receiver).isEmpty()) {
                    if (cache.contains("owner")) cache.edit { clear() }
                    return@collect
                }
                cache.edit {
                    clear()
                    if (data.owner.isNotEmpty()) {
                        putString("owner", data.owner)
                        putString("battery", data.battery?.toString())
                        putString("range", data.rangeKm?.toString())
                        putBoolean("charging", data.charging)
                        putString("locked", data.locked?.toString())
                        putBoolean("sentry", data.sentry)
                        putLong("updated", data.updated)
                    }
                }
                QuickActionWidget.refreshAll(context)
            }
        }
    }
}
