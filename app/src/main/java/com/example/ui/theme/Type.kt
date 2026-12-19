package com.example.ui.theme

import android.content.Context
import androidx.annotation.FontRes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.example.R
import java.util.concurrent.ConcurrentHashMap

val PlusJakartaSansFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal)
)

val NotoSansArabicFamily = FontFamily(
    Font(R.font.noto_sans_arabic, FontWeight.Normal)
)

private val fontLoadCache = ConcurrentHashMap<Int, Boolean>()

private fun isFontResourceLoadable(context: Context?, @FontRes resId: Int): Boolean {
    if (context == null) return true
    return fontLoadCache.getOrPut(resId) {
        runCatching {
            ResourcesCompat.getFont(context.applicationContext, resId) != null
        }.getOrDefault(false)
    }
}

fun resolveSafeFontFamily(context: Context?, isArabic: Boolean): FontFamily {
    val (resId, family) = if (isArabic) {
        R.font.noto_sans_arabic to NotoSansArabicFamily
    } else {
        R.font.plus_jakarta_sans to PlusJakartaSansFamily
    }
    return if (isFontResourceLoadable(context, resId)) family else FontFamily.Default
}

fun buildPSpeedTypography(
    isArabic: Boolean,
    scale: Float = 1.0f,
    context: Context? = null
): Typography {
    val safeScale = scale.coerceIn(0.8f, 1.4f)
    val family = resolveSafeFontFamily(context = context, isArabic = isArabic)
    return Typography(
        displayLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontSize = (48 * safeScale).sp,
            lineHeight = (56 * safeScale).sp,
            letterSpacing = (-0.5).sp
        ),
        displayMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontSize = (36 * safeScale).sp,
            lineHeight = (44 * safeScale).sp,
            letterSpacing = (-0.25).sp
        ),
        headlineLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontSize = (28 * safeScale).sp,
            lineHeight = (36 * safeScale).sp
        ),
        headlineMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontSize = (24 * safeScale).sp,
            lineHeight = (32 * safeScale).sp
        ),
        headlineSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            fontSize = (20 * safeScale).sp,
            lineHeight = (28 * safeScale).sp
        ),
        titleLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (18 * safeScale).sp,
            lineHeight = (26 * safeScale).sp
        ),
        titleMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (16 * safeScale).sp,
            lineHeight = (23 * safeScale).sp
        ),
        titleSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (14 * safeScale).sp,
            lineHeight = (20 * safeScale).sp
        ),
        bodyLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (15 * safeScale).sp,
            lineHeight = (22 * safeScale).sp
        ),
        bodyMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (14 * safeScale).sp,
            lineHeight = (20 * safeScale).sp
        ),
        bodySmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (12 * safeScale).sp,
            lineHeight = (18 * safeScale).sp
        ),
        labelLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (14 * safeScale).sp,
            lineHeight = (20 * safeScale).sp
        ),
        labelMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (12 * safeScale).sp,
            lineHeight = (16 * safeScale).sp
        ),
        labelSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = (11 * safeScale).sp,
            lineHeight = (15 * safeScale).sp
        )
    )
}
