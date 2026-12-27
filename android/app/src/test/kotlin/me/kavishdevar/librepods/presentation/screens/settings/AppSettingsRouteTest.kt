package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.database.app.AppSettingsDao
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateDao
import me.kavishdevar.librepods.database.app.AppStateEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import me.kavishdevar.librepods.repository.AppDataRepository
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSettingsRouteTest : ComposeScreenTest() {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val diskReady = CompletableDeferred<Unit>()
    private val before = AppSettingsEntity(
        useHighestRefreshRate = true,
        bleReportDelay = 750L,
        blePauseWhenScreenOff = true,
        bleSlowIdleChecks = true,
        debugMode = true
    )
    private var account = AppStateEntity(isPremium = true, hasCompletedOnboarding = true)
    private var disk = before
    private var writes = 0
    private val settings = object : AppSettingsDao {
        override suspend fun get() = disk
        override suspend fun upsert(settings: AppSettingsEntity) {
            writes++
            diskReady.await()
            disk = settings
        }
    }
    private val state = object : AppStateDao {
        override suspend fun get() = account
        override suspend fun upsert(state: AppStateEntity): Unit = error("Reset must not touch app state")
    }
    private val repository by lazy { AppDataRepository(settings, state, scope) }

    @After fun finish() = scope.cancel()

    @Test fun accessibilityTogglesInTheSameFrameAllSurviveASlowSaveAndReopen() {
        render {
            AppAccessibilitySettingsRoute(
                viewModel = viewModel { AppSettingsViewModel(repository, MutableStateFlow(false)) },
                navigateBack = null
            )
        }
        val labels = listOf(R.string.reduce_transparency, R.string.increase_contrast,
            R.string.show_borders, R.string.differentiate_without_color)
        val toggles = labels.map { id ->
            checkNotNull(row(id).assertIsOff().fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        }
        compose.runOnIdle { toggles.forEach { assertTrue(it()) } }
        val expected = before.copy(accessibilitySettings = before.accessibilitySettings.copy(
            reduceTransparency = true, increaseContrast = true, showBorders = true, differentiateWithoutColor = true
        ))
        assertEquals(expected, repository.settings.value)
        labels.forEach { row(it).assertIsOn() }
        assertEquals(before, disk)
        diskReady.complete(Unit)
        assertEquals(expected, AppDataRepository(settings, state, scope).settings.value)
        assertFalse(repository.saveFailed.value)
    }

    @Test fun confirmationAppliesDefaultsWhileTheDatabaseIsBusyAndKeepsTheActivityAlive() {
        account = account.copy(hasConnectedToAACP = true)
        reset()
        row(R.string.use_highest_refresh_rate).performScrollTo().assertIsOff()
    }

    @Test fun resetIsAvailableBeforeTheFirstAccessoryConnection() {
        reset()
        row(R.string.use_highest_refresh_rate).assertDoesNotExist()
    }

    @Composable
    private fun Settings(recordings: () -> Unit = {}) {
        AppSettingsScreen(
            viewModel = viewModel { AppSettingsViewModel(repository, MutableStateFlow(true)) },
            navigateBack = null,
            navigateToPurchase = {},
            navigateToOpenSourceLicenses = {},
            navigateToTroubleshooting = {},
            navigateToRecordings = recordings,
            navigateToLiveListen = {},
            navigateToLiveTranslation = {},
            navigateToReleaseNotesScreen = {},
            navigateToBleSettingsScreen = {},
            navigateToAppAppearanceScreen = {},
            navigateToAppAccessibilityScreen = {},
            navigateToIslandSettingsScreen = {},
            navigateToProxCardSizeAndPosition = {},
            navigateToProxCardCustomize = {}
        )
    }

    @Test fun feedbackSurvivesWindowRecreationWithBothFieldsAndNoEmailLaunch() {
        var visible by mutableStateOf(true)
        render {
            val holder = rememberSaveableStateHolder()
            if (visible) holder.SaveableStateProvider("settings") { Settings() }
        }
        row(R.string.email).performScrollTo().performClick()
        val fields = compose.onAllNodes(hasSetTextAction())
        val draft = compose.onNodeWithContentDescription(host.get().getString(R.string.contact_open_draft))
        draft.assertIsNotEnabled()
        fields[0].performTextInput("Headphones")
        fields[1].performTextInput("Only the right earbud connects")
        draft.assertIsEnabled()
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        compose.runOnIdle { visible = true }
        compose.onNodeWithText("Headphones").assertIsDisplayed()
        compose.onNodeWithText("Only the right earbud connects").assertIsDisplayed()
        draft.assertIsDisplayed().assertIsEnabled()
        assertEquals(0, writes)
    }

    private fun reset() {
        var libraries = 0
        render { Settings { libraries++ } }
        row(R.string.recordings_saved).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, libraries)
        assertEquals(0, writes)
        row(R.string.ble_pause_summary).performScrollTo().assertIsDisplayed()
        if (account.hasConnectedToAACP) {
            row(R.string.use_highest_refresh_rate).performScrollTo().assertIsOn()
        }
        row(R.string.reset_app_settings).performScrollTo().performClick()
        row(R.string.reset_app_settings_description).assertIsDisplayed()
        row(R.string.cancel).performClick()
        row(R.string.reset_app_settings_description).assertDoesNotExist()
        assertEquals(0, writes)
        assertEquals(before, repository.settings.value)

        row(R.string.reset_app_settings).performClick()
        row(R.string.reset).performClick()
        row(R.string.reset_app_settings_description).assertDoesNotExist()
        row(R.string.ble_standby_summary).performScrollTo().assertIsDisplayed()
        assertFalse(host.get().isFinishing)
        assertEquals(AppSettingsEntity(), repository.settings.value)
        assertEquals(before, disk)
        diskReady.complete(Unit)
        assertEquals(1, writes)
        assertFalse(repository.saveFailed.value)
        assertEquals(AppSettingsEntity(), disk)
        assertEquals(account, repository.state.value)
    }
}
