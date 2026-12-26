package me.kavishdevar.librepods.presentation.screens.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.utils.hasCompatibilityOverride
import me.kavishdevar.librepods.utils.isCompatibleDevice
import me.kavishdevar.librepods.utils.setCompatibilityOverride

@Composable
fun OnboardingScreen(onOnboardingComplete: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val state = rememberPagerState { 4 }
    val animationScope = rememberCoroutineScope()

    fun goTo(page: Int) {
        if (!state.isScrollInProgress) animationScope.launch { state.animateScrollToPage(page) }
    }

    fun goBack() {
        if (state.isScrollInProgress) return
        when (val current = state.currentPage) {
            3 -> if (isCompatibleDevice()) {
                goTo(1)
            } else {
                setCompatibilityOverride(preferences, false)
                goTo(2)
            }
            in 1..2 -> goTo(current - 1)
        }
    }

    BackHandler(enabled = state.currentPage > 0) { goBack() }

    LibrePodsTheme(design = Design(system = DesignSystem.Material)) {
        HorizontalPager(
            state = state,
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) { index ->
            // Use the actual available pane, including in split screen. The rounded
            // carousel mask used to cut into scrollable controls near the edges.
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center) {
                when (index) {
                    0 -> WelcomePage { goTo(1) }
                    1 -> OnboardingPanel(stringResource(R.string.privacy_policy)) {
                        PrivacyPolicyPage {
                            goTo(if (isCompatibleDevice() || hasCompatibilityOverride(preferences)) 3 else 2)
                        }
                    }
                    2 -> OnboardingPanel(stringResource(R.string.not_supported)) {
                        NotSupportedPage {
                            if (state.currentPage == 2 && !state.isScrollInProgress) {
                                setCompatibilityOverride(preferences, true)
                                if (hasCompatibilityOverride(preferences)) goTo(3)
                            }
                        }
                    }
                    3 -> OnboardingPanel(stringResource(R.string.permissions)) {
                        PermissionsPage(onBackward = ::goBack) {
                            if (state.currentPage == 3 && !state.isScrollInProgress) onOnboardingComplete()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingPanel(title: String, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.widthIn(max = 660.dp).fillMaxSize()) {
        val compact = maxHeight < 360.dp
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth().semantics { heading() },
                style = MaterialTheme.typography.displayMedium.copy(lineHeight = 1.14.em),
                autoSize = TextAutoSize.StepBased(14.sp, if (compact) 24.sp else 40.sp, 1.sp),
                maxLines = if (compact) 1 else 2,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            Box(Modifier.weight(1f, fill = false)) { content() }
        }
    }
}

@Preview
@Composable
fun OnboardingScreenPreview() {
    OnboardingScreen {}
}
