package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.presentation.components.apple.stemActionLabel
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.services.HeadMediaSession

/** Deliberately held only while the preview screen is visible, never saved. */
internal class HeadMediaPanel {
    var session by mutableStateOf<HeadMediaSession?>(null)
        private set
    var unavailable by mutableStateOf(false)
        private set
    var sent by mutableStateOf<StemAction?>(null)
        private set

    fun start(create: () -> HeadMediaSession?) {
        if (session != null) return
        session = create()
        unavailable = session == null
    }

    fun stop(blocked: Boolean = false) {
        val previous = session
        session = null
        unavailable = blocked
        sent = null
        previous?.stop()
    }

    suspend fun listen(owner: HeadMediaSession) {
        owner.listen { if (owner === session) sent = it }
        if (owner === session) stop(blocked = true)
    }
}

@Composable
internal fun HeadMediaControls(
    panel: HeadMediaPanel,
    actions: HeadMediaActions,
    available: Boolean,
    premium: Boolean,
    start: (HeadMediaActions) -> HeadMediaSession?,
    save: (HeadMediaActions) -> Unit
) {
    var choosing by remember(actions) { mutableStateOf<Boolean?>(null) }
    val session = panel.session
    val running = session != null
    val allowed = actions.directions.enabled
    val canStart = available && premium && allowed
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        panel.stop()
        choosing = null
    }
    DisposableEffect(panel) { onDispose { panel.stop() } }
    LaunchedEffect(panel, session, canStart, actions) {
        if (session == null) return@LaunchedEffect
        if (canStart && session.actions == actions) panel.listen(session) else panel.stop()
    }
    StyledList(
        title = stringResource(R.string.head_media_title),
        description = stringResource(R.string.head_media_help),
        surfaceColor = Color.Transparent
    ) {
        styledToggle(
            label = stringResource(R.string.head_media_enable),
            checked = running,
            enabled = running || canStart,
            onCheckedChange = { enable ->
                if (!enable) panel.stop() else if (canStart) panel.start { start(actions) }
            }
        )
        for (nod in listOf(true, false)) {
            styledListItem(
                contentText = stringResource(if (nod) R.string.head_media_nod else R.string.head_media_shake),
                supportingText = stringResource(actions.action(nod)?.stemActionLabel() ?: R.string.off),
                orientation = StyledListItemOrientation.Vertical,
                onClick = if (running || !premium) null else ({ choosing = nod })
            )
        }
    }
    val status = when {
        !allowed -> stringResource(R.string.head_media_disabled)
        !available -> stringResource(R.string.head_media_preview)
        panel.unavailable -> stringResource(R.string.head_media_unavailable)
        else -> panel.sent?.let {
            stringResource(R.string.head_media_sent, stringResource(it.stemActionLabel()))
        }
    }
    if (status != null) Text(
        text = status,
        style = MaterialTheme.typography.bodyMedium,
        color = if (panel.unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    )
    val nod = choosing
    if (nod != null && !running && premium) {
        HeadActionPicker(nod, actions.action(nod), dismiss = { choosing = null }) { action ->
            choosing = null
            panel.stop()
            save(if (nod) actions.copy(nod = action) else actions.copy(shake = action))
        }
    }
}

@Composable
private fun HeadActionPicker(
    nod: Boolean,
    selected: StemAction?,
    dismiss: () -> Unit,
    choose: (StemAction?) -> Unit
) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(max = 640.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.extraLarge
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Text(
                            stringResource(if (nod) R.string.head_media_nod else R.string.head_media_shake),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 12.dp).semantics { heading() }
                        )
                        StyledList {
                            for (action in HeadMediaActions.choices + null) {
                                styledListItem(
                                    contentText = stringResource(action?.stemActionLabel() ?: R.string.off),
                                    selected = action == selected,
                                    onClick = { choose(action) }
                                )
                            }
                        }
                    }
                    TextButton(modifier = Modifier.align(Alignment.End), onClick = dismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}
