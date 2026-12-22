package me.kavishdevar.librepods.presentation.screens.onboarding

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.utils.hasCompatibilityOverride
import me.kavishdevar.librepods.utils.isCompatibleDevice
import me.kavishdevar.librepods.utils.setCompatibilityOverride

@Composable
fun OnboardingScreen(
    onOnboardingComplete: () -> Unit,
) {
    val sharedPreferences = LocalContext.current.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val state = rememberCarouselState(
        initialItem = 0,
        itemCount = { 4 }
    )

    val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val titles = listOf(
        null,
        stringResource(R.string.privacy_policy),
        stringResource(R.string.not_supported),
        stringResource(R.string.permissions),
    )

    val animationScope = rememberCoroutineScope()

    fun goTo(item: Int) {
        if (!state.isScrollInProgress) animationScope.launch { state.animateScrollToItem(item) }
    }

    fun goBack() {
        if (state.isScrollInProgress) return
        when (val current = state.currentItem) {
            3 -> if (isCompatibleDevice()) {
                goTo(1)
            } else {
                setCompatibilityOverride(sharedPreferences, false)
                goTo(2)
            }
            in 1..2 -> goTo(current - 1)
        }
    }

    BackHandler(enabled = state.canScrollBackward) { goBack() }

    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Material
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer),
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
                userScrollEnabled = false,
            ) { index ->
                val shape = rememberMaskShape(RoundedCornerShape(52.dp))
                Surface(
                    shape = shape,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(52.dp)),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        titles[index]?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                        }
                        when (index) {
                            0 -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState()),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = stringResource(R.string.welcome_to_appname),
                                            style = MaterialTheme.typography.displayLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center,
                                        )
                                        Text(
                                            text = stringResource(R.string.app_name),
                                            style = MaterialTheme.typography.displayLargeEmphasized,
                                            color = MaterialTheme.colorScheme.tertiary,
                                            textAlign = TextAlign.Center,
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = stringResource(R.string.app_description),
                                            style = MaterialTheme.typography.bodyMediumEmphasized,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(64.dp))
                                        FilledTonalIconButton(
                                            onClick = { goTo(1) },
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
                                                contentDescription = stringResource(R.string.onboarding_read_privacy),
                                                modifier = Modifier.size(IconButtonDefaults.largeIconSize),
                                            )
                                        }
                                    }
                                }
                            }
                            1 -> {
                                PrivacyPolicyPage(
                                    onForward = {
                                        goTo(if (isCompatibleDevice() || hasCompatibilityOverride(sharedPreferences)) 3 else 2)
                                    }
                                )
                            }
                            2 -> {
                                NotSupportedPage(
                                    bypassCompatibilityCheck = {
                                        if (!state.isScrollInProgress) {
                                            setCompatibilityOverride(sharedPreferences, true)
                                            if (hasCompatibilityOverride(sharedPreferences)) goTo(3)
                                        }
                                    }
                                )
                            }
                            3 -> {
                                PermissionsPage(
                                    onBackward = ::goBack,
                                    onForward = onOnboardingComplete
                                )
                            }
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
fun OnboardingScreenPreview(){
    OnboardingScreen {}
}
