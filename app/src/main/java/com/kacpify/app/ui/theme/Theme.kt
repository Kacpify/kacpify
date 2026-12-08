package com.kacpify.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kacpify.app.data.local.ArtworkCornerStyle
import com.kacpify.app.data.local.GlassTintPreset
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.local.MotionIntensity
import com.kacpify.app.ui.glass.LiquidGlassStyle
import com.kacpify.app.ui.glass.LiquidGlassTier
import com.kacpify.app.ui.glass.LocalGlassLightState
import com.kacpify.app.ui.glass.rememberSensorLightState

val LocalKacpifySettings = staticCompositionLocalOf { KacpifySettings() }
val LocalKacpifyAccent = staticCompositionLocalOf { SpotifyGreen }
val LocalKacpifyBackground = staticCompositionLocalOf { SpotifyBlack }
val LocalKacpifySurface = staticCompositionLocalOf { SpotifySurface }
val LocalArtworkCornerStyle = staticCompositionLocalOf { ArtworkCornerStyle.SOFT }
val LocalAnimationsEnabled = staticCompositionLocalOf { true }
val LocalMotionIntensity = staticCompositionLocalOf { MotionIntensity.HYPER }
val LocalGlassEnabled = staticCompositionLocalOf { true }

@Composable
fun rememberKacpifyGlassStyle(
    cornerRadius: Dp = 24.dp,
    dynamicAuraColor: Color? = null,
    blurScale: Float = 1.0f,
    surfaceAlpha: Float = 0.16f,
    tier: LiquidGlassTier = LiquidGlassTier.CHROME,
    elevationShadowAlpha: Float = 0.28f
): LiquidGlassStyle {
    val settings = LocalKacpifySettings.current
    val accent = LocalKacpifyAccent.current
    val intensity = settings.glassIntensity
    val preset = settings.glassTintPreset

    val mediumColor = when (preset) {
        GlassTintPreset.DYNAMIC_ALBUM -> (dynamicAuraColor ?: accent).copy(alpha = preset.strength * 0.85f)
        GlassTintPreset.CRYSTAL_CLEAR -> Color.Transparent
        else -> Color(preset.colorHex).copy(alpha = preset.strength * 0.85f)
    }

    val baseSurface = if (settings.usePureBlackBackground) {
        Color(0xFF050609).copy(alpha = (surfaceAlpha + 0.14f).coerceIn(0.18f, 0.54f))
    } else {
        Color(0xFF0A0C12).copy(alpha = (surfaceAlpha + 0.12f).coerceIn(0.16f, 0.50f))
    }

    return LiquidGlassStyle(
        cornerRadius = cornerRadius,
        blurRadius = (intensity.blurDp * blurScale).dp,
        bevelWidth = intensity.bevelDp.dp,
        refractionHeight = intensity.refractionDp.dp,
        dispersion = intensity.dispersion,
        specularStrength = intensity.specular * 0.80f,
        saturation = 1.32f,
        surfaceTint = baseSurface,
        glassMediumTint = mediumColor,
        dimAmount = if (settings.usePureBlackBackground) 0.18f else 0.14f,
        tier = tier,
        elevationShadowAlpha = elevationShadowAlpha
    )
}

@Composable
fun KacpifyTheme(
    settings: KacpifySettings = KacpifySettings(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val perfTier = remember(settings.performanceMode) {
        DevicePerformanceClassifier.detectForContext(context, settings.performanceMode)
    }

    val accent = Color(settings.accentColor.colorHex)
    val bg = when {
        settings.usePureBlackBackground -> SpotifyPureBlack
        settings.isLiquidGlassEnabled -> Color(0xFF060608)
        else -> SpotifyBlack
    }
    val surface = when {
        settings.usePureBlackBackground && settings.isLiquidGlassEnabled -> Color(0xFF0B0C10)
        settings.usePureBlackBackground -> Color(0xFF0A0A0A)
        settings.isLiquidGlassEnabled -> Color(0xFF101218)
        else -> SpotifySurface
    }

    // Disable accelerometer sensor listener on LITE devices to save CPU & battery
    val lightState = rememberSensorLightState(
        enabled = settings.isLiquidGlassEnabled &&
            settings.sensorSpecularEnabled &&
            perfTier != PerformanceTier.LITE
    )

    val effectiveMotion = if (perfTier == PerformanceTier.LITE && settings.motionIntensity == MotionIntensity.HYPER) {
        MotionIntensity.SUBTLE
    } else {
        settings.motionIntensity
    }

    val colorScheme = darkColorScheme(
        primary = accent,
        onPrimary = SpotifyPureBlack,
        secondary = accent,
        onSecondary = SpotifyPureBlack,
        background = bg,
        onBackground = SpotifyTextPrimary,
        surface = surface,
        onSurface = SpotifyTextPrimary,
        surfaceVariant = SpotifySurfaceElevated,
        onSurfaceVariant = SpotifyTextSecondary,
        outline = SpotifyDivider,
        error = SpotifyError,
        onError = SpotifyTextPrimary
    )

    CompositionLocalProvider(
        LocalKacpifySettings provides settings,
        LocalKacpifyAccent provides accent,
        LocalKacpifyBackground provides bg,
        LocalKacpifySurface provides surface,
        LocalArtworkCornerStyle provides settings.artworkCornerStyle,
        LocalAnimationsEnabled provides settings.animationsEnabled,
        LocalMotionIntensity provides effectiveMotion,
        LocalGlassEnabled provides settings.isLiquidGlassEnabled,
        LocalGlassLightState provides lightState,
        LocalPerformanceTier provides perfTier
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = KacpifyTypography,
            content = content
        )
    }
}
