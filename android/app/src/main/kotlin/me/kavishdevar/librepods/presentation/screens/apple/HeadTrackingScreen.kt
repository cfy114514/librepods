/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.utils.PostureHint
import me.kavishdevar.librepods.core.utils.PostureTracker
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledIconButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.icons.MaterialIcons
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Composable
fun HeadTrackingScreen(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?,
    navigateToPurchase: () -> Unit
) {
    val design = LocalDesign.current

    val uiState by viewModel.uiState.collectAsState()

    val state = uiState.state
    val settings = uiState.settings

    val connection by viewModel.connection.collectAsState()
    val connected = connection == ConnectionState.CONNECTED
    val active = connected && state.headTrackingState == BuddyState.ACTIVE
    val waiting = connected && state.headTrackingState == BuddyState.WAITING
    var previewRequested by remember(viewModel) { mutableStateOf(true) }
    var gestureMessage by remember(viewModel) { mutableIntStateOf(0) }
    val media = remember(viewModel) { HeadMediaPanel() }

    LifecycleResumeEffect(viewModel, connected) {
        if (connected && previewRequested) viewModel.startHeadTracking()
        onPauseOrDispose {
            media.stop()
            gestureMessage = 0
            viewModel.stopHeadTracking()
        }
    }

    fun setPreview(enabled: Boolean) {
        previewRequested = enabled
        if (!enabled) media.stop()
        if (enabled) viewModel.startHeadTracking() else viewModel.stopHeadTracking()
    }

    LaunchedEffect(active, gestureMessage) {
        if (!active) gestureMessage = 0
        else if (gestureMessage == R.string.shake_your_head_or_nod) {
            delay(8.seconds)
            viewModel.stopGesturePreview()
            gestureMessage = R.string.gesture_timeout
        } else if (gestureMessage != 0) {
            delay(3.seconds)
            gestureMessage = 0
        }
    }

    val backdrop = rememberLayerBackdrop()
    val actionLabel = stringResource(if (active || waiting) R.string.preview_stop else R.string.preview_start)
    val scrollState = rememberScrollState()

    StyledScaffold(
        title = stringResource(R.string.head_gestures),
        navigateBack = navigateBack,
        actionButtons = listOf(
            { hazeInput ->
                if (design.system == DesignSystem.Material) {
                    FilledTonalIconToggleButton(
                        checked = active || waiting,
                        onCheckedChange = ::setPreview,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Uniform)),
                        shape = IconButtonDefaults.mediumRoundShape,
                        enabled = connected
                    ) {
                        Icon(
                            imageVector = if (active || waiting) MaterialIcons.Pause else Icons.Default.PlayArrow,
                            contentDescription = actionLabel,
                            modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                        )
                    }
                } else {
                    StyledIconButton(
                        onClick = { setPreview(!active && !waiting) },
                        hazeInput = hazeInput,
                        enabled = connected
                    ) {
                        Icon(
                            imageVector = if (active || waiting) LocalIcons.current.Pause else LocalIcons.current.Play,
                            contentDescription = actionLabel,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        )
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Column (
                modifier = Modifier
                    .fillMaxWidth()
                    .layerBackdrop(backdrop)
                    .padding(top = 8.dp)
            ) {

                if (!uiState.isPremium) {
                    StyledButton(
                        onClick = navigateToPurchase,
                        backdrop = rememberLayerBackdrop(),
                        modifier = Modifier.fillMaxWidth(),
                        maxScale = 0.05f,
                        surfaceColor = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            stringResource(R.string.unlock_advanced_features),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                StyledToggle(
                    label = stringResource(R.string.posture_alert),
                    description = stringResource(R.string.posture_scope),
                    checked = settings.postureAlertEnabled,
                    onCheckedChange = { viewModel.setPostureAlertEnabled(it) },
                    enabled = uiState.isPremium || settings.postureAlertEnabled,
                    header = true
                )

                if (active && settings.postureAlertEnabled) {
                    PostureFeedback(viewModel.headTracking.posture)
                }
                Spacer(modifier = Modifier.height(16.dp))
                IncomingCallGestures(settings, uiState.isPremium, viewModel::updateSettings)

                Spacer(modifier = Modifier.height(16.dp))
                if (active) {
                    PitchYawRatePlot(viewModel.headTracking)
                } else {
                    val message = when {
                        !connected -> R.string.not_connected
                        waiting -> R.string.waiting_ellipsis
                        previewRequested -> R.string.preview_no_data
                        else -> R.string.preview_start
                    }
                    Text(
                        text = stringResource(message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
            StyledButton(
                enabled = active && media.session == null && gestureMessage != R.string.shake_your_head_or_nod,
                onClick = {
                    if (media.session != null) return@StyledButton
                    val started = viewModel.detectHeadGestures { nodded ->
                        gestureMessage = if (nodded) R.string.gesture_nodded else R.string.gesture_shaken
                    }
                    gestureMessage = if (started) R.string.shake_your_head_or_nod else R.string.gesture_timeout
                },
                backdrop = backdrop,
                modifier = Modifier
                    .fillMaxWidth(),
                maxScale = 0.05f,
                materialButtonStyle = MaterialButtonStyle.Outlined
            ) {
                Text(
                    stringResource(R.string.test_head_gestures),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(top = 12.dp, bottom = 24.dp)
            ) {
                AnimatedContent(
                    targetState = if (gestureMessage == 0) "" else stringResource(gestureMessage),
                    transitionSpec = {
                        (fadeIn(
                            animationSpec = tween(300)
                        ) + slideInVertically(
                            initialOffsetY = { 40 },
                            animationSpec = tween(300)
                        )).togetherWith(fadeOut(animationSpec = tween(150)))
                    }
                ) { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            HeadMediaControls(
                panel = media,
                actions = settings.headMediaActions,
                available = active && gestureMessage != R.string.shake_your_head_or_nod,
                premium = uiState.isPremium,
                start = viewModel::startHeadMedia,
                save = { value -> viewModel.updateSettings { it.copy(headMediaActions = value) } }
            )

            if (active && LocalDebugMode.current) {
                val neckPosture = viewModel.headTracking.posture.neckPosture.collectAsState()

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = neckPosture.value.toDebugString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(16.dp))

                QuaternionVisualizer(viewModel.headTracking)

                Spacer(modifier = Modifier.height(16.dp))

                val sliderValue = remember {
                    mutableFloatStateOf(settings.headTrackingInterval.inWholeMilliseconds.toFloat())
                }

                LaunchedEffect(sliderValue) {
                    snapshotFlow { sliderValue.floatValue }
                        .drop(1)
                        .debounce(100.milliseconds)
                        .collect { value ->
                            viewModel.setHeadTrackingInterval(value.toInt().milliseconds)
                        }
                }

                StyledSlider(
                    label = stringResource(R.string.motion_interval, sliderValue.floatValue.toInt()),
                    value = sliderValue.floatValue,
                    onValueChange = { sliderValue.floatValue = it },
                    valueRange = 10f..200f,
                    snapPoints = listOf(40f),
                    independent = true,
                    description = stringResource(R.string.motion_interval_help),
                    enabled = uiState.isPremium
                )
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}

@Composable
internal fun PostureFeedback(tracker: PostureTracker) {
    val hint by tracker.hint.collectAsState()
    if (hint == PostureHint.WAITING) return
    val message = when (hint) {
        PostureHint.CALIBRATE -> R.string.posture_ready
        PostureHint.CHECK_ANGLE -> R.string.posture_hint
        else -> R.string.posture_monitoring
    }
    Text(
        text = stringResource(message),
        color = if (hint == PostureHint.CHECK_ANGLE) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    )
    StyledButton(
        onClick = { tracker.calibrateUpright() },
        modifier = Modifier.fillMaxWidth(),
        materialButtonStyle = MaterialButtonStyle.Outlined
    ) {
        Text(stringResource(if (hint == PostureHint.CALIBRATE) R.string.posture_calibrate else R.string.posture_recalibrate))
    }
}
