package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.media.CurveStore
import me.kavishdevar.librepods.media.SavedMediaCurves
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h700dp-hdpi")
class MediaCurveCleanupTest : ComposeScreenTest() {
    @Test fun aDisconnectedPairCanBeClearedWithoutTheAudioServiceOrTheKeystore() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val root = File(app.noBackupFilesDir, "media-eq").apply { mkdirs() }
        val store = CurveStore(app)
        val first = "tone-" + "3a".repeat(32)
        val other = "tone-" + "fe".repeat(32)
        val mine = listOf(first, "$first.new", "$other.bak").map { File(root, it).apply { writeText("saved") } }
        val keep = listOf("notes", "tone-a", "$other.txt").map { File(root, it).apply { writeText("stay") } }
        val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var updates = 0
        val cleanup = SavedMediaCurves(main, store, Dispatchers.Unconfined) { updates++ }
        try {
            render(DesignSystem.Apple, 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) { MediaCurveCleanup(cleanup) }
            }
            row(R.string.media_eq_erase).assertIsDisplayed().performClick()
            row(R.string.media_eq_erase_message).assertExists()
            row(R.string.cancel).performScrollTo().performClick()
            assertTrue(mine.all { it.exists() })
            assertEquals(0, updates)
            row(R.string.media_eq_erase).performClick()
            val confirm = hasClickAction() and hasAnyAncestor(isDialog()) and
                hasText(host.get().getString(R.string.media_eq_erase))
            compose.onNode(confirm).performScrollTo().assertIsDisplayed().performClick()
            row(R.string.media_eq_erased).assertIsDisplayed()
            row(R.string.media_eq_erase).assertDoesNotExist()
            assertTrue(mine.none { it.exists() })
            assertFalse(store.hasCopies())
            assertTrue(keep.all { it.readText() == "stay" })
            assertEquals(1, updates)
        } finally {
            main.cancel()
            (mine + keep).forEach { it.delete() }
        }
    }
}
