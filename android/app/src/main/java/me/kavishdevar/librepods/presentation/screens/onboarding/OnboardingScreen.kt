package me.kavishdevar.librepods.presentation.screens.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.utils.XposedState
import me.kavishdevar.librepods.utils.bypassDeviceCheck
import me.kavishdevar.librepods.utils.isSupported
import me.kavishdevar.librepods.utils.removeDeviceCheckBypass

private val onboardingTitles = listOf(null, R.string.privacy_policy, R.string.not_supported, R.string.permissions)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onOnboardingComplete: () -> Unit,
) {
    val sharedPreferences = LocalContext.current.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val isSupported = isSupported(sharedPreferences) || XposedState.bluetoothScopeEnabled

    val state = rememberCarouselState(initialItem = 0) { onboardingTitles.size }

    val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val animationScope = rememberCoroutineScope()

    fun goTo(page: Int) {
        animationScope.launch { state.animateScrollToItem(page) }
    }

    fun goBack(fromPermissionsButton: Boolean) {
        animationScope.launch {
            if (state.canScrollBackward) {
                val previous = when {
                    !fromPermissionsButton && state.currentItem != 3 -> state.currentItem - 1
                    isSupported -> 1
                    else -> 2
                }
                state.animateScrollToItem(previous)
            }
            if (fromPermissionsButton && !isSupported) removeDeviceCheckBypass(sharedPreferences)
        }
    }
    BackHandler { goBack(fromPermissionsButton = false) }

    LibrePodsTheme(m3eEnabled = true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(topPadding))
            HorizontalUncontainedCarousel(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(12.dp),
                state = state,
                itemWidth = LocalWindowInfo.current.containerDpSize.width - 24.dp,
                userScrollEnabled = false
            ) { index ->
                val shape = RoundedCornerShape(52.dp)
                Surface(shape = rememberMaskShape(shape), modifier = Modifier.fillMaxSize().clip(shape)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        onboardingTitles[index]?.let {
                            CenteredText(stringResource(it), MaterialTheme.typography.displayMedium)
                        }
                        when (index) {
                            0 -> WelcomePage { goTo(1) }
                            1 -> PrivacyPolicyPage { goTo(if (isSupported) 3 else 2) }
                            2 -> NotSupportedPage {
                                bypassDeviceCheck(sharedPreferences)
                                goTo(3)
                            }
                            3 -> PermissionsPage(onBackward = { goBack(fromPermissionsButton = true) }, onForward = onOnboardingComplete)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}

@Preview
@Composable
fun OnboardingScreenPreview() = OnboardingScreen {}

@Composable
internal fun OnboardingPage(
    modifier: Modifier = Modifier.padding(horizontal = 16.dp),
    spacing: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(42.dp))) {
        Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

@Composable
private fun WelcomePage(onForward: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val typography = MaterialTheme.typography
        CenteredText("Welcome to", typography.displayLarge)
        CenteredText(stringResource(R.string.app_name), typography.displayLargeEmphasized, MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.height(8.dp))
        CenteredText(stringResource(R.string.app_description), typography.bodyMediumEmphasized)
        Spacer(modifier = Modifier.height(64.dp))
        FilledTonalIconButton(
            onClick = onForward,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(
                    IconButtonDefaults.largeContainerSize(
                        IconButtonDefaults.IconButtonWidthOption.Wide
                    )
                ),
            shape = IconButtonDefaults.largeRoundShape
        ) {
            Icon(
                Icons.AutoMirrored.Default.ArrowForward,
                contentDescription = "forward",
                modifier = Modifier.size(IconButtonDefaults.largeIconSize),
            )
        }
    }
}

@Composable
private fun CenteredText(text: String, style: TextStyle, color: Color = MaterialTheme.colorScheme.primary) {
    Text(text, style = style, color = color, textAlign = TextAlign.Center)
}
