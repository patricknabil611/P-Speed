package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_wifi_networks")
data class SavedWifiNetworkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ssid: String,
    val securityType: String,
    val isHidden: Boolean = false,
    val encryptedPasswordBase64: String,
    val ivBase64: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)
