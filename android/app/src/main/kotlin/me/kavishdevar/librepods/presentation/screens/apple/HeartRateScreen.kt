package me.kavishdevar.librepods.presentation.screens.apple

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.data.heartrate.liveHeartRate
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.primitives.StyledIconButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.rememberPreferenceEdit
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.utils.rememberHealthWritePermission
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun HeartRateRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val history by viewModel.heartRateHistory.collectAsStateWithLifecycle(initialValue = emptyList())

    HeartRateScreen(
        uiState = uiState,
        navigateBack = navigateBack,
        startHr = viewModel::startHr,
        stopHr = viewModel::stopHr,
        history = history,
        clearHistory = viewModel::clearHeartRateHistory,
        updateSettings = viewModel::updateSettings,
        editOwner = viewModel
    )
}

@Composable
fun HeartRateScreen(
    uiState: AppleUiState,
    navigateBack: (() -> Unit)?,
    startHr: () -> Unit,
    stopHr: () -> Unit,
    history: List<HeartRateSample>?,
    clearHistory: suspend () -> Unit,
    updateSettings: (transform: (AppleSettings) -> AppleSettings) -> Unit,
    editOwner: Any = Unit,
) {
    val design = LocalDesign.current

    val state = uiState.state
    val settings = uiState.settings

    val scrollState = rememberScrollState()

    StyledScaffold(
        title = stringResource(R.string.heart_rate),
        navigateBack = navigateBack,
        actionButtons = listOf(
            { hazeInput ->
                val icon = when (state.hrmState) {
                    BuddyState.INACTIVE -> LocalIcons.current.Play
                    BuddyState.WAITING -> LocalIcons.current.Circle
                    BuddyState.ACTIVE -> LocalIcons.current.Pause
                }
                if (design.system == DesignSystem.Material) {
                    FilledTonalIconToggleButton(
                        checked = state.hrmState != BuddyState.INACTIVE,
                        onCheckedChange = { if (it) startHr() else stopHr() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Uniform)),
                        shape = IconButtonDefaults.mediumRoundShape,
                    ) {
                        AnimatedContent(
                            icon
                        ) {
                            Icon(
                                imageVector = it,
                                contentDescription = stringResource(
                                    if (state.hrmState == BuddyState.INACTIVE) R.string.hrm_start else R.string.hrm_stop
                                ),
                                modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                            )
                        }
                    }
                } else {
                    StyledIconButton(
                        onClick = { if (state.hrmState == BuddyState.INACTIVE) startHr() else stopHr() },
                        hazeInput = hazeInput,
                    ) {
                        AnimatedContent(
                            icon
                        ) {
                            Icon(
                                imageVector = it,
                                contentDescription = stringResource(
                                    if (state.hrmState == BuddyState.INACTIVE) R.string.hrm_start else R.string.hrm_stop
                                ),
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }
        )
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            val healthPermissions = rememberHealthWritePermission()

            val sample = state.liveHeartRate
            if (sample != null) {
                LiveHeartRate(sample)
            } else if (state.hrmState != BuddyState.INACTIVE) {
                Text(
                    text = stringResource(R.string.waiting_ellipsis),
                    style = MaterialTheme.typography.labelSmallEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }

            AnimatedVisibility(visible = healthPermissions.available && !healthPermissions.granted) {
                StyledListItem(
                    contentText = stringResource(R.string.permission_healthconnect),
                    onClick = { healthPermissions.request() },
                    supportingText = stringResource(R.string.permission_description_healthconnect),
                    leadingContent = {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(
                                    MaterialTheme.colorScheme.surfaceContainerLow,
                                    MaterialShapes.SoftBurst.normalized()
                                        .toShape()
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = LocalIcons.current.VitalSigns,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    orientation = StyledListItemOrientation.Vertical
                )
            }

            StyledToggle(
                label = stringResource(R.string.heart_rate_alert),
                description = stringResource(R.string.hrm_alert_description),
                checked = settings.hrmAlertEnabled,
                onCheckedChange = { enabled ->
                    updateSettings {
                        it.copy(hrmAlertEnabled = enabled)
                    }
                    if (enabled && state.hrmState == BuddyState.INACTIVE) {
                        startHr()
                    }
                },
            )

            AnimatedVisibility(
                visible = settings.hrmAlertEnabled && state.hrmState == BuddyState.INACTIVE
            ) {
                Text(
                    text = stringResource(R.string.heart_rate_alerts_disabled_warning),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            val threshold = rememberPreferenceEdit(
                settings.hrmAlertThreshold.coerceIn(120, 200), delayMs = 250, owner = editOwner
            ) { bpm ->
                updateSettings { it.copy(hrmAlertThreshold = bpm) }
            }
            StyledSlider(
                label = stringResource(R.string.heart_rate_alert_threshold),
                value = threshold.value.toFloat(),
                onValueChange = { if (it.isFinite()) threshold.change(it.roundToInt().coerceIn(120, 200)) },
                valueRange = 120f..200f,
                description = stringResource(R.string.threshold_bpm, threshold.value),
                independent = true
            )

            Text(
                text = stringResource(R.string.hrm_alert_warning),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            HeartRateHistory(
                enabled = settings.keepHeartRateHistory,
                samples = history,
                onEnabledChange = { enabled -> updateSettings { it.copy(keepHeartRateHistory = enabled) } },
                onClear = clearHistory,
            )

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}

@Composable
private fun LiveHeartRate(sample: HeartRateSample) {
    val locale = LocalLocale.current.platformLocale
    val zone = ZoneId.systemDefault()
    val use24 = DateFormat.is24HourFormat(LocalContext.current)
    val formatter = remember(locale, zone, use24) {
        val pattern = DateFormat.getBestDateTimePattern(locale, if (use24) "Hms" else "hms")
        DateTimeFormatter.ofPattern(pattern, locale).withZone(zone)
    }
    val time = remember(formatter, sample.timestamp) {
        formatter.format(Instant.ofEpochMilli(sample.timestamp.toEpochMilliseconds()))
    }

    StyledListItem(
        onClick = null,
        content = {
            // Keep digits and the local unit in one text node. A partial animation
            // could combine digits from two samples or keep a stopped value visible.
            Text(
                text = stringResource(R.string.threshold_bpm, sample.bpm),
                style = MaterialTheme.typography.headlineMediumEmphasized
            )
        },
        supportingContent = { Text(time, style = MaterialTheme.typography.bodySmall) },
        leadingContent = {
            Box(
                modifier = Modifier.size(48.dp).background(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialShapes.SoftBurst.normalized().toShape()
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = LocalIcons.current.VitalSigns,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        },
        orientation = StyledListItemOrientation.Vertical
    )
}
