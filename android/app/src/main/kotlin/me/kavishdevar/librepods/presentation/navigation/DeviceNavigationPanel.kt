package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.apple.BatterySummary
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.icons.LocalIcons

@Composable
internal fun DeviceNavigationPanel(
    connected: List<ConnectedAccessory>,
    selected: Screen,
    tabletop: Boolean,
    select: (Screen, ConnectedAccessory?) -> Unit
) {
    val devices = stringResource(R.string.devices)
    val settings = stringResource(R.string.settings)
    val icons = LocalIcons.current
    val root = { select(Screen.DeviceList, null) }
    val openSettings = { select(Screen.AppSettings, null) }
    val modifier = Modifier.fillMaxSize()
        .semantics { paneTitle = devices }
        .windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = 16.dp, vertical = 12.dp)
        .selectableGroup()
    Box(Modifier.fillMaxSize()) {
        if (tabletop) {
            Column(
                modifier = modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Brand(Modifier.weight(1f))
                    IconButton(onClick = openSettings) { Icon(icons.Settings, settings) }
                }
                LazyRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "devices") {
                        NavigationTile(
                            devices, icons.Bluetooth, selected == Screen.DeviceList, root, Modifier.width(176.dp)
                        )
                    }
                    items(connected, key = { it.address.value }) { peer ->
                        AccessoryTile(peer, selected, select, Modifier.width(276.dp))
                    }
                }
            }
            HorizontalDivider(Modifier.align(Alignment.BottomCenter))
        } else {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Brand(Modifier.padding(vertical = 12.dp))
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "devices") {
                        NavigationTile(devices, icons.Bluetooth, selected == Screen.DeviceList, root)
                    }
                    if (connected.isNotEmpty()) {
                        item(key = "connected") {
                            Text(
                                stringResource(R.string.island_connected_text),
                                Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    items(connected, key = { it.address.value }) { peer ->
                        AccessoryTile(peer, selected, select)
                    }
                }
                HorizontalDivider()
                NavigationTile(settings, icons.Settings, selected == Screen.AppSettings, openSettings)
            }
            VerticalDivider(Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
private fun Brand(modifier: Modifier) {
    Text(
        text = stringResource(R.string.app_name),
        modifier = modifier.padding(horizontal = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun AccessoryTile(
    peer: ConnectedAccessory,
    selected: Screen,
    select: (Screen, ConnectedAccessory?) -> Unit,
    modifier: Modifier = Modifier
) {
    key(peer.device) {
        val device = peer.device
        val metadata by device.metadata.collectAsStateWithLifecycle()
        val readings = remember(device) { device.state.map { it.battery }.distinctUntilChanged() }
        val battery by readings.collectAsStateWithLifecycle(remember(device) { device.state.value.battery })
        val spec = AirPodsSpecs.getSpec(metadata.model)
        val target = Screen.AppleScreen(peer.address)
        NavigationTile(
            name = metadata.name.ifBlank { spec.name },
            icon = LocalIcons.current.fromName(metadata.iconName) ?: LocalIcons.current.Headphones,
            selected = selected == target,
            onClick = { select(target, peer) },
            modifier = modifier
        ) {
            if (battery.isNotEmpty()) BatterySummary(battery, spec, debug = false)
        }
    }
}

@Composable
private fun NavigationTile(
    name: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: (@Composable () -> Unit)? = null
) {
    val material = LocalDesign.current.system == DesignSystem.Material
    val colors = MaterialTheme.colorScheme
    val background = when {
        selected -> colors.primaryContainer
        detail != null -> colors.surfaceContainerLowest
        else -> Color.Transparent
    }
    val text = if (selected) colors.onPrimaryContainer else colors.onSurface
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(if (material) 26.dp else 16.dp))
            .background(background)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = if (detail != null) 76.dp else 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(if (detail != null) 32.dp else 24.dp), tint = if (selected) text else colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                name, color = text, style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            detail?.invoke()
        }
        if (selected) Icon(LocalIcons.current.Check, null, Modifier.size(18.dp), tint = text)
    }
}
