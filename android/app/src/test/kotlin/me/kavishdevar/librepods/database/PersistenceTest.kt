package me.kavishdevar.librepods.database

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
