package com.openzeekr.app.remote

import com.openzeekr.app.config.ConfigStore
import com.openzeekr.app.net.VehicleRequest
import com.openzeekr.app.net.model.ServiceParameter
import com.openzeekr.app.net.model.VehicleStatusBean
import com.openzeekr.app.util.Logx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class VehicleSnapshot(
    val vin: String,
    val status: VehicleStatusBean? = null,
    val checkedAt: Long? = null,
    val error: String? = null,
) {
    val locked: Boolean? get() = when (status?.additionalVehicleStatus?.drivingSafetyStatus?.centralLockingStatus) {
        "1" -> true
        "0" -> false
        else -> null
    }
}

data class ChargeLimitReading(val vin: String, val tenths: Int? = null, val pendingPercent: Int? = null)

internal fun parseChargeLimitTenths(data: JsonObject?): Int? =
    (data?.get("soc") as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()?.takeIf { it in 1..1000 }

/** Foreground vehicle status and charge-limit read-back, scoped to the selected VIN. */
class VehicleStatusHolder(
    private val control: RemoteControlRepository,
    private val scope: CoroutineScope,
    private val store: ConfigStore,
) {
    private val selectedVin = store.config.map { it.vin }.distinctUntilChanged()
    private val _snapshot = MutableStateFlow<VehicleSnapshot?>(null)
    val snapshot = _snapshot.asStateFlow()
    val state: StateFlow<VehicleStatusBean?> = combine(selectedVin, snapshot) { vin, value ->
        value?.takeIf { it.vin == vin }?.status
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val _chargeLimit = MutableStateFlow<ChargeLimitReading?>(null)
    val chargeLimit = _chargeLimit.asStateFlow()
    private val statusMutex = Mutex()
    private val chargeMutex = Mutex()
    private val commandMutex = Mutex()
    private var job: Job? = null
    private var burstJob: Job? = null
    private var prevLock: String? = null
    private var prevTrunk: String? = null

    /** Poll faster while driving. A vehicle switch starts a fresh loop immediately. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            selectedVin.collectLatest { vin ->
                if (vin.isBlank()) return@collectLatest
                coroutineScope {
                    launch {
                        while (isActive) {
                            refresh(vin)
                            delay(nextPollMs(vin))
                        }
                    }
                    launch { pollChargeLimit(vin) }
                }
            }
        }
    }

    private suspend fun pollChargeLimit(vin: String) {
        // An external limit change can take a few seconds to reach the readback service.
        refreshChargeLimit(vin)
        for (gap in LIMIT_STARTUP_DELAYS) {
            delay(gap)
            refreshChargeLimit(vin)
        }
        while (isSelected(vin)) {
            delay(POLL_MS)
            refreshChargeLimit(vin)
        }
    }

    private fun nextPollMs(vin: String): Long {
        val basic = _snapshot.value?.takeIf { it.vin == vin }?.status?.basicVehicleStatus ?: return POLL_MS
        val engineOn = basic.engineStatus?.let { it.isNotBlank() && !it.equals("engine-off", ignoreCase = true) } ?: false
        val moving = (basic.speed ?: 0) > 0
        return if (engineOn || moving) POLL_DRIVING_MS else POLL_MS
    }

    fun stop() { job?.cancel(); job = null; burstJob?.cancel(); burstJob = null }

    suspend fun refresh(vin: String = store.current().vin) = statusMutex.withLock {
        if (!isSelected(vin)) return@withLock
        val result = control.status(vin)
        if (!isSelected(vin)) return@withLock
        val previous = _snapshot.value?.takeIf { it.vin == vin }
        when (result) {
            is CallResult.Ok -> {
                if (previous?.status == null) {
                    prevLock = null
                    prevTrunk = null
                }
                logStateTransitions(result.value)
                _snapshot.value = VehicleSnapshot(vin, result.value, System.currentTimeMillis())
            }
            is CallResult.Err -> _snapshot.value = (previous ?: VehicleSnapshot(vin)).copy(error = result.message)
        }
    }

    suspend fun refreshChargeLimit(vin: String) {
        if (!chargeMutex.tryLock()) return
        try {
            if (!isSelected(vin) || _chargeLimit.value?.pendingPercent != null) return
            readChargeLimit(vin)
        } finally {
            chargeMutex.unlock()
        }
    }

    private suspend fun readChargeLimit(vin: String): Int? {
        val result = control.chargeLimit(vin)
        if (!isSelected(vin) || result !is CallResult.Ok) return null
        val previous = _chargeLimit.value?.takeIf { it.vin == vin } ?: ChargeLimitReading(vin)
        _chargeLimit.value = previous.copy(tenths = result.value)
        return result.value
    }

    suspend fun setChargeLimit(vin: String, percent: Int): CallResult<Unit> {
        if (percent !in 50..100) return CallResult.Err("Charge limit must be between 50% and 100%")
        if (!commandMutex.tryLock()) return CallResult.Err("A charge-limit change is already pending")
        try {
            if (!isSelected(vin)) return CallResult.Err("Selected vehicle changed")
            val previous = _chargeLimit.value?.takeIf { it.vin == vin } ?: ChargeLimitReading(vin)
            val target = percent * 10
            _chargeLimit.value = previous.copy(pendingPercent = percent)
            return chargeMutex.withLock {
                if (!isSelected(vin)) return@withLock CallResult.Err("Selected vehicle changed")
                val result = control.send(
                    Command.SET_CHARGE_SOC,
                    listOf(ServiceParameter("soc", target.toString())),
                    VehicleRequest(vin),
                )
                if (result is CallResult.Err) return@withLock result
                for (gap in POST_CMD_DELAYS) {
                    delay(gap)
                    if (!isSelected(vin)) return@withLock CallResult.Err("Selected vehicle changed")
                    if (readChargeLimit(vin) == target) return@withLock CallResult.Ok(Unit)
                }
                CallResult.Err("The vehicle service hasn’t confirmed the new charge limit yet")
            }
        } finally {
            val value = _chargeLimit.value
            if (value?.vin == vin) _chargeLimit.value = value.copy(pendingPercent = null)
            commandMutex.unlock()
        }
    }

    private fun isSelected(vin: String) = vin.isNotBlank() && store.current().vin == vin

    /** Log lock and trunk changes, without any vehicle identifiers. */
    private fun logStateTransitions(s: VehicleStatusBean) {
        val safety = s.additionalVehicleStatus?.drivingSafetyStatus
        safety?.centralLockingStatus?.takeIf { it == "0" || it == "1" }?.let { lock ->
            if (prevLock != null && lock != prevLock) {
                val word = if (lock == "1") "LOCKED" else "UNLOCKED"
                Logx.d("lock", "central lock -> $word (was ${if (prevLock == "1") "locked" else "unlocked"})")
            }
            prevLock = lock
        }
        safety?.trunkOpenStatus?.let { trunk ->
            if (prevTrunk != null && trunk != prevTrunk) {
                val word = if (trunk == "0") "CLOSED" else "OPEN"
                Logx.d("lock", "trunk -> $word")
            }
            prevTrunk = trunk
        }
    }

    /** Retry after a command as the vehicle may report the new state after the cloud accepts it. */
    fun refreshAfterCommand() {
        burstJob?.cancel()
        val vin = store.current().vin
        burstJob = scope.launch {
            for (gap in POST_CMD_DELAYS) {
                delay(gap)
                if (!isActive || !isSelected(vin)) return@launch
                refresh(vin)
            }
        }
    }

    private companion object {
        const val POLL_MS = 20_000L
        const val POLL_DRIVING_MS = 5_000L
        // Retry gaps give reads at about 2, 5, and 10 seconds.
        val LIMIT_STARTUP_DELAYS = longArrayOf(2_000L, 3_000L, 5_000L)
        // Cumulative reads at 1.5, 4, and 8 seconds.
        val POST_CMD_DELAYS = longArrayOf(1_500L, 2_500L, 4_000L)
    }
}
