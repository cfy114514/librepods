package me.kavishdevar.librepods.database.heartrate

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import kotlin.time.Instant

@Entity(indices = [Index(value = ["source", "id"])])
data class HeartRateSampleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    val timestamp: Instant,
    val bpm: Int,

    // Pre-v4 samples have no reliable owner and must never appear under a paired device.
    val source: MacAddress? = null,
)
