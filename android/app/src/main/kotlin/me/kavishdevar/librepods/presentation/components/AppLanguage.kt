package me.kavishdevar.librepods.presentation.components

import android.app.LocaleConfig
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.LocaleList
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import java.util.Locale

// Read the packaged language list on demand. The build generates it from the available
// translations. Android owns the selection and applies it to future app launches too.
internal fun Context.appLanguages(): List<Locale> {
    val locales = LocaleConfig(this).supportedLocales ?: return emptyList()
    return (0 until locales.size()).mapNotNull { locales[it] }.filter { it.language.isNotEmpty() }.distinct()
}

internal fun List<Locale>.matchingLanguage(current: Locale?): Locale? {
    if (current == null || current in this) return current
    return firstOrNull { LocaleList.matchesLanguageAndScript(it, current) } ?: current
}

internal fun Locale.nativeName(): String =
    getDisplayName(this).replaceFirstChar { it.titlecase(this) }.ifBlank { toLanguageTag() }

private fun Context.openLanguageSettings() {
    try {
        startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", packageName, null)))
    } catch (_: RuntimeException) {
        Toast.makeText(this, R.string.app_language_unavailable, Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun AppLanguagePreference(welcome: Boolean = false) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current.locales
    val title = stringResource(R.string.app_language)
    var languages by remember(context, configuration) { mutableStateOf(emptyList<Locale>()) }
    var selected by remember(context, configuration, welcome) {
        mutableStateOf(if (welcome) null else try {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0)
        } catch (_: RuntimeException) {
            null
        })
    }

    fun showLanguages() {
        try {
            val manager = context.getSystemService(LocaleManager::class.java)
            if (manager != null) {
                val available = context.appLanguages()
                if (available.isNotEmpty()) {
                    selected = available.matchingLanguage(manager.applicationLocales[0])
                    languages = available
                    return
                }
            }
        } catch (_: RuntimeException) {
            // Some OEMs expose the settings screen but fail to read the packaged list.
        }
        context.openLanguageSettings()
    }

    val globe: @Composable () -> Unit = {
        Icon(painterResource(R.drawable.ic_language), null, Modifier.size(22.dp))
    }
    if (welcome) {
        TextButton(onClick = ::showLanguages) {
            globe()
            Text(title, Modifier.padding(start = 8.dp), textAlign = TextAlign.Center)
        }
    } else {
        StyledListItem(
            contentText = title,
            supportingText = selected?.nativeName() ?: stringResource(R.string.app_language_system),
            orientation = StyledListItemOrientation.Vertical,
            leadingContent = globe,
            onClick = ::showLanguages
        )
    }

    if (languages.isNotEmpty()) {
        AppLanguageDialog(languages, selected, onDismiss = { languages = emptyList() }) { locale ->
            languages = emptyList()
            if (locale != selected) {
                try {
                    val manager = checkNotNull(context.getSystemService(LocaleManager::class.java))
                    manager.applicationLocales = if (locale == null) LocaleList.getEmptyLocaleList() else LocaleList(locale)
                    selected = locale
                } catch (_: RuntimeException) {
                    context.openLanguageSettings()
                }
            }
        }
    }
}

@Composable
internal fun AppLanguageDialog(
    languages: List<Locale>,
    selected: Locale?,
    onDismiss: () -> Unit,
    onSelect: (Locale?) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.heightIn(max = 560.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.app_language),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, stringResource(R.string.scene_close))
                    }
                }
                HorizontalDivider()
                LazyColumn(Modifier.selectableGroup()) {
                    item(key = "system") {
                        LanguageOption(stringResource(R.string.app_language_system), selected == null) { onSelect(null) }
                    }
                    items(languages, key = { it.toLanguageTag() }) { locale ->
                        LanguageOption(locale.nativeName(), locale == selected) { onSelect(locale) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
