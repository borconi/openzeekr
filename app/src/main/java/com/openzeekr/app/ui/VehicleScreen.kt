package com.openzeekr.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.openzeekr.app.Deps
import com.openzeekr.app.R
import com.openzeekr.app.ble.DkBleManager
import com.openzeekr.app.config.Units
import com.openzeekr.app.net.model.ClimateStatusVo
import com.openzeekr.app.net.model.ElectricStatusVo
import com.openzeekr.app.net.model.FridgeProtocol
import com.openzeekr.app.remote.FridgeTemperatureLimits
import com.openzeekr.app.net.model.GrilleFinish
import com.openzeekr.app.net.model.ServiceParameter
import com.openzeekr.app.net.model.VehicleInfo
import com.openzeekr.app.net.model.VehicleStatusBean
import com.openzeekr.app.remote.CallResult
import com.openzeekr.app.remote.Command
import com.openzeekr.app.remote.DEFAULT_FRIDGE_DURATION_MINUTES
import com.openzeekr.app.ui.theme.Brand
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Home ("Vehicle") screen. Live status via [Deps.vehicleState] (foreground poll);
 * model/colour/render auto-detected from the vehicle-list. Charging & climate open
 * bottom-sheets wired to the reversed command catalog.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VehicleScreen(deps: Deps, snackbar: (String) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val dash = stringResource(R.string.vehicle_dash)
    // Remembered A/C target temperature: the car doesn't report the setpoint, so we persist the last
    // value set in the climate sheet and use it for the home glyph (cool vs heat) + to seed the sheet.
    var targetTemp by remember { mutableStateOf(readTargetTemp(ctx)) }
    val bleState by deps.ble.state.collectAsState()
    val bleReady = bleState == DkBleManager.State.SESSION_READY

    val status by deps.vehicleState.state.collectAsState()
    val cfg by deps.config.config.collectAsState()
    val caps by deps.capabilities.state.collectAsState()
    var info by remember(cfg.vin) { mutableStateOf<VehicleInfo?>(null) }
    var traffic by remember { mutableStateOf<com.openzeekr.app.net.model.TrafficReport?>(null) }
    // Keyed on the ACTIVE vin so switching cars re-fetches identity (hero card model/colour),
    // status, capabilities and traffic for the newly-selected car — not just once at first load.
    LaunchedEffect(cfg.vin) {
        deps.capabilities.reload()
        deps.vehicleState.refresh()
        when (val r = deps.control.vehicleInfo()) {
            is CallResult.Ok -> r.value?.let { vi ->
                info = vi
                val nn = vi.nickName
                if (nn != null && nn.isNotBlank() && deps.config.current().carNickname.isBlank())
                    deps.config.update { it.copy(carNickname = nn) }
            }
            is CallResult.Err -> {}
        }
        // Connectivity data-plan usage (the car's eSIM "traffic volume"). Best-effort: hidden if the
        // account/region doesn't return it.
        when (val t = deps.control.trafficReport()) {
            is CallResult.Ok -> traffic = t.value
            is CallResult.Err -> {}
        }
    }
    val identifiedModel = remember(info) { CarCatalog.findModel(info?.model, info?.appModelCode, info?.appInnerCode) }
    val model = identifiedModel ?: CarCatalog.forModel(null)
    val savedPaint = cfg.vehiclePaintOverrides[cfg.vin]
    val paint = remember(info, model, savedPaint) {
        CarCatalog.colorFor(model, info?.colorName, info?.alternatePaintValues.orEmpty(), savedPaint)
    }

    val elec = status?.additionalVehicleStatus?.electricVehicleStatus
    val safety = status?.additionalVehicleStatus?.drivingSafetyStatus
    val maint = status?.additionalVehicleStatus?.maintenanceStatus
    val climate = status?.additionalVehicleStatus?.climateStatus

    // Driving vs idle: engineStatus "engine-off" = parked; anything else = the car is on/in use. A live
    // road speed (> 0) means it's actually moving. When driving we surface the current speed on the hero
    // instead of the parked paint label. (speed is car-native km/h; convert to the user's unit.)
    val basic = status?.basicVehicleStatus
    val engineOn = basic?.engineStatus?.let { it.isNotBlank() && !it.equals("engine-off", ignoreCase = true) } ?: false
    val speedKmh = basic?.speed?.takeIf { it > 0 }
    val driving = engineOn || speedKmh != null
    val heroSpeed = speedKmh?.let { Units.speedValue(it, cfg.distanceUnit) }
    val heroSpeedUnit = Units.speedUnitLabel(cfg.distanceUnit)

    // Home-screen climate glyph: while A/C runs, show whether it's cooling or heating the cabin —
    // compare interior temp to the target setpoint. Cooling → blue snowflake; heating → orange sun.
    // The car doesn't report the setpoint, so use our remembered [targetTemp] (prefer the car's
    // crSetTemp on the rare model that does report it).
    val acOn = climate?.acOn == true
    val acTarget = climate?.crSetTemp?.toDoubleOrNull() ?: targetTemp
    val acHeating = acOn && run {
        val inside = climate?.interiorTemp?.toDoubleOrNull()
        inside != null && inside < acTarget
    }
    val climateIcon = if (acHeating) Icons.Filled.WbSunny else Icons.Filled.AcUnit
    val climateTint = if (acHeating) Brand.energy else Brand.accent

    // Windows quick-action tile reflects the car's real state (from winPos%): cracked → "Vent" (air
    // glyph, accent), fully down → "Open" (energy), all closed → "Windows" (idle).
    val windowsVenting = climate?.windowsVenting == true
    val windowsOpen = climate?.windowsOpen == true
    val windowIcon = if (windowsVenting) Icons.Filled.Air else OzIcons.CarWindow
    val windowLabel = when { windowsVenting -> stringResource(R.string.vehicle_label_vent); windowsOpen -> stringResource(R.string.vehicle_label_open); else -> stringResource(R.string.vehicle_label_windows) }
    val windowTint = if (windowsVenting) Brand.accent else Brand.energy

    val locked = safety?.centralLockingStatus?.let { it == "1" } ?: true
    val charging = elec?.chargingActive == true
    val plugged = elec?.pluggedIn == true
    val socStr = elec?.stateOfCharge?.takeIf { it.isNotBlank() } ?: elec?.chargeLevel
    val soc = socStr?.toFloatOrNull()
    val rangeStr = elec?.distanceToEmptyOnBatteryOnly?.takeIf { it.isNotBlank() && it != "0" }
        ?: status?.basicVehicleStatus?.distanceToEmpty
    val powerKw = elec?.chargePowerW?.let { it / 1000.0 }
    // Trunk tile reflects the car's real state (trunkOpenStatus: "0"=closed, non-zero=open):
    // open -> highlighted "Open" (energy), closed -> idle "Trunk".
    val trunkOpen = safety?.trunkOpenStatus?.let { it.isNotBlank() && it != "0" } ?: false

    var showCharge by remember { mutableStateOf(false) }
    var showClimate by remember { mutableStateOf(false) }
    var showWindows by remember { mutableStateOf(false) }
    val fridgeProtocol = caps.fridgeProtocolFor(info)
    val fridgeTemperatureLimits = FridgeTemperatureLimits.forVehicle(info)
    var showFridge by remember(cfg.vin) { mutableStateOf(false) }
    var fridgeOn by remember(cfg.vin, fridgeProtocol) {
        mutableStateOf(fridgeProtocol == FridgeProtocol.ZAE && readFridgeOn(ctx))
    }
    var fridgeTemp by remember(cfg.vin, fridgeProtocol) {
        mutableStateOf(if (fridgeProtocol == FridgeProtocol.ZAE) readFridgeTemp(ctx) else 5.0)
    }
    var fridgeCurrentTemp by remember(cfg.vin, fridgeProtocol) { mutableStateOf<Double?>(null) }
    var fridgeThermostat by remember(cfg.vin, fridgeProtocol) {
        mutableStateOf(fridgeProtocol == FridgeProtocol.ZAE)
    }
    var fridgeDuration by remember(cfg.vin, fridgeProtocol) { mutableStateOf<Int?>(null) }
    var fridgeTimerDraft by remember(cfg.vin, fridgeProtocol) { mutableStateOf<Int?>(null) }
    var fridgeStatusRefresh by remember(cfg.vin, fridgeProtocol) { mutableIntStateOf(0) }
    var fridgeLoading by remember(cfg.vin, fridgeProtocol) { mutableStateOf(fridgeProtocol == FridgeProtocol.ZAJ) }
    var fridgeSending by remember(cfg.vin) { mutableStateOf(false) }
    var fridgeError by remember(cfg.vin, showFridge) { mutableStateOf<String?>(null) }
    fun openFridge() {
        showFridge = true
        if (fridgeProtocol == FridgeProtocol.ZAJ && !fridgeLoading && !fridgeSending) {
            fridgeLoading = true
            fridgeStatusRefresh++
        }
    }
    LaunchedEffect(cfg.vin, fridgeProtocol, fridgeStatusRefresh) {
        if (fridgeProtocol == FridgeProtocol.ZAJ) {
            when (val result = deps.control.fridgeStatus()) {
                is CallResult.Ok -> {
                    result.value.on?.let { fridgeOn = it }
                    result.value.targetTemperature?.let { fridgeTemp = it }
                    fridgeCurrentTemp = result.value.currentTemperature
                    result.value.thermostat?.let { fridgeThermostat = it }
                    fridgeDuration = result.value.durationMinutes
                }
                is CallResult.Err -> fridgeCurrentTemp = null
            }
            fridgeLoading = false
        }
    }
    // Periodic sensor reads must leave the temperature, timer, and thermostat drafts alone.
    RefreshFridgeTemperature(
        vin = cfg.vin,
        enabled = showFridge && fridgeProtocol == FridgeProtocol.ZAJ && !fridgeLoading && !fridgeSending,
        readTemperature = {
            val result = deps.control.fridgeStatus()
            if (deps.config.current().vin == cfg.vin) {
                (result as? CallResult.Ok)?.value?.currentTemperature
            } else null
        },
        onReading = { fridgeCurrentTemp = it },
    )
    // Use the animated hero when this build includes the model's asset pack.
    val heroFx = remember { Hero3dFx() }
    val savedGrille = cfg.vehicleGrilleOverrides[cfg.vin]
    val grille = savedGrille ?: info?.grilleFinish ?: GrilleFinish.BODY_COLOUR
    val renderKey = model.heroRenderKey(grille)
    val heroPack = remember(ctx, renderKey) { renderKey.takeIf { Hero3dAssets.available(ctx, it) } }
    val appearancePickers: (@Composable () -> Unit)? = if (identifiedModel != null && cfg.vin.isNotBlank()) {
        val vin = cfg.vin
        {
            FlowRow {
                VehiclePaintPicker(identifiedModel, paint, savedPaint) { choice ->
                    deps.config.update { current ->
                        if (current.vin == vin) {
                            val choices = current.vehiclePaintOverrides
                            current.copy(vehiclePaintOverrides = if (choice == null) choices - vin else choices + (vin to choice))
                        } else current
                    }
                }
                if (identifiedModel.key == "009") {
                    VehicleGrillePicker(grille, savedGrille) { choice ->
                        deps.config.update { current ->
                            if (current.vin == vin) {
                                val choices = current.vehicleGrilleOverrides
                                current.copy(vehicleGrilleOverrides = if (choice == null) choices - vin else choices + (vin to choice))
                            } else current
                        }
                    }
                }
            }
        }
    } else null

    // On success also kick a spaced status-refresh burst so the on-screen state (lock/windows/charge/
    // climate…) catches up once the car applies the command, instead of lagging to the next routine
    // poll. Deduped inside the holder: overlapping commands replace the in-flight burst.
    fun fire(label: String, block: suspend () -> CallResult<*>) {
        snackbar(ctx.getString(R.string.vehicle_cmd_progress, label))
        scope.launch {
            when (val r = block()) {
                is CallResult.Ok -> { snackbar(ctx.getString(R.string.vehicle_cmd_ok, label)); deps.vehicleState.refreshAfterCommand() }
                is CallResult.Err -> snackbar(ctx.getString(R.string.vehicle_cmd_fail, label, r.message))
            }
        }
    }
    // Quiet variant for rapid in-modal adjustments (climate cabin: each seat/temp tweak is its own
    // command). No "…"/"✓" spam — success is silent; only a failure surfaces. Avoids the stray
    // "Climate ✓" toasts that landed after the sheet was already closed (debounced/late responses).
    fun fireQuiet(label: String, block: suspend () -> CallResult<*>) {
        scope.launch {
            when (val r = block()) {
                is CallResult.Ok -> deps.vehicleState.refreshAfterCommand()
                is CallResult.Err -> snackbar(ctx.getString(R.string.vehicle_cmd_fail, label, r.message))
            }
        }
    }
    // True from the moment a lock / unlock goes out until its result is back (the Studio slider waits on it).
    var lockBusy by remember { mutableStateOf(false) }
    // BLE-first (confirmed) then cloud fallback, via the shared dispatcher.
    fun door(lockIt: Boolean) {
        val n = if (lockIt) ctx.getString(R.string.vehicle_lock) else ctx.getString(R.string.vehicle_unlock)
        lockBusy = true
        fire(n) { try { deps.vehicleControl.send(if (lockIt) Command.LOCK else Command.UNLOCK) } finally { lockBusy = false } }
    }

    // What the rendered hero car shows. The pack's camera looks at the car's RIGHT-hand side ("near"). Which
    // doors those are depends on the steering side: the cloud config says so when it can
    // (VehicleInfo.rightHandDrive), otherwise we go by the account's country.
    fun isOpen(s: String?) = !s.isNullOrBlank() && s != "0"
    val rhd = info?.rightHandDrive ?: (cfg.countryCode.uppercase() in RHD_COUNTRIES)
    val drv = isOpen(safety?.doorOpenStatusDriver)
    val drvRear = isOpen(safety?.doorOpenStatusDriverRear)
    val pas = isOpen(safety?.doorOpenStatusPassenger)
    val pasRear = isOpen(safety?.doorOpenStatusPassengerRear)
    val heroStatus = Hero3dStatus(
        doorNearFront = if (rhd) drv else pas,
        doorNearRear = if (rhd) drvRear else pasRear,
        doorFarFront = if (rhd) pas else drv,
        doorFarRear = if (rhd) pasRear else drvRear,
        hood = isOpen(safety?.engineHoodOpenStatus),
        tailgate = trunkOpen,
        window = when { windowsVenting -> 0.25f; windowsOpen -> 1f; else -> 0f },
        speedKmh = (speedKmh ?: 0).toFloat(),
        charging = charging,
        soc = (soc ?: 0f) / 100f,
    )

    // Trunk: a DIRECT action (no confirmation sheet), exactly like lock/unlock. When a BLE key session is
    // live the boot is actually POPPED open (CTRL_TRUNK_UNLOCK), so it reads "Open"; a powered tailgate is
    // cloud power-opened (RDU_2) and also reads "Open". A cloud-only, non-powered car can only UNLATCH the
    // boot, so it honestly reads "Unlock". When the boot is already open, a powered tailgate closes it.
    val trunkPowered = caps.tailgate
    val trunkCmd = when {
        trunkOpen && trunkPowered -> Command.TRUNK_LOCK   // powered close
        bleReady -> Command.TRUNK_UNLOCK                  // BLE pops it open
        trunkPowered -> Command.TRUNK_OPEN                // cloud power-open (RDU_2)
        else -> Command.TRUNK_UNLOCK                      // cloud latch release only
    }
    val trunkLabel = when {
        trunkOpen && trunkPowered -> stringResource(R.string.vehicle_label_close)
        bleReady || trunkPowered -> stringResource(R.string.vehicle_label_open)
        else -> stringResource(R.string.vehicle_unlock)
    }
    val trunkHint = stringResource(when {
        trunkOpen && trunkPowered -> R.string.vehicle_trunk_hint_close
        bleReady || trunkPowered -> R.string.vehicle_trunk_hint_open
        else -> R.string.vehicle_trunk_hint_unlock
    })

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        // Persistent-401 / wrong-region banner (only shows after several consecutive auth rejections).
        AuthAlertBanner(deps)
        if (Brand.isStudio) {
            // The Studio look: same data, same commands, same sheets; only the layout is different.
            fun deg(v: String?) = v?.toDoubleOrNull()?.let { ctx.getString(R.string.vehicle_deg, Math.round(it).toString()) }
            Spacer(Modifier.height(4.dp))
            StudioHome(
                StudioHomeState(
                    model = model, paint = paint, loading = info == null,
                    heroPack = heroPack, heroStatus = heroStatus, heroFx = heroFx,
                    soc = soc,
                    range = rangeStr?.let { s -> s.toDoubleOrNull()?.let { Units.distance(it, cfg.distanceUnit) } ?: ctx.getString(R.string.vehicle_range_km, s) },
                    avgConsumption = elec?.avgConsumption?.let { fmt1(it) },
                    locked = locked, lockBusy = lockBusy, charging = charging, plugged = plugged, powerKw = powerKw,
                    phases = elec?.chargePhases, timeToFullMin = elec?.timeToFullyCharged,
                    chargeAmps = wholeOrNull(elec?.dcChargePileIAct) ?: wholeOrNull(elec?.chargeIAct),
                    chargeVolts = wholeOrNull(elec?.dcChargePileUAct) ?: wholeOrNull(elec?.chargeUAct),
                    portOpen = elec?.chargePortOpen == true, chargeLimitPct = cfg.chargeLimitPct,
                    driving = driving, speed = heroSpeed, speedUnit = heroSpeedUnit,
                    acOn = acOn, acHeating = acHeating,
                    cabinTemp = deg(climate?.interiorTemp), outsideTemp = deg(climate?.exteriorTemp),
                    windowsOpen = windowsOpen, windowsVenting = windowsVenting,
                    hasSunroof = caps.sunroof, hasSunshade = caps.sunshade,
                    trunkOpen = trunkOpen, trunkHint = trunkHint,
                    hasFrunk = caps.frunk, hasFridge = caps.fridge, fridgeOn = fridgeOn,
                    tyresKpa = listOf(maint?.tyreStatusDriver, maint?.tyreStatusPassenger, maint?.tyreStatusDriverRear, maint?.tyreStatusPassengerRear),
                    pressureUnit = cfg.pressureUnit,
                    odometer = maint?.odometer?.let { Units.distance(it.toDouble(), cfg.distanceUnit) },
                    lowVoltage = maint?.lowVoltageBattery?.toDouble(),
                    serviceDistance = maint?.distanceToService?.let { Units.distance(it.toDouble(), cfg.distanceUnit) },
                    serviceTime = maint?.daysToService?.let { d -> if (d >= 60) ctx.getString(R.string.vehicle_service_months, d / 30) else ctx.getString(R.string.vehicle_service_days, d) },
                    dataUsedGb = traffic?.usage?.toFloatOrNull(), dataTotalGb = traffic?.total?.toFloatOrNull(), dataLeftGb = traffic?.remain?.toFloatOrNull(),
                ),
                StudioHomeActions(
                    onLockToggle = { door(!locked) },
                    onClimate = { showClimate = true },
                    onCharge = { showCharge = true },
                    onWindows = { showWindows = true },
                    onTrunk = { heroFx.onCommand(scope, trunkCmd); fire(trunkLabel) { deps.vehicleControl.send(trunkCmd) } },
                    onFlash = { heroFx.onCommand(scope, Command.FLASH); fire(ctx.getString(R.string.vehicle_flash)) { deps.vehicleControl.send(Command.FLASH) } },
                    onFlashHonk = { heroFx.onCommand(scope, Command.FLASH_HORN); fire(ctx.getString(R.string.vehicle_action_locate)) { deps.vehicleControl.send(Command.FLASH_HORN) } },
                    onFrunk = { heroFx.onCommand(scope, Command.FRONT_TRUNK); fire(ctx.getString(R.string.vehicle_frunk)) { deps.vehicleControl.send(Command.FRONT_TRUNK) } },
                    onFridge = ::openFridge,
                    // Same command and the same remembered value as the limit control in the charging sheet.
                    onChargeLimit = { pct ->
                        fire(ctx.getString(R.string.vehicle_action_charge)) {
                            deps.control.send(Command.SET_CHARGE_SOC, listOf(ServiceParameter("soc", (pct * 10).toString())))
                        }
                        deps.config.update { it.copy(chargeLimitPct = pct) }
                    },
                ),
                appearancePickers = appearancePickers,
            )
        } else {
        // The animated rendered car replaces the static hero card when its asset pack is bundled.
        // Everything else keeps the classic hero.
        if (heroPack != null && info != null) {
            Box {
                Hero3d(heroPack, paint.color, heroStatus, heroFx)
                if (driving) HeroSpeedBadge(heroSpeed, heroSpeedUnit, Modifier.align(Alignment.TopEnd).padding(end = 20.dp))
            }
        } else Hero(model, paint, charging, soc, powerKw, driving = driving, speedNum = heroSpeed,
            speedUnit = heroSpeedUnit, loading = info == null, showPaintLabel = appearancePickers == null)
        appearancePickers?.invoke()

        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            StatItem(stringResource(R.string.vehicle_stat_central_lock), if (locked) stringResource(R.string.vehicle_status_locked) else stringResource(R.string.vehicle_status_unlocked), if (locked) Brand.good else Brand.energy, Modifier.weight(1f))
            StatItem(stringResource(R.string.vehicle_stat_battery), soc?.let { ctx.getString(R.string.vehicle_pct, fmt(it)) } ?: dash, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            StatItem(stringResource(R.string.vehicle_stat_range), rangeStr?.let { s -> s.toDoubleOrNull()?.let { Units.distance(it, cfg.distanceUnit) } ?: ctx.getString(R.string.vehicle_range_km, s) } ?: dash, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            // Live average energy consumption (ElectricStatusVo.averPowerConsumption); unit is the
            // car's own — assume kWh/100km. "Ø" = average (compact so the label stays on ONE line in
            // the narrow 1/4-width stat column, instead of wrapping like "Avg · kWh/100km" did).
            StatItem(stringResource(R.string.vehicle_stat_avg_consumption), elec?.avgConsumption?.let { fmt1(it) } ?: dash, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        }
        Divider()

        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Quick actions - a 4-column grid that REFLOWS. Only supported tiles are emitted (per-VIN
            // capabilities: fridge/frunk drop out when absent), then packed left-to-right into rows of
            // 4 so there are no holes. A short final row is centred (half-weight spacers on each side)
            // so its tiles keep the same 1/4 width instead of stretching. Actuating tiles route through
            // deps.vehicleControl (BLE-first, cloud fallback). Trunk is ALWAYS shown; its sheet offers
            // Open/Close on a powered tailgate, else latch unlock/lock, and reflects live state.
            val tiles = buildList<@Composable RowScope.() -> Unit> {
                add { Ctl(if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen, if (locked) stringResource(R.string.vehicle_status_locked) else stringResource(R.string.vehicle_status_unlocked),
                    tint = if (locked) Brand.good else Brand.energy, active = true, modifier = Modifier.weight(1f)) { door(!locked) } }
                add { Ctl(climateIcon, stringResource(R.string.vehicle_climate), tint = climateTint, active = acOn, modifier = Modifier.weight(1f)) { showClimate = true } }
                // Always open the sheet — charge limit, battery pre-conditioning (a PRE-charge action)
                // and the charge-port control all live there, so it must be reachable when unplugged too.
                add { ChargeCtl(charging, plugged, soc, powerKw, elec?.chargePhases, elec?.timeToFullyCharged, Modifier.weight(1f)) { showCharge = true } }
                add { Ctl(windowIcon, windowLabel, tint = windowTint, active = windowsOpen, modifier = Modifier.weight(1f)) { showWindows = true } }
                // Combined locator: the ONE signal action the key session can fire directly (DK 0x03 =
                // flash + honk together), so it's BLE-first (instant in range) with cloud fallback.
                // Flash-only has NO BLE opcode, so it always goes via the cloud. (There is no honk-only
                // action — the car only supports flash-only and flash+honk together.)
                add { Ctl(Icons.Filled.Campaign, stringResource(R.string.vehicle_tile_flash_honk), modifier = Modifier.weight(1f)) { heroFx.onCommand(scope, Command.FLASH_HORN); fire(ctx.getString(R.string.vehicle_action_locate)) { deps.vehicleControl.send(Command.FLASH_HORN) } } }
                add { Ctl(Icons.Filled.FlashOn, stringResource(R.string.vehicle_flash), modifier = Modifier.weight(1f)) { heroFx.onCommand(scope, Command.FLASH); fire(ctx.getString(R.string.vehicle_flash)) { deps.vehicleControl.send(Command.FLASH) } } }
                // Trunk: one tap, no sheet; what it does is worked out above (trunkCmd / trunkLabel).
                add {
                    Ctl(Icons.Filled.Luggage, trunkLabel, tint = Brand.energy, active = trunkOpen, modifier = Modifier.weight(1f)) {
                        heroFx.onCommand(scope, trunkCmd)
                        fire(trunkLabel) { deps.vehicleControl.send(trunkCmd) }
                    }
                }
                if (caps.fridge) add { Ctl(Icons.Filled.Kitchen, stringResource(R.string.vehicle_fridge), tint = Brand.accent, active = fridgeOn, modifier = Modifier.weight(1f), onClick = ::openFridge) }
                if (caps.frunk) add { Ctl(Icons.Filled.Inventory2, stringResource(R.string.vehicle_frunk), modifier = Modifier.weight(1f)) { heroFx.onCommand(scope, Command.FRONT_TRUNK); fire(ctx.getString(R.string.vehicle_frunk)) { deps.vehicleControl.send(Command.FRONT_TRUNK) } } }
            }
            tiles.chunked(4).forEach { rowTiles ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val pad = (4 - rowTiles.size) / 2f     // centre a short final row without stretching its tiles
                    if (pad > 0f) Spacer(Modifier.weight(pad))
                    rowTiles.forEach { tile -> tile() }
                    if (pad > 0f) Spacer(Modifier.weight(pad))
                }
            }
        }

        // tyres — real values: MaintenanceStatusVo.tyreStatus* is pressure in kPa.
        SectionLabel(ctx.getString(R.string.vehicle_tyre_pressure, Units.pressureSuffix(cfg.pressureUnit)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tyre(stringResource(R.string.vehicle_pos_front_l), maint?.tyreStatusDriver, cfg.pressureUnit, Modifier.weight(1f)); Tyre(stringResource(R.string.vehicle_pos_front_r), maint?.tyreStatusPassenger, cfg.pressureUnit, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tyre(stringResource(R.string.vehicle_pos_rear_l), maint?.tyreStatusDriverRear, cfg.pressureUnit, Modifier.weight(1f)); Tyre(stringResource(R.string.vehicle_pos_rear_r), maint?.tyreStatusPassengerRear, cfg.pressureUnit, Modifier.weight(1f))
        }

        // Connectivity data plan (eSIM "traffic volume"). The car reports total/usage/remain
        // already in GB (strings). Shown only when the account/region returns it.
        traffic?.let { tr ->
            val used = tr.usage?.toFloatOrNull()
            val total = tr.total?.toFloatOrNull()
            val remain = tr.remain?.toFloatOrNull()
            if (used != null || total != null || remain != null) {
                fun gb(v: Float?) = v?.let { ctx.getString(R.string.vehicle_gb, "%.1f".format(it)) } ?: dash
                SectionLabel(stringResource(R.string.vehicle_section_connectivity))
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatItem(stringResource(R.string.vehicle_stat_used), gb(used), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    StatItem(stringResource(R.string.vehicle_stat_total), gb(total), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    StatItem(stringResource(R.string.vehicle_stat_remaining), gb(remain),
                        if (remain != null && remain < 1f) Brand.energy else Brand.good, Modifier.weight(1f))
                }
            }
        }

        // Vehicle stats - odometer, next scheduled service (distance + time), and the 12 V auxiliary
        // battery. All from maintenanceStatus in the live status; shown only when the car reports them.
        maint?.let { m ->
            val odo = m.odometer?.let { Units.distance(it.toDouble(), cfg.distanceUnit) }
            val svcKm = m.distanceToService?.let { Units.distance(it.toDouble(), cfg.distanceUnit) }
            val svcTime = m.daysToService?.let { d -> if (d >= 60) ctx.getString(R.string.vehicle_service_months, d / 30) else ctx.getString(R.string.vehicle_service_days, d) }
            val lvBatt = m.lowVoltageBattery
            val volts = lvBatt?.let { ctx.getString(R.string.vehicle_volts, "%.1f".format(it)) }
            if (odo != null || svcKm != null || svcTime != null || volts != null) {
                SectionLabel(stringResource(R.string.vehicle_section_vehicle))
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatItem(stringResource(R.string.vehicle_stat_odometer), odo ?: dash, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    // 12 V rests ~12.4-12.8 V (higher while the DC-DC is charging it); warn under ~11.9 V,
                    // where a weak/flat aux battery can leave the car unable to wake or start.
                    StatItem(stringResource(R.string.vehicle_stat_12v), volts ?: dash,
                        if (lvBatt != null && lvBatt < 11.9) Brand.energy else Brand.good,
                        Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatItem(stringResource(R.string.vehicle_stat_service_in), svcKm ?: dash, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    StatItem(stringResource(R.string.vehicle_stat_service_due), svcTime ?: dash, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                }
            }
        }
        }   // classic look
    }

    if (showCharge) ChargeSheet(status, soc, powerKw, charging, plugged, elec,
        initialLimitPct = cfg.chargeLimitPct,
        devMode = cfg.devMode,
        range = rangeStr?.let { s -> s.toDoubleOrNull()?.let { Units.distance(it, cfg.distanceUnit) } ?: ctx.getString(R.string.vehicle_range_km, s) },
        onCmd = { c, extra -> fire(ctx.getString(R.string.vehicle_action_charge)) { deps.control.send(c, extra) } },
        onLimitSet = { pct -> deps.config.update { it.copy(chargeLimitPct = pct) } },
        onDismiss = { showCharge = false })
    if (showClimate) ClimateSheet(status?.additionalVehicleStatus?.climateStatus,
        initialTemp = targetTemp, showSeatCool = caps.seatCool, showRearSeatCool = caps.rearSeatCool,
        onTempChange = { t -> targetTemp = t; writeTargetTemp(ctx, t) },
        onCmd = { c, extra -> fireQuiet(ctx.getString(R.string.vehicle_climate)) { deps.control.send(c, extra) } }, onDismiss = { showClimate = false })
    // Window/trunk actions close the sheet first, THEN fire — the snackbar host lives behind the modal
    // sheet, so a toast raised while the sheet is open isn't visible until it's dismissed.
    if (showWindows) WindowsSheet(
        sunroof = caps.sunroof, sunshade = caps.sunshade,
        windowsOpen = windowsOpen, windowsVenting = windowsVenting, sunroofOpen = climate?.sunroofOpen == true,
        onCmd = { c, label -> showWindows = false; heroFx.onCommand(scope, c); fire(label) { deps.vehicleControl.send(c) } },
        onDismiss = { showWindows = false })
    if (showFridge && fridgeProtocol != null) FridgeSheet(
        isOn = fridgeOn,
        initialTemp = fridgeTemp,
        temperatureLimits = fridgeTemperatureLimits,
        currentTemp = fridgeCurrentTemp,
        showCurrentTemp = fridgeProtocol == FridgeProtocol.ZAJ,
        initialThermostat = fridgeThermostat,
        showThermostat = fridgeProtocol == FridgeProtocol.ZAE || caps.fridgeThermostat,
        durationMinutes = if (fridgeProtocol == FridgeProtocol.ZAJ) {
            fridgeTimerDraft.takeUnless { fridgeOn } ?: fridgeDuration ?: DEFAULT_FRIDGE_DURATION_MINUTES
        } else null,
        busy = fridgeLoading || fridgeSending,
        error = fridgeError,
        onTimerDraft = { fridgeTimerDraft = it },
        onTempChange = { temp ->
            if (fridgeProtocol == FridgeProtocol.ZAE) writeFridgeTemp(ctx, temp)
        },
        onCmd = { on, temp, thermostat, duration ->
            if (!fridgeLoading && !fridgeSending) {
                fridgeSending = true
                fridgeError = null
                val fridgeVin = cfg.vin
                scope.launch {
                    try {
                        if (deps.config.current().vin != fridgeVin) return@launch
                        val result = deps.control.sendFridge(
                            fridgeProtocol, on, temp, thermostat, duration, fridgeTemperatureLimits,
                        )
                        if (deps.config.current().vin != fridgeVin) return@launch
                        when (result) {
                            is CallResult.Ok -> {
                                fridgeOn = on
                                fridgeTemp = temp
                                fridgeThermostat = thermostat
                                if (on && duration != null) {
                                    fridgeDuration = duration
                                    fridgeTimerDraft = null
                                }
                                if (fridgeProtocol == FridgeProtocol.ZAE) writeFridgeOn(ctx, on)
                            }
                            is CallResult.Err -> fridgeError = result.message
                        }
                    } finally {
                        fridgeSending = false
                    }
                }
            }
        },
        onDismiss = { showFridge = false })
}

/**
 * Calm banner shown when the online heartbeat keeps getting a 401 / 079020 "Invalid token" - almost
 * always the WRONG region selected (see [com.openzeekr.app.remote.AuthAlertState]). Hidden until a run
 * of consecutive rejections, so a single blip never flashes it. Offers a one-tap "Re-check now" that
 * wakes the heartbeat loop immediately; the banner clears itself the moment auth succeeds again.
 */
@Composable
private fun AuthAlertBanner(deps: Deps) {
    val alert by deps.authAlert.state.collectAsState()
    var rechecking by remember { mutableStateOf(false) }
    // Drop the "re-checking" spinner once the alert state changes - i.e. the triggered heartbeat came
    // back (success clears the banner; a fresh rejection bumps consecutiveFailures). Either re-enables
    // the button so the user isn't stuck on a disabled spinner after a failed re-check. Declared BEFORE
    // the early-return so it still resets when a success hides the banner.
    LaunchedEffect(alert) { rechecking = false }
    if (!alert.showBanner) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(14.dp)).background(Brand.crit.copy(alpha = 0.14f))
            .border(1.dp, Brand.crit.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, null, tint = Brand.crit, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.vehicle_auth_banner_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(stringResource(R.string.vehicle_auth_banner_body), color = Brand.muted, fontSize = 12.sp)
        }
        Button(
            onClick = { rechecking = true; deps.requestAuthRecheck() },
            enabled = !rechecking,
            colors = if (Brand.isStudio) ButtonDefaults.buttonColors(containerColor = Brand.crit, contentColor = Brand.onCrit)
                else ButtonDefaults.buttonColors(containerColor = Brand.crit),
        ) {
            if (rechecking) CircularProgressIndicator(Modifier.size(16.dp), color = if (Brand.isStudio) Brand.onCrit else Color.White, strokeWidth = 2.dp)
            else Text(stringResource(R.string.vehicle_auth_recheck), fontSize = 13.sp)
        }
    }
}

@Composable
private fun Hero(
    model: CarModel, paint: PaintColor, charging: Boolean, soc: Float?, powerKw: Double?,
    driving: Boolean = false, speedNum: Int? = null, speedUnit: String = "km/h", loading: Boolean = false,
    showPaintLabel: Boolean = true,
) {
    val trans = rememberInfiniteTransition(label = "charge")
    val breathe by trans.animateFloat(0.04f, 0.24f, infiniteRepeatable(tween(2400), RepeatMode.Reverse), label = "breathe")
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
            // While identity is still loading (info == null) the model/paint default to a placeholder
            // (7GT / Mystic Lilac); use a neutral card + spinner so we never flash that wrong car.
            .height(196.dp).clip(RoundedCornerShape(22.dp))
            .background(if (loading) SolidColor(Brand.surface2) else Brand.paintCard(paint.color)),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(34.dp).align(Alignment.Center), color = Brand.muted, strokeWidth = 3.dp)
            Row(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.vehicle_loading), color = Brand.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
            return@Box
        }
        if (charging) Box(Modifier.matchParentSize().background(Brand.energy.copy(alpha = breathe)))
        // Stock press render (white car) on the paint-tinted card.
        val bmp = rememberAssetBitmap(model.renderAsset)
        if (bmp != null) Image(bitmap = bmp, contentDescription = model.displayName,
            modifier = Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 4.dp).aspectRatio(16f / 8f))
        if (showPaintLabel) {
            Row(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(13.dp).clip(CircleShape).background(paint.color))
                Text(paint.name, color = Color.White.copy(alpha = .92f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // Being driven: a live-speed badge in the top-right corner (falls back to a "Driving" chip when the
        // car is on but not reporting a road speed). Distinguishes an in-use car from a parked/idle one.
        if (driving) HeroSpeedBadge(speedNum, speedUnit, Modifier.align(Alignment.TopEnd).padding(12.dp))
        if (charging && soc != null) {
            val phase by trans.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "soc")
            val shimmer = Brush.linearGradient(
                0f to Brand.energy.copy(alpha = .55f), 0.5f to Color.White.copy(alpha = .85f), 1f to Brand.energy.copy(alpha = .55f),
                start = Offset(-160f + phase * 320f, 0f), end = Offset(phase * 320f, 0f), tileMode = TileMode.Mirror)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .10f))) {
                Box(Modifier.fillMaxWidth(soc / 100f).height(4.dp).background(shimmer))
            }
        }
    }
}

