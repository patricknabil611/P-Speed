package com.example.domain.model

import java.util.Locale

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class AppLanguage(val code: String) {
    ENGLISH("en"),
    ARABIC("ar");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class TextSizeOption(val scaleFactor: Float) {
    SMALL(0.90f),
    DEFAULT(1.0f),
    LARGE(1.15f)
}

enum class SpeedUnit {
    MBPS,
    MB_PER_SEC;

    fun convertFromMbps(mbps: Double): Double = when (this) {
        MBPS -> mbps
        MB_PER_SEC -> mbps / 8.0
    }

    fun formatValue(mbps: Double): String {
        val v = convertFromMbps(mbps).coerceAtLeast(0.0)
        return when {
            v >= 100.0 -> String.format(Locale.US, "%.0f", v)
            v >= 10.0 -> String.format(Locale.US, "%.1f", v)
            else -> String.format(Locale.US, "%.2f", v)
        }
    }
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val textSize: TextSizeOption = TextSizeOption.DEFAULT,
    val speedUnit: SpeedUnit = SpeedUnit.MBPS,
    val reduceAnimations: Boolean = false,
    val saveLocation: Boolean = false,
    val hasCompletedOnboarding: Boolean = false
)
