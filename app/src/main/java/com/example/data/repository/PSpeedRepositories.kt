package com.example.data.repository

import com.example.core.security.WifiCryptoManager
import com.example.data.local.CoverageReadingDao
import com.example.data.local.CoverageReadingEntity
import com.example.data.local.DefaultLatencyPlatforms
import com.example.data.local.KnownLanDeviceDao
import com.example.data.local.KnownLanDeviceEntity
import com.example.data.local.LatencyPlatformDao
import com.example.data.local.LatencyPlatformEntity
import com.example.data.local.SavedWifiDao
import com.example.data.local.SavedWifiNetworkEntity
import com.example.data.local.SpeedTestDao
import com.example.data.local.SpeedTestResultEntity
import com.example.data.local.VideoTestDao
import com.example.data.local.VideoTestResultEntity
import com.example.domain.model.PlatformCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class HistoryRepository(private val dao: SpeedTestDao) {
    val allResults: Flow<List<SpeedTestResultEntity>> = dao.observeAll()
    val resultCount: Flow<Int> = dao.observeCount()

    suspend fun saveResult(result: SpeedTestResultEntity): Long = dao.insert(result)

    suspend fun deleteResult(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()
}

class VideoHistoryRepository(private val dao: VideoTestDao) {
    val allResults: Flow<List<VideoTestResultEntity>> = dao.observeAll()
    val resultCount: Flow<Int> = dao.observeCount()

    suspend fun saveResult(result: VideoTestResultEntity): Long = dao.insert(result)

    suspend fun deleteResult(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()
}

data class DecryptedWifiProfile(
    val id: Long,
    val ssid: String,
    val password: String,
    val securityType: String,
    val isHidden: Boolean,
    val createdAtMillis: Long
)

class SavedWifiRepository(
    private val dao: SavedWifiDao,
    private val crypto: WifiCryptoManager
) {
    val allNetworks: Flow<List<DecryptedWifiProfile>> = dao.observeAll().map { entities ->
        entities.map { entity ->
            DecryptedWifiProfile(
                id = entity.id,
                ssid = entity.ssid,
                password = crypto.decrypt(entity.encryptedPasswordBase64, entity.ivBase64),
                securityType = entity.securityType,
                isHidden = entity.isHidden,
                createdAtMillis = entity.createdAtMillis
            )
        }
    }

    suspend fun saveNetwork(
        ssid: String,
        password: String,
        securityType: String,
        isHidden: Boolean
    ): Long {
        val encrypted = crypto.encrypt(password)
        return dao.insert(
            SavedWifiNetworkEntity(
                ssid = ssid.trim(),
                securityType = securityType,
                isHidden = isHidden,
                encryptedPasswordBase64 = encrypted.ciphertextBase64,
                ivBase64 = encrypted.ivBase64,
                createdAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteNetwork(id: Long) = dao.deleteById(id)
}

class LatencyPlatformRepository(private val dao: LatencyPlatformDao) {
    val allPlatforms: Flow<List<LatencyPlatformEntity>> = dao.observeAll()

    suspend fun ensureSeeded() {
        if (dao.getAllOnce().isEmpty()) {
            dao.insertAll(DefaultLatencyPlatforms.list())
        }
    }

    suspend fun addPlatform(
        name: String,
        rawHostOrUrl: String,
        category: PlatformCategory
    ) {
        val cleaned = rawHostOrUrl.trim()
        val normalizedUrl = if (cleaned.startsWith("https://", ignoreCase = true) ||
            cleaned.startsWith("http://", ignoreCase = true)
        ) {
            cleaned
        } else {
            "https://$cleaned"
        }
        val orderBase = if (category == PlatformCategory.APP) 50 else 150
        val currentSize = dao.getAllOnce().size
        dao.insert(
            LatencyPlatformEntity(
                name = name.trim(),
                url = normalizedUrl,
                category = category.storageKey,
                downdetectorSlug = null,
                isDefault = false,
                sortOrder = orderBase + currentSize
            )
        )
    }

    suspend fun deletePlatform(id: Long) = dao.deleteById(id)

    suspend fun resetDefaults() {
        dao.clearAll()
        dao.insertAll(DefaultLatencyPlatforms.list())
    }
}

class KnownLanDeviceRepository(private val dao: KnownLanDeviceDao) {
    fun observeBySubnet(subnetKey: String): Flow<List<KnownLanDeviceEntity>> =
        dao.observeBySubnet(subnetKey)

    suspend fun saveDeviceMetadata(
        subnetKey: String,
        ipAddress: String,
        customName: String,
        isKnown: Boolean
    ) {
        val trimmed = customName.trim()
        dao.upsert(
            KnownLanDeviceEntity(
                subnetKey = subnetKey,
                ipAddress = ipAddress,
                customName = trimmed,
                isKnown = isKnown,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }
}

data class CoverageImportSummary(
    val insertedCount: Int,
    val skippedDuplicates: Int,
    val ignoredInvalid: Int
)

class CoverageRepository(private val dao: CoverageReadingDao) {
    val allReadings: Flow<List<CoverageReadingEntity>> = dao.observeAll()

    suspend fun getAllOnce(): List<CoverageReadingEntity> = dao.getAllOnce()

    suspend fun recordReading(reading: CoverageReadingEntity): Boolean {
        return dao.insertIgnore(reading) != -1L
    }

    suspend fun importReadings(
        readings: List<CoverageReadingEntity>,
        ignoredInvalid: Int = 0
    ): CoverageImportSummary {
        if (readings.isEmpty()) {
            return CoverageImportSummary(0, 0, ignoredInvalid)
        }
        val results = dao.insertAllIgnore(readings)
        val inserted = results.count { it != -1L }
        val duplicates = results.size - inserted
        return CoverageImportSummary(
            insertedCount = inserted,
            skippedDuplicates = duplicates,
            ignoredInvalid = ignoredInvalid
        )
    }

    suspend fun clearAll() = dao.clearAll()
}


