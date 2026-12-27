package me.kavishdevar.librepods.presentation.screens.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.utils.hasCompatibilityOverride
import me.kavishdevar.librepods.utils.isCompatibleDevice
import me.kavishdevar.librepods.utils.setCompatibilityOverride

private enum class SetupStep { Welcome, Policy, Compatibility, Permissions }

@Composable
fun OnboardingScreen(onOnboardingComplete: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var step by rememberSaveable { mutableStateOf(SetupStep.Welcome) }
    val pages = rememberSaveableStateHolder()
    val motion = updateTransition(step, label = "Setup")

    fun ready(page: SetupStep) = step == page && motion.currentState == page

    fun goBack() {
        if (motion.currentState != step) return
        step = when (step) {
            SetupStep.Welcome -> return
            SetupStep.Policy -> SetupStep.Welcome
            SetupStep.Compatibility -> SetupStep.Policy
            SetupStep.Permissions -> if (isCompatibleDevice()) {
                SetupStep.Policy
            } else {
                setCompatibilityOverride(preferences, false)
                SetupStep.Compatibility
            }
        }
    }

    BackHandler(enabled = !ready(SetupStep.Welcome)) { goBack() }

    // Animate only the two endpoints. A supported phone must never pass through
    // a compatibility warning when moving between the policy and permissions.
    motion.AnimatedContent(
        modifier = Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        transitionSpec = {
            val direction = if (targetState > initialState) SlideDirection.Start else SlideDirection.End
            slideIntoContainer(direction, tween(280)) togetherWith slideOutOfContainer(direction, tween(280))
        }
    ) { page ->
        pages.SaveableStateProvider(page.name) {
            val visible = if (page == step) Modifier else Modifier.clearAndSetSemantics {}
            Box(visible.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center) {
                when (page) {
                    SetupStep.Welcome -> WelcomePage { if (ready(page)) step = SetupStep.Policy }
                    SetupStep.Policy -> OnboardingPanel(stringResource(R.string.privacy_policy)) {
                        PrivacyPolicyPage {
                            if (ready(page)) {
                                step = if (isCompatibleDevice() || hasCompatibilityOverride(preferences)) {
                                    SetupStep.Permissions
                                } else SetupStep.Compatibility
                            }
                        }
                    }
                    SetupStep.Compatibility -> OnboardingPanel(stringResource(R.string.not_supported)) {
                        NotSupportedPage {
                            if (ready(page)) {
                                setCompatibilityOverride(preferences, true)
                                if (hasCompatibilityOverride(preferences)) step = SetupStep.Permissions
                            }
                        }
                    }
                    SetupStep.Permissions -> OnboardingPanel(stringResource(R.string.permissions)) {
                        PermissionsPage(onBackward = ::goBack) {
                            if (ready(page)) onOnboardingComplete()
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
    LibrePodsTheme { OnboardingScreen {} }
}
