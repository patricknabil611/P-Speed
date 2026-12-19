package com.example

import com.example.core.crash.CrashReporter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Font
import java.io.File
import javax.imageio.ImageIO

class StartupSafetyTest {

    @Test
    fun bundledFontsAreValidTrueTypeFiles() {
        val fontDir = File("src/main/res/font")
        val fonts = fontDir.listFiles { _, name -> name.endsWith(".ttf") }.orEmpty()
        assertTrue("Expected bundled TTF fonts in res/font", fonts.size >= 2)

        for (file in fonts) {
            val bytes = file.readBytes()
            assertTrue("${file.name} is unexpectedly small", bytes.size > 10_000)
            // Standard TrueType SFNT magic bytes: 00 01 00 00
            assertTrue(
                "${file.name} missing valid TrueType header",
                bytes[0] == 0x00.toByte() &&
                    bytes[1] == 0x01.toByte() &&
                    bytes[2] == 0x00.toByte() &&
                    bytes[3] == 0x00.toByte()
            )
            val parsed = Font.createFont(Font.TRUETYPE_FONT, file)
            assertTrue("${file.name} has no glyphs", parsed.numGlyphs > 50)
        }
    }

    @Test
    fun rasterIllustrationsLiveInNodpiWithSafeDimensions() {
        val drawableDir = File("src/main/res/drawable")
        val legacyRasters = drawableDir.listFiles { _, name ->
            name.endsWith(".jpg", ignoreCase = true) ||
                name.endsWith(".jpeg", ignoreCase = true) ||
                name.endsWith(".png", ignoreCase = true)
        }.orEmpty()
        assertTrue(
            "Raster images must live in drawable-nodpi to prevent 3x-4x density bitmap crashes: ${legacyRasters.map { it.name }}",
            legacyRasters.isEmpty()
        )

        val nodpiDir = File("src/main/res/drawable-nodpi")
        val nodpiRasters = nodpiDir.listFiles { _, name ->
            name.endsWith(".jpg", ignoreCase = true)
        }.orEmpty()
        assertTrue("Expected bundled JPEGs in res/drawable-nodpi", nodpiRasters.size >= 4)

        for (imgFile in nodpiRasters) {
            val img = ImageIO.read(imgFile)
            assertTrue("Failed to decode ${imgFile.name}", img != null)
            assertTrue("${imgFile.name} width ${img.width} exceeds 1024px", img.width <= 1024)
            assertTrue("${imgFile.name} height ${img.height} exceeds 1024px", img.height <= 1024)
        }
    }

    @Test
    fun crashReporterFormatsUsefulReport() {
        val boom = IllegalStateException("Test startup failure")
        val report = CrashReporter.formatReport(Thread.currentThread(), boom)
        assertTrue(report.contains("P Speed Crash Report"))
        assertTrue(report.contains("IllegalStateException"))
        assertTrue(report.contains("Test startup failure"))
        assertFalse(report.isBlank())
    }
}
