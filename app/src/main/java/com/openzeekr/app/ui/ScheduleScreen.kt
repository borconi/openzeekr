package com.openzeekr.app.ui

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openzeekr.app.Deps
import com.openzeekr.app.R
import com.openzeekr.app.net.model.BookingTravelSetting
import com.openzeekr.app.net.model.isCycleDeparture
import com.openzeekr.app.net.model.newDepartureSchedule
import com.openzeekr.app.net.model.prepareDepartureForWrite
import com.openzeekr.app.remote.CallResult
import com.openzeekr.app.ui.theme.Brand
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.util.Locale

private const val MAX_DEPARTURES = 5

/**
 * Scheduled charging + departure ("booking travel") — both stored car-side on the TSP
 * `ms-charge-manage` service (see [com.openzeekr.app.remote.ScheduleRepository]).
 *
 *  - Charging schedule: off-peak charge windows (serviceId "ZAZ"). A single wholesale
 *    setting (priority-to-SOC + a list of start/end windows) you edit and save.
 *  - Departure schedule: precondition-by-departure-time plans (serviceId "ZAO", CRUD via
 *    start/edit/stop). Each has a name, a departure time, recurring weekdays, and an optional
 *    battery-preheat / cabin-preheat block.
 *
 * Self-contained: expose [ScheduleScreen] and wire a nav entry in AppRoot (owned by the parent).
 */
