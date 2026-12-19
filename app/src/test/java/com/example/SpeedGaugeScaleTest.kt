package com.example

import com.example.domain.model.SpeedUnit
import com.example.ui.speed.GAUGE_SCALE_MBPS
import com.example.ui.speed.formatGaugeScaleMark
import com.example.ui.speed.mbpsToGaugeFraction
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedGaugeScaleTest {

    @Test
    fun scaleMarksMapEvenlyAcrossGaugeArc() {
        val expectedMarks = listOf(0.0, 10.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1000.0)
        assertEquals(expectedMarks, GAUGE_SCALE_MBPS)

        val segments = (expectedMarks.size - 1).toFloat()
        expectedMarks.forEachIndexed { index, mark ->
            assertEquals(
                "Mark $mark Mbps should map to $index/$segments",
                index / segments,
                mbpsToGaugeFraction(mark),
                0.0001f
            )
        }
    }

    @Test
    fun midpointsAndBoundsInterpolateAccurately() {
        val segments = 7f
        // Midpoint between 0 and 10 is 5 -> 0.5 / 7
        assertEquals(0.5f / segments, mbpsToGaugeFraction(5.0), 0.0001f)
        // Midpoint between 100 and 250 is 175 -> 4.5 / 7
        assertEquals(4.5f / segments, mbpsToGaugeFraction(175.0), 0.0001f)
        // Midpoint between 500 and 1000 is 750 -> 6.5 / 7
        assertEquals(6.5f / segments, mbpsToGaugeFraction(750.0), 0.0001f)

        // Bounds & invalid values
        assertEquals(0f, mbpsToGaugeFraction(-10.0), 0.0001f)
        assertEquals(0f, mbpsToGaugeFraction(Double.NaN), 0.0001f)
        assertEquals(1f, mbpsToGaugeFraction(1500.0), 0.0001f)
    }

    @Test
    fun scaleLabelsConvertCleanlyForMbpsAndMbPerSec() {
        val mbpsLabels = GAUGE_SCALE_MBPS.map { formatGaugeScaleMark(it, SpeedUnit.MBPS) }
        assertEquals(listOf("0", "10", "25", "50", "100", "250", "500", "1000"), mbpsLabels)

        val mbsLabels = GAUGE_SCALE_MBPS.map { formatGaugeScaleMark(it, SpeedUnit.MB_PER_SEC) }
        assertEquals(listOf("0", "1.3", "3.1", "6.3", "12.5", "31.3", "62.5", "125"), mbsLabels)
    }
}
