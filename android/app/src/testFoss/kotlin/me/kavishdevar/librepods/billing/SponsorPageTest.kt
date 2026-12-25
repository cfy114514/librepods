package me.kavishdevar.librepods.billing

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import me.kavishdevar.librepods.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class SponsorPageTest {
    class Launcher : Activity() {
        var failure: RuntimeException? = null
        var launched: Intent? = null
        override fun startActivity(intent: Intent) {
            failure?.let { throw it }
            launched = intent
        }
    }

    @Test fun missingOrBlockedBrowserStopsTheFlowAndAllowsRetry() {
        val host = Robolectric.buildActivity(Launcher::class.java).setup()
        try {
            val activity = host.get()
            for (failure in listOf(ActivityNotFoundException(), SecurityException())) {
                activity.failure = failure
                assertFalse(activity.openSponsorPage())
                assertEquals(activity.getString(R.string.error_opening_github_link), ShadowToast.getTextOfLatestToast())
            }
            activity.failure = null
            assertTrue(activity.openSponsorPage())
            assertEquals(Intent.ACTION_VIEW, activity.launched?.action)
            assertEquals("https://github.com/sponsors/kavishdevar", activity.launched?.dataString)
        } finally {
            host.pause().stop().destroy()
        }
    }
}
