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

package me.kavishdevar.librepods.presentation.screens

import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AirPodsNameProblem
import me.kavishdevar.librepods.data.airPodsNameProblem
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.presentation.theme.systemAppleColors
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenameScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val keyboardController = LocalSoftwareKeyboardController.current

    SettingsColumn(Modifier.settingsSurface()) {
        key(viewModel, state.selectedPeer, state.selectedPeerVersion, state.serviceBindingId) {
            val focusRequester = remember { FocusRequester() }
            val initialName = remember { state.deviceName }
            val textFieldState = rememberTextFieldState(initialText = initialName)
            val submit = remember { viewModel.createRenameEditor() }
            var edited by remember { mutableStateOf(false) }
            var unavailable by remember { mutableStateOf(false) }
            val name = textFieldState.text.toString()
            val problem = airPodsNameProblem(name)
            LaunchedEffect(focusRequester) {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
            LaunchedEffect(name) {
                if (name != initialName) edited = true
                if (!edited || problem != null) return@LaunchedEffect
                delay(250)
                unavailable = !submit(name)
            }
            DisposableEffect(textFieldState, submit) {
                onDispose {
                    val lastName = textFieldState.text.toString()
                    if ((edited || lastName != initialName) && airPodsNameProblem(lastName) == null) submit(lastName)
                }
            }
            DeviceNameInput(textFieldState, focusRequester)
            val error = when (problem) {
                AirPodsNameProblem.EMPTY -> R.string.rename_name_empty
                AirPodsNameProblem.TOO_LONG -> R.string.rename_name_too_long
                AirPodsNameProblem.INVALID -> R.string.rename_name_invalid
                null -> if (unavailable) R.string.rename_connect_first else null
            }
            if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }

    }
}

@Composable
private fun DeviceNameInput(inputState: TextFieldState, focusRequester: FocusRequester) {
    if (LocalDesignSystem.current == DesignSystem.Material) {
        TextField(
            state = inputState,
            placeholder = {
                Text(
                    text = "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                )
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .focusRequester(focusRequester)
        )
    } else {
        val colors = systemAppleColors()
        val textColor = colors.onSurface
        val style = TextStyle(fontSize = 16.sp, color = textColor, fontFamily = sfProFamily)
        val hasText = inputState.text.isNotEmpty()
        val density = LocalDensity.current
        val spacerHeight by animateDpAsState(
            targetValue = if (hasText) with(density) { 32.sp.toDp() } else 0.dp,
            label = "labelSpacer"
        )

        val transition = updateTransition(hasText, label = "floating")
        val yOffset by transition.animateDp(label = "y") {
            if (it) with(density) { (-48).sp.toDp() } else 0.dp
        }

        Spacer(modifier = Modifier.height(spacerHeight))

        Box(
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .background(
                        colors.surface,
                        RoundedCornerShape(28.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .pointerInput(Unit) {
                        detectTapGestures {
                            focusRequester.requestFocus()
                        }
                    }
            ) {
                BasicTextField(
                    state = inputState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = style,
                    cursorBrush = SolidColor(textColor),
                    decorator = { innerTextField ->
                        Row(
                            modifier = Modifier.padding(top = 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    "", modifier = Modifier.offset { IntOffset(0, yOffset.roundToPx()) },
                                    style = style.copy(fontWeight = FontWeight.Light, color = textColor.copy(alpha = 0.8f))
                                )
                                innerTextField()
                            }
                            if (hasText) {
                                IconButton(onClick = { inputState.clearText() }) {
                                    Text("􀁡", style = style.copy(color = textColor.copy(alpha = 0.6f)))
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp)
                        .focusRequester(focusRequester)
                )
            }
        }
    }
}
