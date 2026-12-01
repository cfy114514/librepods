package me.kavishdevar.librepods.presentation.screens.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.AppInfoCard
import me.kavishdevar.librepods.presentation.components.DeviceInfoCard
import me.kavishdevar.librepods.presentation.components.StyledListItem

@Composable
fun NotSupportedPage(
    bypassCompatibilityCheck: () -> Unit
) {
    OnboardingPage {
        listOf(R.string.check_the_repository_for_more_info, R.string.enable_app_in_xposed_or_update_device).forEach {
            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium)
        }
        DeviceInfoCard()
        AppInfoCard()

        StyledListItem(
            name = stringResource(R.string.bypass_compatibility_check),
            onClick = bypassCompatibilityCheck
        )
    }
}
