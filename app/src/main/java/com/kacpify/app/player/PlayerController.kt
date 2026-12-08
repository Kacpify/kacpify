package com.kacpify.app.player

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.Immutable
import androidx.core.graphics.ColorUtils
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.kacpify.app.data.local.KacpifySettings
import com.kacpify.app.data.local.SettingsStore
import com.kacpify.app.data.model.Track
import com.kacpify.app.data.repository.MusicRepository
import com.kacpify.app.data.ytmusic.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

@Immutable
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val contextTitle: String = "Kacpify",
    val streamQualityBadge: String = "",
    val dominantColor: Int = 0xFF282828.toInt(),
    val darkVibrantColor: Int = 0xFF161616.toInt(),
    val vibrantAccentColor: Int = 0xFF1ED760.toInt(),
    val mutedAuraColor: Int = 0xFF1F2A38.toInt(),
    val sleepTimerRemainingMs: Long? = null,
    val sleepAtEndOfTrack: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val loopStartMs: Long? = null,
    val loopEndMs: Long? = null,
    val errorMessage: String? = null
)

class PlayerController(
    private val context: Context,
    private val repository: MusicRepository,
    private val streamResolver: StreamResolver,
    private val dataSourceFactory: KacpifyDataSourceFactory,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controller: MediaController? = null
    private var positionJob: Job? = null
    private var radioJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var paletteJob: Job? = null
    private var prebufferJob: Job? = null
    private var retriedTrackId: String? = null
    private var lastPrebufferedTrackId: String? = null
    private var hasRestoredSession: Boolean = false
    private var lastResumePersistMs: Long = 0L

    @Volatile
    private var currentSettings: KacpifySettings = KacpifySettings()

    private val trackLookup = LinkedHashMap<String, Track>()

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _playbackProgress = MutableStateFlow(PlaybackProgress())
    val playbackProgress: StateFlow<PlaybackProgress> = _playbackProgress.asStateFlow()

    init {
        scope.launch {
            dataSourceFactory.activeStreamBadge.collect { badge ->
                _uiState.update { it.copy(streamQualityBadge = badge) }
            }
        }
        scope.launch {
            settingsStore.settingsFlow.collect { settings ->
                currentSettings = settings
                controller?.setPlaybackParameters(
                    PlaybackParameters(settings.playbackSpeed, settings.playbackPitch)
                )
                _uiState.update {
                    it.copy(
                        playbackSpeed = settings.playbackSpeed,
                        playbackPitch = settings.playbackPitch
                    )
                }
            }
        }
    }

    fun connect() {
        if (controller != null) return
        scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, KacpifyPlaybackService::class.java))
                val mediaController = MediaController.Builder(context, token).buildAsync().await()
                controller = mediaController
                attachListener(mediaController)
                mediaController.setPlaybackParameters(
                    PlaybackParameters(currentSettings.playbackSpeed, currentSettings.playbackPitch)
                )
                if (mediaController.mediaItemCount == 0) {
                    restoreLastSessionIfEnabled(mediaController)
                } else {
                    syncFromPlayer(mediaController)
                }
                startPositionTicker()
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Audio service unavailable: ${e.message}") }
            }
        }
    }

    private suspend fun restoreLastSessionIfEnabled(player: MediaController) {
        if (hasRestoredSession) return
        hasRestoredSession = true
        val settings = settingsStore.getCurrent()
        if (!settings.resumeOnStartup || settings.lastQueueTrackIds.isEmpty()) return
        val restored = withContext(Dispatchers.IO) {
            repository.getTracksByIds(settings.lastQueueTrackIds)
        }
        if (restored.isEmpty()) return
        val safeIdx = settings.lastQueueIndex.coerceIn(0, restored.lastIndex)
        restored.forEach { trackLookup[it.id] = it }
        dataSourceFactory.registerTracks(restored)
        player.setMediaItems(restored.map(::trackToMediaItem), safeIdx, settings.lastPositionMs.coerceAtLeast(0L))
        player.prepare()
        _uiState.update { it.copy(contextTitle = settings.lastContextTitle.ifBlank { "Kacpify" }) }
        syncFromPlayer(player)
    }

    private fun persistResumeSnapshotIfNeeded(player: MediaController, force: Boolean = false) {
        if (!currentSettings.resumeOnStartup || player.mediaItemCount == 0) return
        val now = System.currentTimeMillis()
        if (!force && now - lastResumePersistMs < 6_000L) return
        lastResumePersistMs = now
        val ids = buildList {
            for (i in 0 until player.mediaItemCount.coerceAtMost(40)) {
                add(player.getMediaItemAt(i).mediaId)
            }
        }
        val idx = player.currentMediaItemIndex.coerceAtLeast(0)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val ctx = _uiState.value.contextTitle
        scope.launch(Dispatchers.IO) {
            settingsStore.saveResumeSnapshot(ids, idx, pos, ctx)
        }
    }

    private fun attachListener(player: MediaController) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
                if (!isPlaying) {
                    persistResumeSnapshotIfNeeded(player, force = true)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                _uiState.update {
                    it.copy(
                        isBuffering = buffering,
                        durationMs = player.duration.takeIf { d -> d > 0 } ?: it.currentTrack?.durationMs ?: 0L
                    )
                }
                if (playbackState == Player.STATE_READY) {
                    retriedTrackId = null
                    _uiState.update { it.copy(errorMessage = null) }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Sleep timer "End of current song" triggers right on auto transition!
                if (_uiState.value.sleepAtEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    player.pause()
                    player.volume = 1f
                    _uiState.update { it.copy(sleepAtEndOfTrack = false, sleepTimerRemainingMs = null) }
                }
                // Clear A-B loop & restore full volume on track transition
                _uiState.update { it.copy(loopStartMs = null, loopEndMs = null) }
                if (player.volume < 0.99f) {
                    scope.launch {
                        val fadeMs = (currentSettings.crossfadeSeconds * 350L).coerceIn(0L, 1800L)
                        if (fadeMs > 0L) {
                            val steps = 8
                            for (i in 1..steps) {
                                player.volume = (i.toFloat() / steps).coerceIn(0.15f, 1f)
                                delay(fadeMs / steps)
                            }
                        }
                        player.volume = 1f
                    }
                }
                syncFromPlayer(player)
                persistResumeSnapshotIfNeeded(player, force = true)
                val track = _uiState.value.currentTrack
                if (track != null) {
                    scope.launch {
                        repository.recordTrackPlayed(track)
                        ensureTrackArtwork(track)
                    }
                    extractPalette(track.highResThumbnailUrl)
                    maybeTopUpRadioQueue(player, track)
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _uiState.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _uiState.update { it.copy(repeatMode = repeatMode) }
            }

            override fun onPlayerError(error: PlaybackException) {
                val currentId = player.currentMediaItem?.mediaId
                if (currentId != null && retriedTrackId != currentId && !currentSettings.offlineMode) {
                    retriedTrackId = currentId
                    val track = trackLookup[currentId]
                    streamResolver.invalidate(track?.ytVideoId ?: currentId)
                    player.prepare()
                    player.play()
                } else {
                    val msg = if (currentSettings.offlineMode) {
                        "Offline Mode is on — only downloaded tracks can play."
                    } else {
                        "Could not play audio (${error.errorCodeName}). Tap to retry."
                    }
                    _uiState.update { it.copy(isBuffering = false, errorMessage = msg) }
                }
            }
        })
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val p = controller
                if (p != null) {
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    val dur = p.duration.takeIf { it > 0L } ?: _uiState.value.currentTrack?.durationMs ?: 0L
                    _playbackProgress.update { prev ->
                        if (prev.positionMs != pos || prev.durationMs != dur) {
                            PlaybackProgress(positionMs = pos, durationMs = dur)
                        } else prev
                    }

                    val st = _uiState.value
                    // 1. A-B Loop enforcement
                    val loopA = st.loopStartMs
                    val loopB = st.loopEndMs
                    if (p.isPlaying && loopA != null && loopB != null && loopB > loopA + 500L && pos >= loopB) {
                        p.seekTo(loopA)
                    }

                    // 2. Smooth Crossfade volume envelope near end of track
                    val crossfadeMs = currentSettings.crossfadeSeconds * 1000L
                    if (p.isPlaying && crossfadeMs > 0L && dur > crossfadeMs + 2000L && p.hasNextMediaItem()) {
                        val remaining = dur - pos
                        if (remaining in 1..crossfadeMs) {
                            val vol = (remaining.toFloat() / crossfadeMs.toFloat()).coerceIn(0.12f, 1f)
                            p.volume = vol
                        } else if (st.sleepTimerRemainingMs == null && p.volume < 0.99f && pos > crossfadeMs) {
                            p.volume = 1f
                        }
                    }

                    // 3. Smart pre-buffer next track 18s before end of current song
                    if (p.isPlaying && currentSettings.prebufferNextTrack && dur > 20_000L && (dur - pos) <= 18_000L) {
                        val nextIdx = p.nextMediaItemIndex
                        val nextTrack = st.queue.getOrNull(nextIdx)
                        if (nextTrack != null && nextTrack.id != lastPrebufferedTrackId) {
                            lastPrebufferedTrackId = nextTrack.id
                            prebufferJob?.cancel()
                            prebufferJob = scope.launch(Dispatchers.IO) {
                                dataSourceFactory.prebufferTrack(nextTrack)
                            }
                        }
                    }

                    if (p.isPlaying) {
                        persistResumeSnapshotIfNeeded(p, force = false)
                    }

                    delay(if (p.isPlaying) 180L else 600L)
                } else {
                    delay(500L)
                }
            }
        }
    }

    private fun syncFromPlayer(player: MediaController) {
        val count = player.mediaItemCount
        val tracks = ArrayList<Track>(count)
        for (i in 0 until count) {
            val item = player.getMediaItemAt(i)
            val track = trackLookup[item.mediaId] ?: mediaItemToTrack(item)
            tracks.add(track)
        }
        val index = player.currentMediaItemIndex.takeIf { it in tracks.indices } ?: -1
        val current = tracks.getOrNull(index)
        val dur = player.duration.takeIf { it > 0L } ?: current?.durationMs ?: 0L

        val pos = player.currentPosition.coerceAtLeast(0L)
        _playbackProgress.value = PlaybackProgress(positionMs = pos, durationMs = dur)
        _uiState.update {
            it.copy(
                queue = tracks,
                currentIndex = index,
                currentTrack = current,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                durationMs = dur,
                positionMs = pos,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = player.repeatMode
            )
        }
        current?.let { extractPalette(it.highResThumbnailUrl) }
    }

    fun playTrack(
        track: Track,
        queue: List<Track> = listOf(track),
        contextTitle: String = "Kacpify",
        startShuffled: Boolean = false
    ) {
        scope.launch {
            val player = ensureController() ?: return@launch
            val distinctQueue = if (queue.any { it.id == track.id }) queue else listOf(track) + queue
            val startIndex = distinctQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)

            distinctQueue.forEach { trackLookup[it.id] = it }
            dataSourceFactory.registerTracks(distinctQueue)
            launch(Dispatchers.IO) { repository.upsertTracks(distinctQueue) }

            val mediaItems = distinctQueue.map(::trackToMediaItem)

            retriedTrackId = null
            lastPrebufferedTrackId = null
            player.volume = 1f
            _uiState.update {
                it.copy(
                    contextTitle = contextTitle,
                    errorMessage = null,
                    isBuffering = true,
                    loopStartMs = null,
                    loopEndMs = null
                )
            }

            player.shuffleModeEnabled = startShuffled
            player.setMediaItems(mediaItems, startIndex, 0L)
            player.prepare()
            player.play()

            syncFromPlayer(player)
            persistResumeSnapshotIfNeeded(player, force = true)
            repository.recordTrackPlayed(track)
            ensureTrackArtwork(track)
            maybeTopUpRadioQueue(player, track)
        }
    }

    private fun ensureTrackArtwork(track: Track) {
        if (track.thumbnailUrl.isNotBlank() &&
            !track.thumbnailUrl.contains("mosaic.scdn.co") &&
            !track.thumbnailUrl.contains("ab67706f")
        ) return
        scope.launch {
            val resolved = repository.resolveTrackArtworkUrl(track)
            if (resolved.isNotBlank()) {
                val updated = track.copy(thumbnailUrl = resolved)
                trackLookup[track.id] = updated
                dataSourceFactory.registerTracks(listOf(updated))
                _uiState.update { state ->
                    if (state.currentTrack?.id == track.id) {
                        state.copy(
                            currentTrack = updated,
                            queue = state.queue.map { if (it.id == track.id) updated else it }
                        )
                    } else state
                }
                extractPalette(updated.highResThumbnailUrl)
            }
        }
    }

    fun playQueue(
        tracks: List<Track>,
        startIndex: Int = 0,
        contextTitle: String = "Playlist",
        shuffle: Boolean = false
    ) {
        if (tracks.isEmpty()) return
        val targetIndex = if (shuffle) tracks.indices.random() else startIndex.coerceIn(tracks.indices)
        playTrack(
            track = tracks[targetIndex],
            queue = tracks,
            contextTitle = contextTitle,
            startShuffled = shuffle
        )
    }

    fun playNext(track: Track) {
        scope.launch {
            val player = ensureController() ?: return@launch
            trackLookup[track.id] = track
            dataSourceFactory.registerTracks(listOf(track))
            if (player.mediaItemCount == 0) {
                playTrack(track, listOf(track), "Queue")
                return@launch
            }
            val insertAt = (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount)
            player.addMediaItem(insertAt, trackToMediaItem(track))
            syncFromPlayer(player)
        }
    }

    fun playNextAll(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        scope.launch {
            val player = ensureController() ?: return@launch
            tracks.forEach { trackLookup[it.id] = it }
            dataSourceFactory.registerTracks(tracks)
            if (player.mediaItemCount == 0) {
                playQueue(tracks, 0, "Up Next")
                return@launch
            }
            val insertAt = (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount)
            player.addMediaItems(insertAt, tracks.map(::trackToMediaItem))
            syncFromPlayer(player)
        }
    }

    fun addToQueue(track: Track) {
        scope.launch {
            val player = ensureController() ?: return@launch
            trackLookup[track.id] = track
            dataSourceFactory.registerTracks(listOf(track))
            if (player.mediaItemCount == 0) {
                playTrack(track, listOf(track), "Queue")
                return@launch
            }
            player.addMediaItem(trackToMediaItem(track))
            syncFromPlayer(player)
        }
    }

    fun removeFromQueue(index: Int) {
        val player = controller ?: return
        if (index !in 0 until player.mediaItemCount) return
        if (index == player.currentMediaItemIndex && player.mediaItemCount == 1) return
        player.removeMediaItem(index)
        syncFromPlayer(player)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val player = controller ?: return
        if (fromIndex !in 0 until player.mediaItemCount || toIndex !in 0 until player.mediaItemCount) return
        if (fromIndex == toIndex) return
        player.moveMediaItem(fromIndex, toIndex)
        syncFromPlayer(player)
    }

    fun clearUpNext() {
        val player = controller ?: return
        val cur = player.currentMediaItemIndex
        if (cur + 1 < player.mediaItemCount) {
            player.removeMediaItems(cur + 1, player.mediaItemCount)
            syncFromPlayer(player)
        }
    }

    fun shuffleUpNext() {
        val player = controller ?: return
        val cur = player.currentMediaItemIndex
        val start = cur + 1
        if (start >= player.mediaItemCount - 1) return
        val items = (start until player.mediaItemCount).map { player.getMediaItemAt(it) }.shuffled()
        player.removeMediaItems(start, player.mediaItemCount)
        player.addMediaItems(start, items)
        syncFromPlayer(player)
    }

    fun skipToQueueIndex(index: Int) {
        val player = controller ?: return
        if (index !in 0 until player.mediaItemCount) return
        player.seekToDefaultPosition(index)
        player.play()
        syncFromPlayer(player)
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                player.prepare()
            }
            player.play()
        }
    }

    fun retryCurrent() {
        val player = controller ?: return
        val id = player.currentMediaItem?.mediaId ?: return
        val track = trackLookup[id]
        streamResolver.invalidate(track?.ytVideoId ?: id)
        retriedTrackId = null
        _uiState.update { it.copy(errorMessage = null, isBuffering = true) }
        player.prepare()
        player.play()
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _playbackProgress.update { it.copy(positionMs = clamped) }
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun seekByStep(forward: Boolean) {
        val player = controller ?: return
        val stepMs = currentSettings.seekStepSeconds.coerceIn(5, 30) * 1000L
        val dur = player.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
        val target = if (forward) {
            (player.currentPosition + stepMs).coerceAtMost(dur.coerceAtLeast(0L))
        } else {
            (player.currentPosition - stepMs).coerceAtLeast(0L)
        }
        seekTo(target)
    }

    fun skipNext() {
        val player = controller ?: return
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
        } else {
            val current = _uiState.value.currentTrack ?: return
            maybeTopUpRadioQueue(player, current, forceFetch = true)
        }
    }

    fun skipPrevious() {
        val player = controller ?: return
        if (player.currentPosition > 3500L) {
            player.seekTo(0L)
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            player.play()
        } else {
            player.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        val player = controller ?: return
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        _uiState.update { it.copy(shuffleEnabled = player.shuffleModeEnabled) }
    }

    fun cycleRepeatMode() {
        val player = controller ?: return
        val next = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        player.repeatMode = next
        _uiState.update { it.copy(repeatMode = next) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        controller?.setPlaybackParameters(PlaybackParameters(clamped, currentSettings.playbackPitch))
        scope.launch { settingsStore.setPlaybackSpeed(clamped) }
    }

    fun setPlaybackPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 1.5f)
        controller?.setPlaybackParameters(PlaybackParameters(currentSettings.playbackSpeed, clamped))
        scope.launch { settingsStore.update { it.copy(playbackPitch = clamped) } }
    }

    // --- A-B Loop Controls ---

    fun toggleABLoopPoint() {
        val pos = controller?.currentPosition?.coerceAtLeast(0L) ?: return
        val st = _uiState.value
        when {
            st.loopStartMs == null -> _uiState.update { it.copy(loopStartMs = pos, loopEndMs = null) }
            st.loopEndMs == null -> {
                if (pos > st.loopStartMs + 500L) {
                    _uiState.update { it.copy(loopEndMs = pos) }
                    controller?.seekTo(st.loopStartMs)
                } else {
                    _uiState.update { it.copy(loopStartMs = pos, loopEndMs = null) }
                }
            }
            else -> _uiState.update { it.copy(loopStartMs = null, loopEndMs = null) }
        }
    }

    fun clearABLoop() {
        _uiState.update { it.copy(loopStartMs = null, loopEndMs = null) }
    }

    // --- Sleep Timer Pro (Minutes + End of Current Song + Fade Out) ---

    fun startSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        controller?.volume = 1f
        _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepAtEndOfTrack = true) }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        controller?.volume = 1f
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepAtEndOfTrack = false) }
            return
        }
        _uiState.update { it.copy(sleepAtEndOfTrack = false) }
        val endTime = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerJob = scope.launch {
            while (isActive) {
                val remaining = endTime - System.currentTimeMillis()
                if (remaining <= 0L) {
                    controller?.pause()
                    controller?.volume = 1f
                    _uiState.update { it.copy(sleepTimerRemainingMs = null) }
                    break
                }
                if (currentSettings.sleepTimerFadeOut && remaining <= 15_000L) {
                    controller?.volume = (remaining.toFloat() / 15_000f).coerceIn(0.05f, 1f)
                }
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining) }
                delay(500L)
            }
        }
    }

    private fun maybeTopUpRadioQueue(
        player: MediaController,
        seedTrack: Track,
        forceFetch: Boolean = false
    ) {
        val remaining = player.mediaItemCount - 1 - player.currentMediaItemIndex
        if (!forceFetch && remaining > 2) return

        radioJob?.cancel()
        radioJob = scope.launch {
            val settings = settingsStore.getCurrent()
            if (settings.offlineMode || (!settings.autoplayRadio && !forceFetch)) return@launch

            val radioTracks = repository.fetchRadioTracks(seedTrack)
            if (radioTracks.isEmpty()) return@launch

            val existingIds = mutableSetOf<String>()
            for (i in 0 until player.mediaItemCount) {
                existingIds.add(player.getMediaItemAt(i).mediaId)
            }

            val toAppend = radioTracks
                .filter { it.id !in existingIds && it.title.lowercase() != seedTrack.title.lowercase() }
                .take(20)

            if (toAppend.isNotEmpty()) {
                toAppend.forEach { trackLookup[it.id] = it }
                dataSourceFactory.registerTracks(toAppend)
                player.addMediaItems(toAppend.map(::trackToMediaItem))
                syncFromPlayer(player)
                if (forceFetch && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.play()
                }
            }
        }
    }

    private fun extractPalette(imageUrl: String) {
        if (!currentSettings.dynamicArtworkColors || imageUrl.isBlank()) {
            _uiState.update {
                it.copy(
                    dominantColor = 0xFF282828.toInt(),
                    darkVibrantColor = 0xFF161616.toInt(),
                    vibrantAccentColor = 0xFF1ED760.toInt(),
                    mutedAuraColor = 0xFF1F2A38.toInt()
                )
            }
            return
        }
        paletteJob?.cancel()
        paletteJob = scope.launch {
            val aura = withContext(Dispatchers.IO) {
                try {
                    val loader = Coil.imageLoader(context)
                    val req = ImageRequest.Builder(context)
                        .data(imageUrl)
                        .allowHardware(false)
                        .size(160)
                        .build()
                    val result = loader.execute(req)
                    val bitmap: Bitmap? = (result as? SuccessResult)?.drawable?.let {
                        (it as? BitmapDrawable)?.bitmap
                    }
                    if (bitmap != null) {
                        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
                        val dom = palette.getDominantColor(0xFF282828.toInt())
                        val vibrant = palette.getVibrantColor(
                            palette.getLightVibrantColor(
                                palette.getDarkVibrantColor(dom)
                            )
                        )
                        val darkVib = palette.getDarkVibrantColor(
                            palette.getDarkMutedColor(
                                ColorUtils.blendARGB(vibrant, 0xFF0A0D12.toInt(), 0.62f)
                            )
                        )
                        val muted = palette.getMutedColor(
                            palette.getLightMutedColor(
                                ColorUtils.blendARGB(dom, 0xFF1E293B.toInt(), 0.45f)
                            )
                        )
                        val topTint = ColorUtils.blendARGB(vibrant, 0xFF101318.toInt(), 0.28f)
                        val darkTint = ColorUtils.blendARGB(darkVib, 0xFF090B0E.toInt(), 0.56f)
                        val popTint = ColorUtils.blendARGB(vibrant, 0xFFFFFFFF.toInt(), 0.12f)
                        val auraTint = ColorUtils.blendARGB(muted, 0xFF0E131B.toInt(), 0.34f)
                        intArrayOf(topTint, darkTint, popTint, auraTint)
                    } else {
                        intArrayOf(0xFF282828.toInt(), 0xFF161616.toInt(), 0xFF1ED760.toInt(), 0xFF1F2A38.toInt())
                    }
                } catch (_: Exception) {
                    intArrayOf(0xFF282828.toInt(), 0xFF161616.toInt(), 0xFF1ED760.toInt(), 0xFF1F2A38.toInt())
                }
            }
            _uiState.update {
                it.copy(
                    dominantColor = aura[0],
                    darkVibrantColor = aura[1],
                    vibrantAccentColor = aura[2],
                    mutedAuraColor = aura[3]
                )
            }
        }
    }

    private suspend fun ensureController(): MediaController? {
        controller?.let { return it }
        return try {
            val token = SessionToken(context, ComponentName(context, KacpifyPlaybackService::class.java))
            val mc = MediaController.Builder(context, token).buildAsync().await()
            controller = mc
            attachListener(mc)
            mc.setPlaybackParameters(PlaybackParameters(currentSettings.playbackSpeed, currentSettings.playbackPitch))
            startPositionTicker()
            mc
        } catch (_: Exception) {
            _uiState.update { it.copy(errorMessage = "Could not connect to playback service") }
            null
        }
    }

    private fun trackToMediaItem(track: Track): MediaItem {
        val extras = Bundle().apply {
            putString("artistId", track.artistId)
            putString("albumId", track.albumId)
            putLong("durationMs", track.durationMs)
            putString("thumbnailUrl", track.thumbnailUrl)
            putBoolean("isExplicit", track.isExplicit)
            putString("spotifyId", track.spotifyId)
            putString("ytVideoId", track.ytVideoId)
            putString("isrc", track.isrc)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.highResThumbnailUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(buildKacpifyTrackUri(track.id))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun mediaItemToTrack(item: MediaItem): Track {
        val meta = item.mediaMetadata
        val extras = meta.extras
        return Track(
            id = item.mediaId,
            title = meta.title?.toString().orEmpty().ifBlank { "Unknown Track" },
            artist = meta.artist?.toString().orEmpty().ifBlank { "Unknown Artist" },
            artistId = extras?.getString("artistId"),
            album = meta.albumTitle?.toString(),
            albumId = extras?.getString("albumId"),
            durationMs = extras?.getLong("durationMs") ?: 0L,
            thumbnailUrl = extras?.getString("thumbnailUrl") ?: meta.artworkUri?.toString().orEmpty(),
            isExplicit = extras?.getBoolean("isExplicit") ?: false,
            spotifyId = extras?.getString("spotifyId"),
            ytVideoId = extras?.getString("ytVideoId"),
            isrc = extras?.getString("isrc")
        )
    }
}
