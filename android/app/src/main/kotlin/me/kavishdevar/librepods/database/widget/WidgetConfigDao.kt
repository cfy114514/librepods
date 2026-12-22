package me.kavishdevar.librepods.database.widget

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert

@Dao
interface WidgetConfigDao {

    @Query("SELECT * FROM WidgetConfigEntity")
    suspend fun getAll(): List<WidgetConfigEntity>

    @Query("SELECT * FROM WidgetConfigEntity WHERE appWidgetId = :appWidgetId")
    suspend fun getWidgetById(appWidgetId: Int): WidgetConfigEntity?

    @Query("DELETE FROM WidgetConfigEntity WHERE appWidgetId IN (:ids)")
    suspend fun delete(ids: List<Int>)

    /** Snapshot all sources before moving any ID. A missing row represents automatic selection. */
    @Transaction
    suspend fun remap(oldIds: List<Int>, newIds: List<Int>): List<WidgetConfigEntity> {
        val sources = getAll().associateBy { it.appWidgetId }
        delete((oldIds + newIds).distinct())
        for ((from, to) in oldIds.zip(newIds)) {
            sources[from]?.let { upsert(it.copy(appWidgetId = to)) }
        }
        return getAll()
    }

    @Upsert
    suspend fun upsert(widgetConfig: WidgetConfigEntity)
}
