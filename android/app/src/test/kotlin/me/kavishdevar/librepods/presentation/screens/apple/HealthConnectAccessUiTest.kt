package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.health.connect.HealthConnectManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.health.connect.client.HealthConnectClient
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.utils.HealthWritePermission
import me.kavishdevar.librepods.presentation.utils.openHealthAccess
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h840dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthConnectAccessUiTest : ComposeScreenTest() {
    private val actions = mutableListOf<String>()
    private var access by mutableStateOf(HealthWritePermission(true, false) { actions.add("request") })

    private fun show(design: DesignSystem, scale: Float) {
        render(design, scale) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HealthConnectAccess(access) { actions.add("manage") }
            }
        }
    }

    @Test fun grantingAndRevokingSwitchTheActionWithoutLaunchingItAutomatically() {
        show(DesignSystem.Material, 1f)
        row(R.string.permission_healthconnect).assertIsDisplayed().performClick()
        compose.runOnIdle { access = access.copy(granted = true) }
        row(R.string.permission_healthconnect).assertDoesNotExist()
        row(R.string.hrm_access_detail).assertIsDisplayed()
        row(R.string.hrm_access_manage).performClick()
        compose.runOnIdle { access = access.copy(granted = false) }
        row(R.string.hrm_access_manage).assertDoesNotExist()
        row(R.string.permission_healthconnect).performClick()
        compose.runOnIdle { access = access.copy(available = false) }
        row(R.string.permission_healthconnect).assertDoesNotExist()
        row(R.string.hrm_access_manage).assertDoesNotExist()
        assertEquals(listOf("request", "manage", "request"), actions)
    }

    @Test @Config(qualifiers = "de-w320dp-h604dp-night-hdpi")
    fun grantedAccessExplainsItsIndependenceFromLocalHistoryAtDoubleTextSize() {
        access = access.copy(granted = true)
        show(DesignSystem.Apple, 2f)
        row(R.string.hrm_access_manage).assertIsDisplayed()
        row(R.string.hrm_access_detail).performScrollTo().assertIsDisplayed()
        snapshot("heart-access-large")
        row(R.string.hrm_access_manage).performScrollTo().performClick()
        assertEquals(listOf("manage"), actions)
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h720dp-xhdpi")
    fun chineseAccessNoticeUsesTheSystemPermissionName() {
        access = access.copy(granted = true)
        show(DesignSystem.Material, 1.2f)
        row(R.string.hrm_access_manage).assertIsDisplayed()
        row(R.string.hrm_access_detail).assertIsDisplayed()
        snapshot("heart-access-zh")
    }

    @Test fun unsupportedPermissionScreensFallBackWithoutSendingAnyHealthData() {
        val requests = mutableListOf<Intent>()
        val name = "example.test"
        assertTrue(openHealthAccess(name) {
            requests.add(it)
            if (it.action != HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS) throw ActivityNotFoundException()
        })
        if (Build.VERSION.SDK_INT >= 34) {
            assertEquals(2, requests.size)
            assertEquals(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS, requests.first().action)
            assertEquals(setOf(Intent.EXTRA_PACKAGE_NAME), requests.first().extras!!.keySet())
            assertEquals(name, requests.first().getStringExtra(Intent.EXTRA_PACKAGE_NAME))
        } else assertEquals(1, requests.size)
        assertNull(requests.last().extras)
        requests.clear()
        assertTrue(openHealthAccess(name) { requests += it })
        assertEquals(1, requests.size)
        assertFalse(openHealthAccess(name) { throw SecurityException() })
    }
}
