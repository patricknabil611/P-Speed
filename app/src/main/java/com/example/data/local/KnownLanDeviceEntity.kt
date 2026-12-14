package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "known_lan_devices",
    indices = [Index(value = ["subnetKey", "ipAddress"], unique = true)]
)
data class KnownLanDeviceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val subnetKey: String,
    val ipAddress: String,
    val customName: String,
    val isKnown: Boolean,
    val updatedAtMillis: Long
)
