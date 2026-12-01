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

package me.kavishdevar.librepods.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.ListItemOrientation
import me.kavishdevar.librepods.presentation.components.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.StyledButton
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListScope
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.navigation.Screen
import me.kavishdevar.librepods.presentation.viewmodel.PurchaseViewModel
import me.kavishdevar.librepods.utils.XposedState

@Composable
fun PurchaseScreen(
    viewModel: PurchaseViewModel = viewModel(),
    backStack: SnapshotStateList<Screen>
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val state by viewModel.uiState.collectAsState()

    val backdrop = rememberLayerBackdrop()

    SettingsColumn(
        modifier = Modifier.layerBackdrop(backdrop).verticalScroll(scrollState).background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        me.kavishdevar.librepods.presentation.components.BillingStatusNotice(
            state.billingReady, state.billingError, viewModel::refreshBilling)
        LaunchedEffect(state.billingReady, state.isPremium) {
            if (state.billingReady && state.isPremium && backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        }
        if (state.billingReady && !state.isPremium) {
            StyledList(title = stringResource(R.string.free_features)) {
                Feature(R.string.ear_detection, R.string.ear_detection_description)
                Feature(R.string.battery, R.string.battery_description)
                Feature(R.string.noise_control, R.string.noise_control_description)
                if (XposedState.isAvailable) {
                    StyledListItem(
                        name = "${stringResource(R.string.hearing_aid)} (${stringResource(R.string.requires_xposed)})",
                        description = stringResource(R.string.hearing_aid_description)
                            .substringBefore("\n\n"),
                        enabled = false,
                        orientation = ListItemOrientation.Vertical
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            StyledList(title = stringResource(R.string.advanced_features), description = stringResource(R.string.feature_availability_disclaimer)) {
                Feature(R.string.conversational_awareness, R.string.conversational_awareness_description)
                Feature(R.string.digital_assistant_on_long_press, R.string.digital_assistant_on_long_press_description)
                Feature(R.string.head_gestures, R.string.head_gestures_details)
                Feature(R.string.advanced_device_settings, R.string.advanced_device_settings_description)
                Feature(R.string.automatic_connection, R.string.automatic_connection_description)
                Feature(R.string.customizations, R.string.customizations_description)
                Feature(R.string.support_the_development, R.string.support_development_description)
            }

            Spacer(modifier = Modifier.height(24.dp))

            PurchaseButton(stringResource(R.string.buy_price, state.price), purchase = true) { viewModel.purchase(context) }
            Spacer(modifier = Modifier.height(8.dp))
            PurchaseButton(stringResource(R.string.restore_purchases), purchase = false, onClick = viewModel::restorePurchases)
        }
    }
}

@Composable
private fun StyledListScope.Feature(name: Int, description: Int) {
    StyledListItem(
        name = stringResource(name),
        description = stringResource(description),
        enabled = false,
        orientation = ListItemOrientation.Vertical
    )
}


@Composable
private fun PurchaseButton(label: String, purchase: Boolean, onClick: () -> Unit) {
    StyledButton(
        onClick = onClick, backdrop = rememberLayerBackdrop(), modifier = Modifier.fillMaxWidth(),
        maxScale = 0.05f, isInteractive = purchase,
        surfaceColor = if (purchase) MaterialTheme.colorScheme.primary else Color.Unspecified,
        materialButtonStyle = if (purchase) MaterialButtonStyle.Filled else MaterialButtonStyle.Outlined
    ) {
        Text(
            label,
            style = if (purchase) MaterialTheme.typography.bodyMediumEmphasized else MaterialTheme.typography.bodyMedium,
            color = if (purchase) MaterialTheme.colorScheme.onPrimary else Color.Unspecified
        )
    }
}
