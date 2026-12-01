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


// this is absolutely unnecessary, why did I make this. a simple toggle would've sufficed

package me.kavishdevar.librepods.presentation.screens

import android.graphics.Paint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.StyledButton
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import me.kavishdevar.librepods.services.HeadTrackingStatus
import me.kavishdevar.librepods.services.ServiceManager
import me.kavishdevar.librepods.utils.Acceleration
import me.kavishdevar.librepods.utils.HeadTracking

@ExperimentalHazeMaterialsApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadTrackingScreen(viewModel: AirPodsViewModel, navigateToPurchase: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        val preview = viewModel.beginHeadTrackingPreview(lifecycleOwner.lifecycle)
        onDispose { preview.close() }
    }
    val textColor = if (isSystemInDarkTheme()) Color.White else Color.Black
    val backdrop = rememberLayerBackdrop()
    Column(
        modifier = Modifier.settingsSurface().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(settingsTopPadding()))
        Column(Modifier.fillMaxWidth().layerBackdrop(backdrop).padding(top = 8.dp).padding(horizontal = 16.dp)) {
            PremiumPrompt(state.billingReady && !state.isPremium, navigateToPurchase)
            StyledToggle(
                label = "Head Gestures",
                checked = state.headGesturesEnabled,
                onCheckedChange = viewModel::setHeadGesturesEnabled,
                enabled = state.isPremium || state.headGesturesEnabled,
                description = stringResource(R.string.head_gestures_details),
                header = true
            )

            repeat(2) { Spacer(Modifier.height(16.dp)) }
            Text(
                "Velocity",
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor.copy(alpha = 0.6f),
                    fontFamily = sfProFamily
                ),
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp, top = 8.dp)
            )
            Plot(state.headTrackingActive, state.headTrackingPeer, textColor)
            Text(
                stringResource(when (state.headTrackingStatus) {
                    HeadTrackingStatus.STARTING -> R.string.head_tracking_starting
                    HeadTrackingStatus.RECEIVING -> R.string.head_tracking_receiving
                    HeadTrackingStatus.UNAVAILABLE -> R.string.head_tracking_no_data
                    HeadTrackingStatus.INACTIVE -> R.string.head_tracking_inactive
                }),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Spacer(Modifier.height(16.dp))
        }
        HeadGestureTest(backdrop, textColor)
        Spacer(Modifier.height(settingsBottomPadding()))
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun HeadGestureTest(backdrop: Backdrop, textColor: Color) {
    var gestureText by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(gestureText) {
        if (gestureText.isNotEmpty()) {
            val started = System.currentTimeMillis()
            delay(3000)
            if (System.currentTimeMillis() - started >= 3000) dismissing = true
        }
    }

    val prompt = stringResource(R.string.shake_your_head_or_nod)
    val yes = stringResource(R.string.head_gesture_yes)
    val no = stringResource(R.string.head_gesture_no)
    val unavailable = stringResource(R.string.head_gesture_unavailable)
    val noData = stringResource(R.string.head_tracking_no_data)
    val medium = TextStyle(fontWeight = FontWeight.Medium, fontFamily = sfProFamily)
    StyledButton(
        onClick = {
            if (testing) return@StyledButton
            testing = true
            dismissing = false
            gestureText = prompt
            scope.launch {
                try {
                    val service = ServiceManager.getService()
                    gestureText = when (service?.testHeadGestures()) {
                        true -> yes
                        false -> no
                        null -> if (service?.headTrackingStatus?.value == HeadTrackingStatus.UNAVAILABLE) {
                            noData
                        } else unavailable
                    }
                } finally {
                    testing = false
                }
            }
        },
        backdrop = backdrop,
        enabled = !testing,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        maxScale = 0.05f
    ) {
        Text(
            "Test Head Gestures",
            style = medium.copy(fontSize = 16.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
        )
    }
    Box(Modifier.padding(top = 12.dp, bottom = 24.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = gestureText,
            transitionSpec = {
                (fadeIn(tween(300)) + slideInVertically(tween(300)) { 40 }).togetherWith(fadeOut(tween(150)))
            }
        ) { text ->
            if (dismissing) {
                LaunchedEffect(Unit) {
                    scope.launch {
                        delay(750)
                        gestureText = ""
                    }
                }
            }
            Text(
                text,
                modifier = if (dismissing) Modifier else Modifier.fillMaxWidth(),
                style = medium.copy(fontSize = 20.sp, textAlign = TextAlign.Center),
                color = if (dismissing) MaterialTheme.colorScheme.onBackground else textColor
            )
        }
    }
}

@Composable
private fun Plot(active: Boolean, peer: String?, axisColor: Color) {
    val points = remember(peer) { HeadTrackingPlotHistory(100) }
    val drawVersion = remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val labelPaint = remember(axisColor) { Paint().apply { color = axisColor.toArgb() } }

    LaunchedEffect(lifecycleOwner, points, active) {
        if (!active) return@LaunchedEffect
        var previousAcceleration: Acceleration? = null
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            HeadTracking.acceleration.collect { acceleration ->
                if (acceleration != previousAcceleration) {
                    points.add(acceleration.horizontal, acceleration.vertical)
                    drawVersion.intValue++
                    previousAcceleration = acceleration
                }
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(28.dp)
    ) {
        val horizontalColor = MaterialTheme.colorScheme.primary
        val verticalColor = MaterialTheme.colorScheme.onPrimary

        Canvas(Modifier.fillMaxSize().padding(16.dp)) {
            // A new sample invalidates only the draw pass, leaving the collector and composition intact.
            drawVersion.intValue
            drawVelocityPlot(points, axisColor, horizontalColor, verticalColor, labelPaint)
        }
    }
}

private fun DrawScope.drawVelocityPlot(
    points: HeadTrackingPlotHistory,
    axisColor: Color,
    horizontalColor: Color,
    verticalColor: Color,
    labelPaint: Paint
) {
    val (width, height) = size
    val maxAbs = maxOf(points.maxMagnitude() * 1.2f, 1000f)
    val xScale = width / points.capacity
    val yScale = (height - 40.dp.toPx()) / (maxAbs * 2)
    val zeroY = height / 2
    val gridColor = axisColor.copy(alpha = 0.1f)
    val gridStroke = 1.dp.toPx()
    for (i in 0..points.capacity step 10) {
        val x = i * xScale
        drawLine(gridColor, Offset(x, 0f), Offset(x, height), gridStroke)
    }
    val limit = maxAbs.toInt()
    for (value in -limit..limit step (maxAbs / 4).toInt()) {
        val y = zeroY - value * yScale
        drawLine(gridColor, Offset(0f, y), Offset(width, y), gridStroke)
    }
    drawLine(axisColor.copy(alpha = 0.3f), Offset(0f, zeroY), Offset(width, zeroY), 1.5.dp.toPx())

    val stroke = 2.dp.toPx()
    var previousHorizontal = Offset.Zero
    var previousVertical = Offset.Zero
    points.forEachSample { index, horizontalValue, verticalValue ->
        val x = index * xScale
        val horizontal = Offset(x, zeroY - horizontalValue * yScale)
        val vertical = Offset(x, zeroY - verticalValue * yScale)
        if (index > 0) {
            drawLine(horizontalColor, previousHorizontal, horizontal, stroke)
            drawLine(verticalColor, previousVertical, vertical, stroke)
        }
        previousHorizontal = horizontal
        previousVertical = vertical
    }

    val canvas = drawContext.canvas.nativeCanvas
    val labelX = 30.dp.toPx()
    labelPaint.textSize = 12.sp.toPx()
    labelPaint.textAlign = Paint.Align.RIGHT
    canvas.drawText(limit.toString(), labelX, 20.dp.toPx(), labelPaint)
    canvas.drawText("0", labelX, zeroY, labelPaint)
    canvas.drawText("-$limit", labelX, height - 10.dp.toPx(), labelPaint)

    fun legend(label: String, color: Color, fromRight: Dp) {
        val radius = 5.dp.toPx()
        val y = 15.dp.toPx()
        drawCircle(color, radius, Offset(width - fromRight.toPx(), y))
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, width - (fromRight - 10.dp).toPx(), y + radius / 2, labelPaint)
    }
    legend("Horizontal", horizontalColor, 150.dp)
    legend("Vertical", verticalColor, 70.dp)
}
