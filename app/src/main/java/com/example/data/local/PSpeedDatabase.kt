package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.domain.model.PlatformCategory

@Database(
    entities = [
        SpeedTestResultEntity::class,
        LatencyPlatformEntity::class,
        VideoTestResultEntity::class,
        SavedWifiNetworkEntity::class,
        KnownLanDeviceEntity::class,
        CoverageReadingEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class PSpeedDatabase : RoomDatabase() {
    abstract fun speedTestDao(): SpeedTestDao
    abstract fun latencyPlatformDao(): LatencyPlatformDao
    abstract fun videoTestDao(): VideoTestDao
    abstract fun savedWifiDao(): SavedWifiDao
    abstract fun knownLanDeviceDao(): KnownLanDeviceDao
    abstract fun coverageReadingDao(): CoverageReadingDao

    companion object {
        @Volatile
        private var INSTANCE: PSpeedDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_test_results` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `networkType` TEXT NOT NULL,
                        `operatorName` TEXT NOT NULL,
                        `streamName` TEXT NOT NULL,
                        `startupTimeMs` INTEGER NOT NULL,
                        `bufferingCount` INTEGER NOT NULL,
                        `bufferingDurationMs` INTEGER NOT NULL,
                        `averageBitrateMbps` REAL NOT NULL,
                        `maxResolutionHeight` INTEGER NOT NULL,
                        `maxResolutionLabel` TEXT NOT NULL,
                        `droppedFrames` INTEGER NOT NULL,
                        `recommendedQuality` TEXT NOT NULL,
                        `rating480p` TEXT NOT NULL,
                        `rating720p` TEXT NOT NULL,
                        `rating1080p` TEXT NOT NULL,
                        `rating4k` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_wifi_networks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ssid` TEXT NOT NULL,
                        `securityType` TEXT NOT NULL,
                        `isHidden` INTEGER NOT NULL,
                        `encryptedPasswordBase64` TEXT NOT NULL,
                        `ivBase64` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `known_lan_devices` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `subnetKey` TEXT NOT NULL,
                        `ipAddress` TEXT NOT NULL,
                        `customName` TEXT NOT NULL,
                        `isKnown` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_known_lan_devices_subnetKey_ipAddress`
                    ON `known_lan_devices` (`subnetKey`, `ipAddress`)
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `coverage_readings` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `dedupKey` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `signalDbm` INTEGER,
                        `signalLevel` INTEGER NOT NULL,
                        `networkType` TEXT NOT NULL,
                        `operatorName` TEXT NOT NULL,
                        `isImported` INTEGER NOT NULL,
                        `downloadMbps` REAL,
                        `uploadMbps` REAL,
                        `pingMs` REAL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_coverage_readings_dedupKey`
                    ON `coverage_readings` (`dedupKey`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_coverage_readings_timestampMillis`
                    ON `coverage_readings` (`timestampMillis`)
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `serverLocation` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `durationMillis` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `connectionCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `downloadLoadedPingMs` REAL")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `uploadLoadedPingMs` REAL")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `packetLossPercent` REAL")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `isLowConfidence` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `signalQuality` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `signalBand` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `locationAccuracyMeters` REAL")
                db.execSQL("ALTER TABLE `speed_test_results` ADD COLUMN `networkChanged` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `coverage_readings` ADD COLUMN `signalQuality` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `coverage_readings` ADD COLUMN `signalBand` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `coverage_readings` ADD COLUMN `locationAccuracyMeters` REAL")
            }
        }

        fun getInstance(context: Context): PSpeedDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PSpeedDatabase::class.java,
                    "pspeed_database"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6
                    )
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

object DefaultLatencyPlatforms {
    fun list(): List<LatencyPlatformEntity> = listOf(
        // Apps
        LatencyPlatformEntity(
            name = "Google",
            url = "https://www.google.com/generate_204",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = "google",
            isDefault = true,
            sortOrder = 1
        ),
        LatencyPlatformEntity(
            name = "YouTube",
            url = "https://www.youtube.com/generate_204",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = "youtube",
            isDefault = true,
            sortOrder = 2
        ),
        LatencyPlatformEntity(
            name = "Facebook",
            url = "https://www.facebook.com",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = "facebook",
            isDefault = true,
            sortOrder = 3
        ),
        LatencyPlatformEntity(
            name = "Instagram",
            url = "https://www.instagram.com",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = "instagram",
            isDefault = true,
            sortOrder = 4
        ),
        LatencyPlatformEntity(
            name = "WhatsApp",
            url = "https://www.whatsapp.com",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = "whatsapp",
            isDefault = true,
            sortOrder = 5
        ),
        LatencyPlatformEntity(
            name = "TikTok",
            url = "https://www.tiktok.com",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = "tiktok",
            isDefault = true,
            sortOrder = 6
        ),
        LatencyPlatformEntity(
            name = "Netflix",
            url = "https://www.netflix.com",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = "netflix",
            isDefault = true,
            sortOrder = 7
        ),
        // Android Games (labeled as estimates in UI)
        LatencyPlatformEntity(
            name = "PUBG Mobile",
            url = "https://www.pubgmobile.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "pubg",
            isDefault = true,
            sortOrder = 101
        ),
        LatencyPlatformEntity(
            name = "Free Fire",
            url = "https://ff.garena.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "free-fire",
            isDefault = true,
            sortOrder = 102
        ),
        LatencyPlatformEntity(
            name = "EA SPORTS FC Mobile",
            url = "https://www.ea.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "ea",
            isDefault = true,
            sortOrder = 103
        ),
        LatencyPlatformEntity(
            name = "Call of Duty: Mobile",
            url = "https://www.callofduty.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "call-of-duty",
            isDefault = true,
            sortOrder = 104
        ),
        LatencyPlatformEntity(
            name = "Mobile Legends",
            url = "https://m.mobilelegends.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "mobile-legends",
            isDefault = true,
            sortOrder = 105
        ),
        LatencyPlatformEntity(
            name = "Clash of Clans",
            url = "https://supercell.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "clash-of-clans",
            isDefault = true,
            sortOrder = 106
        ),
        LatencyPlatformEntity(
            name = "Clash Royale",
            url = "https://clashroyale.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "clash-royale",
            isDefault = true,
            sortOrder = 107
        ),
        LatencyPlatformEntity(
            name = "Roblox",
            url = "https://www.roblox.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = "roblox",
            isDefault = true,
            sortOrder = 108
        ),
        LatencyPlatformEntity(
            name = "Yalla Ludo",
            url = "https://www.yallaludo.com",
            category = PlatformCategory.GAME.storageKey,
            downdetectorSlug = null,
            isDefault = true,
            sortOrder = 109
        )
    )
}
