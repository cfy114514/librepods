package me.kavishdevar.librepods.repository

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.database.app.AppSettingsDao
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateDao
import me.kavishdevar.librepods.database.app.AppStateEntity

enum class LoadStatus { LOADING, READY, FAILED }

/** Application-scoped. A single writer coalesces slider updates and preserves commit order. */
class AppDataRepository(
    private val settingsDao: AppSettingsDao,
    private val stateDao: AppStateDao,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val reportError: (Exception) -> Unit = { Log.e("AppDataRepository", "Storage unavailable", it) }
) {
    private val _status = MutableStateFlow(LoadStatus.LOADING)
    val status = _status.asStateFlow()
    private val _saveFailed = MutableStateFlow(false)
    val saveFailed = _saveFailed.asStateFlow()
    private val _settings = MutableStateFlow(AppSettingsEntity())
    val settings = _settings.asStateFlow()
    private val _state = MutableStateFlow(AppStateEntity())
    val state = _state.asStateFlow()
    private val save = Channel<Unit>(Channel.CONFLATED)

    // Early platform callbacks (notably billing) may precede the first Room read.
    private val pendingSettings = mutableListOf<(AppSettingsEntity) -> AppSettingsEntity>()
    private val pendingState = mutableListOf<(AppStateEntity) -> AppStateEntity>()

    init { load() }

    suspend fun awaitInitialized(): Boolean = status.first { it != LoadStatus.LOADING } == LoadStatus.READY

    fun retry() {
        if (_status.compareAndSet(LoadStatus.FAILED, LoadStatus.LOADING)) load()
        else if (_status.value == LoadStatus.READY) save.trySend(Unit)
    }

    private fun load() {
        scope.launch {
            var savedSettings: AppSettingsEntity
            var savedState: AppStateEntity
            try {
                savedSettings = settingsDao.get() ?: AppSettingsEntity()
                savedState = stateDao.get() ?: AppStateEntity()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value = LoadStatus.FAILED
                reportError(e)
                return@launch
            }

            synchronized(this@AppDataRepository) {
                _settings.value = pendingSettings.fold(savedSettings) { value, update -> update(value) }
                _state.value = pendingState.fold(savedState) { value, update -> update(value) }
                pendingSettings.clear()
                pendingState.clear()
                _status.value = LoadStatus.READY
            }
            save.trySend(Unit)
            for (event in save) {
                val nextSettings = settings.value
                val nextState = state.value
                try {
                    if (nextSettings != savedSettings) {
                        settingsDao.upsert(nextSettings)
                        savedSettings = nextSettings
                    }
                    if (nextState != savedState) {
                        stateDao.upsert(nextState)
                        savedState = nextState
                    }
                    _saveFailed.value = false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _saveFailed.value = true
                    reportError(e)
                }
            }
        }
    }

    @Synchronized fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        if (status.value != LoadStatus.READY) pendingSettings.add(transform)
        else {
            _settings.value = transform(_settings.value)
            save.trySend(Unit)
        }
    }

    @Synchronized fun updateState(transform: (AppStateEntity) -> AppStateEntity) {
        if (status.value != LoadStatus.READY) pendingState.add(transform)
        else {
            _state.value = transform(_state.value)
            save.trySend(Unit)
        }
    }

    fun resetAppSettings() {
        updateSettings { AppSettingsEntity() }
    }
}
