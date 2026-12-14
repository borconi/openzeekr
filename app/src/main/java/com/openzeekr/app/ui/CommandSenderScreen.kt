package com.openzeekr.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openzeekr.app.Deps
import com.openzeekr.app.remote.CommandRoute
import com.openzeekr.app.remote.CommandSendResult
import com.openzeekr.app.remote.sendBleControl
import com.openzeekr.app.remote.sendRawCommand
import com.openzeekr.app.ui.theme.Brand
import kotlinx.coroutines.launch

/**
 * Developer-only command SENDER: fire an arbitrary command at the car - a cloud serviceId/command/params
 * on any control plane, OR a raw DK control byte over the live BLE session. For reverse-engineering
 * un-mapped commands (e.g. powered door-open = BLE control byte 0x10 = COMFORT_OPEN). WRITES to the car;
 * reachable only from the hidden developer card. Results also go to logcat (adb logcat -s OZcmd).
 */
@Composable
fun CommandSenderScreen(deps: Deps, modifier: Modifier = Modifier, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var route by remember { mutableStateOf(CommandRoute.BLE) }
    var serviceId by remember { mutableStateOf("RDU_2") }
    var command by remember { mutableStateOf("start") }
    var bleByte by remember { mutableStateOf("0x10") }   // 0x10 = COMFORT_OPEN (powered door open)
    val params = remember { mutableStateListOf(mutableStateOf("target" to "driver")) }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CommandSendResult?>(null) }

    fun send() {
        if (sending) return
        sending = true
        result = null
        scope.launch {
            result = if (route == CommandRoute.BLE) {
                sendBleControl(deps.ble, bleByte)
            } else {
                sendRawCommand(deps.apiClient, deps.config, route, serviceId.trim(), command.trim(), params.map { it.value })
            }
            sending = false
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Command sender (dev)", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
        }
        Text(
            "WRITES to the car. Response shown below + logged (adb logcat -s OZcmd). " +
                "VIN: ${deps.config.current().vin.ifBlank { "(none)" }}",
            color = Brand.muted, fontSize = 12.sp,
        )

        Text("Route", color = Brand.muted, fontSize = 12.sp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CommandRoute.values().forEach { r ->
                val sel = route == r
                Text(
                    r.label, fontSize = 12.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (sel) Brand.onAccent else Brand.text,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (sel) Brand.accent else Brand.surface2)
                        .clickable { route = r }.padding(vertical = 9.dp, horizontal = 12.dp),
                )
            }
        }

        if (route == CommandRoute.BLE) {
            OutlinedTextField(
                bleByte, { bleByte = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("DK control byte (hex)") },
            )
            Text(
                "0x10 = door OPEN (COMFORT_OPEN), 0x11 = door CLOSE, 0x06/0x07 = trunk open/close, " +
                    "0x0E/0x0F = roof open/close. Needs a live DK session (be at the car).",
                color = Brand.faint, fontSize = 11.sp,
            )
        } else {
            OutlinedTextField(serviceId, { serviceId = it }, label = { Text("serviceId") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(command, { command = it }, label = { Text("command (start/stop)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Parameters (key = value)", color = Brand.muted, fontSize = 12.sp)
            params.forEachIndexed { i, p ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(p.value.first, { p.value = it to p.value.second }, label = { Text("key") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(p.value.second, { p.value = p.value.first to it }, label = { Text("value") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (params.size > 1) params.removeAt(i) else p.value = "" to "" }) { Text("x") }
                }
            }
            TextButton(onClick = { params.add(mutableStateOf("" to "")) }) { Text("+ param") }
        }

        Button(onClick = { send() }, enabled = !sending, modifier = Modifier.fillMaxWidth()) {
            Text(if (sending) "Sending…" else "Send")
        }

        result?.let { r ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.surface2).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "HTTP ${if (r.httpStatus >= 0) r.httpStatus.toString() else "-"} ${if (r.ok) "OK" else "ERR"}",
                    color = if (r.ok) Brand.good else Brand.crit, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                )
                SelectionContainer {
                    Text(r.body.ifBlank { "(empty body)" }, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = Brand.text)
                }
            }
        }
    }
}
