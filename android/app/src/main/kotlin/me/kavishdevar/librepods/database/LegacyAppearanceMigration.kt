package me.kavishdevar.librepods.database

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import me.kavishdevar.librepods.database.app.AppSettingsEntity

/**
 * Schema 1 used NULL for the system color. The generated 1 → 2 table copy
 * would fail its NOT NULL constraint before a post-migration hook could run.
 * Only AppSettingsEntity changed through v3, so rebuild it once instead of twice.
 */
internal object LegacyAppearanceMigration : Migration(1, 3) {
    override suspend fun migrate(connection: SQLiteConnection) {
        val defaultSeed = AppSettingsEntity().overrideMaterialColor.value.toLong()
        connection.execSQL(
            """CREATE TABLE settings_v3 (
                id INTEGER NOT NULL PRIMARY KEY,
                nightMode TEXT NOT NULL DEFAULT 'System',
                designSystem TEXT NOT NULL DEFAULT 'Material',
                colorStyle TEXT NOT NULL DEFAULT 'Default',
                paletteStyle TEXT NOT NULL DEFAULT 'TonalSpot',
                overrideMaterialColor INTEGER NOT NULL,
                fontSettings BLOB NOT NULL DEFAULT X'BFFF',
                iconStyle TEXT NOT NULL DEFAULT 'Material',
                blurTopBarInMaterial INTEGER NOT NULL DEFAULT 1,
                contrastLevel REAL NOT NULL DEFAULT 0,
                amoledMode INTEGER NOT NULL DEFAULT 0,
                progressiveBlurTopBar INTEGER NOT NULL DEFAULT 0,
                hazePerformanceMode REAL NOT NULL DEFAULT 0.5,
                hazeBlurStyle TEXT NOT NULL DEFAULT 'Regular',
                useHighestRefreshRate INTEGER NOT NULL DEFAULT 0,
                debugMode INTEGER NOT NULL DEFAULT 0,
                bleScanMode INTEGER NOT NULL DEFAULT 1,
                bleReportDelay INTEGER NOT NULL DEFAULT 250,
                swipeAnywhereForBack INTEGER NOT NULL DEFAULT 1,
                accessibilitySettings BLOB NOT NULL DEFAULT X'BFFF',
                islandSettings BLOB NOT NULL DEFAULT X'BFFF',
                proximityCardSettings BLOB NOT NULL DEFAULT X'BFFF'
            )"""
        )
        connection.execSQL(
            """INSERT INTO settings_v3 (
                id, nightMode, designSystem, overrideMaterialColor, fontSettings,
                useHighestRefreshRate, debugMode, bleScanMode, bleReportDelay,
                swipeAnywhereForBack, accessibilitySettings, islandSettings
            ) SELECT
                id, nightMode, designSystem, COALESCE(overrideMaterialColor, $defaultSeed), fontSettings,
                useHighestRefreshRate, debugMode, bleScanMode, bleReportDelay,
                swipeAnywhereForBack, accessibilitySettings, islandSettings
            FROM AppSettingsEntity"""
        )
        connection.execSQL("DROP TABLE AppSettingsEntity")
        connection.execSQL("ALTER TABLE settings_v3 RENAME TO AppSettingsEntity")
    }
}