@Composable
fun ScheduleScreen(deps: Deps, snackbar: (String) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    // ---- charging schedule state (V1: a single daily window per timerId) ----
    var chargeEnabled by remember { mutableStateOf(false) }
    var chargeStart by remember { mutableStateOf("22:00") }
    var chargeEnd by remember { mutableStateOf("06:00") }
    // The "charging will continue if the limit isn't reached at end time" option (wire target 1/2).
    var keepCharging by remember { mutableStateOf(false) }
    // Reused from the read-back so an edit targets the car's existing plan slot / trigger.
    var chargeTimerId by remember { mutableStateOf("2") }
    var chargeScheduledTime by remember { mutableStateOf("") }
    var chargeLoading by remember { mutableStateOf(true) }
    var chargeSaving by remember { mutableStateOf(false) }

    // ---- departure schedule state ----
    val departures = remember { mutableStateListOf<BookingTravelSetting>() }
    var depLoading by remember { mutableStateOf(true) }
    var depSaving by remember { mutableStateOf(false) }
    var showAddDeparture by remember { mutableStateOf(false) }
    val departureLimitReached = departures.size >= MAX_DEPARTURES

    suspend fun reloadCharge() {
        chargeLoading = true
        when (val r = deps.schedule.chargePlan()) {
            is CallResult.Ok -> {
                val p = r.value
                chargeEnabled = p.command == "start"
                p.startTime?.takeIf { it.isNotBlank() }?.let { chargeStart = it }
                p.endTime?.takeIf { it.isNotBlank() }?.let { chargeEnd = it }
                keepCharging = p.target == "1"
                p.timerId?.takeIf { it.isNotBlank() }?.let { chargeTimerId = it }
                p.scheduledTime?.takeIf { it.isNotBlank() }?.let { chargeScheduledTime = it }
            }
            is CallResult.Err -> snackbar(ctx.getString(R.string.sched_charge_load_failed, r.message))
        }
        chargeLoading = false
    }

    suspend fun reloadDepartures() {
        depLoading = true
        when (val r = deps.schedule.departures()) {
            is CallResult.Ok -> { departures.clear(); departures.addAll(r.value) }
            is CallResult.Err -> snackbar(ctx.getString(R.string.sched_departures_load_failed, r.message))
        }
        depLoading = false
    }

    LaunchedEffect(Unit) { reloadCharge(); reloadDepartures() }

    // ---- the commands, shared by both looks ----
    fun saveCharge() {
        chargeSaving = true
        scope.launch {
            val r = deps.schedule.setChargePlan(
                enabled = chargeEnabled, startTime = chargeStart, endTime = chargeEnd,
                keepCharging = keepCharging, timerId = chargeTimerId, scheduledTime = chargeScheduledTime,
            )
            chargeSaving = false
            when (r) {
                // Applied asynchronously; keep the just-saved state locally rather than
                // re-GETting immediately (the car syncs a moment later).
                is CallResult.Ok -> snackbar(ctx.getString(R.string.sched_charge_saved))
                is CallResult.Err -> snackbar(ctx.getString(R.string.sched_save_failed, r.message))
            }
        }
    }

    fun toggleDeparture(d: BookingTravelSetting, on: Boolean) {
        // Optimistic: the car applies this asynchronously (returns a sessionId) and may
        // be asleep, so an immediate re-GET reads the OLD state and would revert the
        // toggle. Reflect the intended state locally; the car syncs when it next wakes.
        if (depLoading || depSaving) return
        val updated = d.copy(sts = if (on) 1 else 0)
        depSaving = true
        scope.launch {
            try {
                when (val r = deps.schedule.updateDeparture(updated.prepareDepartureForWrite())) {
                    is CallResult.Ok -> {
                        val index = departures.indexOfFirst { it.btId == d.btId }
                        if (index >= 0) departures[index] = updated
                        snackbar(ctx.getString(if (on) R.string.sched_departure_enabled else R.string.sched_departure_disabled))
                    }
                    is CallResult.Err -> snackbar(ctx.getString(R.string.sched_update_failed, r.message))
                }
            } finally {
                depSaving = false
            }
        }
    }

    fun deleteDeparture(d: BookingTravelSetting) {
        if (depLoading || depSaving) return
        depSaving = true
        scope.launch {
            try {
                when (val r = deps.schedule.deleteDeparture(d.prepareDepartureForWrite())) {
                    is CallResult.Ok -> {
                        // The cloud accepted the stop command. The car can apply it asynchronously.
                        departures.removeAll { it.btId == d.btId }
                        snackbar(ctx.getString(R.string.sched_departure_deleted))
                    }
                    is CallResult.Err -> snackbar(ctx.getString(R.string.sched_delete_failed, r.message))
                }
            } finally {
                depSaving = false
            }
        }
    }

    if (Brand.isStudio) {
        // The Studio look: same state, same commands, same dialog; only the layout is different.
        StudioSchedule(
            StudioScheduleState(
                chargeLoading = chargeLoading, chargeEnabled = chargeEnabled, chargeStart = chargeStart, chargeEnd = chargeEnd,
                keepCharging = keepCharging, chargeSaving = chargeSaving,
                departuresLoading = depLoading, departuresSaving = depSaving,
                departureLimitReached = departureLimitReached, departures = departures,
            ),
            StudioScheduleActions(
                onPickStart = { pickTime(ctx, chargeStart, withSeconds = false) { chargeStart = it } },
                onPickEnd = { pickTime(ctx, chargeEnd, withSeconds = false) { chargeEnd = it } },
                onChargeEnabled = { chargeEnabled = it },
                onKeepCharging = { keepCharging = it },
                onSaveCharge = { saveCharge() },
                onToggleDeparture = { d, on -> toggleDeparture(d, on) },
                onDeleteDeparture = { d -> deleteDeparture(d) },
                onAddDeparture = { showAddDeparture = true },
            ),
            modifier,
        )
    } else Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ============================ CHARGING ============================
        SectionHeader(stringResource(R.string.sched_charging_header))
        CockpitCard {
            Text(
                stringResource(R.string.sched_charge_desc),
                color = Brand.muted, fontSize = 12.sp,
            )
            if (chargeLoading) {
                LoadingRow()
            } else {
                // The single window: start → end + an on/off switch.
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.surface2).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Bolt, null, tint = Brand.accent, modifier = Modifier.size(20.dp))
                    TimeChip(chargeStart) { pickTime(ctx, chargeStart, withSeconds = false) { chargeStart = it } }
                    Text(stringResource(R.string.sched_time_arrow), color = Brand.muted)
                    TimeChip(chargeEnd) { pickTime(ctx, chargeEnd, withSeconds = false) { chargeEnd = it } }
                    Spacer(Modifier.weight(1f))
                    Switch(checked = chargeEnabled, onCheckedChange = { chargeEnabled = it }, colors = brandSwitchColors(Brand.good))
                }
                // "Keep charging past end time" — stock: "Charging will continue, if limit is not reached at end time."
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.sched_keep_charging), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.sched_keep_charging_desc), color = Brand.muted, fontSize = 11.5.sp)
                    }
                    Switch(checked = keepCharging, onCheckedChange = { keepCharging = it }, colors = brandSwitchColors())
                }
                PrimaryButton(if (chargeSaving) stringResource(R.string.sched_saving) else stringResource(R.string.sched_save), Modifier.fillMaxWidth(), enabled = !chargeSaving) {
                    saveCharge()
                }
            }
        }

        // ============================ DEPARTURE ============================
        SectionHeader(stringResource(R.string.sched_departure_header))
        CockpitCard {
            Text(
                stringResource(R.string.sched_departure_desc),
                color = Brand.muted, fontSize = 12.sp,
            )
            if (depLoading) {
                LoadingRow()
            } else if (departures.isEmpty()) {
                EmptyRow(stringResource(R.string.sched_no_departures))
            } else {
                departures.forEach { d ->
                    DepartureRow(
                        setting = d,
                        enabled = !depSaving,
                        onToggle = { on -> toggleDeparture(d, on) },
                        onDelete = { deleteDeparture(d) },
                    )
                }
            }
            if (departureLimitReached) Text(stringResource(R.string.sched_departure_limit), color = Brand.muted, fontSize = 12.sp)
            PrimaryButton(
                stringResource(R.string.sched_add_departure), Modifier.fillMaxWidth(),
                enabled = !depLoading && !depSaving && !departureLimitReached,
            ) { showAddDeparture = true }
        }

        Text(
            stringResource(R.string.sched_awake_note),
            color = Brand.faint, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        Spacer(Modifier.size(8.dp))
    }

    if (showAddDeparture) {
        AddDepartureSheet(
            ctx = ctx,
            onDismiss = { showAddDeparture = false },
            onCreate = { setting ->
                showAddDeparture = false
                if (!depLoading && !depSaving && departures.size < MAX_DEPARTURES) {
                    depSaving = true
                    scope.launch {
                        try {
                            when (val r = deps.schedule.createDeparture(setting)) {
                                is CallResult.Ok -> {
                                    snackbar(ctx.getString(R.string.sched_departure_created))
                                    reloadDepartures()
                                }
                                is CallResult.Err -> snackbar(ctx.getString(R.string.sched_create_failed, r.message))
                            }
                        } finally {
                            depSaving = false
                        }
                    }
                }
            },
        )
    }
}