/** Live-speed badge shown on the hero while the car is being driven (a "Driving" chip when no speed is reported). */
@Composable
internal fun HeroSpeedBadge(speedNum: Int?, speedUnit: String, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = .38f)).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (speedNum != null) {
            Text("$speedNum", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(speedUnit, color = Color.White.copy(alpha = .85f), fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 3.dp))
        } else {
            Text(stringResource(R.string.vehicle_driving), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun StatItem(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // Value must stay on ONE line - shrink to fit the (1/N-width) column instead of wrapping
        // ("Locke\nd", "578\nkm") on large display-size / font-scale phones.
        AutoSizeText(value, color = color, maxFontSize = 19.sp, minFontSize = 12.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
        // Long labels ("Central lock", "Ø kWh/100km") may take two lines, but centred and capped so
        // they never push the layout around.
        Text(label, color = Brand.muted, fontSize = 11.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Ctl(icon: ImageVector, label: String, tint: Color = MaterialTheme.colorScheme.onSurface,
                active: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(60.dp).clip(CircleShape)
            .background(if (active) tint.copy(alpha = .16f) else Brand.surface2)
            .border(1.dp, if (active) tint else Brand.line, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (active) tint else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
        }
        // Tile caption: allow two centred lines, capped, so "Charge & more" doesn't overflow its column
        // on a narrow / large-display phone.
        Text(label, color = Brand.muted, fontSize = 11.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp, modifier = Modifier.fillMaxWidth())
    }
}

/** "6.4 kW · 3-phase" (or just "6.4 kW" when the phase count is unknown / DC), or null when no power. */
internal fun chargePowerLabel(context: Context, powerKw: Double?, phases: Int?): String? =
    powerKw?.let { context.getString(R.string.vehicle_charge_power_kw, fmt1(it)) + (phases?.let { p -> context.getString(R.string.vehicle_charge_phase_suffix, p) } ?: "") }

@Composable
private fun ChargeCtl(
    charging: Boolean, plugged: Boolean, soc: Float?, powerKw: Double?, phases: Int? = null,
    timeToFullMin: Int? = null, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val context = LocalContext.current
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
            if (charging && soc != null) {
                Canvas(Modifier.size(60.dp)) {
                    val sw = 4.dp.toPx()
                    drawArc(Color.White.copy(alpha = .13f), -90f, 360f, false, style = Stroke(sw, cap = StrokeCap.Round))
                    drawArc(Brand.energy, -90f, 360f * (soc / 100f), false, style = Stroke(sw, cap = StrokeCap.Round))
                }
            } else {
                Box(Modifier.size(60.dp).clip(CircleShape).background(Brand.surface2).border(1.dp, Brand.line, CircleShape))
            }
            Icon(Icons.Filled.Bolt.takeIf { charging } ?: Icons.Filled.Power, stringResource(R.string.vehicle_charging),
                tint = if (charging) Brand.energy else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(if (charging) 18.dp else 24.dp))
        }
        Text(
            // Idle label hints that the sheet holds ALL the charge settings (limit, scheduled charging,
            // battery pre-conditioning, port open/close), which users missed under the bare "Charge port".
            when { charging -> chargePowerLabel(context, powerKw, phases) ?: stringResource(R.string.vehicle_charging); plugged -> stringResource(R.string.vehicle_status_plugged_in); else -> stringResource(R.string.vehicle_charge_and_more) },
            // Match the lightning-bolt colour while charging (energy amber); muted otherwise.
            color = if (charging) Brand.energy else Brand.muted, fontSize = 11.sp, textAlign = TextAlign.Center,
        )
        // Live countdown to a full/limited charge, ticking down under the bolt (car reports minutes).
        if (charging) chargeCountdown(timeToFullMin)?.let {
            Text(stringResource(R.string.vehicle_time_to_full, it), color = Brand.energy, fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        }
    }
}

/**
 * A local countdown string for the remaining charge time. Anchors on the car's [totalMinutes]
 * estimate and ticks down every second until the next status poll re-anchors it. Shows "H:MM" over
 * an hour (updates each minute) and "M:SS" under an hour (visibly ticks). null when not charging /
 * no estimate.
 */
@Composable
internal fun chargeCountdown(totalMinutes: Int?): String? {
    if (totalMinutes == null || totalMinutes <= 0) return null
    val anchorMs = remember(totalMinutes) { System.currentTimeMillis() }
    var now by remember(totalMinutes) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(totalMinutes) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val remaining = (totalMinutes * 60L - (now - anchorMs) / 1000L).coerceAtLeast(0L)
    val h = remaining / 3600; val m = (remaining % 3600) / 60; val s = remaining % 60
    return if (h > 0) stringResource(R.string.vehicle_countdown_hours, "%d:%02d".format(h, m)) else "%d:%02d".format(m, s)
}

@Composable
private fun Tyre(pos: String, kpa: String?, unit: String, modifier: Modifier = Modifier) {
    val kpaV = kpa?.toDoubleOrNull()
    val warn = kpaV != null && kpaV < 220.0   // < ~2.2 bar
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
        .padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(pos, color = Brand.muted, fontSize = 11.sp)
        Text(kpaV?.let { Units.pressure(it, unit) } ?: stringResource(R.string.vehicle_dash), color = if (warn) Brand.energy else MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** A reading such as "15.6" as a whole number, or null when it is missing, unreadable or not above zero. */
private fun wholeOrNull(v: String?): Int? = v?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { kotlin.math.round(it).toInt() }

/** AC charge-current setpoint bounds (amps): min 5 A, max 32 A = the car's onboard AC ceiling
 *  (~22 kW 3-phase, 32 A/phase). Same in EU and AU/NZ (230 V / 400 V). Reuses the shared [StepBtn]. */
private const val AC_CURRENT_MIN = 5
private const val AC_CURRENT_MAX = 32

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChargeSheet(
    status: VehicleStatusBean?, soc: Float?, powerKw: Double?,
    charging: Boolean, plugged: Boolean, elec: ElectricStatusVo?,
    initialLimitPct: Int = 80,
    devMode: Boolean = false,
    /** Range in the user's unit (Studio look). */
    range: String? = null,
    onCmd: (Command, List<ServiceParameter>) -> Unit,
    onLimitSet: (Int) -> Unit = {}, onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState()
    val context = LocalContext.current
    val dash = stringResource(R.string.vehicle_dash)
    val portOpen = elec?.chargePortOpen == true
    // Seed from the last-set value (the car has no reliable limit-read endpoint — see config).
    var limit by remember { mutableStateOf(initialLimitPct.toFloat().coerceIn(50f, 100f)) }
    if (Brand.isStudio) {
        // Same state and the same commands as the classic sheet below; only the layout differs.
        var amps by remember(elec?.acSettingCurrent, elec?.chargeIAct) {
            val seed = elec?.acSettingCurrent?.toIntOrNull()
                ?: elec?.chargeIAct?.toDoubleOrNull()?.let { kotlin.math.round(it).toInt() }
                ?: 16
            mutableStateOf(seed.coerceIn(AC_CURRENT_MIN, AC_CURRENT_MAX))
        }
        StudioSheet(onDismiss, stringResource(R.string.vehicle_charging), trailing = {
            StudioPill(
                stringResource(when { charging -> R.string.vehicle_charging; plugged -> R.string.vehicle_status_plugged_in; else -> R.string.vehicle_status_unplugged }),
                when { charging -> Brand.energy; plugged -> Brand.accent; else -> Brand.muted },
            )
        }) {
            StudioChargeBody(
                StudioChargeState(
                    soc = soc, range = range, charging = charging, plugged = plugged, powerKw = powerKw, phases = elec?.chargePhases,
                    amps = wholeOrNull(elec?.dcChargePileIAct) ?: wholeOrNull(elec?.chargeIAct),
                    volts = wholeOrNull(elec?.dcChargePileUAct) ?: wholeOrNull(elec?.chargeUAct),
                    timeToFullMin = elec?.timeToFullyCharged, limitPct = limit.roundToInt(),
                    preheatOn = elec?.hvBatteryPreHeatingActive == true, portOpen = portOpen, devMode = devMode,
                    carAmpsLine = elec?.acSettingCurrent?.let { context.getString(R.string.vehicle_car_reports_amps, it) }
                        ?: stringResource(R.string.vehicle_car_reports_not_set),
                    setAmps = amps, ampsMin = AC_CURRENT_MIN, ampsMax = AC_CURRENT_MAX,
                ),
                StudioChargeActions(
                    onLimit = { pct ->
                        limit = pct.toFloat()
                        onCmd(Command.SET_CHARGE_SOC, listOf(ServiceParameter("soc", (pct * 10).toString())))
                        onLimitSet(pct)
                    },
                    onPreheat = { on -> onCmd(if (on) Command.BATTERY_PREHEAT_ON else Command.BATTERY_PREHEAT_OFF, emptyList()) },
                    onPortOpen = { onCmd(Command.CHARGE_LID_OPEN, emptyList()) },
                    onPortClose = { onCmd(Command.CHARGE_LID_CLOSE, emptyList()) },
                    onAmpsDown = { amps = (amps - 1).coerceAtLeast(AC_CURRENT_MIN) },
                    onAmpsUp = { amps = (amps + 1).coerceAtMost(AC_CURRENT_MAX) },
                    onSetAmps = { onCmd(Command.SET_CHARGE_CURRENT, listOf(ServiceParameter("rcs.ac.current", amps.toString()))) },
                    onStart = { onCmd(Command.CHARGING_ON, emptyList()) },
                    onStop = { onCmd(Command.CHARGING_OFF, emptyList()) },
                ),
            )
        }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 22.dp).padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.vehicle_charging), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(soc?.let { context.getString(R.string.vehicle_pct, fmt(it)) } ?: dash, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Column(horizontalAlignment = Alignment.End) {
                    Text(if (charging) (chargePowerLabel(context, powerKw, elec?.chargePhases) ?: stringResource(R.string.vehicle_charging)) else if (plugged) stringResource(R.string.vehicle_status_plugged_in) else stringResource(R.string.vehicle_status_unplugged),
                        color = if (charging) Brand.energy else Brand.muted, fontWeight = FontWeight.SemiBold)
                    status?.additionalVehicleStatus?.electricVehicleStatus?.distanceToEmptyOnBatteryOnly?.let { Text(stringResource(R.string.vehicle_km_range, it), color = Brand.muted, fontSize = 12.sp) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.vehicle_charge_limit_target), fontWeight = FontWeight.SemiBold); Text(context.getString(R.string.vehicle_pct, limit.roundToInt().toString()), color = Brand.muted, fontWeight = FontWeight.SemiBold)
            }
            // Full 0–100 scale so the fill reads as the ACTUAL target % (an 80% limit fills 80% of
            // the bar), but dragging is clamped to ≥50 — the 0–50 region is a fixed floor you can't
            // set below, marked with a tick at 50%. steps=19 → 5% snapping across the whole range.
            Slider(value = limit, onValueChange = { limit = it.coerceAtLeast(50f) }, valueRange = 0f..100f, steps = 19,
                // soc is TENTHS of a percent (stock: 90.3% = "903", 94.9% = "949"). Send pct×10.
                // roundToInt (not toInt) because a snapped stop lands on a float a hair below the integer
                // (the 90% stop is 89.9999f), and truncation would charge to 89/59 instead of 90/60. (#46)
                onValueChangeFinished = {
                    val pct = limit.roundToInt()
                    onCmd(Command.SET_CHARGE_SOC, listOf(ServiceParameter("soc", (pct * 10).toString())))
                    onLimitSet(pct) // remember it so the slider shows this next open
                },
                colors = SliderDefaults.colors(thumbColor = Brand.good, activeTrackColor = Brand.good),
                // Slim, green track. Fill fraction = limit/100 (absolute %), so thumb (positioned by
                // the 0–100 value) and fill edge coincide. The tick at 50% shows the min floor.
                thumb = { Box(Modifier.size(15.dp).clip(CircleShape).background(Brand.good)) },
                track = {
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Brand.line)) {
                        Box(Modifier.fillMaxWidth((limit / 100f).coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(Brand.good))
                        // Min-floor marker at 50% — a dark tick that pokes through the fill.
                        Box(Modifier.fillMaxWidth(0.5f), contentAlignment = Alignment.CenterEnd) {
                            Box(Modifier.size(width = 2.dp, height = 10.dp).background(MaterialTheme.colorScheme.surface))
                        }
                    }
                })
            // AC charge-current (amps) limit - DEV-ONLY. Proven a car-side gate: even the stock app (exact
            // same rcs.ac.current body) times out and the amp never changes on the EU 7GT (VehicleCapability
            // acRange="0" = no remote AC-current control). Kept behind developer mode for cars/markets that
            // expose acRange>0. Range 5..32 A; seed = acSettingCurrent set-point, else live chargeIAct, else 16.
            if (devMode) {
                var current by remember(elec?.acSettingCurrent, elec?.chargeIAct) {
                    val seed = elec?.acSettingCurrent?.toIntOrNull()
                        ?: elec?.chargeIAct?.toDoubleOrNull()?.let { kotlin.math.round(it).toInt() }
                        ?: 16
                    mutableStateOf(seed.coerceIn(AC_CURRENT_MIN, AC_CURRENT_MAX))
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.vehicle_ac_current_title), fontWeight = FontWeight.SemiBold)
                        Text(elec?.acSettingCurrent?.let { context.getString(R.string.vehicle_car_reports_amps, it) } ?: stringResource(R.string.vehicle_car_reports_not_set),
                            color = Brand.muted, fontSize = 11.5.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StepBtn(stringResource(R.string.vehicle_step_minus)) { current = (current - 1).coerceAtLeast(AC_CURRENT_MIN) }
                        Text(stringResource(R.string.vehicle_amps, current), fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.widthIn(min = 44.dp), textAlign = TextAlign.Center)
                        StepBtn(stringResource(R.string.vehicle_step_plus)) { current = (current + 1).coerceAtMost(AC_CURRENT_MAX) }
                    }
                }
                PrimaryButton(stringResource(R.string.vehicle_set_charge_current, current), Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    onCmd(Command.SET_CHARGE_CURRENT, listOf(ServiceParameter("rcs.ac.current", current.toString())))
                }
            }

            SheetToggleRow(stringResource(R.string.vehicle_batt_temp_title), stringResource(R.string.vehicle_batt_temp_subtitle),
                checked = elec?.hvBatteryPreHeatingActive == true) { on ->
                onCmd(if (on) Command.BATTERY_PREHEAT_ON else Command.BATTERY_PREHEAT_OFF, emptyList())
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.vehicle_charge_port), fontWeight = FontWeight.SemiBold)
                Text(if (portOpen) stringResource(R.string.vehicle_label_open) else stringResource(R.string.vehicle_label_closed), color = if (portOpen) Brand.good else Brand.muted, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(stringResource(R.string.vehicle_open_port), Modifier.weight(1f), enabled = !portOpen, tint = Brand.good) { onCmd(Command.CHARGE_LID_OPEN, emptyList()) }
                GhostButton(stringResource(R.string.vehicle_close_port), Modifier.weight(1f), enabled = portOpen) { onCmd(Command.CHARGE_LID_CLOSE, emptyList()) }
            }
            if (charging) GhostButton(stringResource(R.string.vehicle_stop_charging), Modifier.fillMaxWidth().padding(top = 12.dp), tint = Brand.crit) { onCmd(Command.CHARGING_OFF, emptyList()) }
            else PrimaryButton(stringResource(R.string.vehicle_start_charging), Modifier.fillMaxWidth().padding(top = 12.dp)) { onCmd(Command.CHARGING_ON, emptyList()) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WindowsSheet(
    sunroof: Boolean, sunshade: Boolean,
    windowsOpen: Boolean, windowsVenting: Boolean, sunroofOpen: Boolean,
    onCmd: (Command, String) -> Unit, onDismiss: () -> Unit,
) {
    if (Brand.isStudio) {
        StudioWindowsSheet(sunroof, sunshade, windowsOpen, windowsVenting, sunroofOpen, onCmd, onDismiss)
        return
    }
    val sheet = rememberModalBottomSheetState()
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 22.dp).padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.vehicle_label_windows), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(when { windowsVenting -> stringResource(R.string.vehicle_status_venting); windowsOpen -> stringResource(R.string.vehicle_label_open); else -> stringResource(R.string.vehicle_label_closed) },
                    color = if (windowsOpen) Brand.energy else Brand.muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Filled = the current state (from winPos%): fully-down → Open, cracked → Vent, else Close.
                StateBtn(stringResource(R.string.vehicle_label_open), active = windowsOpen && !windowsVenting, Modifier.weight(1f)) { onCmd(Command.WINDOW_OPEN, context.getString(R.string.vehicle_cmd_windows_open)) }
                StateBtn(stringResource(R.string.vehicle_label_vent), active = windowsVenting, Modifier.weight(1f)) { onCmd(Command.WINDOW_VENT, context.getString(R.string.vehicle_cmd_windows_vent)) }
                StateBtn(stringResource(R.string.vehicle_label_close), active = !windowsOpen, Modifier.weight(1f), tint = Brand.good) { onCmd(Command.WINDOW_CLOSE, context.getString(R.string.vehicle_cmd_windows_close)) }
            }
            if (sunroof) {
                Text(stringResource(R.string.vehicle_sunroof), color = Brand.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StateBtn(stringResource(R.string.vehicle_label_open), active = sunroofOpen, Modifier.weight(1f)) { onCmd(Command.SUNROOF_OPEN, context.getString(R.string.vehicle_cmd_sunroof_open)) }
                    StateBtn(stringResource(R.string.vehicle_label_close), active = !sunroofOpen, Modifier.weight(1f), tint = Brand.good) { onCmd(Command.SUNROOF_CLOSE, context.getString(R.string.vehicle_cmd_sunroof_close)) }
                }
            }
            if (sunshade) {
                // Stock's English label for the sunshade (res sunshade_name) is "Sun-shield".
                Text(stringResource(R.string.vehicle_sunshade), color = Brand.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton(stringResource(R.string.vehicle_label_open), Modifier.weight(1f)) { onCmd(Command.SUNSHADE_OPEN, context.getString(R.string.vehicle_cmd_sunshade_open)) }
                    GhostButton(stringResource(R.string.vehicle_label_close), Modifier.weight(1f), tint = Brand.good) { onCmd(Command.SUNSHADE_CLOSE, context.getString(R.string.vehicle_cmd_sunshade_close)) }
                }
            }
        }
    }
}

