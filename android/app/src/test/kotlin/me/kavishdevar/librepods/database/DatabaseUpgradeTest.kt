package me.kavishdevar.librepods.database

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.repository.HeartRateRepository
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class DatabaseUpgradeTest {
    private val app = RuntimeEnvironment.getApplication()
    private val office = MacAddress("12:34:56:78:9A:BC")
    private val settings = AppleSettings(leftShortcut = "org.example.audio", hrmAlertThreshold = 155)
    private val color = Color(0xff4080ad)

    private fun createDatabase(name: String, version: Int, seed: Color?) {
        val schema = File("schemas/${LibrePodsDatabase::class.java.name}/$version.json")
        val database = JSONObject(schema.readText()).getJSONObject("database")
        val entities = database.getJSONArray("entities")
        app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { sqlite ->
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                fun exec(sql: String) = sqlite.execSQL(sql.replace("\${TABLE_NAME}", table))
                exec(entity.getString("createSql"))
                val indices = entity.optJSONArray("indices") ?: continue
                for (i in 0 until indices.length()) exec(indices.getJSONObject(i).getString("createSql"))
            }
            val setup = database.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) sqlite.execSQL(setup.getString(i))
            sqlite.execSQL(
                """INSERT INTO AppSettingsEntity (
                    id, nightMode, designSystem, overrideMaterialColor, fontSettings,
                    useHighestRefreshRate, debugMode, bleScanMode, bleReportDelay,
                    swipeAnywhereForBack, accessibilitySettings, islandSettings
                ) VALUES (0, 'Dark', 'Apple', ?, X'BFFF', 1, 0, 2, 750, 0, X'BFFF', X'BFFF')""",
                arrayOf(seed?.value?.toLong())
            )
            if (version == 5) sqlite.execSQL("UPDATE AppSettingsEntity SET blePauseWhenScreenOff = 1")
            sqlite.execSQL(
                """INSERT INTO AppStateEntity (
                    id, isPremium, hasCompletedOnboarding, lastVersionShown, hasConnectedToAACP,
                    reviewPrompted, timeUntilFOSSPremiumExpiry
                ) VALUES (0, 0, 1, '2.0.0-alpha.4', 1, 0, 0)"""
            )
            sqlite.execSQL("INSERT INTO HeartRateSampleEntity (timestamp, bpm) VALUES (100, 76)")
            sqlite.execSQL("INSERT INTO WidgetConfigEntity (appWidgetId, macAddress) VALUES (12, ?)", arrayOf(office.value))
            sqlite.execSQL(
                "INSERT INTO AppleEntity (macAddress, settings, metadata, cache) VALUES (?, ?, ?, ?)",
                arrayOf(office.value, Converters.appleSettingsToBytes(settings),
                    Converters.appleMetadataToBytes(AppleMetadata(name = "工作")),
                    Converters.appleCacheToBytes(AppleCache()))
            )
            sqlite.version = version
        }
    }

    private suspend fun verifyUpgrade(version: Int, seed: Color?) {
        val name = "upgrade-$version.db"
        try {
            createDatabase(name, version, seed)
            val db = LibrePodsDatabase.open(app, name)
            try {
                val upgraded = checkNotNull(db.appSettingsDao().get())
                assertEquals(seed ?: AppSettingsEntity().overrideMaterialColor, upgraded.overrideMaterialColor)
                assertEquals(DesignSystem.Apple, upgraded.designSystem)
                assertEquals(NightTheme.Dark, upgraded.nightMode)
                assertTrue(upgraded.useHighestRefreshRate)
                assertFalse(upgraded.swipeAnywhereForBack)
                assertEquals(BLEManager.Options(2, 750, version == 5, slowIdleChecks = false), upgraded.bleOptions())
                val paused = upgraded.copy(blePauseWhenScreenOff = true, bleReportDelay = 0L, bleSlowIdleChecks = true)
                db.appSettingsDao().upsert(paused)
                assertEquals(paused, db.appSettingsDao().get())
                val state = checkNotNull(db.appStateDao().get())
                assertTrue(state.hasCompletedOnboarding)
                assertEquals("2.0.0-alpha.4", state.lastVersionShown)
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
                assertEquals(6, sqlite.version)
                sqlite.rawQuery("SELECT bleSlowIdleChecks, blePauseWhenScreenOff, bleReportDelay FROM AppSettingsEntity", null)
                    .use { rows ->
                        assertTrue(rows.moveToFirst())
                        assertEquals(1, rows.getInt(0))
                        assertEquals(1, rows.getInt(1))
                        assertEquals(0L, rows.getLong(2))
                    }
                sqlite.rawQuery("SELECT source, bpm FROM HeartRateSampleEntity", null).use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertTrue(rows.isNull(0))
                    assertEquals(76, rows.getInt(1))
                }
                sqlite.rawQuery("PRAGMA integrity_check", null).use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals("ok", rows.getString(0))
                }
            }
        } finally {
            app.deleteDatabase(name)
        }
    }

    @Test fun fromFirstSchemaWithNoSelectedColor() = runBlocking { verifyUpgrade(1, null) }
    @Test fun fromFirstSchemaWithSavedColor() = runBlocking { verifyUpgrade(1, color) }
    @Test fun aSavedCurveStaysWithOnePairAcrossUpgradeAndReopen() = runBlocking {
        val name = "upgrade-curves.db"
        val home = MacAddress("12:34:56:78:9A:BE")
        val first = CustomEq(2, 0, 24, 100)
        val second = CustomEq(2, 80, 45, 70)
        val other = AppleSettings(savedEq = second, earDetectionEnabled = false)
        try {
            createDatabase(name, 1, color)
            val upgraded = LibrePodsDatabase.open(app, name)
            try {
                val dao = upgraded.appleDao()
                val original = checkNotNull(dao.get(office))
                assertNull(original.settings.savedEq)
                dao.updateSettings(office, original.settings.updateSavedEq(null, first))
                dao.updateSettings(home, other)
            } finally {
                upgraded.close()
            }
            val reopened = LibrePodsDatabase.open(app, name)
            try {
                val dao = reopened.appleDao()
                val original = checkNotNull(dao.get(office))
                assertEquals("工作", original.metadata.name)
                assertEquals(settings.copy(savedEq = first), original.settings)
                assertEquals(other, dao.get(home)?.settings)
                dao.updateSettings(office, original.settings.updateSavedEq(first, null))
                assertEquals(settings, dao.get(office)?.settings)
                assertEquals(other, dao.get(home)?.settings)
            } finally {
                reopened.close()
            }
        } finally {
            app.deleteDatabase(name)
        }
    }

    @Test fun fromSecondSchema() = runBlocking { verifyUpgrade(2, color) }
    @Test fun fromThirdSchema() = runBlocking { verifyUpgrade(3, color) }
    @Test fun fromFourthSchema() = runBlocking { verifyUpgrade(4, color) }
    @Test fun fromFifthSchema() = runBlocking { verifyUpgrade(5, color) }
}
