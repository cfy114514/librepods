package me.kavishdevar.librepods.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.kavishdevar.librepods.database.widget.WidgetConfigDao
import me.kavishdevar.librepods.database.widget.WidgetConfigEntity

class WidgetConfigRepository(private val dao: WidgetConfigDao) {
    // A failed load is retryable. An empty list is a successful read with no pins.
    private val cached = MutableStateFlow<List<WidgetConfigEntity>?>(null)
    val widgetConfigs = cached.asStateFlow()
    private val lock = Mutex()

    private suspend fun load() = cached.value ?: dao.getAll().also { cached.value = it }
    suspend fun configs(): List<WidgetConfigEntity> = lock.withLock { load() }

    private suspend fun change(edit: suspend (List<WidgetConfigEntity>) -> List<WidgetConfigEntity>) {
        lock.withLock {
            try {
                cached.value = edit(load())
            } catch (error: Exception) {
                // A cancelled write may already have committed. Re-read before acting on a pin.
                cached.value = null
                throw error
            }
        }
    }

    suspend fun setWidgetConfig(config: WidgetConfigEntity) = change { previous ->
        require(config.appWidgetId > 0)
        dao.upsert(config)
        previous.filterNot { it.appWidgetId == config.appWidgetId } + config
    }

    suspend fun delete(ids: List<Int>) {
        if (ids.isEmpty()) return
        change { previous ->
            dao.delete(ids)
            previous.filterNot { it.appWidgetId in ids }
        }
    }

    suspend fun restore(oldIds: List<Int>, newIds: List<Int>) {
        require(oldIds.size == newIds.size && oldIds.isNotEmpty())
        for (ids in listOf(oldIds, newIds)) require(ids.all { it > 0 } && ids.distinct().size == ids.size)
        change { dao.remap(oldIds, newIds) }
    }
}
