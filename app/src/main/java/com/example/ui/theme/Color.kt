package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Light palette ("Just Us" calm family)
val LightBackground = Color(0xFFFAF8FF)
val LightOnBackground = Color(0xFF1A1B24)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceLow = Color(0xFFF4F2FC)
val LightSurfaceContainer = Color(0xFFEFEDF8)
val LightSurfaceHigh = Color(0xFFE9E7F4)
val LightOnSurface = Color(0xFF1A1B24)
val LightPrimary = Color(0xFF2F5BEA)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFDCE2FF)
val LightOnPrimaryContainer = Color(0xFF00174D)
val LightSecondary = Color(0xFF595D7A)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFDFE1F9)
val LightOnSecondaryContainer = Color(0xFF161A34)
val LightSurfaceVariant = Color(0xFFE3E1F0)
val LightOnSurfaceVariant = Color(0xFF454659)
val LightOutline = Color(0xFF76778B)
val LightOutlineVariant = Color(0xFFC6C6D8)
val LightError = Color(0xFFBA1A1A)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)

// Dark palette ("Just Us" calm dark family)
val DarkBackground = Color(0xFF10121B)
val DarkOnBackground = Color(0xFFE6E6F2)
val DarkSurface = Color(0xFF161722)
val DarkSurfaceLow = Color(0xFF161722)
val DarkSurfaceContainer = Color(0xFF1D1F2E)
val DarkSurfaceHigh = Color(0xFF252739)
val DarkOnSurface = Color(0xFFE6E6F2)
val DarkPrimary = Color(0xFFB5C4FF)
val DarkOnPrimary = Color(0xFF00297B)
val DarkPrimaryContainer = Color(0xFF193FB0)
val DarkOnPrimaryContainer = Color(0xFFDCE2FF)
val DarkSecondary = Color(0xFFC3C5E2)
val DarkOnSecondary = Color(0xFF2B2F4A)
val DarkSecondaryContainer = Color(0xFF414561)
val DarkOnSecondaryContainer = Color(0xFFDFE1F9)
val DarkSurfaceVariant = Color(0xFF292B3E)
val DarkOnSurfaceVariant = Color(0xFFC5C6D9)
val DarkOutline = Color(0xFF8F90A3)
val DarkOutlineVariant = Color(0xFF444659)
val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnErrorContainer = Color(0xFFFFDAD6)

// Signature gradients & status accents
val BrandBlueStart = Color(0xFF2F5BEA)
val BrandSlateEnd = Color(0xFF5A6B8C)
val BrandRedStart = Color(0xFFE53935)
val BrandMagentaEnd = Color(0xFFC43B74)

val StatusGoodLight = Color(0xFF168A56)
val StatusGoodDark = Color(0xFF4ADE80)
val StatusFairLight = Color(0xFFD97706)
val StatusFairDark = Color(0xFFFBBF24)
val StatusPoorLight = Color(0xFFE53935)
val StatusPoorDark = Color(0xFFF87171)

val ChartUploadColorLight = Color(0xFF5A6B8C)
val ChartUploadColorDark = Color(0xFF94A8D1)

// Classic speed gauge tokens
val GaugeTrackLight = Color(0xFFE1E3EE)
val GaugeTrackDark = Color(0xFF2B2E40)
val GaugeCapRingLight = Color(0xFFF5F6FB)
val GaugeCapRingDark = Color(0xFF2E3145)
val GaugeCapBodyLight = Color(0xFF1F2333)
val GaugeCapBodyDark = Color(0xFFE6E8F4)
val GaugeShadowLight = Color(0x2A101426)
val GaugeShadowDark = Color(0x5A000000)

object PSpeedGradients {
    val headerBlueToGrey = Brush.linearGradient(
        colors = listOf(BrandBlueStart, BrandSlateEnd)
    )
    val gaugeBlueToGrey = Brush.sweepGradient(
        colors = listOf(BrandSlateEnd, BrandBlueStart, Color(0xFF5C85FF), BrandSlateEnd)
    )
    val actionRed = Brush.linearGradient(
        colors = listOf(BrandRedStart, BrandMagentaEnd)
    )
}