/** Ghost button that becomes a filled PrimaryButton when it represents the current state. */
@Composable
private fun StateBtn(text: String, active: Boolean, modifier: Modifier = Modifier, tint: Color = Brand.accent, onClick: () -> Unit) {
    if (active) PrimaryButton(text, modifier, tint = tint, onClick = onClick)
    else GhostButton(text, modifier, tint = tint, onClick = onClick)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClimateSheet(
    climate: ClimateStatusVo?,
    initialTemp: Double,
    showSeatCool: Boolean,
    // Rear vent is gated separately: the 7GT Privilege has front ventilation (Seat Pack) but heat-only
    // rear seats, and the capability API advertises rear vent only when it's actually fitted.
    showRearSeatCool: Boolean,
    onTempChange: (Double) -> Unit,
    onCmd: (Command, List<ServiceParameter>) -> Unit,
    onDismiss: () -> Unit,
) {
    // skipPartiallyExpanded → the sheet opens FULL height, so the whole cabin + the temperature bar
    // are visible at once (no half-height stop that hides the controls behind a swipe).
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Target A/C temperature (°C): the car doesn't report the setpoint (only interiorTemp), so seed
    // from the remembered value and persist changes via [onTempChange] (used by the home glyph too).
    var temp by remember { mutableStateOf(initialTemp) }
    // A/C ON + temperature as ONE explicit ZAF command (no reliance on AC_ON's base params + dedup).
    // WIRE value MUST be dot-decimal ("21.6"): the car rejects a locale comma ("21,6") — so format
    // AC.temp with Locale.US (fmt1 stays locale-aware, but only for on-screen display).
    fun acOnParams() = listOf(
        ServiceParameter("AC", "true"),
        ServiceParameter("AC.temp", String.format(java.util.Locale.US, "%.1f", temp)),
        ServiceParameter("AC.duration", "15"),
    )
    // Debounce the setpoint: −/+ update `temp` instantly for the readout but only send ONE ZAF
    // command ~600 ms after the last tap, so stepping 22→26 doesn't fire five requests at the car.
    // `tempDirty` gates the initial seed (22.0) from sending on first composition.
    var tempDirty by remember { mutableStateOf(false) }
    LaunchedEffect(temp) {
        if (!tempDirty) return@LaunchedEffect
        onTempChange(temp) // persist immediately so the home glyph (cool vs heat) uses the new target
        delay(600)
        onCmd(Command.CLIMATE_ZAF, acOnParams())
    }
    val cabinTemp = climate?.interiorTemp?.takeIf { it.isNotBlank() }
    val outsideTemp = climate?.exteriorTemp?.takeIf { it.isNotBlank() }
    val acOn = climate?.acOn == true
    // Steering-wheel heat + A/C vent have no reliable on/off readback (all-off capture reports "2"),
    // so they stay session-local toggles.
    var steerOn by remember { mutableStateOf(false) }
    var ventOn by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val dash = stringResource(R.string.vehicle_dash)

    // The Studio page shows defrost as a tile; like the classic pill it starts from the car's report.
    var defrostOn by remember(climate?.defrostOn) { mutableStateOf(climate?.defrostOn == true) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet,
        containerColor = if (Brand.isStudio) Brand.bg else MaterialTheme.colorScheme.surface) {
        if (Brand.isStudio) {
            fun deg(v: String?) = v?.toDoubleOrNull()?.let { context.getString(R.string.vehicle_deg, Math.round(it).toString()) }
            StudioClimate(
                StudioClimateState(
                    cabinTemp = deg(cabinTemp), outsideTemp = deg(outsideTemp), acOn = acOn,
                    setTemp = stringResource(R.string.vehicle_deg, fmt1(temp)),
                    rapidCool = acOn && temp <= 16.01, rapidHeat = acOn && temp >= 27.99,
                    ventOn = ventOn, defrostOn = defrostOn, wheelHeatOn = steerOn,
                    seats = listOf(
                        StudioSeat(stringResource(R.string.vehicle_pos_driver), rememberSeatControl("11", climate?.drvHeatSts, climate?.drvVentDetail, onCmd), showSeatCool),
                        StudioSeat(stringResource(R.string.vehicle_pos_passenger), rememberSeatControl("19", climate?.passHeatingSts, climate?.passVentDetail, onCmd), showSeatCool),
                        StudioSeat(stringResource(R.string.vehicle_pos_rear_l), rememberSeatControl("21", climate?.rlHeatingSts, climate?.rlVentDetail, onCmd), showRearSeatCool),
                        StudioSeat(stringResource(R.string.vehicle_pos_rear_r), rememberSeatControl("29", climate?.rrHeatingSts, climate?.rrVentDetail, onCmd), showRearSeatCool),
                    ),
                ),
                StudioClimateActions(
                    onPower = {
                        if (acOn) onCmd(Command.CLIMATE_ZAF, listOf(ServiceParameter("AC", "false")))
                        else onCmd(Command.CLIMATE_ZAF, acOnParams())
                    },
                    onTempDown = { if (temp > 15.5) { temp -= 0.5; tempDirty = true } },
                    onTempUp = { if (temp < 28.5) { temp += 0.5; tempDirty = true } },
                    onRapidCool = { temp = 16.0; tempDirty = true },
                    onRapidHeat = { temp = 28.0; tempDirty = true },
                    onVent = { ventOn = !ventOn; onCmd(if (ventOn) Command.CABIN_ON else Command.CABIN_OFF, emptyList()) },
                    onDefrost = { defrostOn = !defrostOn; onCmd(if (defrostOn) Command.DEFROST_ON else Command.DEFROST_OFF, emptyList()) },
                    onWheelHeat = { steerOn = !steerOn; onCmd(if (steerOn) Command.STEER_WHEEL_ON else Command.STEER_WHEEL_OFF, emptyList()) },
                ),
            )
        } else
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // ---- top-down cabin: wheel + climate readout + defrost, then front & rear seats ----
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF141A1E), Color(0xFF0C1013))))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.SpaceBetween) {
                    WheelHeatButton(steerOn) {
                        steerOn = !steerOn
                        onCmd(if (steerOn) Command.STEER_WHEEL_ON else Command.STEER_WHEEL_OFF, emptyList())
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.vehicle_cabin), color = Brand.faint, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(cabinTemp?.let { context.getString(R.string.vehicle_celsius, it) } ?: dash, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        Text(outsideTemp?.let { context.getString(R.string.vehicle_outside_celsius, it) } ?: "", color = Brand.muted, fontSize = 11.sp)
                    }
                    DefrostPill(climate?.defrostOn == true) { on -> onCmd(if (on) Command.DEFROST_ON else Command.DEFROST_OFF, emptyList()) }
                }
                // front row — copper-trimmed console between the seats
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SeatCabinTile(stringResource(R.string.vehicle_pos_driver), "11", climate?.drvHeatSts, climate?.drvVentDetail, showSeatCool, Modifier.weight(1f), onCmd)
                    Box(Modifier.width(20.dp).height(104.dp).clip(RoundedCornerShape(8.dp))
                        .background(Brush.verticalGradient(listOf(ZCopper.copy(alpha = .5f), ZConsole))))
                    SeatCabinTile(stringResource(R.string.vehicle_pos_passenger), "19", climate?.passHeatingSts, climate?.passVentDetail, showSeatCool, Modifier.weight(1f), onCmd)
                }
                // rear row
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SeatCabinTile(stringResource(R.string.vehicle_pos_rear_l), "21", climate?.rlHeatingSts, climate?.rlVentDetail, showRearSeatCool, Modifier.weight(1f), onCmd)
                    Spacer(Modifier.width(20.dp))
                    SeatCabinTile(stringResource(R.string.vehicle_pos_rear_r), "29", climate?.rrHeatingSts, climate?.rrVentDetail, showRearSeatCool, Modifier.weight(1f), onCmd)
                }
            }

            // ---- rapid presets: one tap = A/C on at the coldest / warmest setpoint (#24) ----
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CabinActionButton(Icons.Filled.AcUnit, stringResource(R.string.vehicle_rapid_cool), acOn && temp <= 16.01, Brand.accent) {
                    temp = 16.0; tempDirty = true   // triggers the debounced A/C-on-at-temp command below
                }
                Spacer(Modifier.width(28.dp))
                CabinActionButton(Icons.Filled.Whatshot, stringResource(R.string.vehicle_rapid_heat), acOn && temp >= 27.99, Brand.energy) {
                    temp = 28.0; tempDirty = true
                }
            }

            // ---- bottom bar: temperature stepper · Ventilate · Climate power ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.vehicle_set_temperature), color = Brand.muted, fontSize = 12.sp)
                    Row(
                        Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StepBtn(stringResource(R.string.vehicle_step_minus)) { if (temp > 15.5) { temp -= 0.5; tempDirty = true } }
                        Text(stringResource(R.string.vehicle_celsius, fmt1(temp)), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        StepBtn(stringResource(R.string.vehicle_step_plus)) { if (temp < 28.5) { temp += 0.5; tempDirty = true } }
                    }
                }
                CabinActionButton(Icons.Filled.Air, stringResource(R.string.vehicle_ventilate), ventOn, Brand.accent) {
                    ventOn = !ventOn
                    onCmd(if (ventOn) Command.CABIN_ON else Command.CABIN_OFF, emptyList())
                }
                Spacer(Modifier.width(12.dp))
                CabinActionButton(Icons.Filled.PowerSettingsNew, stringResource(R.string.vehicle_climate), acOn, Brand.good) {
                    if (acOn) onCmd(Command.CLIMATE_ZAF, listOf(ServiceParameter("AC", "false")))
                    else onCmd(Command.CLIMATE_ZAF, acOnParams())
                }
            }
        }
    }
}

