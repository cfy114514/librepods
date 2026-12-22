package me.kavishdevar.librepods.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.kavishdevar.librepods.database.widget.WidgetConfigDao
import me.kavishdevar.librepods.database.widget.WidgetConfigEntity

class WidgetConfigRepository(
    private val widgetConfigDao: WidgetConfigDao
) {
    private val _widgetConfigs = MutableStateFlow<List<WidgetConfigEntity>>(emptyList())
    val widgetConfigs: StateFlow<List<WidgetConfigEntity>> = _widgetConfigs.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val writes = Mutex()
    private val loaded = scope.async {
        _widgetConfigs.value = widgetConfigDao.getAll()
    }

    suspend fun configs(): List<WidgetConfigEntity> {
        loaded.await()
        return _widgetConfigs.value
    }

    suspend fun setWidgetConfig(config: WidgetConfigEntity) = writes.withLock {
        loaded.await()
        widgetConfigDao.upsert(config)
        _widgetConfigs.value = _widgetConfigs.value.filterNot { it.appWidgetId == config.appWidgetId } + config
    }

    suspend fun delete(ids: List<Int>) = writes.withLock {
        loaded.await()
        widgetConfigDao.delete(ids)
        _widgetConfigs.value = _widgetConfigs.value.filterNot { it.appWidgetId in ids }
    }
}
