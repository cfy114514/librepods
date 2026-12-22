package me.kavishdevar.librepods.database

import android.app.Application
import android.content.Context
import androidx.room3.Room
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.database.heartrate.HEART_RATE_HISTORY_LIMIT
import me.kavishdevar.librepods.repository.HeartRateRepository
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
            history.insert(gym, sample) { true }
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

    @Test fun upgradeEachPublishedRoomSchemaWithoutGuessingTheSourceOfOldReadings() = runBlocking {
        for (version in 1..3) {
            val name = "upgrade-$version.db"
            val schema = File("schemas/${LibrePodsDatabase::class.java.name}/$version.json")
            val entities = JSONObject(schema.readText()).getJSONObject("database").getJSONArray("entities")
            val settings = AppleSettings(leftShortcut = "org.example.audio", hrmAlertThreshold = 155)
            app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { sqlite ->
                for (index in 0 until entities.length()) {
                    val entity = entities.getJSONObject(index)
                    val table = entity.getString("tableName")
                    sqlite.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                }
                sqlite.execSQL("INSERT INTO HeartRateSampleEntity (timestamp, bpm) VALUES (100, 76)")
                sqlite.execSQL("INSERT INTO WidgetConfigEntity (appWidgetId, macAddress) VALUES (12, ?)", arrayOf(office.value))
                sqlite.execSQL("INSERT INTO AppleEntity (macAddress, settings, metadata, cache) VALUES (?, ?, ?, ?)",
                    arrayOf(office.value, Converters.appleSettingsToBytes(settings),
                        Converters.appleMetadataToBytes(AppleMetadata(name = "工作")),
                        Converters.appleCacheToBytes(AppleCache())))
                sqlite.version = version
            }

            val db = Room.databaseBuilder(app, LibrePodsDatabase::class.java, name).build()
            try {
                assertEquals(office, db.widgetConfigDao().getWidgetById(12)?.macAddress)
                assertEquals(settings, db.appleDao().get(office)?.settings)
                assertEquals("工作", db.appleDao().get(office)?.metadata?.name)
                val history = HeartRateRepository(db.heartRateDao())
                assertTrue(withTimeout(5_000) { history.recent(office).first()!! }.isEmpty())
                history.clear(office)
            } finally {
                db.close()
            }

            app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { sqlite ->
                assertEquals(4, sqlite.version)
                sqlite.rawQuery("SELECT source, bpm FROM HeartRateSampleEntity", null).use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertTrue(rows.isNull(0))
                    assertEquals(76, rows.getInt(1))
                }
            }
            app.deleteDatabase(name)
        }
    }
}