@Composable
internal fun RefreshFridgeTemperature(
    vin: String,
    enabled: Boolean,
    readTemperature: suspend () -> Double?,
    onReading: (Double) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val read by rememberUpdatedState(readTemperature)
    val update by rememberUpdatedState(onReading)
    LaunchedEffect(vin, enabled, lifecycle) {
        if (!enabled || vin.isBlank()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Give the sensor a moment to settle after opening the sheet or sending a command.
            delay(2_000)
            while (isActive) {
                read()?.let(update)
                delay(5_000)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FridgeSheet(
    isOn: Boolean,
    initialTemp: Double,
    temperatureLimits: FridgeTemperatureLimits,
    currentTemp: Double?,
    showCurrentTemp: Boolean,
    initialThermostat: Boolean,
    showThermostat: Boolean,
    durationMinutes: Int?,
    busy: Boolean,
    error: String?,
    onTimerDraft: (Int) -> Unit,
    onTempChange: (Double) -> Unit,
    onCmd: (Boolean, Double, Boolean, Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var temp by remember(initialTemp, temperatureLimits) {
        mutableStateOf(temperatureLimits.normalize(initialTemp))
    }
    var previousCoolingTemp by remember(temperatureLimits) { mutableStateOf(5.0) }
    var previousHeatingTemp by remember(temperatureLimits) { mutableStateOf(temperatureLimits.heating.start) }
    var constTemp by remember(initialThermostat) { mutableStateOf(initialThermostat) }
    var pendingUpdate by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    val temperatureFormat = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    val targetLabel = stringResource(R.string.vehicle_celsius, temperatureFormat.format(temp))
    val displayTemperature = if (showCurrentTemp) {
        if (currentTemp != null) {
            stringResource(R.string.vehicle_celsius, temperatureFormat.format(currentTemp))
        } else stringResource(R.string.vehicle_dash)
    } else targetLabel
    val activeRange = temperatureLimits.rangeFor(temp)
    val heatingSelected = activeRange == temperatureLimits.heating
    val rangeLabel = stringResource(R.string.vehicle_fridge_set_temp, activeRange.start.toInt(), activeRange.endInclusive.toInt())
    val canDecrease = !busy && temp > activeRange.start
    val canIncrease = !busy && temp < activeRange.endInclusive
    val temperatureLabel = stringResource(
        if (showCurrentTemp) R.string.vehicle_fridge_current_temp else R.string.vehicle_fridge_target_temp,
    )
    fun setTemperature(value: Double) {
        if (busy || value == temp || !temperatureLimits.allows(value)) return
        temp = value
        onTempChange(value)
        pendingUpdate = isOn
    }
    fun selectMode(heating: Boolean) {
        if (busy || heating == heatingSelected) return
        if (heating) {
            previousCoolingTemp = temp
            setTemperature(previousHeatingTemp)
        } else {
            previousHeatingTemp = temp
            setTemperature(previousCoolingTemp)
        }
    }
    fun setThermostat(value: Boolean) {
        if (busy) return
        constTemp = value
        pendingUpdate = isOn
    }
    fun togglePower() {
        if (busy) return
        pendingUpdate = false
        onCmd(!isOn, temp, constTemp, durationMinutes)
    }
    // Coalesce temperature and thermostat edits. Power and timer changes send immediately.
    LaunchedEffect(temp, constTemp, pendingUpdate, showTimer) {
        if (!pendingUpdate || showTimer) return@LaunchedEffect
        delay(600)
        pendingUpdate = false
        onCmd(true, temp, constTemp, durationMinutes)
    }
    if (showTimer && durationMinutes != null) {
        FridgeTimerDialog(durationMinutes, busy, onDismiss = { showTimer = false }) { selectedMinutes ->
            showTimer = false
            if (isOn) {
                pendingUpdate = false
                onCmd(true, temp, constTemp, selectedMinutes)
            } else {
                onTimerDraft(selectedMinutes)
            }
        }
    }
    val timerButton: @Composable () -> Unit = {
        if (durationMinutes != null) {
            FridgeTimerButton(durationMinutes, enabled = !busy, onClick = { showTimer = true })
        }
    }
    val modePicker: @Composable () -> Unit = {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !heatingSelected, onClick = { selectMode(false) }, enabled = !busy,
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            ) { Text(stringResource(R.string.vehicle_fridge_cooling)) }
            SegmentedButton(
                selected = heatingSelected, onClick = { selectMode(true) }, enabled = !busy,
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            ) { Text(stringResource(R.string.vehicle_fridge_heating)) }
        }
    }
    val decrease = { setTemperature((temp - 1.0).coerceIn(activeRange)) }
    val increase = { setTemperature((temp + 1.0).coerceIn(activeRange)) }
    if (Brand.isStudio) {
        StudioSheet(onDismiss, stringResource(R.string.vehicle_refrigerator)) {
            StudioFridgeBody(
                on = isOn, constTemp = constTemp,
                displayTemperature = displayTemperature, temperatureLabel = temperatureLabel,
                targetLabel = targetLabel, rangeLabel = rangeLabel, modePicker = modePicker,
                showThermostat = showThermostat,
                canDecrease = canDecrease, canIncrease = canIncrease,
                onMinus = decrease, onPlus = increase,
                onConstTemp = ::setThermostat,
                onPower = ::togglePower,
            )
            timerButton()
            if (busy) CircularProgressIndicator(Modifier.size(20.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.vehicle_refrigerator), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                    .background(if (Brand.isStudio) SolidColor(Brand.surface2) else Brush.verticalGradient(listOf(Color(0xFF141A1E), Color(0xFF0C1013))))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Filled.Kitchen, null, tint = if (isOn) Brand.accent else Brand.faint, modifier = Modifier.size(30.dp))
                Text(temperatureLabel, color = Brand.muted, fontSize = 12.sp)
                Text(displayTemperature, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(if (isOn) (if (constTemp) stringResource(R.string.vehicle_fridge_holding) else stringResource(R.string.vehicle_fridge_running)) else stringResource(R.string.vehicle_fridge_off), color = Brand.muted, fontSize = 12.sp)
            }
            modePicker()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(rangeLabel, color = Brand.muted, fontSize = 12.sp)
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StepBtn(stringResource(R.string.vehicle_step_minus), canDecrease, decrease)
                        Text(targetLabel, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        StepBtn(stringResource(R.string.vehicle_step_plus), canIncrease, increase)
                    }
                }
                if (showThermostat) {
                    CabinActionButton(Icons.Filled.AcUnit, stringResource(R.string.vehicle_const_temp), constTemp, Brand.accent) {
                        setThermostat(!constTemp)
                    }
                    Spacer(Modifier.width(12.dp))
                }
                CabinActionButton(Icons.Filled.PowerSettingsNew, stringResource(R.string.vehicle_fridge), isOn, Brand.good, ::togglePower)
            }
            timerButton()
            if (busy) CircularProgressIndicator(Modifier.size(20.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun FridgeTimerButton(durationMinutes: Int, enabled: Boolean, onClick: () -> Unit) {
    val duration = if (durationMinutes % 60 == 0) {
        stringResource(R.string.vehicle_countdown_hours, durationMinutes / 60)
    } else {
        stringResource(R.string.vehicle_fridge_timer_minutes, durationMinutes)
    }
    OutlinedButton(onClick, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
        Text(stringResource(R.string.vehicle_fridge_timer_setting, duration))
    }
}

@Composable
private fun FridgeTimerDialog(
    durationMinutes: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    val hourRange = 1..24
    var hours by remember { mutableIntStateOf((durationMinutes / 60f).roundToInt().coerceIn(hourRange)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vehicle_fridge_timer)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.vehicle_countdown_hours, hours))
                Slider(
                    value = hours.toFloat(),
                    onValueChange = { hours = it.roundToInt() },
                    valueRange = hourRange.first.toFloat()..hourRange.last.toFloat(),
                    steps = hourRange.last - hourRange.first - 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(hours * 60) }, enabled = !busy) {
                Text(stringResource(R.string.nav_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.nav_cancel)) }
        },
    )
}

@Composable
private fun StepBtn(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Brand.surface2)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val color = MaterialTheme.colorScheme.onSurface
        Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (enabled) color else color.copy(alpha = 0.38f))
    }
}

