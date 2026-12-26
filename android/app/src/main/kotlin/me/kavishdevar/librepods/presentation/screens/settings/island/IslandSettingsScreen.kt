package me.kavishdevar.librepods.presentation.screens.settings.island

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel

@Composable
internal fun IslandSettingsRoute(
    viewModel: AppSettingsViewModel,
    page: IslandPage,
    navigateBack: (() -> Unit)?,
    navigate: (IslandPage) -> Unit
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    IslandEditor(page, ui.settings, rememberIslandPreview(ui.settings), navigateBack, navigate) { edited ->
        viewModel.updateSettings { it.copy(islandSettings = page.merge(it.islandSettings, edited)) }
    }
}

@Composable
internal fun IslandDefaults(
    settings: IslandSettings,
    accessible: Boolean,
    change: IslandEdit,
    navigate: (IslandPage) -> Unit
) {
    StyledList(title = stringResource(R.string.default_style)) {
        styledListItem(
            contentText = stringResource(R.string.expanded),
            selected = settings.enableExpanded,
            onClick = { change { it.copy(enableExpanded = true) } }
        )
        styledListItem(
            contentText = stringResource(R.string.compact),
            selected = !settings.enableExpanded,
            onClick = { change { it.copy(enableExpanded = false) } }
        )
    }
    StyledList {
        styledToggle(
            label = stringResource(R.string.overlay_material_style),
            description = stringResource(R.string.overlay_material_island),
            checked = settings.useMaterialStyle,
            onCheckedChange = { next -> change { it.copy(useMaterialStyle = next) } }
        )
    }
    IslandAccess(settings, accessible, change)
    // A compact notification can be expanded by touch even if it starts compact.
    StyledList(title = stringResource(R.string.expanded)) {
        styledToggle(
            label = stringResource(R.string.listening_mode_controls),
            checked = settings.showListeningModeControl,
            onCheckedChange = { next -> change { it.copy(showListeningModeControl = next) } }
        )
        styledListItem(
            contentText = stringResource(R.string.size_and_position),
            onClick = { navigate(IslandPage.ExpandedGeometry) }
        )
        styledListItem(
            contentText = stringResource(R.string.customize),
            onClick = { navigate(IslandPage.ExpandedAppearance) }
        )
    }
    StyledList(title = stringResource(R.string.compact)) {
        styledListItem(
            contentText = stringResource(R.string.size_and_position),
            onClick = { navigate(IslandPage.CompactGeometry) }
        )
        styledListItem(
            contentText = stringResource(R.string.customize),
            onClick = { navigate(IslandPage.CompactAppearance) }
        )
    }
}

@Composable
internal fun IslandAccess(settings: IslandSettings, accessible: Boolean, change: IslandEdit) {
    val context = LocalContext.current
    StyledList {
        styledToggle(
            label = stringResource(R.string.keep_compact_island_visible),
            description = stringResource(R.string.island_accessibility_service_needed),
            checked = settings.keepCompactVisible,
            enabled = accessible || settings.keepCompactVisible,
            onCheckedChange = { next -> change { it.copy(keepCompactVisible = next) } }
        )
        styledListItem(
            contentText = stringResource(R.string.accessibility_service),
            supportingText = stringResource(if (accessible) R.string.available else R.string.not_available),
            onClick = {
                try {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: RuntimeException) {
                    Toast.makeText(context, R.string.translation_settings_unavailable, Toast.LENGTH_LONG).show()
                }
            }
        )
    }
}
