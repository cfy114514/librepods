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
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.updates.completeOnboarding
import me.kavishdevar.librepods.data.updates.currentRelease
import me.kavishdevar.librepods.data.updates.hasUnseenRelease
import me.kavishdevar.librepods.presentation.navigation.NavigationRoot
import me.kavishdevar.librepods.repository.AppDataRepository
import me.kavishdevar.librepods.repository.LoadStatus
import me.kavishdevar.librepods.services.LibrePodsService
import me.kavishdevar.librepods.services.hasBluetoothAccess
import me.kavishdevar.librepods.services.startAccessoryService
import me.kavishdevar.librepods.utils.XposedState

class MainActivity : ComponentActivity() {
    companion object {
        init {
            if (XposedState.isAvailable && XposedState.bluetoothScopeEnabled) {
                System.loadLibrary("fluoride_hooks")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as LibrePodsApplication
        setContent { Main(app.appDataRepository, app.activeService) }
    }
}

@Composable
internal fun Main(appDataRepository: AppDataRepository, activeService: StateFlow<LibrePodsService?>) {
    val status by appDataRepository.status.collectAsState()
    ReportDrawnWhen { status != LoadStatus.LOADING }
    if (status == LoadStatus.LOADING) {
        LoadingSettings()
        return
    }

    val settings by appDataRepository.settings.collectAsState()

    AppWindowTheme(settings) {
        if (status == LoadStatus.READY) {
            ReadyContent(appDataRepository, activeService)
        } else {
            RetryDialog(R.string.storage_load_failed, appDataRepository::retry)
        }
    }
}

private const val STARTUP_SPLASH_MILLIS = 300L

@Composable
private fun LoadingSettings() {
    val view = LocalView.current
    var showProgress by remember(view) { mutableStateOf(view.isLaidOut) }
    if (showProgress) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    // Keep the platform splash for a short Room read. Avoid measuring a throwaway
    // animated frame and receiving input focus just as the first real page starts.
    DisposableEffect(view) {
        val gate = object : ViewTreeObserver.OnPreDrawListener {
            private var deadline = 0L

            override fun onPreDraw(): Boolean {
                // Initial relayout can itself exceed the timeout. Give the pending
                // settings update one frame to apply before showing a loading window.
                val now = SystemClock.uptimeMillis()
                if (deadline == 0L) deadline = now + STARTUP_SPLASH_MILLIS
                return now >= deadline
            }
        }
        view.viewTreeObserver.addOnPreDrawListener(gate)
        onDispose { view.viewTreeObserver.removeOnPreDrawListener(gate) }
    }
    LaunchedEffect(view) {
        delay(STARTUP_SPLASH_MILLIS)
        showProgress = true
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
private fun ReadyContent(appDataRepository: AppDataRepository, activeService: StateFlow<LibrePodsService?>) {
    val context = LocalContext.current
    val appState by appDataRepository.state.collectAsState()

    var hasAccess by remember { mutableStateOf(context.hasBluetoothAccess()) }
    var startupFailed by remember { mutableStateOf(false) }
    val onboardingComplete = appState.hasCompletedOnboarding && hasAccess
    val service = if (onboardingComplete) activeService.collectAsState().value else null
    LifecycleResumeEffect(appState.hasCompletedOnboarding) {
        hasAccess = context.hasBluetoothAccess()
        startupFailed = appState.hasCompletedOnboarding && hasAccess && !context.startAccessoryService()
        onPauseOrDispose { }
    }

    if (BuildConfig.PLAY_BUILD && onboardingComplete) {
        LaunchedEffect(Unit) {
            val firstConnection = appState.firstSuccessfulConnectionTime ?: return@LaunchedEffect
            if (firstConnection > 0 && !appState.reviewPrompted &&
                System.currentTimeMillis() - firstConnection > 24.hours.inWholeMilliseconds
            ) {
                triggerReviewFlow(context as? Activity ?: return@LaunchedEffect)
                appDataRepository.updateState { it.copy(reviewPrompted = true) }
            }
        }
    }

    val saveFailed by appDataRepository.saveFailed.collectAsState()
    var dismissed by remember(saveFailed) { mutableStateOf(false) }
    if (saveFailed && !dismissed) {
        RetryDialog(R.string.storage_save_failed, appDataRepository::retry) { dismissed = true }
    } else if (onboardingComplete && startupFailed && service == null) {
        RetryDialog(R.string.service_start_failed, { startupFailed = !context.startAccessoryService() }) {
            startupFailed = false
        }
    }

    // A replacement service must not inherit an old device snapshot, even when
    // the StateFlow conflates the brief interval between instances.
    val devicesState = key(service) { service?.devices?.collectAsState() }
    val loading = key(service) { service?.loadingDevices?.collectAsState() }

    NavigationRoot(
        showReleaseNotes = appState.hasUnseenRelease,
        updatesShown = {
            appDataRepository.updateState {
                it.copy(lastVersionShown = currentRelease)
            }
        },
        showOnboarding = !onboardingComplete,
        onboardingComplete = {
            appDataRepository.updateState {
                it.completeOnboarding()
            }
            hasAccess = context.hasBluetoothAccess()
        },
        devicesReady = loading?.value == false,
        devicesState = devicesState ?: remember { mutableStateOf(emptyMap()) }
    )
}
