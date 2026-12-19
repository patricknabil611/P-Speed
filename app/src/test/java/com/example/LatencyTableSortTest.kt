package com.example

import com.example.data.local.LatencyPlatformEntity
import com.example.domain.model.LatencyQuality
import com.example.domain.model.PlatformCategory
import com.example.ui.latency.LatencyPlatformUiItem
import com.example.ui.latency.LatencySortColumn
import com.example.ui.latency.LatencySortDirection
import com.example.ui.latency.PlatformMeasurement
import com.example.ui.latency.sortLatencyItems
import org.junit.Assert.assertEquals
import org.junit.Test

class LatencyTableSortTest {

    private fun item(
        id: Long,
        name: String,
        ms: Double?,
        quality: LatencyQuality,
        slug: String? = null
    ) = LatencyPlatformUiItem(
        entity = LatencyPlatformEntity(
            id = id,
            name = name,
            url = "https://example.com",
            category = PlatformCategory.APP.storageKey,
            downdetectorSlug = slug,
            isDefault = true
        ),
        category = PlatformCategory.APP,
        measurement = PlatformMeasurement(
            hasTested = quality != LatencyQuality.IDLE,
            averageMs = ms,
            quality = quality
        )
    )

    @Test
    fun sortByPlatformLatencyStatusAndOutage() {
        val items = listOf(
            item(1, "YouTube", 140.0, LatencyQuality.FAIR, slug = "youtube"),
            item(2, "Discord", 32.0, LatencyQuality.GOOD, slug = "discord"),
            item(3, "Alpha", null, LatencyQuality.UNREACHABLE, slug = null),
            item(4, "Zoom", null, LatencyQuality.IDLE, slug = "zoom")
        )

        // Platform ASC / DESC
        assertEquals(
            listOf("Alpha", "Discord", "YouTube", "Zoom"),
            sortLatencyItems(items, LatencySortColumn.PLATFORM, LatencySortDirection.ASC).map { it.entity.name }
        )
        assertEquals(
            listOf("Zoom", "YouTube", "Discord", "Alpha"),
            sortLatencyItems(items, LatencySortColumn.PLATFORM, LatencySortDirection.DESC).map { it.entity.name }
        )

        // Latency ASC / DESC (null latencies remain at the bottom)
        assertEquals(
            listOf("Discord", "YouTube", "Alpha", "Zoom"),
            sortLatencyItems(items, LatencySortColumn.LATENCY, LatencySortDirection.ASC).map { it.entity.name }
        )
        assertEquals(
            listOf("YouTube", "Discord", "Alpha", "Zoom"),
            sortLatencyItems(items, LatencySortColumn.LATENCY, LatencySortDirection.DESC).map { it.entity.name }
        )

        // Status ASC (Good -> Fair -> Unreachable -> Idle) and DESC (Unreachable -> Fair -> Good -> Idle)
        assertEquals(
            listOf("Discord", "YouTube", "Alpha", "Zoom"),
            sortLatencyItems(items, LatencySortColumn.STATUS, LatencySortDirection.ASC).map { it.entity.name }
        )
        assertEquals(
            listOf("Alpha", "YouTube", "Discord", "Zoom"),
            sortLatencyItems(items, LatencySortColumn.STATUS, LatencySortDirection.DESC).map { it.entity.name }
        )

        // Outage ASC (direct Downdetector pages first)
        assertEquals(
            listOf("Discord", "YouTube", "Zoom", "Alpha"),
            sortLatencyItems(items, LatencySortColumn.OUTAGE, LatencySortDirection.ASC).map { it.entity.name }
        )
    }
}
