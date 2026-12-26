package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AndroidStemShortcuts
import me.kavishdevar.librepods.data.StemShortcutCatalog
import me.kavishdevar.librepods.data.StemShortcutOption
import me.kavishdevar.librepods.data.StemShortcutTarget

@Composable
internal fun ShortcutPicker(
    selected: StemShortcutTarget?,
    onDismiss: () -> Unit,
    choose: (StemShortcutTarget) -> Unit
) {
    val context = LocalContext.current
    val source = remember(context) { AndroidStemShortcuts(context) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        key(source) {
            ShortcutPickerContent(
                selected = selected,
                load = { withContext(Dispatchers.IO) { StemShortcutCatalog(source.options()) } },
                available = { withContext(Dispatchers.IO) { source.isAvailable(it) } },
                onDismiss = onDismiss,
                choose = choose
            )
        }
    }
}

@Composable
internal fun ShortcutPickerContent(
    selected: StemShortcutTarget?,
    load: suspend () -> StemShortcutCatalog,
    available: suspend (StemShortcutTarget) -> Boolean,
    onDismiss: () -> Unit,
    choose: (StemShortcutTarget) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf<StemShortcutCatalog?>(null) }
    var checking by remember { mutableStateOf<StemShortcutTarget?>(null) }
    val submit by rememberUpdatedState(choose)
    val list = rememberLazyListState()
    val matches = remember(options, query, selected) { options?.filter(query, selected).orEmpty() }
    LaunchedEffect(reload) {
        options = null
        failed = false
        try {
            options = load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            failed = true
        }
    }
    LaunchedEffect(query, reload) { list.scrollToItem(0) }
    LaunchedEffect(checking) {
        val target = checking ?: return@LaunchedEffect
        val valid = try {
            available(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            false
        }
        if (valid) {
            submit(target)
        } else {
            // Apps can disappear between opening the picker and tapping a row.
            // Keep the user's old binding until a fresh choice succeeds.
            checking = null
            gone = true
            reload++
        }
    }
    Surface(
        modifier = Modifier.widthIn(max = 560.dp).heightIn(max = 740.dp).padding(12.dp).fillMaxSize(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val short = maxHeight < 340.dp
            val focus = LocalFocusManager.current
            val colors = MaterialTheme.colorScheme
            Column(Modifier.fillMaxSize().padding(top = if (short) 6.dp else 12.dp)) {
                if (!short) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.stem_shortcut_choose), style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f).semantics { heading() }
                        )
                        ClosePicker(onDismiss)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = if (short) 4.dp else 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it.take(160) },
                        modifier = Modifier.weight(1f),
                        enabled = checking == null,
                        shape = MaterialTheme.shapes.large,
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        label = { Text(stringResource(R.string.stem_shortcut_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = if (query.isEmpty()) null else {
                            { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, stringResource(R.string.clear_text)) } }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
                    )
                    if (short) ClosePicker(onDismiss)
                }
                LazyColumn(
                    state = list,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (gone) item(key = "gone") { PickerStatus(R.string.stem_picker_gone, error = true) }
                    if (query.isBlank() && !failed) item(key = "help") { ShortcutHelp() }
                    when {
                        failed -> item(key = "error") {
                            PickerStatus(R.string.stem_shortcut_load_failed, error = true)
                            TextButton(onClick = { reload++ }) { Text(stringResource(R.string.stem_shortcut_retry)) }
                        }
                        options == null -> item(key = "loading") { PickerStatus(R.string.stem_shortcut_loading) }
                        matches.isEmpty() -> item(key = "empty") { PickerStatus(R.string.stem_shortcut_no_matches) }
                    }
                    items(matches, key = { it.target.toString() }) { option ->
                        val active = option.target == selected
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp).clip(MaterialTheme.shapes.medium)
                                .background(if (active) colors.primaryContainer else colors.surfaceContainerHigh)
                                .selectable(active, enabled = checking == null, role = Role.Button) {
                                    if (checking == null) checking = option.target
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShortcutRowText(option, active, Modifier.weight(1f))
                            if (checking == option.target) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else if (active) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = colors.onPrimaryContainer)
                            }
                        }
                    }
                }
                if (checking != null) PickerStatus(R.string.stem_picker_checking)
            }
        }
    }
}

@Composable
private fun ClosePicker(onDismiss: () -> Unit) {
    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.stem_shortcut_cancel)) }
}

@Composable
private fun PickerStatus(label: Int, error: Boolean = false) {
    Text(
        stringResource(label),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
private fun ShortcutHelp() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { expanded = !expanded }.padding(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.stem_picker_help), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null)
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.stem_shortcut_behavior), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ShortcutRowText(option: StemShortcutOption, active: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Text(
            option.label, style = MaterialTheme.typography.titleMedium,
            color = if (active) colors.onPrimaryContainer else colors.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Text(
            option.detail, style = MaterialTheme.typography.bodySmall,
            color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}
