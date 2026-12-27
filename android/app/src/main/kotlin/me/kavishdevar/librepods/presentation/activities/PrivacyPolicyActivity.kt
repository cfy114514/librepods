package me.kavishdevar.librepods.presentation.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.navigation.SinglePaneWindow
import me.kavishdevar.librepods.presentation.screens.onboarding.PrivacyPolicyPage

class PrivacyPolicyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as LibrePodsApplication).appDataRepository
        setContent {
            val settings by repository.settings.collectAsState()
            AppWindowTheme(settings) { PrivacyPolicyScreen(::finish) }
        }
    }
}

@Composable
internal fun PrivacyPolicyScreen(onBack: () -> Unit) {
    SinglePaneWindow {
        StyledScaffold(
            title = stringResource(R.string.privacy_policy),
            navigateBack = onBack
        ) { topPadding, bottomPadding ->
            Box(
                Modifier.fillMaxSize()
                    .padding(top = topPadding, bottom = bottomPadding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.widthIn(max = 660.dp)) { PrivacyPolicyPage() }
            }
        }
    }
}
