package me.kavishdevar.librepods.database.heartrate

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow
import me.kavishdevar.librepods.core.bluetooth.MacAddress

const val HEART_RATE_HISTORY_LIMIT = 120

@Dao
interface HeartRateDao {
    @Insert
    suspend fun insert(sample: HeartRateSampleEntity)

    @Query("""
        SELECT * FROM HeartRateSampleEntity
        WHERE source = :source ORDER BY id DESC LIMIT $HEART_RATE_HISTORY_LIMIT
    """)
    fun recent(source: MacAddress): Flow<List<HeartRateSampleEntity>>

    // Use insertion order even if the phone clock has been adjusted.
    @Query("""
        DELETE FROM HeartRateSampleEntity WHERE source = :source AND id IN (
            SELECT id FROM HeartRateSampleEntity WHERE source = :source
            ORDER BY id DESC LIMIT -1 OFFSET $HEART_RATE_HISTORY_LIMIT
        )
    """)
    suspend fun trim(source: MacAddress)

    @Transaction
    suspend fun append(sample: HeartRateSampleEntity) {
        val source = requireNotNull(sample.source)
        insert(sample)
        trim(source)
    }

    @Query("DELETE FROM HeartRateSampleEntity WHERE source = :source")
    suspend fun clear(source: MacAddress)
}
