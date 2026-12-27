package me.kavishdevar.librepods.presentation.activities

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.database.app.AppSettingsDao
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateDao
import me.kavishdevar.librepods.database.app.AppStateEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.repository.AppDataRepository
import me.kavishdevar.librepods.services.LibrePodsService
import me.kavishdevar.librepods.services.requiredBluetoothPermissions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [Config.OLDEST_SDK, 37], qualifiers = "w360dp-h700dp-notnight-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StartupTest : ComposeScreenTest() {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val activeService = MutableStateFlow<LibrePodsService?>(null)
    private var failed = false
    private val disk = CompletableDeferred<AppSettingsEntity>()
    private val repository by lazy {
        AppDataRepository(object : AppSettingsDao {
            override suspend fun get(): AppSettingsEntity {
                if (failed) error("Read failed")
                return disk.await()
            }
            override suspend fun upsert(settings: AppSettingsEntity) = Unit
        }, object : AppStateDao {
            override suspend fun get() = AppStateEntity(hasCompletedOnboarding = true)
            override suspend fun upsert(state: AppStateEntity) = Unit
        }, scope) {}
    }

    @Before fun revokeAccess() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .denyPermissions(*requiredBluetoothPermissions.toTypedArray())
    }

    @After fun cleanup() = scope.cancel()

    private fun draw() {
        compose.runOnIdle { host.get().window.decorView.viewTreeObserver.dispatchOnDraw() }
        compose.waitForIdle()
    }

    private fun background() = compose.onRoot().captureToImage().toPixelMap()[4, 4].luminance()

    @Test fun shortReadsSkipTheSpinnerAndLongReadsAlwaysGetAVisibleFallback() {
        val progress = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate)
        )
        // Robolectric drains pre-draw retries through the deadline in waitForIdle.
        // Check the initial decision as soon as the composition is applied.
        var firstFrameHeld: Boolean? = null
        renderRaw {
            Main(repository, activeService)
            SideEffect {
                if (firstFrameHeld == null) {
                    // Relayout and window creation can take longer than the splash timeout
                    // before Android even offers this window its first chance to draw.
                    ShadowSystemClock.advanceBy(Duration.ofMillis(900))
                    firstFrameHeld = host.get().window.decorView.viewTreeObserver.dispatchOnPreDraw()
                }
            }
        }
        assertEquals(true, firstFrameHeld)
        progress.assertDoesNotExist()
        val observer = host.get().window.decorView.viewTreeObserver
        compose.runOnIdle { assertFalse(observer.dispatchOnPreDraw()) }
        advanceUiBy(500L)
        progress.assertIsDisplayed()
        compose.runOnIdle { assertFalse(observer.dispatchOnPreDraw()) }
        assertFalse(host.get().fullyDrawnReporter.isFullyDrawnReported)
        disk.complete(AppSettingsEntity())
        row(R.string.welcome_to_appname).assertIsDisplayed()
        progress.assertDoesNotExist()
    }

    @Test fun delayedReadReportsContentOnceLoadedAndSetupFollowsSavedNightModeWithoutObservingTheService() {
        renderRaw { Main(repository, activeService) }
        draw()
        assertFalse(host.get().fullyDrawnReporter.isFullyDrawnReported)
        row(R.string.welcome_to_appname).assertDoesNotExist()
        assertEquals(0, activeService.subscriptionCount.value)
        disk.complete(AppSettingsEntity(nightMode = NightTheme.Dark))
        row(R.string.welcome_to_appname).assertIsDisplayed()
        compose.runOnIdle { assertFalse(host.get().window.decorView.viewTreeObserver.dispatchOnPreDraw()) }
        draw()
        assertTrue(host.get().fullyDrawnReporter.isFullyDrawnReported)
        assertTrue(background() < 0.12f)
        snapshot("setup-saved-night")
        compose.onNodeWithContentDescription(host.get().getString(R.string.onboarding_read_privacy)).performClick()
        row(R.string.privacy_policy).assertIsDisplayed()
        repository.updateSettings { it.copy(nightMode = NightTheme.Light) }
        row(R.string.privacy_policy).assertIsDisplayed()
        assertTrue(background() > 0.85f)
        assertEquals(0, activeService.subscriptionCount.value)
    }

    @Test fun readFailureOffersRetryBeforeAnySetupOrServiceWork() {
        failed = true
        renderRaw { Main(repository, activeService) }
        row(R.string.storage_load_failed).assertIsDisplayed()
        row(R.string.welcome_to_appname).assertDoesNotExist()
        assertEquals(0, activeService.subscriptionCount.value)
        failed = false
        row(R.string.storage_retry).performClick()
        row(R.string.storage_load_failed).assertDoesNotExist()
        disk.complete(AppSettingsEntity())
        row(R.string.welcome_to_appname).assertIsDisplayed()
        assertEquals(0, activeService.subscriptionCount.value)
    }
}
