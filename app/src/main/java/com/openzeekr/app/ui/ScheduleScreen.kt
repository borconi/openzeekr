package com.openzeekr.app.ui

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import com.openzeekr.app.net.model.ChargingPlanV1
import com.openzeekr.app.net.model.ChargingPlanV1Request
import com.openzeekr.app.net.model.CycleTime
import com.openzeekr.app.net.model.TravelClimateSetting
import com.openzeekr.app.net.model.TravelSeatSetting
import com.openzeekr.app.net.model.TravelWheelSetting
import com.openzeekr.app.remote.CallResult
import com.openzeekr.app.ui.theme.Brand
import kotlinx.coroutines.launch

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

    val config by deps.config.config.collectAsState()
    val vin = config.vin

    // Charging window draft and the latest confirmed plan for this car.
    var chargeEnabled by remember(vin) { mutableStateOf(false) }
    var chargeStart by remember(vin) { mutableStateOf("22:00") }
    var chargeEnd by remember(vin) { mutableStateOf("06:00") }
    var keepCharging by remember(vin) { mutableStateOf(false) }
    var confirmedChargePlan by remember(vin) { mutableStateOf<ChargingPlanV1?>(null) }
    var pendingChargePlan by remember(vin) { mutableStateOf<ChargingPlanV1Request?>(null) }
    var chargeLoading by remember(vin) { mutableStateOf(true) }
    var chargeSaving by remember(vin) { mutableStateOf(false) }

    // ---- departure schedule state ----
    val departures = remember { mutableStateListOf<BookingTravelSetting>() }
    var depLoading by remember { mutableStateOf(true) }
    var showAddDeparture by remember { mutableStateOf(false) }

    fun applyChargePlan(plan: ChargingPlanV1) {
        confirmedChargePlan = plan
        chargeEnabled = plan.command?.trim().equals("start", ignoreCase = true)
        plan.startTime?.trim()?.takeIf { it.isNotEmpty() }?.let { chargeStart = it }
        plan.endTime?.trim()?.takeIf { it.isNotEmpty() }?.let { chargeEnd = it }
        when (plan.target?.trim()) {
            "1" -> keepCharging = true
            "2" -> keepCharging = false
        }
    }

    suspend fun reloadCharge() {
        chargeLoading = true
        val result = deps.schedule.chargePlan(vin)
        if (deps.config.current().vin != vin) return
        when (result) {
            is CallResult.Ok -> applyChargePlan(result.value)
            is CallResult.Err -> snackbar(ctx.getString(R.string.sched_charge_load_failed, result.message))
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

    LaunchedEffect(vin) { reloadCharge(); reloadDepartures() }

    // ---- the commands, shared by both looks ----
    fun editCharge(change: () -> Unit) {
        if (chargeSaving || deps.config.current().vin != vin) return
        change()
        pendingChargePlan = null
    }

    fun saveCharge() {
        if (chargeSaving || chargeLoading || deps.config.current().vin != vin) return
        chargeSaving = true
        val pending = pendingChargePlan
        scope.launch {
            val result = try {
                if (pending == null) {
                    deps.schedule.setChargePlan(vin, chargeEnabled, chargeStart, chargeEnd, keepCharging, confirmedChargePlan)
                } else {
                    deps.schedule.checkChargePlan(vin, pending)
                }
            } finally {
                chargeSaving = false
            }
            if (deps.config.current().vin != vin) return@launch
            when (result) {
                is CallResult.Ok -> {
                    val confirmation = result.value
                    val plan = confirmation.confirmedPlan
                    pendingChargePlan = confirmation.request.takeIf { plan == null }
                    if (plan != null) {
                        applyChargePlan(plan)
                        snackbar(ctx.getString(R.string.sched_charge_saved))
                    }
                }
                is CallResult.Err -> snackbar(ctx.getString(
                    if (pending == null) R.string.sched_save_failed else R.string.sched_charge_load_failed,
                    result.message,
                ))
            }
        }
    }

    val chargeAction = chargingScheduleAction(chargeSaving, pendingChargePlan != null)

    fun toggleDeparture(d: BookingTravelSetting, on: Boolean) {
        // Optimistic: the car applies this asynchronously (returns a sessionId) and may
        // be asleep, so an immediate re-GET reads the OLD state and would revert the
        // toggle. Reflect the intended state locally; the car syncs when it next wakes.
        val updated = d.copy(sts = if (on) 1 else 0)
        val idx = departures.indexOfFirst { it.btId == d.btId }
        scope.launch {
            val r = deps.schedule.updateDeparture(updated.sanitizedForWrite())
            when (r) {
                is CallResult.Ok -> {
                    if (idx >= 0) departures[idx] = updated
                    snackbar(if (on) ctx.getString(R.string.sched_departure_enabled) else ctx.getString(R.string.sched_departure_disabled))
                }
                is CallResult.Err -> snackbar(ctx.getString(R.string.sched_update_failed, r.message))
            }
        }
    }

    fun deleteDeparture(d: BookingTravelSetting) {
        // Departures are fixed car-side slots; "delete" disables the slot (command stop).
        // Optimistic local update for the same async/asleep reason as the toggle.
        val idx = departures.indexOfFirst { it.btId == d.btId }
        scope.launch {
            val r = deps.schedule.deleteDeparture(d.sanitizedForWrite())
            when (r) {
                is CallResult.Ok -> {
                    if (idx >= 0) departures[idx] = d.copy(sts = 0)
                    snackbar(ctx.getString(R.string.sched_departure_deleted))
                }
                is CallResult.Err -> snackbar(ctx.getString(R.string.sched_delete_failed, r.message))
            }
        }
    }

    if (Brand.isStudio) {
        // The Studio look: same state, same commands, same dialog; only the layout is different.
        StudioSchedule(
            StudioScheduleState(
                chargeLoading = chargeLoading, chargeEnabled = chargeEnabled, chargeStart = chargeStart, chargeEnd = chargeEnd,
                keepCharging = keepCharging, chargeSaving = chargeSaving, chargePending = pendingChargePlan != null,
                departuresLoading = depLoading, departures = departures,
            ),
            StudioScheduleActions(
                onPickStart = { pickTime(ctx, chargeStart, withSeconds = false) { time -> editCharge { chargeStart = time } } },
                onPickEnd = { pickTime(ctx, chargeEnd, withSeconds = false) { time -> editCharge { chargeEnd = time } } },
                onChargeEnabled = { enabled -> editCharge { chargeEnabled = enabled } },
                onKeepCharging = { keep -> editCharge { keepCharging = keep } },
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
                    TimeChip(chargeStart, enabled = !chargeSaving) {
                        pickTime(ctx, chargeStart, withSeconds = false) { time -> editCharge { chargeStart = time } }
                    }
                    Text(stringResource(R.string.sched_time_arrow), color = Brand.muted)
                    TimeChip(chargeEnd, enabled = !chargeSaving) {
                        pickTime(ctx, chargeEnd, withSeconds = false) { time -> editCharge { chargeEnd = time } }
                    }
                    Spacer(Modifier.weight(1f))
                    Switch(checked = chargeEnabled, enabled = !chargeSaving,
                        onCheckedChange = { enabled -> editCharge { chargeEnabled = enabled } }, colors = brandSwitchColors(Brand.good))
                }
                // "Keep charging past end time" — stock: "Charging will continue, if limit is not reached at end time."
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.sched_keep_charging), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.sched_keep_charging_desc), color = Brand.muted, fontSize = 11.5.sp)
                    }
                    Switch(checked = keepCharging, enabled = !chargeSaving,
                        onCheckedChange = { keep -> editCharge { keepCharging = keep } }, colors = brandSwitchColors())
                }
                if (pendingChargePlan != null) ChargePlanPendingNote()
                PrimaryButton(stringResource(chargeAction), Modifier.fillMaxWidth(), enabled = !chargeSaving) { saveCharge() }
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
                        onToggle = { on -> toggleDeparture(d, on) },
                        onDelete = { deleteDeparture(d) },
                    )
                }
            }
            PrimaryButton(stringResource(R.string.sched_add_departure), Modifier.fillMaxWidth()) { showAddDeparture = true }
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
                scope.launch {
                    val r = deps.schedule.createDeparture(setting)
                    when (r) {
                        is CallResult.Ok -> { snackbar(ctx.getString(R.string.sched_departure_created)); reloadDepartures() }
                        is CallResult.Err -> snackbar(ctx.getString(R.string.sched_create_failed, r.message))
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
    val batteryPreheat: Boolean,
    val cabinPreheat: Boolean,
    val enabled: Boolean,
)

@Composable
internal fun departureView(setting: BookingTravelSetting): DepartureView {
    val dayLabels = dayLabels()
    val defaultName = stringResource(R.string.sched_departure_default)
    val noTime = stringResource(R.string.sched_time_none)
    val activeDays = setting.cycleTimes.filter { it.sts == 1 }.map { it.day }.toSortedSet()
    val rawTime = setting.cycleTimes.firstOrNull { it.sts == 1 }?.time
        ?: setting.temporaryTime.ifBlank { "" }
    val time = if (rawTime.isBlank()) noTime else hhmm(rawTime)
    return DepartureView(
        name = setting.name.ifBlank { defaultName },
        time = time.take(5),
        days = activeDays.map { dayLabels[(it - 1).coerceIn(0, 6)] },
        batteryPreheat = setting.preHeatSts == 1,
        cabinPreheat = setting.csSetting?.sts == 1,
        enabled = setting.sts == 1,
    )
}

@Composable
private fun DepartureRow(
    setting: BookingTravelSetting,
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
                    v.days.takeIf { it.isNotEmpty() }?.joinToString(""),
                    preheatTag.takeIf { v.batteryPreheat },
                ).joinToString(stringResource(R.string.sched_join_dot)),
                color = Brand.muted, fontSize = 11.5.sp,
            )
        }
        Switch(checked = v.enabled, onCheckedChange = onToggle, colors = brandSwitchColors(Brand.good))
        Icon(
            Icons.Filled.Delete, stringResource(R.string.sched_delete_cd), tint = Brand.faint,
            modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onDelete).padding(6.dp),
        )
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
    val days = remember { mutableStateListOf<Int>() }
    var preheat by remember { mutableStateOf(true) }
    var cabin by remember { mutableStateOf(true) }

    // ---- the actions, shared by both looks ----
    val pickDepartureTime = { pickTime(ctx, time, withSeconds = true) { time = it } }
    val toggleDay: (Int) -> Unit = { d -> if (d in days) days.remove(d) else days.add(d) }
    val create = { onCreate(newRecurringDeparture(name.ifBlank { defaultName }, time, days.toSet(), preheat, cabin)) }

    if (Brand.isStudio) {
        StudioAddDepartureDialog(
            name = name, onName = { name = it },
            time = time.take(5), onPickTime = pickDepartureTime,
            dayLabels = dayLabels, days = days, onToggleDay = toggleDay,
            cabin = cabin, onCabin = { cabin = it },
            preheat = preheat, onPreheat = { preheat = it },
            canCreate = days.isNotEmpty(), onCreate = create, onDismiss = onDismiss,
        )
        return
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sched_new_departure)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.sched_name)) },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.sched_departure_time), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TimeChip(time.take(5)) { pickDepartureTime() }
                }
                Text(stringResource(R.string.sched_repeat_on), color = Brand.muted, fontSize = 12.sp)
                // FlowRow so all 7 days wrap onto a second line on narrow dialogs instead of clipping
                // Sat/Sun off the right edge (they were unreachable in a plain Row).
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // day is 1-based on the wire (1=Mon .. 7=Sun); dayLabels() is indexed day-1.
                    for (d in 1..7) {
                        val on = d in days
                        SelectChip(dayLabels[d - 1], on) { toggleDay(d) }
                    }
                }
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
            androidx.compose.material3.TextButton(enabled = days.isNotEmpty(), onClick = { create() }) { Text(stringResource(R.string.sched_create)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.sched_cancel)) } },
    )
}

