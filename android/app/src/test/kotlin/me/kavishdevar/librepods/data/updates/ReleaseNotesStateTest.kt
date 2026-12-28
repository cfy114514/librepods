package me.kavishdevar.librepods.data.updates

import me.kavishdevar.librepods.database.app.AppStateEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesStateTest {
    @Test fun firstInstallSeesOnlySetupAndSavesTheVersionAlongsideCompletion() {
        val fresh = AppStateEntity()
        assertFalse(fresh.hasUnseenRelease)
        val installed = fresh.completeOnboarding()
        assertTrue(installed.hasCompletedOnboarding)
        assertFalse(installed.hasUnseenRelease)
        assertEquals(currentRelease, installed.lastVersionShown)
    }

    @Test fun existingInstallWithAnUnreadUpdateSurvivesPermissionRecovery() {
        for (last in listOf(null, "1.0", "2.0.0-alpha.4", "2.0.0-alpha.5")) {
            val prior = AppStateEntity(hasCompletedOnboarding = true, lastVersionShown = last, isPremium = true)
            assertTrue(prior.hasUnseenRelease)
            assertEquals(prior, prior.completeOnboarding())
            assertFalse(prior.copy(lastVersionShown = currentRelease).hasUnseenRelease)
        }
    }

    @Test fun buildSuffixesAreNotNewUpdates() {
        val base = "2.0.0-alpha.5"
        for (suffix in listOf("", "-play", "-play-debug", "-debug", "-foss-preview")) {
            assertEquals(base, releaseVersion(base + suffix))
            assertFalse(AppStateEntity(hasCompletedOnboarding = true, lastVersionShown = currentRelease + suffix)
                .hasUnseenRelease)
        }
        assertEquals("2.0.0-alpha.50", releaseVersion("2.0.0-alpha.50"))
    }
}