// Zeekr interior palette (from the cabin reference shots): light warm-grey seats, a copper accent
// stripe down the seat centre, dark charcoal console/floor.
private val ZSeatTop = Color(0xFFC7CBC4)
private val ZSeatBottom = Color(0xFF7C817B)
private val ZBolster = Color(0xFFD4D8D1)   // raised side wings (lighter than the cushion)
private val ZQuilt = Color(0x1A0B0E10)     // faint quilt seams
private val ZCopper = Color(0xFFB0895B)
private val ZConsole = Color(0xFF2C322E)

/**
 * One seat in the cabin view — drawn Zeekr-style (light-grey back + headrest + copper centre
 * stripe) with two controls: heat (SH.<pos>) and vent/cool (SV.<pos>). Heat and cool are mutually
 * exclusive on a seat, so activating one zeroes the other. Each cycles 0→1→2→3→0; every step sends
 * ONE ZAF command. pos: 11=driver, 19=passenger, 21=rear-left, 29=rear-right. Levels seed from
 * climateStatus `*HeatSts` / `*VentDetail`.
 */
/** One seat's heat and vent levels (0-3) and the "step to the next level" action for each. */
internal class SeatControl(val heat: Int, val cool: Int, val cycleHeat: () -> Unit, val cycleCool: () -> Unit)

