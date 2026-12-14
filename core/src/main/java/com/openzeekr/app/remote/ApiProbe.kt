package com.openzeekr.app.remote

import android.util.Log
import com.openzeekr.app.net.ApiClient

/**
 * Read-only API probes for the dev "API probe" view. Each maps to a `TspApi.probe*` GET that was
 * reconstructed from the decompiled stock app (see API_INVENTORY.md) but is NOT yet wired to a feature.
 * The point is to confirm, on a live account, which of these endpoints actually answer (vs region-gated
 * or dead) BEFORE we build features on them. All are READ-ONLY GETs - running one changes nothing.
 */
enum class ApiProbe(val label: String, val detail: String) {
    CAPABILITY("Capability ability feed", "GET hf-capability-center/api/v2/ability/{vin}"),
    CAPABILITY_MODEL("Capability model (OZ's live feed)", "GET ms-vehicle-capability/.../function/model/info"),
    POWER_MODE("Power mode", "GET ms-vehicle-status/.../status/powerMode"),
    CAR_FRIDGE("Fridge status", "GET ms-vehicle-status/.../status/carFridge"),
    VTM("VTM / theft-monitor", "GET ms-vehicle-status/.../status/vtm"),
    AIRCON_SCHEDULE("AC schedule", "GET ms-app-bff/.../remoteControl/queryAirConSchedule"),
    LATEST_SOC("Latest SOC", "GET ms-charge-manage/v1.0/charge/getLatestSoc"),
    BOOKING_CHARGE("Booking charge (v2)", "GET ms-charge-manage/v2.0/charge/getBookingCharge"),
}

/** Raw outcome of a probe: HTTP status, whether it was 2xx, and the (truncated) response body/error. */
data class ApiProbeResult(val probe: ApiProbe, val httpStatus: Int, val ok: Boolean, val body: String)

/** Run one probe and return the raw outcome. Read-only; never throws (network/HTTP errors are captured). */
suspend fun runApiProbe(client: ApiClient, vin: String, probe: ApiProbe): ApiProbeResult = try {
    val resp = when (probe) {
        ApiProbe.CAPABILITY -> client.api.probeCapabilityAbility(vin)
        ApiProbe.CAPABILITY_MODEL -> client.api.probeCapabilityModel()
        ApiProbe.POWER_MODE -> client.api.probePowerMode()
        ApiProbe.CAR_FRIDGE -> client.api.probeCarFridge()
        ApiProbe.VTM -> client.api.probeVtm()
        ApiProbe.AIRCON_SCHEDULE -> client.api.probeAirConSchedule()
        ApiProbe.LATEST_SOC -> client.api.probeLatestSoc()
        ApiProbe.BOOKING_CHARGE -> client.api.probeBookingCharge()
    }
    val raw = (if (resp.isSuccessful) resp.body()?.string() else resp.errorBody()?.string()).orEmpty()
    // Print to logcat UNCONDITIONALLY (not via Logx, which is gated behind the HTTP/BLE log switches) so
    // the full response is always captured without screenshots. Filter with: adb logcat -s OZprobe .
    // Chunk the body: logcat drops anything past ~4000 chars on a single line.
    Log.i(PROBE_TAG, "${probe.name} ${probe.detail} -> HTTP ${resp.code()} ${if (resp.isSuccessful) "OK" else "ERR"}")
    raw.chunked(3500).forEachIndexed { i, c -> Log.i(PROBE_TAG, "${probe.name} body[$i] $c") }
    ApiProbeResult(probe, resp.code(), resp.isSuccessful, raw.take(4000))
} catch (e: Exception) {
    Log.w(PROBE_TAG, "${probe.name} FAILED: ${e.message}")
    ApiProbeResult(probe, -1, false, "EXCEPTION: ${e.message}")
}

private const val PROBE_TAG = "OZprobe"
