package me.kavishdevar.librepods.presentation.screens.settings.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import kotlin.math.roundToInt

private val spectrum = (0..6).map { Color.hsl(it * 60f, 1f, .5f) }
private val defaultSeed = Color(0xff007aff)

@Composable
internal fun ThemeSeedControls(color: Color, onChange: (Color) -> Unit) {
    var seed by remember { mutableStateOf(ThemeSeed.from(color)) }
    var editing by rememberSaveable { mutableStateOf(false) }
    // RGB loses the selected hue at zero saturation. Only convert an actual
    // external change, never a round trip of our own local drag.
    SideEffect {
        if (color.toArgb() != seed.color.toArgb()) seed = ThemeSeed.from(color)
    }
    fun change(next: ThemeSeed) {
        seed = next
        onChange(next.color)
    }

    val (hue, saturation, lightness) = seed
    val gray = lightness.coerceIn(.18f, .82f)
    val saturationGradient = remember(hue, gray) {
        listOf(Color.hsl(hue, 0f, gray), Color.hsl(hue, 1f, gray))
    }
    val lightnessGradient = remember(hue, saturation) {
        listOf(Color.Black, Color.hsl(hue, saturation, .5f), Color.White)
    }
    val material = LocalDesign.current.system == DesignSystem.Material
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(if (material) 22.dp else 28.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                val label = stringResource(R.string.seed_hex)
                OutlinedButton(
                    onClick = { editing = true },
                    modifier = Modifier.semantics { contentDescription = label }
                ) {
                    Swatch(color)
                    Text(
                        remember(color) { color.seedHex() },
                        modifier = Modifier.padding(start = 10.dp),
                        fontFamily = FontFamily.Monospace
                    )
                }
                TextButton(
                    onClick = { change(ThemeSeed.from(defaultSeed)) },
                    enabled = color != defaultSeed
                ) { Text(stringResource(R.string.reset)) }
            }
            ColorChannel(
                stringResource(R.string.hue), "${hue.roundToInt()}°", hue, 360f, spectrum, color
            ) { change(seed.copy(hue = it)) }
            ColorChannel(
                stringResource(R.string.saturation), "${(saturation * 100).roundToInt()}%",
                saturation, 1f, saturationGradient, color
            ) { change(seed.copy(saturation = it)) }
            ColorChannel(
                stringResource(R.string.lightness), "${(lightness * 100).roundToInt()}%",
                lightness, 1f, lightnessGradient, color
            ) { change(seed.copy(lightness = it)) }
        }
    }

    if (editing) {
        HexPicker(color, close = { editing = false }) {
            editing = false
            seed = ThemeSeed.from(it)
            onChange(it)
        }
    }
}

@Composable
private fun ColorChannel(
    label: String,
    amount: String,
    value: Float,
    maximum: Float,
    stops: List<Color>,
    color: Color,
    change: (Float) -> Unit
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val gradient = remember(stops, rtl) { Brush.horizontalGradient(if (rtl) stops.reversed() else stops) }
    val slider = remember(maximum) { SliderState(value, 0, 0f..maximum) }
    SideEffect { slider.value = value }
    Column {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                amount, style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Spacer(
                Modifier.fillMaxWidth().height(32.dp).background(gradient, CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .35f), CircleShape)
            )
            // Let Slider handle directional slop, RTL, TalkBack and keyboard input.
            Slider(
                state = slider,
                onValueChange = { if (it.isFinite()) change(it.coerceIn(0f, maximum)) },
                modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 3.dp).semantics {
                    contentDescription = label
                    stateDescription = amount
                },
                track = { Spacer(Modifier.fillMaxWidth().height(48.dp)) },
                thumb = {
                    Box(
                        Modifier.size(30.dp).background(color, CircleShape)
                            .border(1.dp, Color.Black.copy(alpha = .65f), CircleShape)
                            .padding(1.dp).border(3.dp, Color.White, CircleShape)
                    )
                }
            )
        }
    }
}

@Composable
private fun Swatch(color: Color) {
    Spacer(Modifier.size(24.dp).background(color, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
private fun HexPicker(current: Color, close: () -> Unit, save: (Color) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(current.seedHex()) }
    val chosen = ThemeSeed.parse(draft)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.seed_hex)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    leadingIcon = { Swatch(chosen ?: current) },
                    isError = chosen == null,
                    supportingText = { Text(stringResource(R.string.seed_hex_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (chosen != null) save(chosen) })
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (chosen != null) save(chosen) }, enabled = chosen != null) {
                Text(stringResource(R.string.stem_repeat_save))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } }
    )
}
