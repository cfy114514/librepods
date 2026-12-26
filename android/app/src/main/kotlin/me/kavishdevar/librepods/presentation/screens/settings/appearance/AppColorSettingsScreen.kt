package me.kavishdevar.librepods.presentation.screens.settings.appearance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.materialkolor.PaletteStyle
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.ColorStyle
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.rememberPreferenceEdit
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import kotlin.math.roundToInt

@Composable
fun AppColorSettingsRoute(
    viewModel: AppSettingsViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsState()
    val settings = uiState.settings

    AppColorSettingsScreen(
        navigateBack = navigateBack,
        colorStyle = settings.colorStyle,
        onColorStyleChanged = { enabled ->
            viewModel.updateSettings {
                it.copy(colorStyle = enabled)
            }
        },
        selectedColor = settings.overrideMaterialColor,
        onColorChanged = { newColor ->
            viewModel.updateSettings {
                it.copy(overrideMaterialColor = newColor)
            }
        },
        paletteStyle = settings.paletteStyle,
        onPaletteStyleChanged = { style ->
            viewModel.updateSettings {
                it.copy(paletteStyle = style)
            }
        },
        contrastValue = settings.contrastLevel.toFloat(),
        onContrastValueChange = { value ->
            viewModel.updateSettings {
                it.copy(contrastLevel = value.toDouble())
            }
        },
        amoledMode = settings.amoledMode,
        onAmoledModeChanged = { enabled ->
            viewModel.updateSettings {
                it.copy(amoledMode = enabled)
            }
        }
    )
}

@Composable
fun AppColorSettingsScreen(
    navigateBack: (() -> Unit)? = null,
    colorStyle: ColorStyle,
    onColorStyleChanged: (ColorStyle) -> Unit,
    selectedColor: Color,
    onColorChanged: (Color) -> Unit,
    paletteStyle: PaletteStyle,
    onPaletteStyleChanged: (PaletteStyle) -> Unit,
    contrastValue: Float,
    onContrastValueChange: (Float) -> Unit,
    amoledMode: Boolean,
    onAmoledModeChanged: (Boolean) -> Unit
) {
    val scrollState = rememberScrollState()

    val seed = rememberPreferenceEdit(selectedColor, 150, save = onColorChanged)
    val contrast = rememberPreferenceEdit(
        contrastValue.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f, 150, save = onContrastValueChange
    )

    StyledScaffold(
        title = stringResource(R.string.app_color),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            StyledList {
                styledListItem(
                    contentText = stringResource(R.string.default_option),
                    selected = colorStyle == ColorStyle.Default,
                    onClick = { onColorStyleChanged(ColorStyle.Default) }
                )
                styledListItem(
                    contentText = stringResource(R.string.wallpaper),
                    selected = colorStyle == ColorStyle.Wallpaper,
                    onClick = { onColorStyleChanged(ColorStyle.Wallpaper) }
                )
                styledListItem(
                    contentText = stringResource(R.string.custom),
                    selected = colorStyle == ColorStyle.Custom,
                    onClick = { onColorStyleChanged(ColorStyle.Custom) }
                )
            }

            AnimatedVisibility(visible = colorStyle == ColorStyle.Custom) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    StyledToggle(
                        label = stringResource(R.string.black_background),
                        checked = amoledMode,
                        onCheckedChange = onAmoledModeChanged
                    )

                    PaletteChoices(paletteStyle, onPaletteStyleChanged)
                    ThemeSeedControls(seed.value, seed::change)
                    StyledSlider(
                        value = contrast.value,
                        valueRange = -1f..1f,
                        onValueChange = { if (it.isFinite()) contrast.change(it.coerceIn(-1f, 1f)) },
                        independent = true,
                        label = stringResource(R.string.contrast),
                        description = "${(contrast.value * 100).roundToInt()}%"
                    )
                }
            }
            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}

private val paletteOptions = listOf(
    PaletteStyle.TonalSpot to R.string.palette_tonal,
    PaletteStyle.Neutral to R.string.palette_neutral,
    PaletteStyle.Vibrant to R.string.palette_vibrant,
    PaletteStyle.Expressive to R.string.palette_expressive,
    PaletteStyle.Rainbow to R.string.palette_rainbow,
    PaletteStyle.FruitSalad to R.string.palette_fruit,
    PaletteStyle.Monochrome to R.string.palette_mono,
    PaletteStyle.Fidelity to R.string.palette_fidelity,
    PaletteStyle.Content to R.string.palette_content
)

@Composable
private fun PaletteChoices(current: PaletteStyle, change: (PaletteStyle) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = paletteOptions.firstOrNull { it.first == current }?.second
    StyledList {
        styledListItem(
            contentText = stringResource(R.string.palette_style),
            supportingText = label?.let { stringResource(it) } ?: current.name,
            onClick = { expanded = !expanded }
        )
        if (expanded) {
            for ((style, id) in paletteOptions) {
                styledListItem(
                    contentText = stringResource(id),
                    selected = current == style,
                    onClick = {
                        expanded = false
                        if (current != style) change(style)
                    }
                )
            }
        }
    }
}

@Preview
@Composable
fun AppColorSettingsScreenPreview() {
    val colorStyle = remember { mutableStateOf(ColorStyle.Default) }
    val color = remember { mutableStateOf(Color(0xFF00FF40)) }
    val paletteStyle = remember { mutableStateOf(PaletteStyle.parse("TonalSpot")) }
    val contrastValue = remember { mutableFloatStateOf(0.0f) }
    val amoledMode = remember { mutableStateOf(false) }

    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Apple,
            colorStyle = colorStyle.value,
            overrideMaterialColor = color.value,
            paletteStyle = paletteStyle.value,
            contrastLevel = contrastValue.floatValue.toDouble()
        ),
        darkTheme = true
    ) {
        AppColorSettingsScreen(
            colorStyle = colorStyle.value,
            onColorStyleChanged = {
                colorStyle.value = it
            },
            selectedColor = color.value,
            onColorChanged = {
                color.value = it
            },
            paletteStyle = paletteStyle.value,
            onPaletteStyleChanged = {
                paletteStyle.value = it
            },
            contrastValue = contrastValue.floatValue,
            onContrastValueChange = {
                contrastValue.floatValue = it
            },
            amoledMode = amoledMode.value,
            onAmoledModeChanged = {
                amoledMode.value = it
            }
        )
    }
}
