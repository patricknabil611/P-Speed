package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SpeedTestDao {
    @Query("SELECT * FROM speed_test_results ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<SpeedTestResultEntity>>

    @Query("SELECT COUNT(*) FROM speed_test_results")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(result: SpeedTestResultEntity): Long

    @Query("DELETE FROM speed_test_results WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM speed_test_results")
    suspend fun clearAll()
}

@Dao
interface LatencyPlatformDao {
    @Query("SELECT * FROM latency_platforms ORDER BY category ASC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<LatencyPlatformEntity>>

    @Query("SELECT * FROM latency_platforms ORDER BY category ASC, sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<LatencyPlatformEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(platform: LatencyPlatformEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(platforms: List<LatencyPlatformEntity>)

    @Query("DELETE FROM latency_platforms WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM latency_platforms")
    suspend fun clearAll()
}

@Dao
interface VideoTestDao {
    @Query("SELECT * FROM video_test_results ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<VideoTestResultEntity>>

    @Query("SELECT COUNT(*) FROM video_test_results")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(result: VideoTestResultEntity): Long

    @Query("DELETE FROM video_test_results WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM video_test_results")
    suspend fun clearAll()
}

@Dao
interface SavedWifiDao {
    @Query("SELECT * FROM saved_wifi_networks ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<SavedWifiNetworkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(network: SavedWifiNetworkEntity): Long

    @Query("DELETE FROM saved_wifi_networks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM saved_wifi_networks")
    suspend fun clearAll()
}

@Dao
interface KnownLanDeviceDao {
    @Query("SELECT * FROM known_lan_devices WHERE subnetKey = :subnetKey")
    fun observeBySubnet(subnetKey: String): Flow<List<KnownLanDeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: KnownLanDeviceEntity): Long

    @Query("DELETE FROM known_lan_devices WHERE subnetKey = :subnetKey AND ipAddress = :ipAddress")
    suspend fun deleteBySubnetAndIp(subnetKey: String, ipAddress: String)
}

@Dao
interface CoverageReadingDao {
    @Query("SELECT * FROM coverage_readings ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<CoverageReadingEntity>>

    @Query("SELECT * FROM coverage_readings ORDER BY timestampMillis DESC")
    suspend fun getAllOnce(): List<CoverageReadingEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(reading: CoverageReadingEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(readings: List<CoverageReadingEntity>): List<Long>

    @Query("DELETE FROM coverage_readings")
    suspend fun clearAll()
}