/** The level state and debounced commands of one seat; see [SeatCabinTile] for the rules. Shared by both looks. */
@Composable
internal fun rememberSeatControl(
    pos: String, seedHeat: String?, seedCool: String?, onCmd: (Command, List<ServiceParameter>) -> Unit,
): SeatControl {
    // Optimistic level state. NOT keyed on the seed: a status poll must not silently reset it while
    // the user is cycling the control. We re-seed from the car's readback only outside a short
    // "user owns it" window after the last tap (below) - otherwise a lagging readback snaps the bars
    // back to an intermediate level (car still applying our queued commands), which is the "pressed to
    // off, sits on medium" bug.
    var heat by remember { mutableStateOf(seedHeat?.toIntOrNull() ?: 0) }
    var cool by remember { mutableStateOf(seedCool?.toIntOrNull() ?: 0) }
    var lastTouchMs by remember { mutableStateOf(0L) }
    // Debounced target level: a burst of taps collapses to ONE command (the final level), sent after
    // the taps settle - so cycling low/med/high/off sends just "off", not four queued commands.
    var heatPending by remember { mutableStateOf<Int?>(null) }
    var coolPending by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(seedHeat) {
        if (System.currentTimeMillis() - lastTouchMs > SEAT_OWN_WINDOW_MS) heat = seedHeat?.toIntOrNull() ?: 0
    }
    LaunchedEffect(seedCool) {
        if (System.currentTimeMillis() - lastTouchMs > SEAT_OWN_WINDOW_MS) cool = seedCool?.toIntOrNull() ?: 0
    }

    fun sendHeat(n: Int) = onCmd(
        Command.CLIMATE_ZAF,
        if (n == 0) listOf(ServiceParameter("SH.$pos", "false"))
        else listOf(
            ServiceParameter("SH.$pos", "true"), ServiceParameter("SH.$pos.level", n.toString()),
            ServiceParameter("SH.$pos.duration", "15"), ServiceParameter("SV.$pos", "false"),
        ),
    )
    fun sendCool(n: Int) = onCmd(
        Command.CLIMATE_ZAF,
        if (n == 0) listOf(ServiceParameter("SV.$pos", "false"))
        else listOf(
            ServiceParameter("SV.$pos", "true"), ServiceParameter("SV.$pos.level", n.toString()),
            ServiceParameter("SV.$pos.duration", "15"), ServiceParameter("SH.$pos", "false"),
        ),
    )

    // Each key change (a tap) cancels the previous delay, so only the settled final level is sent.
    LaunchedEffect(heatPending) {
        val n = heatPending ?: return@LaunchedEffect
        delay(SEAT_DEBOUNCE_MS); sendHeat(n); heatPending = null
    }
    LaunchedEffect(coolPending) {
        val n = coolPending ?: return@LaunchedEffect
        delay(SEAT_DEBOUNCE_MS); sendCool(n); coolPending = null
    }

    return SeatControl(
        heat, cool,
        cycleHeat = {
            val n = (heat + 1) % 4; heat = n; if (n > 0) cool = 0
            lastTouchMs = System.currentTimeMillis()
            coolPending = null   // heat wins; sendHeat>0 also turns cooling off at the car
            heatPending = n
        },
        cycleCool = {
            val n = (cool + 1) % 4; cool = n; if (n > 0) heat = 0
            lastTouchMs = System.currentTimeMillis()
            heatPending = null
            coolPending = n
        },
    )
}

