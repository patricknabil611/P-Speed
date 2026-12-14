package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "latency_platforms")
data class LatencyPlatformEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val url: String,
    val category: String,
    val downdetectorSlug: String?,
    val isDefault: Boolean = true,
    val sortOrder: Int = 0
)
