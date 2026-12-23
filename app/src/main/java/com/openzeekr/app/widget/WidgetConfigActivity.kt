package com.openzeekr.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import com.openzeekr.app.DepsHolder
import com.openzeekr.app.R
import com.openzeekr.app.ui.theme.OpenZeekrTheme
import kotlinx.coroutines.launch

internal val TilesKey = stringSetPreferencesKey("widget_tiles")
internal val BatteryKey = booleanPreferencesKey("widget_battery")
internal val RangeKey = booleanPreferencesKey("widget_range")

class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider
        if (provider != ComponentName(this, QuickActionWidgetReceiver::class.java)) {
            finish()
            return
        }

        lifecycleScope.launch {
            val glanceId = GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(id)
            val prefs = getAppWidgetState(this@WidgetConfigActivity, PreferencesGlanceStateDefinition, glanceId)
            val theme = (application as DepsHolder).deps.config.current().theme
            setContent {
                var battery by rememberSaveable { mutableStateOf(prefs[BatteryKey] ?: true) }
                var range by rememberSaveable { mutableStateOf(prefs[RangeKey] ?: true) }
                var tiles by rememberSaveable {
                    mutableStateOf(visibleTiles(prefs[TilesKey], true, true).map { it.name })
                }
                var saving by remember { mutableStateOf(false) }
                OpenZeekrTheme(theme) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
                            Text(stringResource(R.string.widget_setup), style = MaterialTheme.typography.headlineSmall)
                            Spacer(Modifier.height(16.dp))
                            Option(R.string.vehicle_stat_battery, battery) { battery = it }
                            Option(R.string.vehicle_stat_range, range) { range = it }
                            HorizontalDivider(Modifier.padding(vertical = 12.dp))
                            Text(stringResource(R.string.widget_choose_actions), style = MaterialTheme.typography.bodyMedium)
                            for (tile in Tile.entries) {
                                val label = when (tile) {
                                    Tile.LOCK -> R.string.widget_lock_toggle
                                    Tile.TRUNK -> R.string.widget_open_trunk
                                    Tile.PORT -> R.string.widget_charge_port
                                    Tile.FLASH -> R.string.ctrl_flash_horn
                                    Tile.SENTRY -> R.string.widget_sentry_short
                                }
                                Option(label, tile.name in tiles) {
                                    tiles = if (it) tiles + tile.name else tiles - tile.name
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { finish() }, enabled = !saving) { Text(stringResource(R.string.nav_cancel)) }
                                Button(enabled = tiles.isNotEmpty() && !saving, onClick = {
                                    saving = true
                                    lifecycleScope.launch {
                                        val ctx = this@WidgetConfigActivity
                                        updateAppWidgetState(ctx, glanceId) {
                                            it[TilesKey] = tiles.toSet()
                                            it[BatteryKey] = battery
                                            it[RangeKey] = range
                                        }
                                        QuickActionWidget().update(ctx, glanceId)
                                        setResult(RESULT_OK, result)
                                        finish()
                                    }
                                }) { Text(stringResource(R.string.nav_save)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Option(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change)
            .heightIn(min = 48.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(stringResource(label), Modifier.padding(start = 16.dp))
    }
}