@Composable
private fun SeatCabinTile(
    label: String, pos: String, seedHeat: String?, seedCool: String?, showCool: Boolean,
    modifier: Modifier = Modifier, onCmd: (Command, List<ServiceParameter>) -> Unit,
) {
    val seat = rememberSeatControl(pos, seedHeat, seedCool, onCmd)
    val heat = seat.heat
    val cool = seat.cool
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(124.dp), contentAlignment = Alignment.BottomCenter) {
            // Top-down bucket seat: headrest, two raised side bolsters, an inset cushion with quilt
            // seams and a copper "T" accent (the Zeekr trim). Drawn, so it scales cleanly.
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width; val h = size.height
                val bolsterW = w * 0.18f
                val bodyTop = h * 0.20f
                val corner = CornerRadius(w * 0.11f, w * 0.11f)
                // headrest
                drawRoundRect(ZBolster, topLeft = Offset(w * 0.34f, 0f),
                    size = Size(w * 0.32f, h * 0.14f), cornerRadius = CornerRadius(w * 0.07f, w * 0.07f))
                // side bolsters (wings)
                val bolsterBrush = Brush.verticalGradient(listOf(ZBolster, ZSeatBottom))
                drawRoundRect(bolsterBrush, topLeft = Offset(0f, bodyTop), size = Size(bolsterW, h - bodyTop), cornerRadius = corner)
                drawRoundRect(bolsterBrush, topLeft = Offset(w - bolsterW, bodyTop), size = Size(bolsterW, h - bodyTop), cornerRadius = corner)
                // centre cushion, slightly recessed between the bolsters
                val cxL = bolsterW - w * 0.02f
                val cushionTop = bodyTop - h * 0.02f
                drawRoundRect(Brush.verticalGradient(listOf(ZSeatTop, ZSeatBottom)),
                    topLeft = Offset(cxL, cushionTop), size = Size(w - cxL * 2, h - cushionTop), cornerRadius = corner)
                // quilt seams
                val qx0 = cxL + w * 0.04f; val qx1 = w - cxL - w * 0.04f
                listOf(0.42f, 0.62f, 0.82f).forEach { fy ->
                    drawLine(ZQuilt, Offset(qx0, h * fy), Offset(qx1, h * fy), 1.5.dp.toPx())
                }
                // copper "T" trim
                val cxMid = w * 0.5f
                drawLine(ZCopper, Offset(cxMid, bodyTop + h * 0.05f), Offset(cxMid, h * 0.90f), 2.2.dp.toPx())
                drawLine(ZCopper, Offset(cxMid - w * 0.06f, bodyTop + h * 0.07f), Offset(cxMid + w * 0.06f, bodyTop + h * 0.07f), 2.2.dp.toPx())
            }
            // Controls sit at the seat base on a soft scrim for legibility over the light cushion.
            Row(
                Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0x4D06090B)).padding(horizontal = 7.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                SeatMiniBtn(Icons.Filled.Whatshot, heat, Brand.energy) { seat.cycleHeat() }
                // Cooled/ventilated seats only where the car advertises them (VehicleCapabilities.seatCool).
                if (showCool) SeatMiniBtn(Icons.Filled.Air, cool, Brand.accent) { seat.cycleCool() }
            }
        }
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Brand.muted)
    }
}