// ---------------------------------------------------------------- small shared bits

@Composable
private fun TimeChip(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp)).background(Brand.surface3)
            .border(1.dp, Brand.line, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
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

/**
 * Fallback `temporaryTime` (format "yyyy:MM:dd:HH:mm:ss"). The cloud rejects an EMPTY temporaryTime
 * ("单次出行时间不能为空"), so we always send one. We used the stock-looking far-future placeholder
 * "2099:12:12:08:00:00" here, which passed the cloud's non-empty check (returning a misleading
 * sessionId) but the CAR then refused every plan with FCM code 6074 "Time too close to departure time":
 * the car doesn't use a placeholder date, it falls back to the cycle `time` against TODAY, sees today's
 * time already passed, and rejects as past/imminent. So a recurring plan now computes a REAL next-
 * occurrence anchor ([nextDepartureAnchor]); this constant is only the last-resort fallback.
 */
private const val TRAVEL_TEMP_PLACEHOLDER = "2099:12:12:08:00:00"

/**
 * The next real occurrence datetime ("yyyy:MM:dd:HH:mm:ss") of the earliest [selectedDays] weekday at
 * [time] ("HH:mm[:ss]"), used as a recurring plan's `temporaryTime` first-departure anchor so the car
 * accepts it (fixes FCM 6074 "too close"). ISO weekdays: 1=Mon … 7=Sun (matches java.time.DayOfWeek).
 * If a day's time today has already passed, that day rolls to next week; we take the soonest across all
 * selected days. Empty selection falls back to tomorrow at [time].
 */
private fun nextDepartureAnchor(selectedDays: Set<Int>, time: String): String {
    val p = time.split(":")
    val hh = (p.getOrNull(0)?.toIntOrNull() ?: 8).coerceIn(0, 23)
    val mm = (p.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 59)
    val now = java.time.LocalDateTime.now()
    val days = selectedDays.filter { it in 1..7 }
    val candidates = days.map { d ->
        var c = now.toLocalDate()
            .with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.of(d)))
            .atTime(hh, mm)
        if (!c.isAfter(now)) c = c.plusWeeks(1) // today's slot already passed -> next week
        c
    }
    val t = candidates.minOrNull() ?: now.plusDays(1).withHour(hh).withMinute(mm).withSecond(0)
    return "%04d:%02d:%02d:%02d:%02d:00".format(t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute)
}

