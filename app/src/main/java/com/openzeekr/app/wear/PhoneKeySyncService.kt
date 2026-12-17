package com.openzeekr.app.wear

import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.openzeekr.app.DepsHolder
import com.openzeekr.app.ble.DkBleManager
import com.openzeekr.app.ble.DkIdentity
import com.openzeekr.app.net.model.ServiceParameter
import com.openzeekr.app.remote.CallResult
import com.openzeekr.app.remote.Command
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "OZWearKey"

/**
 * Phone side of the watch companion. Handles two Data-Layer conversations:
 *
 *  - **Key clone** ([WearKeyProtocol.PATH_REQUEST]): sends this phone's provisioned DK
 *    credential so the watch can lock/unlock the car itself. The Data Layer only connects
 *    the user's own paired devices (same signing key) and the channel is encrypted; the
 *    credential is a transient MessageClient message, never persisted as a DataItem.
 *
 *  - **BLE-link arbitration** (status / pause / resume): the car allows only ONE BLE peer, so
 *    before the watch touches the car it checks with the phone. On PAUSE the phone releases
 *    its keep-alive session and stands down ([WearLinkArbiter]) so the watch can connect
 *    cleanly; on RESUME it takes the link back. See [WearLinkArbiter].
 */
class PhoneKeySyncService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        Log.i(TAG, "phone got message path=${event.path} from ${event.sourceNodeId}")
        when (event.path) {
            WearKeyProtocol.PATH_REQUEST -> sendKey(event.sourceNodeId)
            WearKeyProtocol.PATH_STATUS_QUERY -> sendStatus(event.sourceNodeId)
            WearKeyProtocol.PATH_PAUSE -> pauseForWatch(event.sourceNodeId)
            WearKeyProtocol.PATH_RESUME -> {
                Log.i(TAG, "watch resumed — reclaiming car link")
                WearLinkArbiter.resume()
            }
            WearKeyProtocol.PATH_SNAPSHOT_QUERY -> sendSnapshot(event.sourceNodeId)
            WearKeyProtocol.PATH_CAR_QUERY -> sendCarPicture(event.sourceNodeId, String(event.data, Charsets.UTF_8))
            WearKeyProtocol.PATH_CONTROL -> runControl(event.sourceNodeId, String(event.data, Charsets.UTF_8))
        }
    }

    /** Relay a control the watch asked for. Runs BLE-first / cloud-fallback via
     *  Deps.vehicleControl, acks the result, then pushes a fresh snapshot so the watch's
     *  charge/lock readout updates once the car reflects the change.
     *  Body is "<CONTROL>" or "<CONTROL>|<arg>" (climate carries the target temperature).
     *  "LOCK" / "UNLOCK" ([WEAR_RELAY_LOCK] / [WEAR_RELAY_UNLOCK]) come from a watch that found this phone
     *  holding the car's link with proximity on (#101): it must not take the link over, so we run it here
     *  exactly like the phone's own lock button - over the held session, cloud as fallback. */
    private fun runControl(nodeId: String, body: String) {
        val parts = body.split("|")
        val name = parts[0].trim()
        val deps = (application as? DepsHolder)?.deps
        val lockCmd = when (name) {
            WEAR_RELAY_LOCK -> Command.LOCK
            WEAR_RELAY_UNLOCK -> Command.UNLOCK
            else -> null
        }
        if (lockCmd != null && deps != null) {
            Log.i(TAG, "watch relayed $name - sending over the phone's link")
            dispatch(nodeId, deps, name) { deps.vehicleControl.send(lockCmd, bleConnectFallback = true) }
            return
        }
        val control = runCatching { WearControl.valueOf(name) }.getOrNull()
        val arg = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        if (control == null || deps == null) {
            send(nodeId, WearKeyProtocol.PATH_CONTROL_ACK, "$name|err|unavailable".toByteArray())
            return
        }
        // Climate ON is sent as ONE explicit ZAF command (AC=true, AC.temp, AC.duration), exactly like
        // the phone UI — the generic ZAF envelope avoids AC_ON's base-param dedup, and AC.temp MUST be
        // dot-decimal (the car rejects a locale comma), so format with Locale.US. arg = target °C.
        val (cmd, extra) = when (control) {
            WearControl.CLIMATE_ON -> {
                val tc = arg?.toDoubleOrNull() ?: 22.0
                Command.CLIMATE_ZAF to listOf(
                    ServiceParameter("AC", "true"),
                    ServiceParameter("AC.temp", String.format(java.util.Locale.US, "%.1f", tc)),
                    ServiceParameter("AC.duration", "15"),
                )
            }
            WearControl.CLIMATE_OFF -> Command.AC_OFF to emptyList<ServiceParameter>()
            WearControl.CHARGE_START -> Command.CHARGING_ON to emptyList<ServiceParameter>()
            WearControl.CHARGE_STOP -> Command.CHARGING_OFF to emptyList<ServiceParameter>()
            WearControl.CHARGE_PORT_OPEN -> Command.CHARGE_LID_OPEN to emptyList<ServiceParameter>()
            WearControl.CHARGE_PORT_CLOSE -> Command.CHARGE_LID_CLOSE to emptyList<ServiceParameter>()
            WearControl.FLASH_HORN -> Command.FLASH_HORN to emptyList<ServiceParameter>()
        }
        dispatch(nodeId, deps, control.name) { deps.vehicleControl.send(cmd, extra) }
    }

    /** Run [call], ack "<name>|ok" or "<name>|err|<reason>" to the watch, then push a fresh snapshot. */
    private fun dispatch(
        nodeId: String,
        deps: com.openzeekr.app.Deps,
        name: String,
        call: suspend () -> CallResult<*>,
    ) {
        deps.appScope.launch {
            val err = when (val r = runCatching { call() }.getOrElse { CallResult.Err(it.message ?: "failed") }) {
                is CallResult.Ok -> null
                is CallResult.Err -> r.message.ifBlank { "failed" }
            }
            val ack = if (err == null) "$name|ok" else "$name|err|$err"
            send(nodeId, WearKeyProtocol.PATH_CONTROL_ACK, ack.toByteArray())
            deps.vehicleState.refreshAfterCommand() // nudge the car's status Ts forward
            delay(1_500)
            sendSnapshot(nodeId)
        }
    }

    /**
     * Push the current vehicle snapshot. The phone only polls the cloud while its app is in the
     * foreground, so the cached status can be hours old when the watch asks (#101: the watch said
     * "unlocked" an hour after the car locked). Fetch first when it is missing or older than
     * [SNAPSHOT_MAX_AGE_MS], at most once per [SNAPSHOT_REFRESH_GAP_MS] so a failing cloud isn't
     * hammered by the watch's 4 s poll. [WearVehicleSnapshot.updatedAt] carries when the car data was
     * fetched, so the watch can tell a stale lock state from a fresh one.
     */
    private fun sendSnapshot(nodeId: String) {
        val deps = (application as? DepsHolder)?.deps ?: return
        deps.appScope.launch {
            if (snapshotNeedsRefresh(deps)) runCatching { deps.vehicleState.refresh() }
            send(nodeId, WearKeyProtocol.PATH_SNAPSHOT, buildSnapshot(deps).encode().toByteArray(Charsets.UTF_8))
        }
    }

    private fun snapshotNeedsRefresh(deps: com.openzeekr.app.Deps): Boolean {
        val vs = deps.vehicleState
        val age = vs.snapshotAgeMs()
        if (vs.state.value != null && age != null && age <= SNAPSHOT_MAX_AGE_MS) return false
        val now = SystemClock.elapsedRealtime()
        val last = lastSnapshotRefreshAt.get()
        if (last != 0L && now - last in 0 until SNAPSHOT_REFRESH_GAP_MS) return false
        return lastSnapshotRefreshAt.compareAndSet(last, now)
    }

    /** Send the picture of the user's car (see [WearCarPicture]). Stays silent when there is none to send:
     *  the watch then keeps the picture it has, or shows the page without one. */
    private fun sendCarPicture(nodeId: String, knownId: String) {
        val deps = (application as? DepsHolder)?.deps ?: return
        deps.appScope.launch {
            val bytes = runCatching { WearCarPicture.reply(applicationContext, deps, knownId.trim()) }.getOrNull() ?: return@launch
            send(nodeId, WearKeyProtocol.PATH_CAR, bytes)
        }
    }

    private fun buildSnapshot(deps: com.openzeekr.app.Deps): WearVehicleSnapshot {
        val bean = deps.vehicleState.state.value
        val ev = bean?.additionalVehicleStatus?.electricVehicleStatus
        val cfg = deps.config.current()
        // Match the phone VehicleScreen exactly: SOC is stateOfCharge (chargeLevel is blank on this
        // car); range is EV-only distance, falling back to the basic range.
        val socStr = ev?.stateOfCharge?.takeIf { it.isNotBlank() } ?: ev?.chargeLevel
        val rangeStr = ev?.distanceToEmptyOnBatteryOnly?.takeIf { it.isNotBlank() && it != "0" }
            ?: bean?.basicVehicleStatus?.distanceToEmpty
        return WearVehicleSnapshot(
            cloudOnline = bean != null && deps.vehicleState.lastError == null,
            locked = bean?.additionalVehicleStatus?.drivingSafetyStatus?.centralLockingStatus?.let { it == "1" },
            soc = socStr?.toFloatOrNull()?.toInt(),
            rangeKm = rangeStr?.toDoubleOrNull()?.toInt(),
            charging = ev?.chargingActive ?: false,
            pluggedIn = ev?.pluggedIn ?: false,
            portOpen = ev?.portOpen ?: false,
            chargeKw = ev?.chargePowerW?.let { it / 1000.0 },
            acOn = bean?.additionalVehicleStatus?.climateStatus?.acOn ?: false,
            insideTempC = bean?.additionalVehicleStatus?.climateStatus?.interiorTemp?.toDoubleOrNull(),
            // #101: when the car data was FETCHED (wall clock), not when this message was built, so the watch
            // can see its age. 0 = never fetched.
            updatedAt = deps.vehicleState.snapshotAgeMs()?.let { System.currentTimeMillis() - it } ?: 0L,
            chargeLimit = cfg.chargeLimitPct,
            minutesToFull = ev?.timeToFullyCharged?.takeIf { it > 0 && ev.chargingActive },
            distanceUnit = cfg.distanceUnit,
            carName = cfg.carNickname.takeIf { it.isNotBlank() },
        )
    }

    private fun sendKey(nodeId: String) {
        val blob = DkIdentity.get(this).exportCredentialBlob()
        if (blob == null) Log.w(TAG, "phone has no provisioned key to share")
        else Log.i(TAG, "phone sharing key (${blob.size} fields)")
        val json = if (blob != null) Json.encodeToString(blob) else "{}"
        send(nodeId, WearKeyProtocol.PATH_KEY, json.toByteArray(Charsets.UTF_8))
    }

    /** Tell the watch whether we're holding the car link and whether proximity is running. */
    private fun sendStatus(nodeId: String) {
        val deps = (application as? DepsHolder)?.deps
        val state = deps?.ble?.state?.value
        val connected = !WearLinkArbiter.linkSuspended.value &&
            (state == DkBleManager.State.CONNECTED || state == DkBleManager.State.SESSION_READY)
        val prox = deps?.config?.config?.value?.proximityEnabled == true
        val json = Json.encodeToString(mapOf("connected" to if (connected) "1" else "0", "prox" to if (prox) "1" else "0"))
        Log.i(TAG, "status → watch connected=$connected prox=$prox")
        send(nodeId, WearKeyProtocol.PATH_STATUS, json.toByteArray(Charsets.UTF_8))
    }

    /** Stand our keep-alive down, actively drop the session, let the car free the peer slot,
     *  then ack so the watch connects into a clean radio. */
    private fun pauseForWatch(nodeId: String) {
        val deps = (application as? DepsHolder)?.deps
        WearLinkArbiter.suspendForWatch()
        if (deps == null) { send(nodeId, WearKeyProtocol.PATH_PAUSED, ByteArray(0)); return }
        deps.appScope.launch(Dispatchers.Main) {
            runCatching { deps.ble.disconnect() }
            // Wait until we're actually disconnected (IDLE), THEN let the car free its single
            // peer slot before we tell the watch to connect — otherwise the watch races the
            // still-tearing-down link and its connect fails.
            runCatching {
                kotlinx.coroutines.withTimeoutOrNull(3000) {
                    deps.ble.state.first { it == DkBleManager.State.IDLE || it == DkBleManager.State.ERROR }
                }
            }
            delay(CAR_SLOT_SETTLE_MS)
            Log.i(TAG, "link released for watch (state=${deps.ble.state.value}) — acking")
            send(nodeId, WearKeyProtocol.PATH_PAUSED, ByteArray(0))
        }
    }

    private fun send(nodeId: String, path: String, data: ByteArray) {
        Wearable.getMessageClient(this).sendMessage(nodeId, path, data)
            .addOnSuccessListener { Log.i(TAG, "sent $path (${data.size}B) to $nodeId") }
            .addOnFailureListener { e -> Log.w(TAG, "send $path failed", e) }
    }

    private companion object {
        const val CAR_SLOT_SETTLE_MS = 1000L

        /** Lock / unlock relay names on PATH_CONTROL (#101). Not in [WearControl], which lives in the shared
         *  module; they MUST match the watch's PhoneLink (RELAY_LOCK / RELAY_UNLOCK). */
        const val WEAR_RELAY_LOCK = "LOCK"
        const val WEAR_RELAY_UNLOCK = "UNLOCK"

        /** A cached car status older than this is fetched again before it goes to the watch (#101). */
        const val SNAPSHOT_MAX_AGE_MS = 30_000L
        /** At most one such fetch per this gap, whatever the watch's poll rate or the cloud's health. */
        const val SNAPSHOT_REFRESH_GAP_MS = 20_000L

        /** elapsedRealtime of the last watch-triggered status fetch. Static: the service is re-created per
         *  message burst, the throttle must outlive it. */
        val lastSnapshotRefreshAt = AtomicLong(0L)
    }
}
