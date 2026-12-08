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
import com.google.gson.Gson
import com.kacpify.app.data.model.AudioQuality
import com.kacpify.app.data.model.ExtractorMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kacpify_settings")

// ==================== UI CUSTOMIZATION ENUMS (34+ OPTIONS) ====================

enum class AppAccentColor(val label: String, val colorHex: Long) {
    SPOTIFY_GREEN("Spotify Green", 0xFF1ED760),
    APPLE_CORAL("Apple Coral", 0xFFFA2D48),
    NEON_MINT("Neon Mint", 0xFF00FFA3),
    ELECTRIC_BLUE("Electric Blue", 0xFF3D91F4),
    ROYAL_VIOLET("Royal Violet", 0xFFA855F7),
    CRIMSON_ROSE("Crimson Rose", 0xFFFF3B6B),
    SUNSET_AMBER("Sunset Amber", 0xFFFF9F1C),
    ICE_CYAN("Ice Cyan", 0xFF22D3EE),
    GOLD_SAND("Gold Sand", 0xFFEAB308),
    MONOCHROME_WHITE("Monochrome", 0xFFE5E7EB),
    SAKURA_PINK("Sakura Pink", 0xFFF472B6),
    DEEP_INDIGO("Deep Indigo", 0xFF6366F1)
}

enum class MotionIntensity(val label: String, val subtitle: String, val physicsScale: Float) {
    HYPER("Hyper", "Maximum jelly springs, 3D tilts & bursts", 1.0f),
    FLUID("Fluid", "Smooth springs & tactile swipes", 0.68f),
    SUBTLE("Subtle", "Minimal motion for calm browsing", 0.30f),
    OFF("Off", "Instant transitions, zero spring physics", 0.0f)
}

enum class PerformanceMode(val label: String, val subtitle: String) {
    AUTO("Auto", "Automatically adapts graphics & memory to your phone"),
    ULTRA_FAST("Ultra Fast", "Zero offscreen blur, lowest RAM — built for budget phones"),
    HIGH_QUALITY("Full Glass", "Maximum AGSL Liquid Glass refraction & visual effects")
}

enum class AppThemeMode(val label: String, val subtitle: String) {
    LIQUID_GLASS("Liquid Glass", "Optical lens refraction & floating smoked glass"),
    OBSIDIAN_GLASS("Obsidian Glass", "Pure #000000 AMOLED black with crystal glass"),
    SPOTIFY_DARK("Classic Dark", "Flat #121212 Spotify dark surfaces"),
    AMOLED_BLACK("AMOLED Black", "Flat #000000 pure black battery saver"),
    MIDNIGHT_SLATE("Midnight Slate", "Deep cool navy-black studio canvas"),
    WARM_CARBON("Warm Carbon", "Soft dark charcoal with warm contrast");

    val isGlass: Boolean
        get() = this == LIQUID_GLASS || this == OBSIDIAN_GLASS

    val isPureBlack: Boolean
        get() = this == OBSIDIAN_GLASS || this == AMOLED_BLACK
}

enum class SurfaceContrast(val label: String) {
    DEEP_DARK("Deep Dark"),
    BALANCED("Balanced"),
    PURE_OLED("Pure OLED")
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
    BALANCED("Balanced", "Balanced optical glass", 14f, 0.18f, 16f, 22f, 0.94f),
    PRISMATIC("Prismatic", "Deep lens bend & chromatic edge", 22f, 0.34f, 10f, 28f, 1.15f),
    FROSTED("Deep Frost", "Saturated frosted crystal", 11f, 0.12f, 28f, 20f, 0.85f)
}

enum class GlassBorderStyle(val label: String, val alphaScale: Float) {
    HIDDEN("Hidden", 0.0f),
    SUBTLE("Subtle", 1.0f),
    CRISP("Crisp", 1.8f)
}

enum class ArtworkCornerStyle(
    val label: String,
    val cardDp: Int,
    val playerDp: Int,
    val miniPlayerDp: Int
) {
    SHARP("Sharp", 2, 4, 2),
    ROUNDED("Classic", 6, 12, 6),
    SOFT("Soft", 14, 22, 10),
    EXTRA_ROUNDED("Pill", 20, 30, 14),
    CIRCULAR("Vinyl", 999, 999, 999)
}

