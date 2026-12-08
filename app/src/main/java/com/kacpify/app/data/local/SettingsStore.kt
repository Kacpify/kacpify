package com.kacpify.app.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kacpify.app.data.model.AudioQuality
import com.kacpify.app.data.model.ExtractorMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kacpify_settings")

enum class AppAccentColor(val label: String, val colorHex: Long) {
    SPOTIFY_GREEN("Spotify Green", 0xFF1ED760),
    APPLE_CORAL("Apple Coral", 0xFFFA2D48),
    NEON_MINT("Neon Mint", 0xFF00FFA3),
    ELECTRIC_BLUE("Electric Blue", 0xFF3D91F4),
    ROYAL_VIOLET("Royal Violet", 0xFFA855F7),
    CRIMSON_ROSE("Crimson Rose", 0xFFFF3B6B),
    SUNSET_AMBER("Sunset Amber", 0xFFFF9F1C)
}

enum class MotionIntensity(val label: String, val subtitle: String, val physicsScale: Float) {
    HYPER("Hyper", "Maximum jelly springs, 3D tilts, ripples & bursts", 1.0f),
    FLUID("Fluid", "Smooth Apple Music springs & tactile swipes", 0.68f),
    SUBTLE("Subtle", "Minimal motion for calm browsing", 0.30f)
}

enum class PerformanceMode(val label: String, val subtitle: String) {
    AUTO("Auto", "Automatically adapts graphics & memory to your phone"),
    ULTRA_FAST("Ultra Fast", "Zero offscreen blur, lowest RAM — built for budget phones"),
    HIGH_QUALITY("Full Glass", "Maximum AGSL Liquid Glass refraction & visual effects")
}

enum class AppThemeMode(val label: String, val subtitle: String) {
    LIQUID_GLASS("Liquid Glass", "Real SDF lens refraction, chromatic dispersion & floating glass bar"),
    OBSIDIAN_GLASS("Obsidian Glass", "Pure #000000 AMOLED black with prismatic crystal glass"),
    SPOTIFY_DARK("Classic Spotify", "Authentic flat #121212 Spotify dark surfaces"),
    AMOLED_BLACK("AMOLED Black", "Flat #000000 pure black battery saver");

    val isGlass: Boolean
        get() = this == LIQUID_GLASS || this == OBSIDIAN_GLASS

    val isPureBlack: Boolean
        get() = this == OBSIDIAN_GLASS || this == AMOLED_BLACK
}

enum class GlassTintPreset(val label: String, val colorHex: Long, val strength: Float) {
    DYNAMIC_ALBUM("Album Aura", 0xFF1ED760, 0.24f),
    CRYSTAL_CLEAR("Crystal Clear", 0xFFFFFFFF, 0.0f),
    EMERALD_MINT("Spotify Mint", 0xFF1ED760, 0.22f),
    SAPPHIRE_ICE("Sapphire Ice", 0xFF0A84FF, 0.26f),
    COSMIC_VIOLET("Cosmic Violet", 0xFF9333EA, 0.26f),
    ROSE_QUARTZ("Rose Quartz", 0xFFF43F5E, 0.24f)
}

enum class GlassIntensityPreset(
    val label: String,
    val subtitle: String,
    val refractionDp: Float,
    val dispersion: Float,
    val blurDp: Float,
    val bevelDp: Float,
    val specular: Float
) {
    SUBTLE("Subtle", "Soft frost & gentle rim", 8f, 0.08f, 22f, 16f, 0.72f),
    BALANCED("Balanced", "iOS 26 optical lens balance", 14f, 0.18f, 16f, 22f, 0.94f),
    PRISMATIC("Prismatic", "Deep lens bend & rainbow edge", 22f, 0.34f, 10f, 28f, 1.15f),
    FROSTED("Deep Frost", "Saturated frosted crystal", 11f, 0.12f, 28f, 20f, 0.85f)
}

enum class ArtworkCornerStyle(
    val label: String,
    val cardDp: Int,
    val playerDp: Int,
    val miniPlayerDp: Int
) {
    ROUNDED("Classic", 6, 12, 6),
    SOFT("Soft Pill", 14, 22, 10),
    SHARP("Sharp", 2, 4, 2)
}