/** Stock seat-heat/venti location codes (HeatSetting/VentiSetting.location):
 *  heat = FL/FR/RL/RR = {1,2,3,5}; venti (front only) = {1,2}. */
private val HEAT_LOCATIONS = intArrayOf(1, 2, 3, 5)
private val VENTI_LOCATIONS = intArrayOf(1, 2)

/**
 * Build a byte-valid RECURRING booking-travel entry.
 *
 * The car validates the FULL nested object: `temporaryTime`, `ventiSettings`, `heatSettings` and
 * `whlSetting` must all be present (a 400 code 000002 lists them "cannot be empty" otherwise), and
 * `btId` must be >= 1 on create. Because ApiClient serializes with `encodeDefaults=false`, empty
 * lists / null blocks are DROPPED from the JSON — so we populate every required block with real,
 * disabled (sts=0) entries so they actually serialize. Only `fragSetting` is optional (omitted).
 *
 * A full 7-day `cycleTimes` array (day 1..7) is sent with sts=1 for the picked days and sts=0 for the
 * rest, mirroring the stock builder that emits a complete week.
 */
private fun newRecurringDeparture(
    name: String,
    time: String,            // "HH:mm:00"
    selectedDays: Set<Int>,  // 1..7 (1=Mon .. 7=Sun)
    preheat: Boolean,
    cabin: Boolean,
): BookingTravelSetting = BookingTravelSetting(
    btId = 1,                // >= 1 required on create (stock default is 1; server assigns the real id)
    // Caller guarantees a non-blank (already-localized) name; trim only.
    name = name.trim(),
    sts = 1,
    displaySts = 1,
    bookingType = 1,         // 1 = recurring (uses cycleTimes); 0 = one-off (requires a real temporaryTime)
    // A REAL future anchor, not a placeholder: the car rejects a placeholder date with FCM 6074
    // "too close to departure time" (see [TRAVEL_TEMP_PLACEHOLDER]).
    temporaryTime = nextDepartureAnchor(selectedDays, time),
    // day is 1-based (1..7) on the wire — confirmed in the live trace (NOT 0..6).
    cycleTimes = (1..7).map { CycleTime(day = it, sts = if (it in selectedDays) 1 else 0, time = time) },
    preHeatSts = if (preheat) 1 else 0,
    // Always send csSetting; temp is a one-decimal String on the wire ("22.0"); sts drives on/off.
    csSetting = TravelClimateSetting(duration = 10, sts = if (cabin) 1 else 0, temp = "22.0"),
    // Required non-empty blocks, all disabled (the UI doesn't expose per-seat/wheel yet).
    ventiSettings = VENTI_LOCATIONS.map { TravelSeatSetting(duration = 10, level = 1, location = it, sts = 0) },
    heatSettings = HEAT_LOCATIONS.map { TravelSeatSetting(duration = 10, level = 1, location = it, sts = 0) },
    whlSetting = TravelWheelSetting(duration = 10, level = 2, sts = 0),
)

