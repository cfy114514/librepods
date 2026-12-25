package me.kavishdevar.librepods.billing

import android.app.Application
import android.content.pm.PackageManager
import me.kavishdevar.librepods.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], application = Application::class)
class BillingArtifactTest {
    @Test
    fun onlyTheSelectedProviderAndItsDependenciesArePackaged() {
        // Loading without initialization avoids contacting Play or changing the user's entitlement.
        fun packaged(name: String): Boolean = try {
            Class.forName(name, false, BillingProvider::class.java.classLoader)
            true
        } catch (_: ClassNotFoundException) {
            false
        }

        val billing = "me.kavishdevar.librepods.billing"
        assertEquals(BuildConfig.PLAY_BUILD, packaged("$billing.PlayBillingProvider"))
        assertEquals(!BuildConfig.PLAY_BUILD, packaged("$billing.FOSSBillingProvider"))
        assertEquals(BuildConfig.PLAY_BUILD, packaged("com.android.billingclient.api.BillingClient"))
        assertEquals(BuildConfig.PLAY_BUILD, packaged("com.google.android.play.core.review.ReviewManagerFactory"))
    }

    @Test
    fun mergedManifestOnlyRequestsPermissionsForThisFlavor() {
        val app = RuntimeEnvironment.getApplication()
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
        val permissions = app.packageManager.getPackageInfo(app.packageName, flags)
            .requestedPermissions.orEmpty().toSet()

        assertEquals(BuildConfig.PLAY_BUILD, "com.android.vending.BILLING" in permissions)
        if (!BuildConfig.PLAY_BUILD) {
            assertFalse("android.permission.INTERNET" in permissions)
            assertFalse("android.permission.ACCESS_NETWORK_STATE" in permissions)
        }
        for (name in listOf("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_PRIVILEGED", "MODIFY_PHONE_STATE")) {
            assertTrue(name, "android.permission.$name" in permissions)
        }
        for (name in listOf(
            "BLUETOOTH", "BLUETOOTH_ADMIN", "INTERACT_ACROSS_USERS", "LOCAL_MAC_ADDRESS", "MODIFY_AUDIO_ROUTING"
        )) {
            assertFalse(name, "android.permission.$name" in permissions)
        }
    }
}
