package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.example.data.VeloPreferencesRepository
import com.example.model.LinkConfig
import com.example.protocol.VeloProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class VeloNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: VeloPreferencesRepository
    private var sessionManager: MediaSessionManager? = null
    private var componentName: ComponentName? = null

    private var activeController: MediaController? = null
    private var currentConfig = LinkConfig()
    private var progressJob: Job? = null

    private var lastArtTrackKey: String? = null
    private var cachedArtBase64: String? = null
    private var lastChatSignature: String? = null
    private var lastChatTimeMs: Long = 0L

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            selectBestController(controllers.orEmpty())
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushCurrentMedia(forceIncludeArt = true)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushCurrentMedia(forceIncludeArt = false)
            restartProgressLoopIfNeeded()
        }

        override fun onSessionDestroyed() {
            refreshActiveSessions()
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = VeloPreferencesRepository(applicationContext)
        sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        componentName = ComponentName(this, VeloNotificationListenerService::class.java)

        scope.launch {
            repository.linkConfigFlow.collectLatest { cfg ->
                currentConfig = cfg
                if (!cfg.sendMedia) {
                    progressJob?.cancel()
                } else {
                    restartProgressLoopIfNeeded()
                }
            }
        }

        VeloLinkHub.activeMediaCommandHandler = { action, value ->
            handleRemoteMediaCommand(action, value)
        }
        VeloLinkHub.onConnectedMediaTrigger = {
            pushCurrentMedia(forceIncludeArt = true)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        VeloLinkHub.activeMediaCommandHandler = { action, value ->
            handleRemoteMediaCommand(action, value)
        }
        VeloLinkHub.onConnectedMediaTrigger = {
            pushCurrentMedia(forceIncludeArt = true)
        }
        registerSessionListener()
        refreshActiveSessions()
    }

    override fun onListenerDisconnected() {
        unregisterSessionListener()
        detachController()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        progressJob?.cancel()
        unregisterSessionListener()
        detachController()
        VeloLinkHub.activeMediaCommandHandler = null
        VeloLinkHub.onConnectedMediaTrigger = null
        scope.cancel()
        super.onDestroy()
    }

    private fun registerSessionListener() {
        val manager = sessionManager ?: return
        val component = componentName ?: return
        try {
            manager.removeOnActiveSessionsChangedListener(sessionsChangedListener)
            manager.addOnActiveSessionsChangedListener(sessionsChangedListener, component)
        } catch (_: SecurityException) {
        }
    }

    private fun unregisterSessionListener() {
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Exception) {
        }
    }

    private fun refreshActiveSessions() {
        val manager = sessionManager ?: return
        val component = componentName ?: return
        try {
            val controllers = manager.getActiveSessions(component).orEmpty()
            selectBestController(controllers)
        } catch (_: SecurityException) {
        }
    }

    private fun selectBestController(controllers: List<MediaController>) {
        if (controllers.isEmpty()) {
            detachController()
            return
        }
        val best = controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PAUSED ||
                it.playbackState?.state == PlaybackState.STATE_BUFFERING
        } ?: controllers.first()

        if (activeController?.sessionToken == best.sessionToken) return

        detachController()
        activeController = best
        try {
            best.registerCallback(controllerCallback)
        } catch (_: Exception) {
        }
        pushCurrentMedia(forceIncludeArt = true)
        restartProgressLoopIfNeeded()
    }

    private fun detachController() {
        try {
            activeController?.unregisterCallback(controllerCallback)
        } catch (_: Exception) {
        }
        activeController = null
        progressJob?.cancel()
    }

    private fun restartProgressLoopIfNeeded() {
        val state = activeController?.playbackState?.state
        val playing = state == PlaybackState.STATE_PLAYING
        if (playing && currentConfig.sendMedia) {
            if (progressJob?.isActive == true) return
            progressJob = scope.launch {
                while (isActive) {
                    delay(1000L)
                    if (currentConfig.sendMedia && activeController != null) {
                        pushCurrentMedia(forceIncludeArt = false)
                    }
                }
            }
        } else {
            progressJob?.cancel()
        }
    }

    private fun pushCurrentMedia(forceIncludeArt: Boolean) {
        val controller = activeController ?: return
        val metadata = controller.metadata
        val playback = controller.playbackState

        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        val isPlaying = playback?.state == PlaybackState.STATE_PLAYING
        val speed = playback?.playbackSpeed?.takeIf { it > 0f } ?: 1.0f
        val posMs = computeCurrentPosition(playback, durationMs)
        val source = controller.packageName ?: ""

        if (title.isNotBlank()) {
            val label = if (artist.isNotBlank()) "$title — $artist" else title
            VeloLinkHub.setCurrentMediaSummary(label)
        }

        if (!currentConfig.sendMedia) return

        val trackKey = "$source|$title|$artist|$album"
        val trackChanged = trackKey != lastArtTrackKey
        if (trackChanged) {
            lastArtTrackKey = trackKey
            val bitmap: Bitmap? = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            cachedArtBase64 = bitmap?.let { VeloProtocol.encodeCompactAlbumArt(it, maxDimPx = 160, quality = 68) }
        }

        val artToSend = if (forceIncludeArt || trackChanged) cachedArtBase64 else null
        val line = VeloProtocol.encodeMedia(
            title = title,
            artist = artist,
            album = album,
            positionMs = posMs,
            durationMs = durationMs,
            isPlaying = isPlaying,
            speed = speed,
            source = source,
            artBase64 = artToSend
        )
        VeloLinkHub.enqueueSend(line)
    }

    private fun computeCurrentPosition(state: PlaybackState?, durationMs: Long): Long {
        if (state == null) return 0L
        val basePos = state.position.coerceAtLeast(0L)
        val adjusted = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) {
            val elapsed = (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0L)
            basePos + (elapsed * state.playbackSpeed).toLong()
        } else {
            basePos
        }
        return if (durationMs > 0L) adjusted.coerceIn(0L, durationMs) else adjusted
    }

    private fun handleRemoteMediaCommand(action: String, value: Long): Boolean {
        if (!currentConfig.sendMedia) return false
        val controller = activeController ?: run {
            refreshActiveSessions()
            activeController
        } ?: return false
        val controls = controller.transportControls
        val duration = controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val currentPos = computeCurrentPosition(controller.playbackState, duration)

        return try {
            when (action) {
                "play_pause" -> {
                    val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
                    if (isPlaying) controls.pause() else controls.play()
                    true
                }
                "next" -> {
                    controls.skipToNext()
                    true
                }
                "prev" -> {
                    controls.skipToPrevious()
                    true
                }
                "rw10" -> {
                    controls.seekTo((currentPos - 10_000L).coerceAtLeast(0L))
                    true
                }
                "fw10" -> {
                    val target = currentPos + 10_000L
                    controls.seekTo(if (duration > 0L) target.coerceAtMost(duration) else target)
                    true
                }
                "seek" -> {
                    val target = value.coerceAtLeast(0L)
                    controls.seekTo(if (duration > 0L) target.coerceAtMost(duration) else target)
                    true
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        if (!currentConfig.sendNotifications) return

        val appKey = mapSupportedApp(statusBarNotification.packageName) ?: return
        val notification = statusBarNotification.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val sender = (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE))
            ?.toString()
            ?.trim()
            .orEmpty()
        val message = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()
            ?.trim()
            .orEmpty()

        if (sender.isEmpty() && message.isEmpty()) return

        val now = System.currentTimeMillis()
        val signature = "$appKey|$sender|$message"
        if (signature == lastChatSignature && now - lastChatTimeMs < 2000L) return
        lastChatSignature = signature
        lastChatTimeMs = now

        val msgId = statusBarNotification.key ?: "${appKey}_$now"
        val ts = if (statusBarNotification.postTime > 0L) statusBarNotification.postTime else now
        val line = VeloProtocol.encodeChat(
            id = msgId,
            app = appKey,
            sender = sender,
            message = message,
            timestampMs = ts
        )
        VeloLinkHub.setLastChatSummary("$appKey · $sender")
        VeloLinkHub.enqueueSend(line)
    }

    private fun mapSupportedApp(packageName: String?): String? = when (packageName) {
        "com.whatsapp", "com.whatsapp.w4b" -> "whatsapp"
        "com.facebook.orca" -> "messenger"
        "com.facebook.katana" -> "facebook"
        "com.facebook.lite" -> "facebook_lite"
        else -> null
    }

    companion object {
        fun isPermissionGranted(context: Context): Boolean {
            return try {
                val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
                if (enabledPackages.contains(context.packageName)) return true
                val flat = Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ) ?: return false
                flat.contains(context.packageName)
            } catch (_: Exception) {
                false
            }
        }

        fun openSettings(context: Context) {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                    putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        ComponentName(context, VeloNotificationListenerService::class.java).flattenToString()
                    )
                }
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                try {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } catch (_: Exception) {
                }
            }
        }
    }
}
