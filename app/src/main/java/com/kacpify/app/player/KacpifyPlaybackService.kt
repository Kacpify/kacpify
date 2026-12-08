package com.kacpify.app.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.kacpify.app.KacpifyApplication
import com.kacpify.app.MainActivity
import com.kacpify.app.data.local.AudioFocusMode
import com.kacpify.app.data.local.KacpifySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class KacpifyPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val monoProcessor = MonoDownmixAudioProcessor()
    private val audioEffects = AudioEffectsController()
    private var audioDeviceCallback: AudioDeviceCallback? = null

    @Volatile
    private var latestSettings: KacpifySettings = KacpifySettings()

    override fun onCreate() {
        super.onCreate()
        val app = application as KacpifyApplication
        val dataSourceFactory = app.container.dataSourceFactory

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(monoProcessor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                audioEffects.attachToSession(audioSessionId)
                audioEffects.apply(latestSettings)
            }
        })
        if (exoPlayer.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            audioEffects.attachToSession(exoPlayer.audioSessionId)
        }

        serviceScope.launch {
            app.container.settingsStore.settingsFlow.collect { settings ->
                latestSettings = settings
                exoPlayer.skipSilenceEnabled = settings.skipSilence
                exoPlayer.setHandleAudioBecomingNoisy(settings.pauseOnHeadsetDisconnect)
                exoPlayer.setAudioAttributes(
                    audioAttributes,
                    settings.audioFocusMode != AudioFocusMode.IGNORE
                )
                monoProcessor.monoEnabled = settings.monoAudio
                if (exoPlayer.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                    audioEffects.attachToSession(exoPlayer.audioSessionId)
                }
                audioEffects.apply(settings)
            }
        }

        // Bluetooth / Wired Headset Auto-Play listener
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null) {
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                    if (!latestSettings.autoPlayOnBluetooth) return
                    val isHeadsetOrBt = addedDevices.any { d ->
                        d.isSink && (
                            d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                                d.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                                d.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                                d.type == AudioDeviceInfo.TYPE_USB_HEADSET
                            )
                    }
                    if (isHeadsetOrBt && exoPlayer.mediaItemCount > 0 && !exoPlayer.isPlaying) {
                        exoPlayer.prepare()
                        exoPlayer.play()
                    }
                }
            }
            audioDeviceCallback = cb
            runCatching { audioManager.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper())) }
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        audioDeviceCallback?.let { cb ->
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            runCatching { audioManager?.unregisterAudioDeviceCallback(cb) }
        }
        audioEffects.release()
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