/**
 * Ensure a setting read back from the car still satisfies the write-side validation before we
 * re-send it (edit/delete). Fills only MISSING required blocks (preserving any real per-seat/wheel
 * values the readback carried) and clamps `temporaryTime`/`btId`.
 */
private fun BookingTravelSetting.sanitizedForWrite(): BookingTravelSetting = copy(
    btId = if (btId < 1) 1 else btId,
    // Recompute a REAL future anchor for a recurring plan so an edit/delete re-send isn't refused with
    // FCM 6074 "too close" the way a stale/placeholder temporaryTime is (see [nextDepartureAnchor]).
    temporaryTime = run {
        val enabled = cycleTimes.filter { it.sts == 1 }
        if (bookingType == 1 && enabled.isNotEmpty()) {
            nextDepartureAnchor(enabled.map { it.day }.toSet(), enabled.first().time)
        } else {
            temporaryTime.ifBlank { TRAVEL_TEMP_PLACEHOLDER }
        }
    },
    csSetting = csSetting ?: TravelClimateSetting(duration = 10, sts = 0, temp = "22.0"),
    ventiSettings = ventiSettings.ifEmpty { VENTI_LOCATIONS.map { TravelSeatSetting(10, 1, it, 0) } },
    heatSettings = heatSettings.ifEmpty { HEAT_LOCATIONS.map { TravelSeatSetting(10, 1, it, 0) } },
    whlSetting = whlSetting ?: TravelWheelSetting(duration = 10, level = 2, sts = 0),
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
        { _, hh, mm -> onPicked("%02d:%02d".format(hh, mm) + if (withSeconds) ":00" else "") },
        h, m, true,
    ).show()
}

internal fun chargingScheduleAction(busy: Boolean, pending: Boolean): Int = when {
    busy && pending -> R.string.sched_charge_checking
    busy -> R.string.sched_charge_confirming
    pending -> R.string.sched_charge_check_again
    else -> R.string.sched_save
}

@Composable
internal fun ChargePlanPendingNote() {
    Text(stringResource(R.string.sched_charge_unconfirmed), color = Brand.muted, fontSize = 12.5.sp)
}
