package me.kavishdevar.librepods.presentation.screens.settings.proxcard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.FontFamilyOption
import me.kavishdevar.librepods.data.app.FontSettings
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel

@Composable
fun ProximityCardCustomizeRoute(
    viewModel: AppSettingsViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsState()
    val settings = uiState.settings

    val currentSettings = settings.proximityCardSettings
    val preview = rememberProximityCardPreview()

    ProximityCardCustomizeScreen(
        navigateBack = navigateBack,
        proximityCardSettings = settings.proximityCardSettings,
        updateProximityCardSettings = { proximityCardSettings ->
            viewModel.updateSettings {
                it.copy(
                    proximityCardSettings = proximityCardSettings
                )
            }
        },
        resetSettings = {
            viewModel.updateSettings {
                it.copy(
                    proximityCardSettings = currentSettings
                )
            }
        },
        showProximityCard = preview::show,
        hideProximityCard = preview::hide
    )
}

@Composable
fun ProximityCardCustomizeScreen(
    navigateBack: (() -> Unit)? = null,
    proximityCardSettings: ProximityCardSettings,
    updateProximityCardSettings: (ProximityCardSettings) -> Unit,
    resetSettings: () -> Unit,
    showProximityCard: () -> Unit,
    hideProximityCard: () -> Unit
) {
    val scrollState = rememberScrollState()

    val debugMode = LocalDebugMode.current

    StyledScaffold(
        title = stringResource(R.string.customize),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                StyledToggle(
                    label = stringResource(R.string.overlay_material_style),
                    description = stringResource(R.string.overlay_material_card),
                    checked = proximityCardSettings.useMaterialStyle,
                    onCheckedChange = { updateProximityCardSettings(proximityCardSettings.copy(useMaterialStyle = it)) }
                )

                StyledSlider(
                    label = stringResource(R.string.opacity) + if (debugMode) " (${proximityCardSettings.backgroundAlpha})" else "",
                    value = proximityCardSettings.backgroundAlpha,
                    onValueChange = {
                        updateProximityCardSettings(
                            proximityCardSettings.copy(
                                backgroundAlpha = it
                            )
                        )
                    },
                    valueRange = 0f..1f,
                    independent = true
                )

                StyledToggle(
                    label = stringResource(R.string.show_close_button),
                    checked = proximityCardSettings.showCloseButton,
                    onCheckedChange = {
                        updateProximityCardSettings(
                            proximityCardSettings.copy(
                                showCloseButton = it
                            )
                        )
                    }
                )

                StyledToggle(
                    label = stringResource(R.string.show_connect_button),
                    checked = proximityCardSettings.showConnectButton,
                    onCheckedChange = {
                        updateProximityCardSettings(
                            proximityCardSettings.copy(
                                showConnectButton = it
                            )
                        )
                    }
                )

                StyledToggle(
                    label = stringResource(R.string.use_video_loop),
                    checked = proximityCardSettings.useVideo,
                    enabled = !proximityCardSettings.useMaterialStyle,
                    onCheckedChange = {
                        updateProximityCardSettings(
                            proximityCardSettings.copy(
                                useVideo = it
                            )
                        )
                    }
                )

                StyledToggle(
                    label = stringResource(R.string.require_both_buds_in_case),
                    checked = proximityCardSettings.requireBothBudsInCase,
                    onCheckedChange = {
                        updateProximityCardSettings(
                            proximityCardSettings.copy(
                                requireBothBudsInCase = it
                            )
                        )
                    }
                )

                StyledSlider(
                    label = stringResource(R.string.border_width) + if (debugMode) " (${proximityCardSettings.borderWidth})" else "",
                    value = proximityCardSettings.borderWidth,
                    onValueChange = {
                        updateProximityCardSettings(
                            proximityCardSettings.copy(
                                borderWidth = it
                            )
                        )
                    },
                    valueRange = 0f..4f,
                    independent = true
                )

                StyledSlider(
                    label = stringResource(R.string.border_radius) + if (debugMode) " (${proximityCardSettings.borderRadius})" else "",
                    enabled = !proximityCardSettings.useMaterialStyle,
                    value = proximityCardSettings.borderRadius,
                    onValueChange = {
                        updateProximityCardSettings(
                            proximityCardSettings.copy(
                                borderRadius = it
                            )
                        )
                    },
                    valueRange = 0f..150f,
                    independent = true
                )

                StyledButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { resetSettings() },
                    materialButtonStyle = MaterialButtonStyle.Outlined
                ) {
                    Text(
                        text = stringResource(R.string.reset),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                StyledButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        hideProximityCard()
                    },
                    materialButtonStyle = MaterialButtonStyle.Outlined
                ) {
                    Text(
                        text = stringResource(R.string.hide_prox_card),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                StyledButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showProximityCard()
                    },
                    materialButtonStyle = MaterialButtonStyle.Outlined
                ) {
                    Text(
                        text = stringResource(R.string.show_prox_card),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}

@Preview
@Composable
fun ProximityCardCustomizeScreenPreview() {
    LibrePodsTheme(
//        designSystem = DesignSystem.Apple,
//        fontSettings = FontSettings(fontFamilyOption = FontFamilyOption.Inter),
        design = Design(
            system = DesignSystem.Material
        ),
        fontSettings = FontSettings(fontFamilyOption = FontFamilyOption.RobotoFlexExpressive),
        darkTheme = true
    ) {
        val proximityCardSettings = remember { mutableStateOf(ProximityCardSettings()) }
        ProximityCardCustomizeScreen(
            proximityCardSettings = proximityCardSettings.value,
            updateProximityCardSettings = { proximityCardSettings.value = it },
            resetSettings = {},
            showProximityCard = {},
            hideProximityCard = {}
        )
    }
}
