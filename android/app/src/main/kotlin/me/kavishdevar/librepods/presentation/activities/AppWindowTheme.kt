package me.kavishdevar.librepods.presentation.activities

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode

@Composable
internal fun AppWindowTheme(settings: AppSettingsEntity, content: @Composable () -> Unit) {
    val systemDarkTheme = isSystemInDarkTheme()

    val darkTheme = when (settings.nightMode) {
        NightTheme.Dark -> true
        NightTheme.Light -> false
        NightTheme.System -> systemDarkTheme
    }

    val view = LocalView.current
    val window = LocalActivity.current?.window

    if (window != null) {
        LaunchedEffect(window, darkTheme) {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }

        LaunchedEffect(window, settings.useHighestRefreshRate) {
            val preferred = if (settings.useHighestRefreshRate) {
                view.display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 0f
            } else 0f
            if (window.attributes.preferredRefreshRate != preferred) {
                window.attributes = window.attributes.apply { preferredRefreshRate = preferred }
            }
        }
    }

    CompositionLocalProvider(
        LocalDebugMode provides settings.debugMode
    ) {
        LibrePodsTheme(
            design = Design(
                system = settings.designSystem,
                iconStyle = settings.iconStyle,
                blurTopBarInMaterial = settings.blurTopBarInMaterial,
                progressiveBlurEnabled = settings.progressiveBlurTopBar,
                hazePerformanceMode = settings.hazePerformanceMode,
                hazeBlurStyle = settings.hazeBlurStyle,
                colorStyle = settings.colorStyle,
                paletteStyle = settings.paletteStyle,
                overrideMaterialColor = settings.overrideMaterialColor,
                contrastLevel = settings.contrastLevel,
                amoledMode = settings.amoledMode
            ),
            accessibilitySettings = settings.accessibilitySettings,
            fontSettings = settings.fontSettings,
            darkTheme = darkTheme,
            content = content
        )
    }
}
