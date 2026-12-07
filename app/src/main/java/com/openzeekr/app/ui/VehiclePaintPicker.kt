package com.openzeekr.app.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openzeekr.app.R
import com.openzeekr.app.net.model.GrilleFinish

@Composable
internal fun VehiclePaintPicker(model: CarModel, paint: PaintColor, selectedOverride: String?, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var showCustom by rememberSaveable { mutableStateOf(false) }
    val automatic = stringResource(R.string.vehicle_paint_auto)
    val custom = stringResource(R.string.vehicle_paint_custom)
    val customSelected = selectedOverride != null && selectedOverride.startsWith('#') && parsePaintHex(selectedOverride) != null
    val displayName = when {
        customSelected -> custom
        model.colors.any { it.name == paint.name } -> paint.name
        else -> automatic
    }
    val selectedIcon: @Composable () -> Unit = {
        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.vehicle_paint_selected))
    }

    Box(Modifier.padding(horizontal = 10.dp)) {
        TextButton(onClick = { expanded = true }) {
            PaintSwatch(paint.color, 10.dp)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.vehicle_paint, displayName))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in listOf(null) + model.colors) {
                DropdownMenuItem(
                    text = { Text(option?.name ?: automatic) },
                    leadingIcon = if (option == null) null else {
                        { PaintSwatch(option.color, 14.dp) }
                    },
                    trailingIcon = selectedIcon.takeIf { option?.name == selectedOverride },
                    onClick = {
                        expanded = false
                        onSelect(option?.name)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(custom) },
                leadingIcon = if (customSelected) {
                    { PaintSwatch(paint.color, 14.dp) }
                } else null,
                trailingIcon = selectedIcon.takeIf { customSelected },
                onClick = {
                    expanded = false
                    showCustom = true
                },
            )
        }
    }

    if (showCustom) {
        CustomPaintDialog(paint.color, onDismiss = { showCustom = false }) { color ->
            showCustom = false
            onSelect(color.toPaintHex())
        }
    }
}

@Composable
internal fun VehicleGrillePicker(grille: GrilleFinish, selectedOverride: GrilleFinish?, onSelect: (GrilleFinish?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectedIcon: @Composable () -> Unit = {
        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.vehicle_paint_selected))
    }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(stringResource(R.string.vehicle_grille, stringResource(grille.labelResource())))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in listOf(null) + GrilleFinish.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(option.labelResource())) },
                    trailingIcon = selectedIcon.takeIf { option == selectedOverride },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

private fun GrilleFinish?.labelResource(): Int = when (this) {
    null -> R.string.vehicle_paint_auto
    GrilleFinish.BODY_COLOUR -> R.string.vehicle_grille_body_colour
    GrilleFinish.CHROME -> R.string.vehicle_grille_chrome
}

private val hueGradient = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

@Composable
private fun CustomPaintDialog(initialColor: Color, onDismiss: () -> Unit, onSave: (Color) -> Unit) {
    val initialHsv = remember(initialColor) { FloatArray(3).also { AndroidColor.colorToHSV(initialColor.toArgb(), it) } }
    var hue by rememberSaveable { mutableFloatStateOf(initialHsv[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(initialHsv[1]) }
    var brightness by rememberSaveable { mutableFloatStateOf(initialHsv[2]) }
    var hex by rememberSaveable { mutableStateOf(initialColor.toPaintHex()) }
    val inputColor = parsePaintHex(hex)
    val preview = inputColor ?: Color.hsv(hue, saturation, brightness)

    fun changeColour(newHue: Float = hue, newSaturation: Float = saturation, newBrightness: Float = brightness) {
        hue = newHue
        saturation = newSaturation
        brightness = newBrightness
        hex = Color.hsv(hue, saturation, brightness).toPaintHex()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vehicle_paint_custom_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PaintSlider(
                    stringResource(R.string.vehicle_paint_hue), hue, 0f..360f, hueGradient,
                    onValueChange = { changeColour(newHue = it) },
                )
                PaintSlider(
                    stringResource(R.string.vehicle_paint_saturation), saturation, 0f..1f,
                    listOf(Color.hsv(hue, 0f, brightness), Color.hsv(hue, 1f, brightness)),
                    onValueChange = { changeColour(newSaturation = it) },
                )
                PaintSlider(
                    stringResource(R.string.vehicle_paint_brightness), brightness, 0f..1f,
                    listOf(Color.Black, Color.hsv(hue, saturation, 1f)),
                    onValueChange = { changeColour(newBrightness = it) },
                )
                OutlinedTextField(
                    value = hex,
                    onValueChange = { input ->
                        hex = input
                        parsePaintHex(input)?.let { color ->
                            val hsv = FloatArray(3)
                            AndroidColor.colorToHSV(color.toArgb(), hsv)
                            hue = hsv[0]
                            saturation = hsv[1]
                            brightness = hsv[2]
                        }
                    },
                    label = { Text(stringResource(R.string.vehicle_paint_hex)) },
                    trailingIcon = { PaintSwatch(preview, 26.dp) },
                    singleLine = true,
                    isError = inputColor == null,
                    supportingText = if (inputColor == null) {
                        { Text(stringResource(R.string.vehicle_paint_hex_error)) }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = inputColor != null, onClick = { inputColor?.let(onSave) }) {
                Text(stringResource(R.string.nav_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.nav_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaintSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    colors: List<Color>,
    onValueChange: (Float) -> Unit,
) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = range,
        modifier = Modifier.semantics { contentDescription = label },
        track = {
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Brush.horizontalGradient(colors)))
        },
    )
}

@Composable
private fun PaintSwatch(color: Color, size: Dp) {
    Box(Modifier.size(size).background(color, CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
}
