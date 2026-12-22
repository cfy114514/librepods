package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AndroidStemShortcuts
import me.kavishdevar.librepods.data.StemShortcutOption
import me.kavishdevar.librepods.data.StemShortcutTarget

@Composable
internal fun ShortcutPicker(onDismiss: () -> Unit, choose: (StemShortcutTarget) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val options by produceState<List<StemShortcutOption>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            runCatching { AndroidStemShortcuts(context).options() }.getOrDefault(emptyList())
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stem_shortcut_choose)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.stem_shortcut_cancel)) } },
        text = {
            val matches = options.orEmpty().filter {
                it.label.contains(query, ignoreCase = true) || it.detail.contains(query, ignoreCase = true)
            }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                item {
                    Text(stringResource(R.string.stem_shortcut_behavior))
                    OutlinedTextField(query, { query = it }, singleLine = true,
                        label = { Text(stringResource(R.string.stem_shortcut_search)) })
                }
                if (matches.isEmpty()) item {
                    Text(stringResource(if (options == null) R.string.stem_shortcut_loading
                        else R.string.stem_shortcut_no_matches))
                }
                items(matches) { option ->
                    TextButton(onClick = { choose(option.target) }) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(option.label)
                            Text(option.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    )
}
