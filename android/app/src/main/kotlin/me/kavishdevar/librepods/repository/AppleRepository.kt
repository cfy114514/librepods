package me.kavishdevar.librepods.repository

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.database.apple.AppleDao
import me.kavishdevar.librepods.database.apple.AppleEntity
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings

class AppleRepository(private val dao: AppleDao) {
    suspend fun load(macAddress: MacAddress): AppleEntity? = dao.get(macAddress)

    suspend fun saveSettings(macAddress: MacAddress, settings: AppleSettings) =
        dao.updateSettings(macAddress, settings)

    suspend fun saveMetadata(macAddress: MacAddress, metadata: AppleMetadata) =
        dao.updateMetadata(macAddress, metadata)

    suspend fun saveCache(macAddress: MacAddress, cache: AppleCache) =
        dao.saveCache(macAddress, cache)
}