// ---------------------------------------------------------------- departure rows

/** What a departure plan shows, worked out once for both looks. */
internal class DepartureView(
    /** The plan's name, or the default one when it has none. */
    val name: String,
    /** "HH:mm", or the "no time" placeholder. */
    val time: String,
    /** Labels of the weekdays it repeats on, Monday first. Empty for a one-off plan. */
    val days: List<String>,
    val recurring: Boolean,
    val batteryPreheat: Boolean,
    val cabinPreheat: Boolean,
    val enabled: Boolean,
)

@Composable
internal fun departureView(setting: BookingTravelSetting): DepartureView {
    val dayLabels = dayLabels()
    val defaultName = stringResource(R.string.sched_departure_default)
    val noTime = stringResource(R.string.sched_time_none)
    val activeTimes = setting.cycleTimes.filter { it.sts == 1 && it.day in 1..7 }
    val rawTime = activeTimes.firstOrNull()?.time
        ?: setting.temporaryTime.ifBlank { "" }
    val time = if (rawTime.isBlank()) noTime else hhmm(rawTime)
    return DepartureView(
        name = setting.name.ifBlank { defaultName },
        time = time.take(5),
        days = activeTimes.map { it.day }.toSortedSet().map { dayLabels[it - 1] },
        recurring = setting.isCycleDeparture,
        batteryPreheat = setting.preHeatSts == 1,
        cabinPreheat = setting.csSetting?.sts == 1,
        enabled = setting.sts == 1,
    )
}

@Composable
private fun DepartureRow(
    setting: BookingTravelSetting,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val v = departureView(setting)
    val preheatTag = stringResource(R.string.sched_preheat_tag)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.surface2).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Schedule, null, tint = Brand.accent, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(v.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                listOfNotNull(
                    v.time,
                    if (v.days.isNotEmpty()) v.days.joinToString("")
                    else stringResource(if (v.recurring) R.string.sched_cycle else R.string.sched_once),
                    preheatTag.takeIf { v.batteryPreheat },
                ).joinToString(stringResource(R.string.sched_join_dot)),
                color = Brand.muted, fontSize = 11.5.sp,
            )
        }
        Switch(checked = v.enabled, onCheckedChange = onToggle, enabled = enabled, colors = brandSwitchColors(Brand.good))
        IconButton(onClick = onDelete, enabled = enabled) {
            Icon(Icons.Filled.Delete, stringResource(R.string.sched_delete_cd))
        }
    }
}