@Immutable
data class KacpifySettings(
    val onboardingCompleted: Boolean = false,
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val extractorMode: ExtractorMode = ExtractorMode.AUTO,
    val strictOfficialSongs: Boolean = true,
    val autoplayRadio: Boolean = true,
    val showSyncedLyrics: Boolean = true,
    val dynamicArtworkColors: Boolean = true,
    val skipSilence: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val accentColor: AppAccentColor = AppAccentColor.SPOTIFY_GREEN,
    val themeMode: AppThemeMode = AppThemeMode.LIQUID_GLASS,
    val glassTintPreset: GlassTintPreset = GlassTintPreset.DYNAMIC_ALBUM,
    val glassIntensity: GlassIntensityPreset = GlassIntensityPreset.BALANCED,
    val sensorSpecularEnabled: Boolean = true,
    val oledBlackMode: Boolean = false,
    val artworkCornerStyle: ArtworkCornerStyle = ArtworkCornerStyle.SOFT,
    val showCodecBadge: Boolean = true,
    val animationsEnabled: Boolean = true,
    val motionIntensity: MotionIntensity = MotionIntensity.FLUID,
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    val skippedUpdateVersion: String = "",
    val lastUpdateCheckMs: Long = 0L
) {
    val isLiquidGlassEnabled: Boolean
        get() = themeMode.isGlass

    val usePureBlackBackground: Boolean
        get() = themeMode.isPureBlack || oledBlackMode
}

