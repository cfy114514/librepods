package me.kavishdevar.librepods.repository

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.database.heartrate.HeartRateDao
import me.kavishdevar.librepods.database.heartrate.HeartRateSampleEntity

class HeartRateRepository(private val dao: HeartRateDao) {
    private val writes = Mutex()

    // The UI disables saving before clearing. Recheck after any queued writes.
    suspend fun insert(source: MacAddress, sample: HeartRateSample, enabled: () -> Boolean) = writes.withLock {
        if (enabled()) {
            dao.append(HeartRateSampleEntity(timestamp = sample.timestamp, bpm = sample.bpm, source = source))
        }
    }

    fun recent(source: MacAddress): Flow<List<HeartRateSample>?> =
        dao.recent(source).map<List<HeartRateSampleEntity>, List<HeartRateSample>?> { rows ->
            rows.asReversed().map { HeartRateSample(it.bpm, it.timestamp) }
        }.catch { emit(null) }

    suspend fun clear(source: MacAddress) = writes.withLock { dao.clear(source) }
}
