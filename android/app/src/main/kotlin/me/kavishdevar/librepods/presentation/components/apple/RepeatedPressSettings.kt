package me.kavishdevar.librepods.presentation.components.apple

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.data.RepeatedPresses
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.repeatedPressChoices
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem

private enum class PressSlot(val side: StemShortcutSide, val press: StemPressType) {
    LEFT_DOUBLE(StemShortcutSide.LEFT, StemPressType.DOUBLE_PRESS),
    RIGHT_DOUBLE(StemShortcutSide.RIGHT, StemPressType.DOUBLE_PRESS),
    LEFT_TRIPLE(StemShortcutSide.LEFT, StemPressType.TRIPLE_PRESS),
    RIGHT_TRIPLE(StemShortcutSide.RIGHT, StemPressType.TRIPLE_PRESS);

    @Composable
    fun label(): String {
        val ear = stringResource(if (side == StemShortcutSide.LEFT) R.string.left else R.string.right)
        return stringResource(
            if (press == StemPressType.DOUBLE_PRESS) R.string.stem_repeat_double else R.string.stem_repeat_triple, ear
        )
    }
}

private val draftSaver = listSaver<RepeatedPresses, String>(
    save = { listOf(it.leftDouble.name, it.rightDouble.name, it.leftTriple.name, it.rightTriple.name) },
    restore = { saved ->
        val actions = saved.mapNotNull(StemAction::fromString)
        if (actions.size == 4) RepeatedPresses(actions[0], actions[1], actions[2], actions[3]) else null
    }
)

@Composable
internal fun RepeatedPressSettings(
    model: AirPodsModel,
    current: RepeatedPresses,
    save: (RepeatedPresses) -> Unit
) {
    val options = remember(model) { model.repeatedPressChoices() }
    if (options.isEmpty()) return
    var open by rememberSaveable(model) { mutableStateOf(false) }
    val effective = current.supportedBy(model)
    StyledListItem(
        contentText = stringResource(R.string.stem_repeat_title),
        supportingText = stringResource(
            if (effective.customDouble || effective.customTriple) R.string.stem_repeat_custom
            else R.string.stem_repeat_default
        ),
        orientation = StyledListItemOrientation.Vertical,
        onClick = { open = true }
    )
    if (open) {
        Dialog(
            onDismissRequest = { open = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                RepeatedPressEditor(model, effective, onCancel = { open = false }) { selected ->
                    open = false
                    save(selected)
                }
            }
        }
    }
}

@Composable
internal fun RepeatedPressEditor(
    model: AirPodsModel,
    current: RepeatedPresses,
    onCancel: () -> Unit,
    onSave: (RepeatedPresses) -> Unit
) {
    var draft by rememberSaveable(model, current, stateSaver = draftSaver) { mutableStateOf(current) }
    var editing by rememberSaveable(model, current) { mutableStateOf<PressSlot?>(null) }
    val slot = editing
    val summaryScroll = rememberScrollState()
    BackHandler(enabled = slot != null) { editing = null }
    Surface(
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(max = 640.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column {
            Column(
                Modifier.weight(1f, fill = false)
                    .verticalScroll(if (slot == null) summaryScroll else rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    slot?.label() ?: stringResource(R.string.stem_repeat_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge
                )
                if (slot == null) {
                    Text(
                        stringResource(R.string.stem_repeat_help),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val volume = draft.copy(leftDouble = StemAction.VOLUME_DOWN, rightDouble = StemAction.VOLUME_UP)
                    val usingVolume = draft == volume
                    FilledTonalButton(
                        onClick = { draft = volume },
                        enabled = !usingVolume,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth().semantics { selected = usingVolume }
                    ) {
                        if (usingVolume) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.stem_repeat_volume), textAlign = TextAlign.Center)
                    }
                    StyledList {
                        for (item in PressSlot.entries) {
                            val action = checkNotNull(draft.action(item.side, item.press))
                            styledListItem(
                                contentText = item.label(),
                                supportingText = stringResource(action.stemActionLabel()),
                                orientation = StyledListItemOrientation.Vertical,
                                onClick = { editing = item }
                            )
                        }
                    }
                    TextButton(onClick = { draft = RepeatedPresses() }, enabled = draft.customDouble || draft.customTriple) {
                        Text(stringResource(R.string.reset))
                    }
                } else {
                    StyledList {
                        for (action in model.repeatedPressChoices()) {
                            styledListItem(
                                contentText = stringResource(action.stemActionLabel()),
                                selected = draft.action(slot.side, slot.press) == action,
                                onClick = {
                                    draft = draft.assigned(slot.side, slot.press, action)
                                    editing = null
                                }
                            )
                        }
                    }
                }
            }
            HorizontalDivider()
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
            ) {
                if (slot == null) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { onSave(draft.supportedBy(model)) }, enabled = draft != current) {
                        Text(stringResource(R.string.stem_repeat_save))
                    }
                } else {
                    TextButton(onClick = { editing = null }) { Text(stringResource(R.string.back)) }
                }
            }
        }
    }
}
