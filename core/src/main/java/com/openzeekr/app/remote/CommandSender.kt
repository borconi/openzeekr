package com.openzeekr.app.remote

import android.util.Log
import com.openzeekr.app.ble.ControlResult
import com.openzeekr.app.ble.DkBleManager
import com.openzeekr.app.config.ConfigStore
import com.openzeekr.app.net.ApiClient
import com.openzeekr.app.net.model.EcarxControlRequest
import com.openzeekr.app.net.model.RemoteControlRequest
import com.openzeekr.app.net.model.RemoteControlSetting
import com.openzeekr.app.net.model.ServiceParameter
import kotlinx.serialization.json.JsonObject

/**
 * DEV command sender: fire an ARBITRARY remote-control command and get the raw gateway response, for
 * reverse-engineering (e.g. powered door-open = RDU_2 + target=driver on System B). Dev-mode only; this
 * WRITES to the car, so it is reachable only from the hidden developer card. Routes:
 *  - SYSTEM_A: POST ms-remote-control/v1.0/remoteControl/control (the default plane - most serviceIds).
 *  - CHARGE:   POST ms-charge-manage/api/v1.0/charge/control (serviceId RCS lives here).
 *  - SYSTEM_B: PUT  remote-control/vehicle/telematics/{vin} (ecarx; the powered-tailgate RDU_2/RDL_2 plane).
 * Both A/CHARGE use the RemoteControlRequest envelope; SYSTEM_B uses the flat ecarx envelope.
 */
enum class CommandRoute(val label: String) {
    SYSTEM_A("System A - remote-control"),
    CHARGE("Charge - ms-charge-manage"),
    SYSTEM_B("System B - ecarx telematics"),
    BLE("BLE - DK control byte (in range)"),
}

data class CommandSendResult(val httpStatus: Int, val ok: Boolean, val body: String)

/** Fire one raw command and return the gateway's raw response. WRITE. Never throws; logs to OZcmd. */
suspend fun sendRawCommand(
    client: ApiClient,
    config: ConfigStore,
    route: CommandRoute,
    serviceId: String,
    command: String,
    params: List<Pair<String, String>>,
): CommandSendResult {
    val sp = params.filter { it.first.isNotBlank() }.map { ServiceParameter(it.first, it.second) }
    val desc = "$route $serviceId/$command [${params.filter { it.first.isNotBlank() }.joinToString { "${it.first}=${it.second}" }}]"
    return try {
        val resp = when (route) {
            CommandRoute.SYSTEM_A ->
                client.api.sendControlRaw(RemoteControlRequest(command, serviceId, RemoteControlSetting(sp)))
            CommandRoute.CHARGE ->
                client.api.sendChargeControlRaw(RemoteControlRequest(command, serviceId, RemoteControlSetting(sp)))
            CommandRoute.SYSTEM_B -> {
                val cfg = config.current()
                client.api.sendEcarxControlRaw(
                    cfg.vin,
                    EcarxControlRequest(
                        serviceId = serviceId, command = command, creator = "tc", userId = cfg.userId,
                        timestamp = System.currentTimeMillis().toString(), serviceParameters = sp,
                        operationScheduling = JsonObject(emptyMap()),
                    ),
                )
            }
            CommandRoute.BLE -> error("BLE route uses sendBleControl, not sendRawCommand")
        }
        val raw = (if (resp.isSuccessful) resp.body()?.string() else resp.errorBody()?.string()).orEmpty()
        Log.i(CMD_TAG, "$desc -> HTTP ${resp.code()} ${if (resp.isSuccessful) "OK" else "ERR"}")
        raw.chunked(3500).forEachIndexed { i, c -> Log.i(CMD_TAG, "body[$i] $c") }
        CommandSendResult(resp.code(), resp.isSuccessful, raw.take(4000))
    } catch (e: Exception) {
        Log.w(CMD_TAG, "$desc FAILED: ${e.message}")
        CommandSendResult(-1, false, "EXCEPTION: ${e.message}")
    }
}

/** Send a RAW DK control byte over the live BLE session (e.g. 0x10 = COMFORT_OPEN / powered door open,
 *  like 0x06 = trunk open). Requires a SESSION_READY link - stand at the car with a provisioned key. */
suspend fun sendBleControl(ble: DkBleManager, byteHex: String): CommandSendResult {
    val b = byteHex.trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16)
        ?: return CommandSendResult(-1, false, "bad hex byte: \"$byteHex\" (expected e.g. 0x10)")
    if (ble.state.value != DkBleManager.State.SESSION_READY)
        return CommandSendResult(-1, false, "no live DK session (state=${ble.state.value}). Be in BLE range with a provisioned key.")
    return try {
        val r = ble.session.control(b.toByte(), 3000L)
        val msg = "BLE control 0x%02x -> %s".format(b and 0xFF, r)
        Log.i(CMD_TAG, msg)
        CommandSendResult(if (r == ControlResult.CONFIRMED) 200 else 0, r == ControlResult.CONFIRMED, msg)
    } catch (e: Exception) {
        Log.w(CMD_TAG, "BLE control $byteHex FAILED: ${e.message}")
        CommandSendResult(-1, false, "EXCEPTION: ${e.message}")
    }
}

private const val CMD_TAG = "OZcmd"
