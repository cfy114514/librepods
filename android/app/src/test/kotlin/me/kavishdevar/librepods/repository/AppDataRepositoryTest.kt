package me.kavishdevar.librepods.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.database.app.AppSettingsDao
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateDao
import me.kavishdevar.librepods.database.app.AppStateEntity
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AppDataRepositoryTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val errors = mutableListOf<Exception>()
    private var load: suspend () -> AppStateEntity? = { null }
    private var persist: suspend (AppSettingsEntity) -> Unit = {}
    private val savedStates = mutableListOf<AppStateEntity>()
    private val settings = object : AppSettingsDao {
        override suspend fun get() = AppSettingsEntity(debugMode = true)
        override suspend fun upsert(settings: AppSettingsEntity) = persist(settings)
    }
    private val state = object : AppStateDao {
        override suspend fun get() = load()
        override suspend fun upsert(state: AppStateEntity) {
            savedStates.add(state)
        }
    }

    private fun repository() = AppDataRepository(settings, state, scope) { errors.add(it) }
    @After fun finish() = scope.cancel()

    @Test fun platformUpdateBeforeLoadPreservesStoredSettings() = runBlocking {
        val read = CompletableDeferred<AppStateEntity>()
        load = { read.await() }
        val repo = repository()
        repo.updateState { it.copy(hasConnectedToAACP = true) }
        assertEquals(LoadStatus.LOADING, repo.status.value)
        assertTrue(savedStates.isEmpty())
        read.complete(AppStateEntity(hasCompletedOnboarding = true))
        assertTrue(repo.awaitInitialized())
        assertTrue(repo.settings.value.debugMode)
        assertTrue(savedStates.single().hasCompletedOnboarding)
        assertTrue(savedStates.single().hasConnectedToAACP)
    }

    @Test fun failedReadIsRetryableWithoutOverwritingTheDatabase() = runBlocking {
        load = { error("Database temporarily unavailable") }
        val repo = repository()
        assertFalse(repo.awaitInitialized())
        assertEquals(1, errors.size)
        repo.updateState { it.copy(reviewPrompted = true) }
        assertTrue(savedStates.isEmpty())
        load = { AppStateEntity(hasCompletedOnboarding = true) }
        repo.retry()
        assertTrue(repo.awaitInitialized())
        assertTrue(savedStates.single().reviewPrompted)
        assertTrue(savedStates.single().hasCompletedOnboarding)
    }

    @Test fun delayedWriteCannotOverwriteLaterSliderValue() {
        val first = CompletableDeferred<Unit>()
        val writes = mutableListOf<Long>()
        persist = {
            writes.add(it.bleReportDelay)
            first.await()
        }
        val repo = repository()
        for (value in 1L..500L) repo.updateSettings { it.copy(bleReportDelay = value) }
        assertEquals(listOf(1L), writes)
        first.complete(Unit)
        assertEquals(listOf(1L, 500L), writes)
        assertTrue(repo.settings.value.debugMode)
    }

    @Test fun resetReplacesPendingEditsAndCanBeRetriedWithoutClearingOnboarding() {
        val writing = CompletableDeferred<Unit>()
        val before = AppStateEntity(hasCompletedOnboarding = true, firstSuccessfulConnectionTime = 42L)
        load = { before }
        val writes = mutableListOf<AppSettingsEntity>()
        persist = {
            writing.await()
            if (it == AppSettingsEntity()) error("Disk full")
            writes.add(it)
        }
        val repo = repository()
        repo.updateSettings { it.copy(bleReportDelay = 100L) }
        repo.updateSettings { it.copy(bleReportDelay = 500L) }
        repo.resetAppSettings()
        writing.complete(Unit)
        assertEquals(100L, writes.single().bleReportDelay)
        assertTrue(repo.saveFailed.value)
        assertEquals(AppSettingsEntity(), repo.settings.value)
        assertEquals(1, errors.size)
        persist = { writes.add(it) }
        repo.retry()
        assertFalse(repo.saveFailed.value)
        assertEquals(2, writes.size)
        assertEquals(AppSettingsEntity(), writes.last())
        assertEquals(before, repo.state.value)
        assertTrue(savedStates.isEmpty())
    }

    @Test fun failedWriteRetainsCurrentValueUntilRetry() {
        persist = { error("No space") }
        val repo = repository()
        repo.updateSettings { it.copy(bleReportDelay = 105) }
        assertTrue(repo.saveFailed.value)
        var saved: Long? = null
        persist = { saved = it.bleReportDelay }
        repo.retry()
        assertFalse(repo.saveFailed.value)
        assertEquals(105L, saved)
    }
}
