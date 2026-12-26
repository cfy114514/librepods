package me.kavishdevar.librepods.presentation.screens

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.updates.currentRelease
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.icons.LocalIcons

/** Sibling buttons keep "dismiss" out of the open action's touch and accessibility targets. */
@Composable
internal fun ReleaseNotice(open: () -> Unit, dismiss: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clickable(role = Role.Button, onClick = open)
                    .padding(start = 20.dp, end = 4.dp, top = 14.dp, bottom = 14.dp)
            ) {
                Text(stringResource(R.string.what_s_new), style = MaterialTheme.typography.titleMedium)
                Text(currentRelease, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr))
            }
            IconButton(onClick = dismiss, modifier = Modifier.padding(end = 6.dp).size(48.dp)) {
                Icon(LocalIcons.current.Close, stringResource(R.string.release_dismiss), Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun ReleaseNotesScreen(navigateBack: (() -> Unit)?) {
    val icons = LocalIcons.current
    StyledScaffold(title = stringResource(R.string.what_s_new), navigateBack = navigateBack) { top, bottom ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = top + 16.dp, bottom = bottom + 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icons.AirPodsPro3, null, Modifier.size(48.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                                Text(currentRelease, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                            }
                        }
                    }
                }
                item { Highlight(icons.SpeakerMax, R.string.stem_repeat_title, R.string.release_stem) }
                item { Highlight(icons.Overlay, R.string.listening_shortcut_title, R.string.listening_shortcut_description) }
                item { Highlight(icons.AirPodsPro3, R.string.conversation_awareness, R.string.release_conversation) }
                item { Highlight(icons.AirPodsMax, R.string.battery_session_title, R.string.release_max) }
                if (Build.VERSION.SDK_INT >= 37) {
                    item { Highlight(icons.Bluetooth, R.string.allow_bluetooth_control, R.string.release_audio_control) }
                }
                item {
                    Highlight(ImageVector.vectorResource(R.drawable.ic_language), R.string.app_language,
                        R.string.release_app_language)
                }
                item { Highlight(icons.Settings, R.string.release_wide_title, R.string.release_wide) }
            }
        }
    }
}

@Composable
private fun Highlight(icon: ImageVector, @StringRes title: Int, @StringRes body: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(body),
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
