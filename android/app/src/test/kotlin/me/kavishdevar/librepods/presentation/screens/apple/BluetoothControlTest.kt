package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.test.*
import androidx.core.app.ActivityOptionsCompat
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.AssociationInfoBuilder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [37], shadows = [BluetoothControlTest.Manager::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BluetoothControlTest : ComposeScreenTest() {
    private val address = "02:03:04:05:06:AF"
    private val other = "02:03:04:05:06:11"
    private val app get() = RuntimeEnvironment.getApplication()

    @Implements(CompanionDeviceManager::class)
    class Manager {
        companion object {
            @Volatile var allowed = emptyList<AssociationInfo>()
            @Volatile var denied = false
            var unavailable = false
            @Volatile var onRead: (() -> Unit)? = null
            val pending = mutableListOf<Pair<AssociationRequest, CompanionDeviceManager.Callback>>()
        }

        @Implementation fun getMyAssociations(): List<AssociationInfo> {
            if (denied) throw SecurityException()
            val snapshot = allowed
            onRead?.invoke()
            return snapshot
        }

        @Implementation
        fun associate(request: AssociationRequest, executor: Executor, callback: CompanionDeviceManager.Callback) {
            if (unavailable) throw IllegalStateException()
            pending.add(request to callback)
        }
    }

    private val codes = mutableListOf<Int>()
    private val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
            ) {
                assertTrue(input is IntentSenderRequest)
                codes.add(requestCode)
            }
        }
    }
    private val session = mutableLongStateOf(1L)
    private var current = true
    private fun association(peer: String) = AssociationInfoBuilder.newBuilder()
        .setId(9).setPackageName(app.packageName).setDeviceMacAddress(peer).build()

    @Before fun setup() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, true)
        Manager.allowed = emptyList()
        Manager.pending.clear()
        Manager.denied = false
        Manager.unavailable = false
        Manager.onRead = null
    }

    private fun show(peer: String = address, system: DesignSystem = DesignSystem.Material, scale: Float = 1f) {
        render(system, scale) {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                Surface { BluetoothControl(peer.lowercase(), session.longValue) { current } }
            }
        }
    }

    private fun ready() {
        val button = hasText(host.get().getString(R.string.allow_bluetooth_control)) and isEnabled()
        try {
            compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        } catch (timeout: ComposeTimeoutException) {
            snapshot("bt-not-ready")
            throw AssertionError(compose.onRoot().printToString(), timeout)
        }
    }

    private fun await(id: Int) {
        val expected = hasText(host.get().getString(id))
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodes(expected).fetchSemanticsNodes().isNotEmpty() }
        row(id).assertIsDisplayed()
    }

    private fun request(): CompanionDeviceManager.Callback {
        ready()
        row(R.string.allow_bluetooth_control).performClick()
        row(R.string.bluetooth_control_pending).assertIsNotEnabled()
        return Manager.pending.last().second
    }

    private fun sender() = PendingIntent.getActivity(
        app, 1, Intent(Intent.ACTION_VIEW).setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE
    ).intentSender

    @Test @Config(qualifiers = "zh-rCN-w320dp-h480dp-night-hdpi")
    fun chooserRequiresUserActionAndCancellationNeverGrantsAccess() {
        Manager.allowed = listOf(association(other))
        show(scale = 2f)
        ready()
        assertTrue(Manager.pending.isEmpty())
        snapshot("bt-control-request")
        val callback = request()
        val asked = Manager.pending.single().first
        assertTrue(asked.isSingleDevice)
        assertFalse(asked.isForceConfirmation)
        assertFalse(asked.isSelfManaged)
        assertNull(asked.deviceProfile)
        assertTrue(asked.extraPermissions.isEmpty())
        assertNotEquals(bluetoothControlRequest(other), asked)
        compose.runOnIdle {
            repeat(2) { callback.onAssociationPending(sender()) }
        }
        assertEquals(1, codes.size)
        compose.runOnIdle {
            owner.activityResultRegistry.dispatchResult(codes.single(), Activity.RESULT_CANCELED, null)
        }
        ready()
        compose.runOnIdle { callback.onAssociationCreated(association(address)) }
        row(R.string.bluetooth_control_enabled).assertDoesNotExist()
        assertEquals(1, Manager.pending.size)
    }

    @Test fun successRequiresTheSelectedDeviceInAndroidSettingsAndReflectsRevocation() {
        show(system = DesignSystem.Apple)
        val first = request()
        compose.runOnIdle { first.onAssociationCreated(association(other)) }
        val second = request()
        compose.runOnIdle {
            Manager.allowed = listOf(association(address))
            second.onAssociationCreated(Manager.allowed.single())
        }
        await(R.string.bluetooth_control_enabled)
        row(R.string.bluetooth_control_enabled).assertReadableText()
        snapshot("bt-control-approved")
        compose.runOnIdle {
            host.pause()
            Manager.allowed = emptyList()
            host.resume()
        }
        ready()
    }

    @Test fun staleCallbacksCannotLaunchAChooserAfterRetirementOrDeviceSwitch() {
        show()
        val first = request()
        compose.runOnIdle {
            current = false
            first.onAssociationPending(sender())
            session.longValue++
            current = true
        }
        ready()
        val second = request()
        compose.runOnIdle {
            first.onAssociationPending(sender())
            first.onFailure("expired")
        }
        assertTrue(codes.isEmpty())
        row(R.string.bluetooth_control_pending).assertIsNotEnabled()
        compose.runOnIdle { second.onFailure("cancelled") }
        await(R.string.bluetooth_control_failed)
    }

    @Test fun missingPermissionAndUnavailableServiceRemainRecoverable() {
        Manager.denied = true
        show()
        await(R.string.bluetooth_control_failed)
        Manager.denied = false
        row(R.string.storage_retry).performClick()
        ready()
        Manager.unavailable = true
        row(R.string.allow_bluetooth_control).performClick()
        await(R.string.bluetooth_control_failed)
        assertTrue(Manager.pending.isEmpty())
    }

    @Test fun aDelayedCheckCannotEnableAnotherSessionOrReplaceItsButtonWithAnError() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        Manager.allowed = listOf(association(address))
        Manager.onRead = {
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
            finished.countDown()
        }
        try {
            show()
            assertTrue(started.await(5, TimeUnit.SECONDS))
            Manager.onRead = null
            Manager.allowed = emptyList()
            compose.runOnIdle { session.longValue++ }
            ready()
        } finally {
            release.countDown()
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        ready()
        repeat(16) {
            compose.runOnIdle { session.longValue++ }
            ready()
        }
        assertTrue(Manager.pending.isEmpty())
    }

    @Test fun aMissingSystemCallbackReleasesTheButtonAndExpiresTheOldPrompt() {
        show()
        val abandoned = request()
        compose.mainClock.advanceTimeBy(46_000)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(46, TimeUnit.SECONDS)
        ready()
        compose.runOnIdle { abandoned.onAssociationPending(sender()) }
        assertTrue(codes.isEmpty())
    }

    @Test @Config(sdk = [33]) fun earlierAndroidOffersNoUnusedPermission() {
        show()
        row(R.string.allow_bluetooth_control).assertDoesNotExist()
        assertTrue(Manager.pending.isEmpty())
    }

    @Test fun devicesWithoutTheCompanionFeatureKeepTheNormalDisconnectFlow() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, false)
        show()
        row(R.string.allow_bluetooth_control).assertDoesNotExist()
    }

    @Test fun malformedAddressesNeverBecomeUnfilteredRequests() {
        show(peer = "invalid")
        row(R.string.allow_bluetooth_control).assertDoesNotExist()
        assertThrows(IllegalArgumentException::class.java) { bluetoothControlRequest("invalid") }
    }
}
