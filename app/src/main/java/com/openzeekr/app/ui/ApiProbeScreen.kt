package com.openzeekr.app.ui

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import com.openzeekr.app.Deps
import com.openzeekr.app.remote.ApiProbe
import com.openzeekr.app.remote.ApiProbeResult
import com.openzeekr.app.remote.runApiProbe
import com.openzeekr.app.ui.theme.Brand
import kotlinx.coroutines.launch

/**
 * Developer-only "API probe" view: fires the read-only [ApiProbe] GETs against the live account and
 * shows the raw response (status + body). It exists to confirm WHICH reconstructed endpoints actually
 * answer (vs region-gated / dead) before we build features on them. Reachable only from the Settings
 * developer card, which is itself hidden until developer mode is enabled. Nothing here writes to the car.
 */
@Composable
fun ApiProbeScreen(deps: Deps, modifier: Modifier = Modifier, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val vin = deps.config.current().vin
    val results = remember { mutableStateMapOf<ApiProbe, ApiProbeResult>() }
    val running = remember { mutableStateMapOf<ApiProbe, Boolean>() }

    fun run(p: ApiProbe) {
        if (running[p] == true) return
        running[p] = true
        scope.launch {
            val r = runApiProbe(deps.apiClient, vin, p)
            results[p] = r
            running[p] = false
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("API probe (dev)", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { ApiProbe.values().forEach(::run) }) { Text("Run all") }
        }
        Text(
            "Read-only GET requests against your live account, to confirm which reconstructed endpoints " +
                "actually answer. Nothing is written to the car. VIN: ${vin.ifBlank { "(none)" }}",
            color = Brand.muted, fontSize = 12.sp,
        )

        ApiProbe.values().forEach { p ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.surface2).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.label, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text(p.detail, color = Brand.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    Button(onClick = { run(p) }, enabled = running[p] != true) {
                        Text(if (running[p] == true) "…" else "Run")
                    }
                }
                results[p]?.let { r ->
                    val color = if (r.ok) Brand.good else Brand.crit
                    Text(
                        "HTTP ${if (r.httpStatus >= 0) r.httpStatus.toString() else "-"} ${if (r.ok) "OK" else "ERR"}",
                        color = color, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                    )
                    SelectionContainer {
                        Text(
                            r.body.ifBlank { "(empty body)" },
                            fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = Brand.text,
                        )
                    }
                }
            }
        }
    }
}
