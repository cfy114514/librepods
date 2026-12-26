package me.kavishdevar.librepods.presentation.components.apple

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.ListeningShortcut
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import me.kavishdevar.librepods.shortcuts.requestListeningShortcutPin

@Composable
private fun ListeningShortcut.label() = stringResource(
    R.string.listening_shortcut_pair,
    stringResource(listeningLabel(first)),
    stringResource(listeningLabel(second))
)

@Composable
internal fun ListeningShortcutSettings(
    modes: List<Int>,
    selected: ListeningShortcut,
    select: (ListeningShortcut) -> Unit
) {
    val choices = remember(modes) { ListeningShortcut.entries.filter { it.available(modes) } }
    if (choices.isEmpty()) return
    val context = LocalContext.current
    var showing by rememberSaveable { mutableStateOf(false) }
    StyledListItem(
        contentText = stringResource(R.string.listening_shortcut_title),
        supportingText = if (selected in choices) selected.label() else stringResource(R.string.listening_shortcut_unavailable),
        orientation = StyledListItemOrientation.Vertical,
        onClick = { showing = true }
    )
    if (showing) {
        Dialog(onDismissRequest = { showing = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ListeningShortcutPicker(
                choices = choices,
                selected = selected,
                select = select,
                pin = {
                    if (!requestListeningShortcutPin(context)) {
                        Toast.makeText(context, R.string.listening_shortcut_pin_unavailable, Toast.LENGTH_LONG).show()
                    }
                },
                close = { showing = false }
            )
        }
    }
}

@Composable
internal fun ListeningShortcutPicker(
    choices: List<ListeningShortcut>,
    selected: ListeningShortcut,
    select: (ListeningShortcut) -> Unit,
    pin: () -> Unit,
    close: () -> Unit
) {
    Surface(
        modifier = Modifier.widthIn(max = 500.dp).padding(16.dp).fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(painterResource(R.drawable.ic_shortcut_listening), null, Modifier.size(40.dp))
                Text(
                    stringResource(R.string.listening_shortcut_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Text(
                stringResource(R.string.listening_shortcut_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                choices.forEach { option ->
                    val active = option == selected
                    Surface(
                        color = if (active) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .selectable(active, role = Role.RadioButton) { if (!active) select(option) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(
                                selected = active,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.onPrimaryContainer)
                            )
                            Text(
                                option.label(),
                                style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading)
                            )
                        }
                    }
                }
            }
            Button(
                onClick = pin,
                enabled = selected in choices,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) {
                Text(stringResource(R.string.listening_shortcut_pin), textAlign = TextAlign.Center)
            }
            TextButton(onClick = close, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.scene_close))
            }
        }
    }
}