enum class NowPlayingLayout(val label: String, val subtitle: String) {
    CLASSIC("Classic", "Centered square artwork with balanced controls"),
    FULL_BLEED("Full-Bleed", "Large edge-to-edge hero cover art"),
    COMPACT_MINIMAL("Compact", "Streamlined layout with instant lyrics access"),
    VINYL_SPIN("Vinyl", "Circular vinyl-disc artwork style")
}

enum class NowPlayingBackdrop(val label: String) {
    BLURRED_ART("Blurred Art"),
    SMOOTH_GRADIENT("Color Gradient"),
    SOLID_DARK("Solid Dark"),
    SUBTLE_MESH("Subtle Glow")
}

enum class SeekbarStyle(val label: String) {
    MINIMAL_PILL("Minimal Pill"),
    CLASSIC_DOT("Classic Dot"),
    THICK_BAR("Thick Bar"),
    SEGMENTED("Segmented")
}

enum class LyricsFontSize(val label: String, val sp: Int, val lineHeightSp: Int) {
    COMPACT("Compact", 19, 27),
    NORMAL("Normal", 24, 33),
    LARGE("Large", 28, 38),
    EXTRA_LARGE("XL", 32, 43)
}

enum class LyricsAlignment(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

enum class LyricsWeight(val label: String) {
    MEDIUM("Medium"),
    BOLD("Bold"),
    BLACK("Black")
}

enum class LyricsActiveStyle(val label: String) {
    CRISP_WHITE("Crisp White"),
    ACCENT_TINT("Accent Color"),
    HIGH_CONTRAST("High Contrast")
}

enum class MiniPlayerStyle(val label: String) {
    FLOATING_PILL("Floating Pill"),
    DOCKED_BAR("Docked Bar"),
    COMPACT_SLIM("Compact Slim")
}

enum class MiniPlayerProgressPos(val label: String) {
    BOTTOM("Bottom"),
    TOP("Top"),
    HIDDEN("Hidden")
}

enum class NavBarStyle(val label: String) {
    FLOATING_CAPSULE("Floating Glass"),
    DOCKED_CLASSIC("Docked Classic"),
    COMPACT_ICONS("Compact Icons")
}

enum class StartupTab(val label: String, val route: String) {
    HOME("Home", "home"),
    SEARCH("Search", "search"),
    LIBRARY("Library", "library")
}

enum class ListDensity(val label: String, val rowVerticalPadDp: Int, val rowArtSizeDp: Int) {
    COMPACT("Compact", 4, 42),
    COMFORTABLE("Comfortable", 7, 48),
    SPACIOUS("Spacious", 11, 54)
}

enum class AppFontStyle(val label: String) {
    SYSTEM_CLEAN("Clean Sans"),
    ROUNDED("Modern Soft"),
    SERIF("Editorial Serif"),
    MONO("Technical Mono")
}

enum class HapticStrength(val label: String) {
    OFF("Off"),
    LIGHT("Light"),
    MEDIUM("Medium"),
    CRISP("Crisp")
}

// ==================== AUDIO, PLAYBACK & SYNC FEATURE ENUMS ====================

enum class EqPreset(val label: String, val bandsMb: List<Int>) {
    FLAT("Flat", listOf(0, 0, 0, 0, 0)),
    BASS_BOOST("Bass Boost", listOf(600, 400, 0, 100, 200)),
    VOCAL("Vocal", listOf(-200, 100, 450, 350, 100)),
    ELECTRONIC("Electronic", listOf(500, 300, -100, 300, 500)),
    ROCK("Rock", listOf(400, 200, -150, 250, 450)),
    HIP_HOP("Hip-Hop", listOf(550, 400, 0, 150, 250)),
    LATE_NIGHT("Late Night", listOf(250, 150, 100, -100, -250)),
    ACOUSTIC("Acoustic", listOf(200, 150, 250, 300, 200)),
    CUSTOM("Custom", listOf(0, 0, 0, 0, 0))
}

enum class AudioFocusMode(val label: String, val subtitle: String) {
    PAUSE("Pause", "Pause Kacpify when another app plays audio"),
    DUCK("Lower Volume", "Keep playing softly during notifications"),
    IGNORE("Never Pause", "Mix with other apps without interrupting")
}

enum class ShakeSensitivity(val label: String, val gThreshold: Float) {
    LOW("Low", 2.9f),
    MEDIUM("Medium", 2.3f),
    HIGH("High", 1.8f)
}

enum class DoubleTapArtAction(val label: String) {
    LIKE("Like / Unlike Song"),
    SEEK_STEP("Seek Forward / Back"),
    PLAY_PAUSE("Play / Pause"),
    OFF("Off")
}

enum class TrackSwipeAction(val label: String) {
    PLAY_NEXT("Play Next"),
    LIKE("Like / Unlike"),
    ADD_TO_QUEUE("Add to Queue"),
    ADD_TO_PLAYLIST("Add to Playlist"),
    DOWNLOAD("Download"),
    OFF("Off")
}

enum class SyncIntervalMode(val label: String, val intervalMs: Long) {
    FAST_15S("Instant (15s)", 15_000L),
    BALANCED_30S("Balanced (30s)", 30_000L),
    BATTERY_60S("Battery Saver (60s)", 60_000L),
    ON_OPEN_ONLY("On App Open Only", 0L),
    MANUAL("Manual Only", -1L)
}

// ==================== MASTER KACPIFY 2.0 SETTINGS DATA CLASS ====================

@Immutable
data class KacpifySettings(
    // Core & Onboarding
    val onboardingCompleted: Boolean = false,

    // --- Audio Engine & DSP (16 controls) ---
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val cellularAudioQuality: AudioQuality = AudioQuality.MEDIUM,
    val extractorMode: ExtractorMode = ExtractorMode.AUTO,
    val eqEnabled: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,          // 0..1000
    val virtualizerStrength: Int = 0,        // 0..1000
    val loudnessEnhancerMb: Int = 0,         // 0..1000 (0..10 dB)
    val audioNormalization: Boolean = false,
    val crossfadeSeconds: Int = 0,           // 0..12
    val gaplessPlayback: Boolean = true,
    val monoAudio: Boolean = false,
    val skipSilence: Boolean = false,
    val playbackSpeed: Float = 1.0f,         // 0.5..2.0
    val playbackPitch: Float = 1.0f,         // 0.5..1.5

    // --- Playback, Gestures & Smart Controls (14 controls) ---
    val strictOfficialSongs: Boolean = true,
    val autoplayRadio: Boolean = true,
    val resumeOnStartup: Boolean = true,
    val autoPlayOnBluetooth: Boolean = false,
    val pauseOnHeadsetDisconnect: Boolean = true,
    val audioFocusMode: AudioFocusMode = AudioFocusMode.PAUSE,
    val shakeToSkipEnabled: Boolean = false,
    val shakeSensitivity: ShakeSensitivity = ShakeSensitivity.MEDIUM,
    val doubleTapArtAction: DoubleTapArtAction = DoubleTapArtAction.LIKE,
    val seekStepSeconds: Int = 10,           // 5, 10, 15, 30
    val sleepTimerFadeOut: Boolean = true,
    val prebufferNextTrack: Boolean = true,
    val swipeRightAction: TrackSwipeAction = TrackSwipeAction.PLAY_NEXT,
    val swipeLeftAction: TrackSwipeAction = TrackSwipeAction.LIKE,

    // --- Spotify Sync, Lyrics, Offline & System (12 controls) ---
    val syncIntervalMode: SyncIntervalMode = SyncIntervalMode.FAST_15S,
    val syncWifiOnly: Boolean = false,
    val lyricsOffsetMs: Long = 0L,           // -2000..+2000
    val keepScreenAwakeOnLyrics: Boolean = true,
    val keepScreenAwakeOnPlayer: Boolean = false,
    val autoDownloadLikedSongs: Boolean = false,
    val wifiOnlyDownloads: Boolean = true,
    val audioCacheLimitMb: Int = 500,        // 100, 250, 500, 1024, 2048
    val offlineMode: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val skippedUpdateVersion: String = "",
    val lastUpdateCheckMs: Long = 0L,
    val shareLiveListening: Boolean = false,
    val liveListeningPromptHandled: Boolean = false,
    val liveListeningConsentVersion: Int = 0,

    // --- UI Customization Studio (34+ real controls) ---
    val themeMode: AppThemeMode = AppThemeMode.LIQUID_GLASS,
    val accentColor: AppAccentColor = AppAccentColor.SPOTIFY_GREEN,
    val customAccentHex: String = "",        // e.g. "#FF4D8D" overrides accentColor when valid
    val dynamicAlbumAccent: Boolean = false,
    val surfaceContrast: SurfaceContrast = SurfaceContrast.DEEP_DARK,
    val glassTintPreset: GlassTintPreset = GlassTintPreset.DYNAMIC_ALBUM,
    val glassIntensity: GlassIntensityPreset = GlassIntensityPreset.BALANCED,
    val glassOpacity: Float = 0.65f,         // 0.2..1.0
    val glassBorderStyle: GlassBorderStyle = GlassBorderStyle.SUBTLE,
    val sensorSpecularEnabled: Boolean = true,
    val oledBlackMode: Boolean = false,
    val dynamicArtworkColors: Boolean = true,

    // Now Playing UI
    val nowPlayingLayout: NowPlayingLayout = NowPlayingLayout.CLASSIC,
    val nowPlayingBackdrop: NowPlayingBackdrop = NowPlayingBackdrop.BLURRED_ART,
    val seekbarStyle: SeekbarStyle = SeekbarStyle.MINIMAL_PILL,
    val artworkCornerStyle: ArtworkCornerStyle = ArtworkCornerStyle.SOFT,
    val artworkShadowEnabled: Boolean = true,
    val artworkBreathingEnabled: Boolean = true,
    val showCodecBadge: Boolean = true,
    val showRemainingTime: Boolean = false,

    // Lyrics UI
    val showSyncedLyrics: Boolean = true,
    val lyricsFontSize: LyricsFontSize = LyricsFontSize.NORMAL,
    val lyricsAlignment: LyricsAlignment = LyricsAlignment.LEFT,
    val lyricsFontWeight: LyricsWeight = LyricsWeight.BLACK,
    val lyricsActiveStyle: LyricsActiveStyle = LyricsActiveStyle.CRISP_WHITE,

    // Mini-Player, Navigation, Typography & Feed UI
    val miniPlayerStyle: MiniPlayerStyle = MiniPlayerStyle.FLOATING_PILL,
    val miniPlayerProgressPos: MiniPlayerProgressPos = MiniPlayerProgressPos.BOTTOM,
    val miniPlayerShowSkipButtons: Boolean = false,
    val miniPlayerShowLikeButton: Boolean = true,
    val navBarStyle: NavBarStyle = NavBarStyle.FLOATING_CAPSULE,
    val navBarShowLabels: Boolean = true,
    val startupTab: StartupTab = StartupTab.HOME,
    val listDensity: ListDensity = ListDensity.COMFORTABLE,
    val showTrackRowArt: Boolean = true,
    val showExplicitBadges: Boolean = true,
    val showTrackDurations: Boolean = false,
    val homeShowQuickAccess: Boolean = true,
    val homeShowWrappedBanner: Boolean = true,
    val homeShowRecentlyPlayed: Boolean = true,
    val homeShowRecommendations: Boolean = true,
    val appFontStyle: AppFontStyle = AppFontStyle.SYSTEM_CLEAN,
    val fontScale: Float = 1.0f,             // 0.90, 1.0, 1.10
    val animationsEnabled: Boolean = true,
    val motionIntensity: MotionIntensity = MotionIntensity.FLUID,
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    val hapticStrength: HapticStrength = HapticStrength.MEDIUM,

    // Resume playback state (internal persistence)
    val lastQueueTrackIds: List<String> = emptyList(),
    val lastQueueIndex: Int = 0,
    val lastPositionMs: Long = 0L,
    val lastContextTitle: String = "Kacpify"
) {
    val isLiquidGlassEnabled: Boolean
        get() = themeMode.isGlass

    val usePureBlackBackground: Boolean
        get() = themeMode.isPureBlack || oledBlackMode || surfaceContrast == SurfaceContrast.PURE_OLED

    val resolvedAccentHex: Long
        get() = parseCustomHexOrNull(customAccentHex) ?: accentColor.colorHex

    fun sanitized(): KacpifySettings = copy(
        playbackSpeed = playbackSpeed.coerceIn(0.5f, 2.0f),
        playbackPitch = playbackPitch.coerceIn(0.5f, 1.5f),
        crossfadeSeconds = crossfadeSeconds.coerceIn(0, 12),
        bassBoostStrength = bassBoostStrength.coerceIn(0, 1000),
        virtualizerStrength = virtualizerStrength.coerceIn(0, 1000),
        loudnessEnhancerMb = loudnessEnhancerMb.coerceIn(0, 1000),
        lyricsOffsetMs = lyricsOffsetMs.coerceIn(-2000L, 2000L),
        glassOpacity = glassOpacity.coerceIn(0.20f, 1.0f),
        fontScale = fontScale.coerceIn(0.85f, 1.15f),
        seekStepSeconds = seekStepSeconds.coerceIn(5, 30),
        audioCacheLimitMb = audioCacheLimitMb.coerceIn(100, 2048),
        eqBandLevelsMb = if (eqBandLevelsMb.size == 5) {
            eqBandLevelsMb.map { it.coerceIn(-1500, 1500) }
        } else {
            listOf(0, 0, 0, 0, 0)
        }
    )

    companion object {
        fun parseCustomHexOrNull(raw: String): Long? {
            val clean = raw.trim().removePrefix("#").uppercase()
            if (clean.length != 6 || !clean.all { it in '0'..'9' || it in 'A'..'F' }) return null
            return runCatching { 0xFF000000L or clean.toLong(16) }.getOrNull()
        }
    }
}

/**
 * Pure JSON backup/restore helper for Kacpify 2.0 Settings (unit-tested).
 */
object KacpifySettingsCodec {
    private val gson = Gson()

    fun encode(settings: KacpifySettings): String = gson.toJson(settings.sanitized())

    fun decodeOrNull(json: String): KacpifySettings? = runCatching {
        if (json.isBlank()) return null
        val parsed = gson.fromJson(json, KacpifySettings::class.java) ?: return null
        parsed.sanitized()
    }.getOrNull()
}

class SettingsStore(private val context: Context) {

    private object Keys {
        val V2_SETTINGS_JSON = stringPreferencesKey("v2_settings_json")

        // Legacy v1.x keys preserved for seamless upgrade migration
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
        val rawV2 = prefs[Keys.V2_SETTINGS_JSON]
        if (!rawV2.isNullOrBlank()) {
            val decoded = KacpifySettingsCodec.decodeOrNull(rawV2)
            if (decoded != null) return@map decoded
        }
        // Seamless v1.x migration path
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
        ).sanitized()
    }

    suspend fun getCurrent(): KacpifySettings = settingsFlow.first()

    /**
     * Atomic Kacpify 2.0 settings mutator — updates any of the 85+ settings cleanly in a single write.
     */
    suspend fun update(transform: (KacpifySettings) -> KacpifySettings) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.V2_SETTINGS_JSON]?.let { KacpifySettingsCodec.decodeOrNull(it) }
                ?: KacpifySettings(onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false)
            val updated = transform(current).sanitized()
            prefs[Keys.V2_SETTINGS_JSON] = KacpifySettingsCodec.encode(updated)
            prefs[Keys.ONBOARDING_COMPLETED] = updated.onboardingCompleted
        }
    }

    suspend fun exportBackupJson(): String = KacpifySettingsCodec.encode(getCurrent())

    suspend fun importBackupJson(rawJson: String): Boolean {
        val decoded = KacpifySettingsCodec.decodeOrNull(rawJson) ?: return false
        val currentOnboarding = getCurrent().onboardingCompleted
        update { decoded.copy(onboardingCompleted = currentOnboarding) }
        return true
    }

    suspend fun resetToDefaults() {
        val currentOnboarding = getCurrent().onboardingCompleted
        update { KacpifySettings(onboardingCompleted = currentOnboarding) }
    }

    suspend fun saveResumeSnapshot(trackIds: List<String>, index: Int, positionMs: Long, contextTitle: String) {
        update {
            it.copy(
                lastQueueTrackIds = trackIds.take(40),
                lastQueueIndex = index.coerceAtLeast(0),
                lastPositionMs = positionMs.coerceAtLeast(0L),
                lastContextTitle = contextTitle.ifBlank { "Kacpify" }
            )
        }
    }

    // --- Backward-compatible individual setters ---

    suspend fun setOnboardingCompleted(completed: Boolean) = update { it.copy(onboardingCompleted = completed) }
    suspend fun setAudioQuality(quality: AudioQuality) = update { it.copy(audioQuality = quality) }
    suspend fun setExtractorMode(mode: ExtractorMode) = update { it.copy(extractorMode = mode) }
    suspend fun setStrictOfficialSongs(enabled: Boolean) = update { it.copy(strictOfficialSongs = enabled) }
    suspend fun setAutoplayRadio(enabled: Boolean) = update { it.copy(autoplayRadio = enabled) }
    suspend fun setShowSyncedLyrics(enabled: Boolean) = update { it.copy(showSyncedLyrics = enabled) }
    suspend fun setDynamicArtworkColors(enabled: Boolean) = update { it.copy(dynamicArtworkColors = enabled) }
    suspend fun setSkipSilence(enabled: Boolean) = update { it.copy(skipSilence = enabled) }
    suspend fun setPlaybackSpeed(speed: Float) = update { it.copy(playbackSpeed = speed.coerceIn(0.5f, 2.0f)) }
    suspend fun setAccentColor(accent: AppAccentColor) = update { it.copy(accentColor = accent, customAccentHex = "") }
    suspend fun setThemeMode(mode: AppThemeMode) = update { it.copy(themeMode = mode, oledBlackMode = mode.isPureBlack) }
    suspend fun setGlassTintPreset(preset: GlassTintPreset) = update { it.copy(glassTintPreset = preset) }
    suspend fun setGlassIntensity(intensity: GlassIntensityPreset) = update { it.copy(glassIntensity = intensity) }
    suspend fun setSensorSpecularEnabled(enabled: Boolean) = update { it.copy(sensorSpecularEnabled = enabled) }
    suspend fun setOledBlackMode(enabled: Boolean) = update { cur ->
        val nextTheme = when {
            enabled && cur.themeMode.isGlass -> AppThemeMode.OBSIDIAN_GLASS
            enabled -> AppThemeMode.AMOLED_BLACK
            !enabled && cur.themeMode.isGlass -> AppThemeMode.LIQUID_GLASS
            else -> AppThemeMode.SPOTIFY_DARK
        }
        cur.copy(
            oledBlackMode = enabled,
            themeMode = nextTheme,
            surfaceContrast = if (enabled) SurfaceContrast.PURE_OLED else SurfaceContrast.DEEP_DARK
        )
    }
    suspend fun setArtworkCornerStyle(style: ArtworkCornerStyle) = update { it.copy(artworkCornerStyle = style) }
    suspend fun setShowCodecBadge(enabled: Boolean) = update { it.copy(showCodecBadge = enabled) }
    suspend fun setAnimationsEnabled(enabled: Boolean) = update { it.copy(animationsEnabled = enabled) }
    suspend fun setMotionIntensity(intensity: MotionIntensity) = update {
        it.copy(motionIntensity = intensity, animationsEnabled = intensity != MotionIntensity.OFF)
    }
    suspend fun setPerformanceMode(mode: PerformanceMode) = update { it.copy(performanceMode = mode) }
    suspend fun setSkippedUpdateVersion(version: String) = update { it.copy(skippedUpdateVersion = version) }
    suspend fun setLastUpdateCheckMs(ts: Long) = update { it.copy(lastUpdateCheckMs = ts) }
    suspend fun setShareLiveListening(enabled: Boolean, consentVersion: Int = CURRENT_LIVE_CONSENT_VERSION) = update {
        it.copy(
            shareLiveListening = enabled,
            liveListeningPromptHandled = true,
            liveListeningConsentVersion = if (enabled) consentVersion else it.liveListeningConsentVersion
        )
    }
    suspend fun dismissLiveListeningPrompt(consentVersion: Int = CURRENT_LIVE_CONSENT_VERSION) = update {
        it.copy(
            shareLiveListening = false,
            liveListeningPromptHandled = true,
            liveListeningConsentVersion = consentVersion
        )
    }

    companion object {
        const val CURRENT_LIVE_CONSENT_VERSION = 3
    }
}
