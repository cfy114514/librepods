package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import kotlinx.coroutines.CompletableDeferred
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h840dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeartRateHistoryUiTest : ComposeScreenTest() {
    private val readings = listOf(HeartRateSample(72, Instant.fromEpochMilliseconds(1000)))
    private var samples by mutableStateOf<List<HeartRateSample>?>(readings)
    private var saving by mutableStateOf(true)
    private val actions = mutableListOf<String>()

    private fun show(design: DesignSystem, clear: suspend () -> Unit) {
        render(design) {
            Column {
                HeartRateHistory(
                    enabled = saving,
                    samples = samples,
                    onEnabledChange = {
                        saving = it
                        actions.add("saving=$it")
                    },
                    onClear = {
                        actions.add("clear")
                        clear()
                    }
                )
            }
        }
    }

    @Test fun oldConfirmationDoesNotReappearAfterHistoryBecomesUnavailable() {
        show(DesignSystem.Apple) { error("Unexpected clear") }
        row(R.string.hrm_history_clear).performClick()
        compose.onNode(isDialog()).assertExists()
        compose.runOnIdle { samples = null }
        row(R.string.hrm_history_unavailable).assertIsDisplayed()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { samples = readings }
        compose.onNode(isDialog()).assertDoesNotExist()
        row(R.string.hrm_history_clear).assertIsEnabled()
        assertEquals(emptyList<String>(), actions)
    }

    @Test fun navigatingAwayDoesNotCancelAClearThatWasAlreadyConfirmed() {
        val pageVisible = mutableStateOf(true)
        val storage = CompletableDeferred<Unit>()
        var cleared = false
        render {
            if (pageVisible.value) {
                Column {
                    HeartRateHistory(
                        enabled = true,
                        samples = readings,
                        onEnabledChange = { if (!it) pageVisible.value = false },
                        onClear = {
                            storage.await()
                            cleared = true
                        }
                    )
                }
            }
        }
        row(R.string.hrm_history_clear).performClick()
        row(R.string.hrm_history_clear_action).performClick()
        row(R.string.hrm_keep).assertDoesNotExist()
        compose.runOnIdle { storage.complete(Unit) }
        compose.runOnIdle { assertTrue(cleared) }
    }

    @Test fun clearingLocksRecordingAndRequiresFreshConfirmationAfterFailure() {
        val wait = CompletableDeferred<Unit>()
        var first = true
        show(DesignSystem.Material) {
            if (first) {
                first = false
                wait.await()
                error("Storage unavailable")
            }
            samples = emptyList()
        }
        row(R.string.hrm_history_clear).performClick()
        row(R.string.hrm_history_clear_action).performClick()
        row(R.string.hrm_keep).assertIsOff().assertIsNotEnabled()
        row(R.string.hrm_history_clear).assertIsNotEnabled()
        assertEquals(listOf("saving=false", "clear"), actions)
        compose.runOnIdle { wait.complete(Unit) }
        row(R.string.hrm_history_clear_failure).assertIsDisplayed()
        row(R.string.hrm_keep).assertIsOff().assertIsEnabled()

        row(R.string.hrm_history_clear).performClick()
        row(R.string.cancel).performClick()
        assertEquals(listOf("saving=false", "clear"), actions)
        row(R.string.hrm_history_clear).performClick()
        row(R.string.hrm_history_clear_action).performClick()
        row(R.string.hrm_history_clear).assertDoesNotExist()
        row(R.string.hrm_history_clear_failure).assertDoesNotExist()
        row(R.string.hrm_keep).assertIsOff().assertIsEnabled()
        assertEquals(listOf("saving=false", "clear", "clear"), actions)
    }
}
