package me.kavishdevar.librepods.database

import android.app.Application
import androidx.room3.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.database.heartrate.HEART_RATE_HISTORY_LIMIT
import me.kavishdevar.librepods.repository.HeartRateRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class HeartRatePersistenceTest {
    private val app = RuntimeEnvironment.getApplication()
    private val office = MacAddress("12:34:56:78:9A:BC")
    private val gym = MacAddress("12:34:56:78:9A:BD")

    @Test fun newReadingsAreLimitedAndClearingOnePairLeavesTheOtherIntact() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, LibrePodsDatabase::class.java).build()
        try {
            val history = HeartRateRepository(db.heartRateDao())
            val sample = HeartRateSample(72, Instant.fromEpochMilliseconds(100))
            history.insert(gym, sample.copy(receivedElapsedMillis = 900)) { true }
            repeat(HEART_RATE_HISTORY_LIMIT + 5) { index ->
                // Identical timestamps still have deterministic ordering.
                history.insert(office, sample.copy(bpm = 50 + index)) { true }
            }
            val saved = withTimeout(5_000) { history.recent(office).first()!! }
            assertEquals(HEART_RATE_HISTORY_LIMIT, saved.size)
            assertEquals(55, saved.first().bpm)
            assertEquals(54 + HEART_RATE_HISTORY_LIMIT, saved.last().bpm)
            history.clear(office)
            history.insert(office, sample) { false }
            assertEquals(emptyList<HeartRateSample>(), history.recent(office).first())
            assertEquals(listOf(sample), history.recent(gym).first())
        } finally {
            db.close()
        }
    }
}
