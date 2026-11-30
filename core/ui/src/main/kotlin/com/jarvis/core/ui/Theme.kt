package com.jarvis.core.ui

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jarvis.core.model.JarvisThemeMode

object JarvisPalette {
    val DeepBlack = Color(0xFF04070D)
    val MidnightNavy = Color(0xFF0B1221)
    val SurfaceCard = Color(0xFF101A2E)
    val SurfaceElevated = Color(0xFF162440)
    val GlassBorder = Color(0x334FC3F7)
    val ElectricCyan = Color(0xFF00E5FF)
    val ArcBlue = Color(0xFF3B82F6)
    val SoftIce = Color(0xFF93C5FD)
    val TextPrimaryDark = Color(0xFFF1F5F9)
    val TextSecondaryDark = Color(0xFF94A3B8)

    val LightBg = Color(0xFFF4F7FB)
    val LightSurface = Color(0xFFFFFFFF)
    val LightCard = Color(0xFFEAF1FA)
    val LightAccent = Color(0xFF0284C7)

    val VerifiedEmerald = Color(0xFF10B981)
    val WarningAmber = Color(0xFFF59E0B)
    val DangerRed = Color(0xFFEF4444)
}

private val OledColorScheme = darkColorScheme(
    primary = JarvisPalette.ElectricCyan,
    onPrimary = Color(0xFF001F26),
    primaryContainer = Color(0xFF003B4A),
    onPrimaryContainer = JarvisPalette.SoftIce,
    secondary = JarvisPalette.ArcBlue,
    onSecondary = Color.White,
    secondaryContainer = JarvisPalette.SurfaceElevated,
    onSecondaryContainer = JarvisPalette.TextPrimaryDark,
    tertiary = JarvisPalette.SoftIce,
    background = JarvisPalette.DeepBlack,
    onBackground = JarvisPalette.TextPrimaryDark,
    surface = JarvisPalette.DeepBlack,
    onSurface = JarvisPalette.TextPrimaryDark,
    surfaceVariant = JarvisPalette.SurfaceCard,
    onSurfaceVariant = JarvisPalette.TextSecondaryDark,
    outline = JarvisPalette.GlassBorder,
    error = JarvisPalette.DangerRed,
    onError = Color.White
)

private val MidnightColorScheme = OledColorScheme.copy(
    background = JarvisPalette.MidnightNavy,
    surface = JarvisPalette.MidnightNavy,
    surfaceVariant = JarvisPalette.SurfaceElevated
)

private val LightColorScheme = lightColorScheme(
    primary = JarvisPalette.LightAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD0ECFF),
    onPrimaryContainer = Color(0xFF00263C),
    secondary = JarvisPalette.ArcBlue,
    onSecondary = Color.White,
    background = JarvisPalette.LightBg,
    onBackground = Color(0xFF0F172A),
    surface = JarvisPalette.LightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = JarvisPalette.LightCard,
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0x330284C7),
    error = JarvisPalette.DangerRed,
    onError = Color.White
)

val LocalReducedMotion = staticCompositionLocalOf { false }

private val HeadingFamily = FontFamily.SansSerif
private val BodyFamily = FontFamily.SansSerif

val JarvisTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = HeadingFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = HeadingFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = HeadingFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = HeadingFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = BodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = BodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = BodyFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = BodyFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun JarvisTheme(
    themeMode: JarvisThemeMode = JarvisThemeMode.OLED_DARK,
    reducedMotionOverride: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val scheme: ColorScheme = when (themeMode) {
        JarvisThemeMode.OLED_DARK -> OledColorScheme
        JarvisThemeMode.MIDNIGHT_NAVY -> MidnightColorScheme
        JarvisThemeMode.LIGHT -> LightColorScheme
        JarvisThemeMode.MATERIAL_YOU -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (systemDark) OledColorScheme else LightColorScheme
            }
        }
    }

    val systemAnimatorScale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    val effectiveReducedMotion = reducedMotionOverride || systemAnimatorScale == 0f

    CompositionLocalProvider(LocalReducedMotion provides effectiveReducedMotion) {
        MaterialTheme(
            colorScheme = scheme,
            typography = JarvisTypography,
            content = content
        )
    }
}
