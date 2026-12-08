package com.openzeekr.app.remote

import com.openzeekr.app.net.model.VehicleCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Keeps the last confirmed capabilities for each VIN during this app session. */
class CapabilityHolder(
    private val control: RemoteControlRepository,
    private val scope: CoroutineScope,
    private val activeVin: () -> String,
) {
    data class Snapshot(val vin: String, val capabilities: VehicleCapabilities) {
        fun forVehicle(vin: String) = if (this.vin == vin) capabilities else VehicleCapabilities.UNKNOWN
    }

    private val _state = MutableStateFlow(Snapshot("", VehicleCapabilities.UNKNOWN))
    val state: StateFlow<Snapshot> = _state

    private val confirmed = mutableMapOf<String, VehicleCapabilities>()
    private var loadJob: Job? = null
    private var loaded = false

    /** Fetch once per selection and allow retry after a failed refresh. */
    fun ensureLoaded() {
        val vin = activeVin()
        if (_state.value.vin != vin) {
            reload()
            return
        }
        if (vin.isBlank() || loaded || loadJob?.isActive == true) return
        loadJob = scope.launch {
            val r = control.capabilities(vin)
            ensureActive()
            if (vin != activeVin()) return@launch
            when (r) {
                is CallResult.Ok -> if (r.value.known) {
                    loaded = true
                    confirmed[vin] = r.value
                    _state.value = Snapshot(vin, r.value)
                    // Diagnostic: which fridge-related codes did THIS car report? Lets us tell a
                    // genuinely fridge-less car from a detection bug when the tile is missing.
                    val fridgeCodes = r.value.codes.filter {
                        it.contains("fridge", true) || it.contains("refriger", true)
                    }
                    // Roof/aperture codes so a "missing control" report (e.g. 7X sunshade) can be
                    // matched to the car's real capability token without another round-trip.
                    val roofCodes = r.value.codes.filter {
                        listOf("curtain", "shade", "skylight", "sunroof", "roof", "window", "windshield")
                            .any { k -> it.contains(k, true) }
                    }.sorted()
                    com.openzeekr.app.util.Logx.d("caps",
                        "loaded ${r.value.codes.size} codes; fridge=${r.value.fridge} matched=$fridgeCodes")
                    com.openzeekr.app.util.Logx.d("caps",
                        "roof: sunroof=${r.value.sunroof} sunshade=${r.value.sunshade} codes=$roofCodes")
                } else loaded = false
                is CallResult.Err -> loaded = false
            }
        }
    }

    /** Force a re-fetch — capabilities are per-VIN, so call this after switching the active car. */
    fun reload() {
        loadJob?.cancel()
        loadJob = null
        loaded = false
        val vin = activeVin()
        _state.value = Snapshot(vin, confirmed[vin] ?: VehicleCapabilities.UNKNOWN)
        ensureLoaded()
    }
}
