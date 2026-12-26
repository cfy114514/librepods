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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.RenameProblem
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.renameProblem
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.navigation.ProtectEdits
import me.kavishdevar.librepods.presentation.components.primitives.StyledInputField
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun RenameScreen(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsState()
    val connection by viewModel.connection.collectAsState()
    val session = viewModel.controls.sessionId
    key(viewModel, session) {
        RenameEditor(uiState.metadata.name, connection == ConnectionState.CONNECTED, navigateBack) {
            viewModel.renameDevice(it, session)
        }
    }
}

@Composable
internal fun RenameEditor(
    current: String,
    connected: Boolean,
    navigateBack: (() -> Unit)?,
    save: suspend (String) -> Boolean,
) {
    val text = rememberTextFieldState(initialText = current)
    val name = text.text.toString()
    val issue = remember(name) { renameProblem(name) }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf<String?>(null) }
    ProtectEdits(name != current && name != submitted)
    var failed by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    StyledScaffold(
        title = stringResource(R.string.name),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            StyledInputField(text, focusRequester)

            val hint = when {
                !connected -> R.string.not_connected
                issue == RenameProblem.EMPTY -> R.string.rename_empty
                issue == RenameProblem.TOO_LONG -> R.string.rename_too_long
                issue == RenameProblem.INVALID -> R.string.rename_invalid
                pending -> R.string.rename_sending
                failed == name -> R.string.rename_failed
                submitted == name -> R.string.rename_sent
                else -> null
            }
            if (hint != null) Text(
                text = stringResource(hint),
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = if (issue != null || failed == name) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
            )
            val ready = connected && !pending && issue == null && name != current && submitted != name
            StyledListItem(
                contentText = stringResource(R.string.rename_save),
                enabled = ready,
                onClick = {
                    if (ready && !pending) {
                        pending = true
                        failed = null
                        keyboardController?.hide()
                        scope.launch {
                            try {
                                if (save(name)) submitted = name else failed = name
                            } finally {
                                pending = false
                            }
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.height(bottomPadding))

        }
    }
}
