package me.kavishdevar.librepods.presentation.screens.apple

import android.Manifest
import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.apple.HeadGestures
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.services.callGesturePermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IncomingCallGesturesTest : ComposeScreenTest() {
    private var settings by mutableStateOf(AppleSettings())

    private fun show(system: DesignSystem, premium: Boolean, font: Float = 1f) {
        render(system, font) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                IncomingCallGestures(settings, premium) { settings = it(settings) }
            }
        }
    }

    private fun toggle(id: Int) {
        row(id).performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    @Test fun canAlwaysTurnOffCallControl() {
        show(DesignSystem.Material, premium = false)
        toggle(R.string.head_gestures)
        assertFalse(settings.headGesturesEnabled)
        row(R.string.head_gestures).assertIsNotEnabled()
        row(R.string.gesture_shake_decline).assertDoesNotExist()
        row(R.string.permission_open_settings).assertDoesNotExist()
    }

    @Test fun applePreservesChoicesAndChecksBothPermissions() = checkActions(DesignSystem.Apple, 1f)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h548dp-xhdpi")
    fun materialSupportsTwoHundredPercentText() = checkActions(DesignSystem.Material, 2f)

    private fun checkActions(system: DesignSystem, font: Float) {
        val app = shadowOf(RuntimeEnvironment.getApplication())
        app.denyPermissions(*callGesturePermissions.toTypedArray())
        show(system, premium = true, font)
        snapshot("call-gestures-$system")
        toggle(R.string.gesture_shake_decline)
        val answerOnly = HeadGestures(shake = false)
        assertEquals(answerOnly, settings.activeCallGestures)
        toggle(R.string.head_gestures)
        assertEquals(HeadGestures.None, settings.activeCallGestures)
        row(R.string.gesture_nod_answer).assertDoesNotExist()
        toggle(R.string.head_gestures)
        assertEquals(answerOnly, settings.activeCallGestures)
        toggle(R.string.gesture_nod_answer)
        assertEquals(HeadGestures.None, settings.activeCallGestures)
        row(R.string.permission_open_settings).assertDoesNotExist()
        toggle(R.string.gesture_shake_decline)
        assertEquals(HeadGestures(nod = false), settings.activeCallGestures)

        val activity = shadowOf(host.get())
        assertNull(activity.nextStartedActivity)
        assertNull(activity.lastRequestedPermission)
        toggle(R.string.permission_open_settings)
        val intent = activity.nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:${host.get().packageName}", intent.dataString)
        app.grantPermissions(Manifest.permission.READ_PHONE_STATE)
        compose.runOnIdle { host.pause().resume() }
        row(R.string.permission_open_settings).performScrollTo().assertIsDisplayed()
        snapshot("call-gestures-permission-$system")
        app.grantPermissions(Manifest.permission.ANSWER_PHONE_CALLS)
        compose.runOnIdle { host.pause().resume() }
        row(R.string.permission_open_settings).assertDoesNotExist()
        assertEquals(HeadGestures(nod = false), settings.activeCallGestures)
    }
}