@Composable
private fun AddDepartureSheet(
    ctx: Context,
    onDismiss: () -> Unit,
    onCreate: (BookingTravelSetting) -> Unit,
) {
    val defaultName = stringResource(R.string.sched_departure_default)
    val dayLabels = dayLabels()
    var name by remember { mutableStateOf(defaultName) }
    var time by remember { mutableStateOf("08:00:00") }
    var cycle by remember { mutableStateOf(false) }
    val days = remember { mutableStateListOf<Int>() }
    var preheat by remember { mutableStateOf(true) }
    var cabin by remember { mutableStateOf(true) }

    // ---- the actions, shared by both looks ----
    val pickDepartureTime = { pickTime(ctx, time, withSeconds = true) { time = it } }
    val toggleDay: (Int) -> Unit = { d -> if (d in days) days.remove(d) else days.add(d) }
    val canCreate = !cycle || days.isNotEmpty()
    val create = {
        onCreate(newDepartureSchedule(
            name.ifBlank { defaultName }, LocalTime.parse(time), if (cycle) days.toSet() else emptySet(), preheat, cabin,
        ))
    }

    if (Brand.isStudio) {
        StudioAddDepartureDialog(
            name = name, onName = { name = it },
            time = time.take(5), onPickTime = pickDepartureTime,
            cycle = cycle, onCycle = { cycle = it }, dayLabels = dayLabels, days = days, onToggleDay = toggleDay,
            cabin = cabin, onCabin = { cabin = it },
            preheat = preheat, onPreheat = { preheat = it },
            canCreate = canCreate, onCreate = create, onDismiss = onDismiss,
        )
        return
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sched_new_departure)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.sched_name)) },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.sched_departure_time), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TimeChip(time.take(5)) { pickDepartureTime() }
                }
                DepartureRepeatPicker(cycle, { cycle = it }, dayLabels, days, toggleDay)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sched_cabin_preheat), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = cabin, onCheckedChange = { cabin = it }, colors = brandSwitchColors())
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sched_battery_preheat), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = preheat, onCheckedChange = { preheat = it }, colors = brandSwitchColors())
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = canCreate, onClick = create) { Text(stringResource(R.string.sched_create)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.sched_cancel)) } },
    )
}

// ---------------------------------------------------------------- small shared bits

@Composable
private fun TimeChip(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp)).background(Brand.surface3)
            .border(1.dp, Brand.line, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(text, color = Brand.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun LoadingRow() =
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Brand.accent)
    }

@Composable
private fun EmptyRow(text: String) =
    Text(text, color = Brand.faint, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))

/** Localized day labels indexed by (stock `CycleTime.day` - 1). `day` is 1-based on the wire (1..7),
 *  day 1 = Monday .. day 7 = Sunday, so dayLabels()[day-1] is the label. */
@Composable
private fun dayLabels(): List<String> = listOf(
    stringResource(R.string.sched_day_mon),
    stringResource(R.string.sched_day_tue),
    stringResource(R.string.sched_day_wed),
    stringResource(R.string.sched_day_thu),
    stringResource(R.string.sched_day_fri),
    stringResource(R.string.sched_day_sat),
    stringResource(R.string.sched_day_sun),
)

/** Extract "HH:mm" from either a CycleTime "HH:mm:ss" or a temporaryTime "yyyy:MM:dd:HH:mm:ss". */
private fun hhmm(raw: String): String {
    val p = raw.split(":")
    return when {
        p.size >= 6 -> "${p[3]}:${p[4]}"   // yyyy:MM:dd:HH:mm:ss
        p.size >= 2 -> "${p[0]}:${p[1]}"   // HH:mm[:ss]
        else -> raw.take(5)
    }
}

/** Fire the platform time picker; returns "HH:mm" (or "HH:mm:00" when [withSeconds]). */
private fun pickTime(ctx: Context, initial: String, withSeconds: Boolean, onPicked: (String) -> Unit) {
    val parts = initial.split(":")
    val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8
    val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    TimePickerDialog(
        ctx,
        { _, hh, mm -> onPicked(String.format(Locale.ROOT, "%02d:%02d", hh, mm) + if (withSeconds) ":00" else "") },
        h, m, true,
    ).show()
}