class SettingsStore(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val EXTRACTOR_MODE = stringPreferencesKey("extractor_mode")
        val STRICT_OFFICIAL_SONGS = booleanPreferencesKey("strict_official_songs")
        val AUTOPLAY_RADIO = booleanPreferencesKey("autoplay_radio")
        val SHOW_SYNCED_LYRICS = booleanPreferencesKey("show_synced_lyrics")
        val DYNAMIC_ARTWORK_COLORS = booleanPreferencesKey("dynamic_artwork_colors")
        val SKIP_SILENCE = booleanPreferencesKey("skip_silence")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val GLASS_TINT_PRESET = stringPreferencesKey("glass_tint_preset")
        val GLASS_INTENSITY = stringPreferencesKey("glass_intensity")
        val SENSOR_SPECULAR = booleanPreferencesKey("sensor_specular_enabled")
        val OLED_BLACK_MODE = booleanPreferencesKey("oled_black_mode")
        val ARTWORK_CORNER_STYLE = stringPreferencesKey("artwork_corner_style")
        val SHOW_CODEC_BADGE = booleanPreferencesKey("show_codec_badge")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val MOTION_INTENSITY = stringPreferencesKey("motion_intensity")
        val PERFORMANCE_MODE = stringPreferencesKey("performance_mode")
        val SKIPPED_UPDATE_VERSION = stringPreferencesKey("skipped_update_version")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
    }

    val settingsFlow: Flow<KacpifySettings> = context.dataStore.data.map { prefs ->
        val oled = prefs[Keys.OLED_BLACK_MODE] ?: false
        val savedTheme = prefs[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
            ?: if (oled) AppThemeMode.OBSIDIAN_GLASS else AppThemeMode.LIQUID_GLASS

        KacpifySettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            audioQuality = prefs[Keys.AUDIO_QUALITY]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() }
                ?: AudioQuality.HIGH,
            extractorMode = prefs[Keys.EXTRACTOR_MODE]?.let { runCatching { ExtractorMode.valueOf(it) }.getOrNull() }
                ?: ExtractorMode.AUTO,
            strictOfficialSongs = prefs[Keys.STRICT_OFFICIAL_SONGS] ?: true,
            autoplayRadio = prefs[Keys.AUTOPLAY_RADIO] ?: true,
            showSyncedLyrics = prefs[Keys.SHOW_SYNCED_LYRICS] ?: true,
            dynamicArtworkColors = prefs[Keys.DYNAMIC_ARTWORK_COLORS] ?: true,
            skipSilence = prefs[Keys.SKIP_SILENCE] ?: false,
            playbackSpeed = prefs[Keys.PLAYBACK_SPEED] ?: 1.0f,
            accentColor = prefs[Keys.ACCENT_COLOR]?.let { runCatching { AppAccentColor.valueOf(it) }.getOrNull() }
                ?: AppAccentColor.SPOTIFY_GREEN,
            themeMode = savedTheme,
            glassTintPreset = prefs[Keys.GLASS_TINT_PRESET]?.let { runCatching { GlassTintPreset.valueOf(it) }.getOrNull() }
                ?: GlassTintPreset.DYNAMIC_ALBUM,
            glassIntensity = prefs[Keys.GLASS_INTENSITY]?.let { runCatching { GlassIntensityPreset.valueOf(it) }.getOrNull() }
                ?: GlassIntensityPreset.BALANCED,
            sensorSpecularEnabled = prefs[Keys.SENSOR_SPECULAR] ?: true,
            oledBlackMode = oled,
            artworkCornerStyle = prefs[Keys.ARTWORK_CORNER_STYLE]?.let { runCatching { ArtworkCornerStyle.valueOf(it) }.getOrNull() }
                ?: ArtworkCornerStyle.SOFT,
            showCodecBadge = prefs[Keys.SHOW_CODEC_BADGE] ?: true,
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            motionIntensity = prefs[Keys.MOTION_INTENSITY]?.let { runCatching { MotionIntensity.valueOf(it) }.getOrNull() }
                ?: MotionIntensity.FLUID,
            performanceMode = prefs[Keys.PERFORMANCE_MODE]?.let { runCatching { PerformanceMode.valueOf(it) }.getOrNull() }
                ?: PerformanceMode.AUTO,
            skippedUpdateVersion = prefs[Keys.SKIPPED_UPDATE_VERSION].orEmpty(),
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L
        )
    }

    suspend fun getCurrent(): KacpifySettings = settingsFlow.first()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setAudioQuality(quality: AudioQuality) {
        context.dataStore.edit { it[Keys.AUDIO_QUALITY] = quality.name }
    }

    suspend fun setExtractorMode(mode: ExtractorMode) {
        context.dataStore.edit { it[Keys.EXTRACTOR_MODE] = mode.name }
    }

    suspend fun setStrictOfficialSongs(enabled: Boolean) {
        context.dataStore.edit { it[Keys.STRICT_OFFICIAL_SONGS] = enabled }
    }

    suspend fun setAutoplayRadio(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTOPLAY_RADIO] = enabled }
    }

    suspend fun setShowSyncedLyrics(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_SYNCED_LYRICS] = enabled }
    }

    suspend fun setDynamicArtworkColors(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_ARTWORK_COLORS] = enabled }
    }

    suspend fun setSkipSilence(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SKIP_SILENCE] = enabled }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setAccentColor(accent: AppAccentColor) {
        context.dataStore.edit { it[Keys.ACCENT_COLOR] = accent.name }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit {
            it[Keys.THEME_MODE] = mode.name
            it[Keys.OLED_BLACK_MODE] = mode.isPureBlack
        }
    }

    suspend fun setGlassTintPreset(preset: GlassTintPreset) {
        context.dataStore.edit { it[Keys.GLASS_TINT_PRESET] = preset.name }
    }

    suspend fun setGlassIntensity(intensity: GlassIntensityPreset) {
        context.dataStore.edit { it[Keys.GLASS_INTENSITY] = intensity.name }
    }

    suspend fun setSensorSpecularEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SENSOR_SPECULAR] = enabled }
    }

    suspend fun setOledBlackMode(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.OLED_BLACK_MODE] = enabled
            val cur = it[Keys.THEME_MODE]?.let { s -> runCatching { AppThemeMode.valueOf(s) }.getOrNull() }
                ?: AppThemeMode.LIQUID_GLASS
            it[Keys.THEME_MODE] = when {
                enabled && cur.isGlass -> AppThemeMode.OBSIDIAN_GLASS.name
                enabled -> AppThemeMode.AMOLED_BLACK.name
                !enabled && cur.isGlass -> AppThemeMode.LIQUID_GLASS.name
                else -> AppThemeMode.SPOTIFY_DARK.name
            }
        }
    }

    suspend fun setArtworkCornerStyle(style: ArtworkCornerStyle) {
        context.dataStore.edit { it[Keys.ARTWORK_CORNER_STYLE] = style.name }
    }

    suspend fun setShowCodecBadge(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_CODEC_BADGE] = enabled }
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ANIMATIONS_ENABLED] = enabled }
    }

    suspend fun setMotionIntensity(intensity: MotionIntensity) {
        context.dataStore.edit {
            it[Keys.MOTION_INTENSITY] = intensity.name
            it[Keys.ANIMATIONS_ENABLED] = true
        }
    }

    suspend fun setPerformanceMode(mode: PerformanceMode) {
        context.dataStore.edit { it[Keys.PERFORMANCE_MODE] = mode.name }
    }

    suspend fun setSkippedUpdateVersion(version: String) {
        context.dataStore.edit { it[Keys.SKIPPED_UPDATE_VERSION] = version }
    }

    suspend fun setLastUpdateCheckMs(ts: Long) {
        context.dataStore.edit { it[Keys.LAST_UPDATE_CHECK_MS] = ts }
    }
}
