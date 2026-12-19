package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import com.example.domain.model.AppLanguage
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TextSizeOption
import com.example.domain.model.ThemeMode
import java.util.Locale

private val PSpeedLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurfaceLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = LightSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer
)

private val PSpeedDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = DarkSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer
)

@Immutable
data class PSpeedUiConfig(
    val isDark: Boolean = false,
    val reduceAnimations: Boolean = false,
    val speedUnit: SpeedUnit = SpeedUnit.MBPS,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val statusGood: Color = StatusGoodLight,
    val statusFair: Color = StatusFairLight,
    val statusPoor: Color = StatusPoorLight,
    val chartUpload: Color = ChartUploadColorLight
)

val LocalPSpeedUiConfig = staticCompositionLocalOf { PSpeedUiConfig() }

/**
 * Wraps the Activity context so Compose string resources resolve in the selected
 * language without restarting the Activity, while preserving Activity identity,
 * theme, window token, and startActivity() behavior.
 */
private class LocalizedActivityContextWrapper(
    base: Context,
    private val localizedResources: Resources
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources
    override fun getAssets(): AssetManager = localizedResources.assets
}

@Composable
fun PSpeedTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    language: AppLanguage = AppLanguage.ENGLISH,
    textSize: TextSizeOption = TextSizeOption.DEFAULT,
    speedUnit: SpeedUnit = SpeedUnit.MBPS,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (isDark) PSpeedDarkColorScheme else PSpeedLightColorScheme
    val isArabic = language == AppLanguage.ARABIC
    val baseContext = LocalContext.current
    val typography = remember(baseContext, isArabic, textSize) {
        buildPSpeedTypography(
            isArabic = isArabic,
            scale = textSize.scaleFactor,
            context = baseContext
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            runCatching {
                val activity = baseContext.findActivity()
                activity?.window?.let { window ->
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !isDark
                    controller.isAppearanceLightNavigationBars = !isDark
                }
            }
        }
    }

    val baseConfig = LocalConfiguration.current
    val locale = remember(language) { Locale.forLanguageTag(language.code) }
    val localizedConfig = remember(baseConfig, locale) {
        Configuration(baseConfig).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
    }
    val localizedContext = remember(baseContext, localizedConfig) {
        runCatching {
            val configContext = baseContext.createConfigurationContext(localizedConfig)
            LocalizedActivityContextWrapper(baseContext, configContext.resources)
        }.getOrDefault(baseContext)
    }
    val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    val uiConfig = remember(isDark, reduceAnimations, speedUnit, language) {
        PSpeedUiConfig(
            isDark = isDark,
            reduceAnimations = reduceAnimations,
            speedUnit = speedUnit,
            language = language,
            statusGood = if (isDark) StatusGoodDark else StatusGoodLight,
            statusFair = if (isDark) StatusFairDark else StatusFairLight,
            statusPoor = if (isDark) StatusPoorDark else StatusPoorLight,
            chartUpload = if (isDark) ChartUploadColorDark else ChartUploadColorLight
        )
    }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfig,
        LocalLayoutDirection provides layoutDirection,
        LocalPSpeedUiConfig provides uiConfig
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = PSpeedShapes,
            content = content
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
