package me.kavishdevar.librepods.database

import me.kavishdevar.librepods.repository.WidgetConfigRepository
import me.kavishdevar.librepods.database.widget.WidgetConfigDao
import java.io.IOException
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import android.app.Application
import androidx.room3.Room
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateEntity
import me.kavishdevar.librepods.database.widget.WidgetConfigEntity
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class PersistenceTest {
    private val db = Room.inMemoryDatabaseBuilder(
        RuntimeEnvironment.getApplication(), LibrePodsDatabase::class.java
    ).build()
    private val first = MacAddress("12:34:56:78:9A:BC")
    private val other = MacAddress("12:34:56:78:9A:BD")

    @After fun close() = db.close()

    @Test fun roundTripAppearanceAndOnboarding() = runBlocking {
        val settings = AppSettingsEntity(amoledMode = true, useHighestRefreshRate = true)
        val state = AppStateEntity(hasCompletedOnboarding = true, lastVersionShown = "2.0")
        assertNull(db.appSettingsDao().get())
        db.appSettingsDao().upsert(settings)
        db.appStateDao().upsert(state)
        assertEquals(settings, db.appSettingsDao().get())
        assertEquals(state, db.appStateDao().get())
    }

    @Test fun concurrentSettingMetadataAndCacheWritesPreserveAllFields() = runBlocking {
        val dao = db.appleDao()
        val settings = AppleSettings(leftShortcut = "org.example.music", batteryHistoryDays = 30)
        val metadata = AppleMetadata(name = "耳机 🎧")
        val mode = ControlCommandIdentifier.LISTENING_MODE
        val data = byteArrayOf(3, 0, 0, 0)
        coroutineScope {
            launch { dao.updateMetadata(first, metadata) }
            launch { dao.updateSettings(first, settings) }
            launch { dao.saveCache(first, AppleCache(controlStates = mapOf(mode to data))) }
            launch { dao.updateMetadata(other, AppleMetadata(name = "Desk")) }
        }
        val result = checkNotNull(dao.get(first))
        assertEquals(settings, result.settings)
        assertEquals(metadata, result.metadata)
        assertArrayEquals(data, result.cache.controlStates[mode])
        assertEquals(AppleSettings(), dao.get(other)?.settings)
        assertEquals(2, dao.getAll().size)
    }

    @Test fun restoreKeepsPinsAndAutomaticSelectionsEvenWhenIdsOverlap() = runBlocking {
        val dao = db.widgetConfigDao()
        val repository = WidgetConfigRepository(dao)
        repository.setWidgetConfig(WidgetConfigEntity(11, first))
        repository.setWidgetConfig(WidgetConfigEntity(12, other))
        repository.setWidgetConfig(WidgetConfigEntity(20, first))
        repository.setWidgetConfig(WidgetConfigEntity(21, other))
        repository.restore(listOf(11, 12, 13), listOf(12, 11, 20))
        val expected = mapOf(11 to other, 12 to first, 21 to other)
        assertEquals(expected, dao.getAll().associate { it.appWidgetId to it.macAddress })
        assertEquals(expected, repository.configs().associate { it.appWidgetId to it.macAddress })
        repository.delete(listOf(12))
        assertNull(dao.getWidgetById(12))
        assertEquals(other, dao.getWidgetById(11)?.macAddress)
    }

    @Test fun invalidRestoreIsRejectedWithoutMovingAnyPins() = runBlocking {
        val repository = WidgetConfigRepository(db.widgetConfigDao())
        val original = WidgetConfigEntity(12, first)
        repository.setWidgetConfig(original)
        for (targets in listOf(listOf(13), listOf(0, 15), listOf(18, 18))) {
            val error = runCatching { repository.restore(listOf(12, 14), targets) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertEquals(listOf(original), repository.configs())
        }
    }

    @Test fun failedReadsAndInterruptedWritesAreRetriedFromRoom() = runBlocking {
        val backing = db.widgetConfigDao()
        var failRead = true
        val dao = object : WidgetConfigDao by backing {
            override suspend fun getAll(): List<WidgetConfigEntity> {
                if (failRead) {
                    failRead = false
                    throw IOException()
                }
                return backing.getAll()
            }
            override suspend fun upsert(widgetConfig: WidgetConfigEntity) {
                backing.upsert(widgetConfig)
                throw IOException()
            }
        }
        val repository = WidgetConfigRepository(dao)
        assertTrue(runCatching { repository.configs() }.isFailure)
        assertNull(repository.widgetConfigs.value)
        assertTrue(repository.configs().isEmpty())
        val pin = WidgetConfigEntity(53, first)
        assertTrue(runCatching { repository.setWidgetConfig(pin) }.isFailure)
        assertNull(repository.widgetConfigs.value)
        assertEquals(listOf(pin), repository.configs())
    }

    @Test fun readsLegacyPhoneBatteryPreferenceAndWritesToTheSameSetting() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("settings", 0)
        prefs.edit().putBoolean("show_phone_battery_in_widget", true).apply()
        assertTrue(BatteryWidget.phoneEnabled(context))
        BatteryWidget.showPhone(context, false)
        assertFalse(prefs.getBoolean("show_phone_battery_in_widget", true))
    }

    @Test fun remappingAndRemovingWidgetsNeverChangesAnotherPin() = runBlocking {
        val dao = db.widgetConfigDao()
        dao.upsert(WidgetConfigEntity(17, first))
        dao.upsert(WidgetConfigEntity(18, first))
        dao.upsert(WidgetConfigEntity(17, other))
        assertEquals(other, dao.getWidgetById(17)?.macAddress)
        dao.delete(listOf(17))
        assertEquals(listOf(WidgetConfigEntity(18, first)), dao.getAll())
    }
}