/** Flat seat control chip: rounded-square icon (filled with [tint] when on) over a compact 3-bar
 *  level meter. Deliberately small and technical rather than a big bubble. */
@Composable
private fun SeatMiniBtn(icon: ImageVector, level: Int, tint: Color, onClick: () -> Unit) {
    val active = level > 0
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(9.dp))
                .background(if (active) tint else Color.White.copy(alpha = .10f))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (active) Color(0xFF10141A) else Color.White.copy(alpha = .82f), modifier = Modifier.size(16.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
            repeat(3) { i ->
                Box(Modifier.size(width = 5.dp, height = 3.dp).clip(RoundedCornerShape(1.5.dp))
                    .background(if (i < level) tint else Color.White.copy(alpha = .18f)))
            }
        }
    }
}

/** Steering-wheel glyph that doubles as the wheel-heat toggle (amber when on). */
@Composable
private fun WheelHeatButton(active: Boolean, onToggle: () -> Unit) {
    val tint = if (active) Brand.energy else Color(0xFFB8C0C6)
    Box(
        Modifier.size(54.dp).clip(RoundedCornerShape(16.dp))
            .background(if (active) Brand.energy.copy(alpha = .16f) else Color.White.copy(alpha = .05f))
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(34.dp)) {
            val sw = 3.dp.toPx()
            val r = size.minDimension / 2 - sw
            drawCircle(tint, radius = r, style = Stroke(sw))
            drawCircle(tint, radius = r * 0.34f, center = center)
            drawLine(tint, Offset(center.x - r, center.y), Offset(center.x - r * 0.34f, center.y), sw)
            drawLine(tint, Offset(center.x + r * 0.34f, center.y), Offset(center.x + r, center.y), sw)
            drawLine(tint, Offset(center.x, center.y + r * 0.34f), Offset(center.x, center.y + r), sw)
        }
    }
}

/** Small windscreen-defrost pill (top-right of the cabin). Seeds from the car's defrost state. */
@Composable
private fun DefrostPill(active: Boolean, onToggle: (Boolean) -> Unit) {
    var on by remember(active) { mutableStateOf(active) }
    Row(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (on) Brand.accent.copy(alpha = .18f) else Color.White.copy(alpha = .05f))
            .clickable { on = !on; onToggle(on) }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Filled.AcUnit, stringResource(R.string.vehicle_defrost), tint = if (on) Brand.accent else Brand.muted, modifier = Modifier.size(15.dp))
        Text(stringResource(R.string.vehicle_defrost), color = if (on) Brand.accent else Brand.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A labelled round action (Ventilate / Climate power) for the bottom bar. */
@Composable
private fun CabinActionButton(icon: ImageVector, label: String, active: Boolean, tint: Color, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(if (active) tint.copy(alpha = .18f) else Brand.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = if (active) tint else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
        }
        Text(label, fontSize = 11.sp, color = if (active) tint else Brand.muted, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SheetToggleRow(title: String, subtitle: String, checked: Boolean = false, onToggle: (Boolean) -> Unit) {
    // Controlled: seed from the car's real state and re-seed whenever a fresh status flips `checked`,
    // so the toggle reflects the vehicle instead of always starting off. Green = active.
    var on by remember(checked) { mutableStateOf(checked) }
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (subtitle.isNotBlank()) Text(subtitle, color = Brand.muted, fontSize = 11.5.sp)
        }
        Switch(checked = on, onCheckedChange = { on = it; onToggle(it) }, colors = brandSwitchColors(Brand.good))
    }
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, color = Brand.faint, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 6.dp))

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(Brand.line))

/** Load a car render from assets/ (gitignored). Null if absent → hero shows just the colour card. */
@Composable
internal fun rememberAssetBitmap(path: String): ImageBitmap? {
    val ctx = LocalContext.current
    return remember(path) {
        runCatching { ctx.assets.open(path).use { BitmapFactory.decodeStream(it) }.asImageBitmap() }.getOrNull()
    }
}

internal fun fmt(f: Float) = if (f % 1f == 0f) f.toInt().toString() else "%.1f".format(f)
internal fun fmt1(d: Double) = "%.1f".format(d)

// Remembered A/C target temperature (°C). The car doesn't report the climate setpoint, so we keep the
// last value the user set and use it for the home cool/heat glyph + to seed the climate sheet. Stored
// in a tiny prefs file (per-viewer convenience); reads/writes are guarded so a locked/blocked store
// never crashes the UI. Default 22.0.
private const val CLIMATE_PREFS = "climate_prefs"
private const val KEY_TARGET_TEMP = "target_temp_c"
private fun readTargetTemp(ctx: android.content.Context): Double = runCatching {
    ctx.getSharedPreferences(CLIMATE_PREFS, android.content.Context.MODE_PRIVATE)
        .getFloat(KEY_TARGET_TEMP, 22f).toDouble()
}.getOrDefault(22.0)
private fun writeTargetTemp(ctx: android.content.Context, t: Double) {
    runCatching {
        ctx.getSharedPreferences(CLIMATE_PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putFloat(KEY_TARGET_TEMP, t.toFloat()).apply()
    }
}

// Seat heat/vent: how long after a tap we trust the UI over the (lagging) status readback, and how
// long we wait for a burst of taps to settle before sending the single final level.
private const val SEAT_OWN_WINDOW_MS = 6_000L
private const val SEAT_DEBOUNCE_MS = 500L

// Remembered fridge (ZAE) target temperature (°C). Like the A/C setpoint, the car doesn't report it,
// so keep the last value. Default 5.0 (a normal fridge temp; the box also heats above the setpoint).
private const val KEY_FRIDGE_TEMP = "fridge_temp_c"
private fun readFridgeTemp(ctx: android.content.Context): Double = runCatching {
    ctx.getSharedPreferences(CLIMATE_PREFS, android.content.Context.MODE_PRIVATE)
        .getFloat(KEY_FRIDGE_TEMP, 5f).toDouble()
}.getOrDefault(5.0)
private fun writeFridgeTemp(ctx: android.content.Context, t: Double) {
    runCatching {
        ctx.getSharedPreferences(CLIMATE_PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putFloat(KEY_FRIDGE_TEMP, t.toFloat()).apply()
    }
}

// Remembered fridge (ZAE) on/off. The car gives no fridge on/off readback, so this is the only record
// that the fridge is running. It MUST outlive VehicleScreen: the bottom-nav is a plain `when` swap, so
// leaving the Vehicle tab (or backgrounding the app) discards every VehicleScreen remember{}. Keeping
// this in remember{} alone reset the tile to OFF on every tab switch - the user then re-toggled to
// reconcile a stale OFF tile against a fridge that was actually still running, and those stray taps
// sent real FRIDGE_OFF commands ("won't remain on in app; also turns off the actual fridge", issue #79).
// Persisting to prefs (like the setpoint above) makes the on-state survive navigation and restart.
private const val KEY_FRIDGE_ON = "fridge_on"
private fun readFridgeOn(ctx: android.content.Context): Boolean = runCatching {
    ctx.getSharedPreferences(CLIMATE_PREFS, android.content.Context.MODE_PRIVATE)
        .getBoolean(KEY_FRIDGE_ON, false)
}.getOrDefault(false)
private fun writeFridgeOn(ctx: android.content.Context, on: Boolean) {
    runCatching {
        ctx.getSharedPreferences(CLIMATE_PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FRIDGE_ON, on).apply()
    }
}
