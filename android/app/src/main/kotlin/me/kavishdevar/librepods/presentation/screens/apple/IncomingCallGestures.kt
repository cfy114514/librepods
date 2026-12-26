package me.kavishdevar.librepods.presentation.screens.apple

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.presentation.ConnectionHealthAction
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.openConnectionHealthSettings
import me.kavishdevar.librepods.services.canControlCalls

@Composable
internal fun IncomingCallGestures(
    settings: AppleSettings,
    premium: Boolean,
    update: ((AppleSettings) -> AppleSettings) -> Unit
) {
    val context = LocalContext.current
    var permitted by remember(context) { mutableStateOf(context.canControlCalls()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permitted = context.canControlCalls() }
    val choices = settings.incomingCallGestures
    StyledList(title = stringResource(R.string.gesture_incoming_calls)) {
        styledToggle(
            label = stringResource(R.string.head_gestures),
            checked = settings.headGesturesEnabled,
            enabled = premium || settings.headGesturesEnabled,
            onCheckedChange = { enabled ->
                if (!enabled || premium) update { it.copy(headGesturesEnabled = enabled) }
            }
        )
        if (settings.headGesturesEnabled) {
            styledToggle(
                label = stringResource(R.string.gesture_nod_answer),
                checked = choices.nod,
                onCheckedChange = { nod ->
                    update { it.copy(incomingCallGestures = it.incomingCallGestures.copy(nod = nod)) }
                }
            )
            styledToggle(
                label = stringResource(R.string.gesture_shake_decline),
                checked = choices.shake,
                onCheckedChange = { shake ->
                    update { it.copy(incomingCallGestures = it.incomingCallGestures.copy(shake = shake)) }
                }
            )
            if (choices.enabled && !permitted) {
                styledListItem(
                    contentText = stringResource(R.string.permission_open_settings),
                    supportingText = stringResource(R.string.gesture_phone_permission),
                    orientation = StyledListItemOrientation.Vertical,
                    onClick = {
                        if (!openConnectionHealthSettings(context, ConnectionHealthAction.APP_SETTINGS)) {
                            Toast.makeText(context, R.string.gesture_phone_permission, Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        }
    }
}
