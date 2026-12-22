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

package me.kavishdevar.librepods.presentation.activities

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.play.core.review.ReviewManagerFactory
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.navigation.NavigationRoot
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.repository.LoadStatus
import me.kavishdevar.librepods.services.hasBluetoothAccess
import me.kavishdevar.librepods.services.startAccessoryService
import me.kavishdevar.librepods.utils.XposedState

class MainActivity: ComponentActivity() {
    companion object {
        init {
            if (XposedState.isAvailable && XposedState.bluetoothScopeEnabled) {
                System.loadLibrary("fluoride_hooks")
            }
        }
    }

    val appDataRepository by lazy { (application as LibrePodsApplication).appDataRepository }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val settings by appDataRepository.settings.collectAsState()

            val systemDarkTheme = isSystemInDarkTheme()

            val darkTheme = when (settings.nightMode) {
                NightTheme.Dark -> true
                NightTheme.Light -> false
                NightTheme.System -> systemDarkTheme
            }

            val view = LocalView.current
            val window = (view.context as Activity).window

            LaunchedEffect(darkTheme) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            }

            LaunchedEffect(settings.useHighestRefreshRate) {
                val preferred = if (settings.useHighestRefreshRate) {
                    getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                        ?.supportedModes?.maxOfOrNull { it.refreshRate }
                } else null
                window.attributes = window.attributes.apply { preferredRefreshRate = preferred ?: 0f }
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
                    darkTheme = darkTheme
                ) {
                    val status by appDataRepository.status.collectAsState()
                    when (status) {
                        LoadStatus.READY -> Main()
                        LoadStatus.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        LoadStatus.FAILED -> RetryDialog(R.string.storage_load_failed, appDataRepository::retry)
                    }
                }
            }
        }
    }

}

@Composable
private fun RetryDialog(message: Int, retry: () -> Unit, dismiss: (() -> Unit)? = null) {
    AlertDialog(
        onDismissRequest = { dismiss?.invoke() },
        text = { Text(stringResource(message)) },
        confirmButton = {
            TextButton(onClick = retry) { Text(stringResource(R.string.storage_retry)) }
        },
        dismissButton = {
            if (dismiss != null) TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
fun Main() {
    val context = LocalContext.current
    val app = context.applicationContext as LibrePodsApplication
    val service by app.activeService.collectAsState()

    val appDataRepository = app.appDataRepository
    val appState by appDataRepository.state.collectAsState()

    LaunchedEffect(Unit) {
        if (BuildConfig.PLAY_BUILD) {
            val now = System.currentTimeMillis()
            val firstConn = appState.firstSuccessfulConnectionTime?: 0L

            val alreadyPrompted = appState.reviewPrompted

            val oneDay = 24.hours.inWholeMilliseconds

            if (
                firstConn != 0L &&
                !alreadyPrompted &&
                (now - firstConn) > oneDay
            ) {
                triggerReviewFlow(context as? Activity ?: return@LaunchedEffect)

                appDataRepository.updateState {
                    it.copy(reviewPrompted = true)
                }
            }
        }
    }

    var hasAccess by remember { mutableStateOf(context.hasBluetoothAccess()) }
    var startupFailed by remember { mutableStateOf(false) }
    val onboardingComplete = appState.hasCompletedOnboarding && hasAccess
    LifecycleResumeEffect(appState.hasCompletedOnboarding) {
        hasAccess = context.hasBluetoothAccess()
        startupFailed = appState.hasCompletedOnboarding && hasAccess && !context.startAccessoryService()
        onPauseOrDispose { }
    }

    val saveFailed by appDataRepository.saveFailed.collectAsState()
    var dismissed by remember(saveFailed) { mutableStateOf(false) }
    if (saveFailed && !dismissed) {
        RetryDialog(R.string.storage_save_failed, appDataRepository::retry) { dismissed = true }
    } else if (startupFailed && service == null) {
        RetryDialog(R.string.service_start_failed, { startupFailed = !context.startAccessoryService() }) {
            startupFailed = false
        }
    }

    val currentVersion = BuildConfig.VERSION_NAME.removeSuffix("-debug").removeSuffix("-play")
    val lastVersionShown = appState.lastVersionShown

    val releaseNotesShown = lastVersionShown == currentVersion

    val devicesState = remember(service) {
        service?.devices ?: MutableStateFlow(emptyMap())
    }.collectAsState()

    NavigationRoot(
        showReleaseNotes = !releaseNotesShown,
        updatesShown = {
            appDataRepository.updateState {
                it.copy(lastVersionShown = currentVersion)
            }
        },
        showOnboarding = !onboardingComplete,
        onboardingComplete = {
            appDataRepository.updateState {
                it.copy(hasCompletedOnboarding = true)
            }
            hasAccess = context.hasBluetoothAccess()
        },
        devicesState = devicesState
    )
}

private fun triggerReviewFlow(activity: Activity) {
    val manager = ReviewManagerFactory.create(activity)
    val request = manager.requestReviewFlow()
    request.addOnCompleteListener { task ->
        if (task.isSuccessful) {
            val reviewInfo = task.result
            manager.launchReviewFlow(activity, reviewInfo)
        }
    }
}
