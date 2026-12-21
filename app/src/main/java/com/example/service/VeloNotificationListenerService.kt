package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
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
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class VeloNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: VeloPreferencesRepository
    private var sessionManager: MediaSessionManager? = null
    private var componentName: ComponentName? = null

    private var activeController: MediaController? = null
    private var currentConfig = LinkConfig()
    private var progressJob: Job? = null
    private var artFetchJob: Job? = null
    private var skipResyncJob: Job? = null

    @Volatile
    private var lastSentArtTrackKey: String? = null

    @Volatile
    private var cachedArtTrackKey: String? = null

    @Volatile
    private var cachedArtBase64: String? = null

    @Volatile
    private var inFlightArtKey: String? = null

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

        registerHubHooks()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        registerHubHooks()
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
        artFetchJob?.cancel()
        skipResyncJob?.cancel()
        unregisterSessionListener()
        detachController()
        VeloLinkHub.activeMediaCommandHandler = null
        VeloLinkHub.onConnectedMediaTrigger = null
        VeloLinkHub.onTrackSkipTrigger = null
        scope.cancel()
        super.onDestroy()
    }

    private fun registerHubHooks() {
        VeloLinkHub.activeMediaCommandHandler = { action, value ->
            handleRemoteMediaCommand(action, value)
        }
        VeloLinkHub.onConnectedMediaTrigger = {
            pushCurrentMedia(forceIncludeArt = true)
        }
        VeloLinkHub.onTrackSkipTrigger = {
            onTrackSkippedScheduleResync()
        }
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

    private fun clearArtCache() {
        lastSentArtTrackKey = null
        cachedArtTrackKey = null
        cachedArtBase64 = null
        inFlightArtKey = null
        artFetchJob?.cancel()
    }

    private fun onTrackSkippedScheduleResync() {
        clearArtCache()
        skipResyncJob?.cancel()
        skipResyncJob = scope.launch {
            val delaysMs = listOf(350L, 900L, 1800L)
            var elapsed = 0L
            for (target in delaysMs) {
                val wait = (target - elapsed).coerceAtLeast(0L)
                delay(wait)
                elapsed = target
                if (currentConfig.sendMedia) {
                    pushCurrentMedia(forceIncludeArt = true)
                }
            }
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
        val artAlreadySentForTrack = trackKey == lastSentArtTrackKey && !cachedArtBase64.isNullOrEmpty()
        val needArt = forceIncludeArt || !artAlreadySentForTrack

        var artToSend: String? = null
        if (needArt) {
            if (trackKey == cachedArtTrackKey && !cachedArtBase64.isNullOrEmpty()) {
                artToSend = cachedArtBase64
            } else {
                val embeddedBitmap: Bitmap? = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                val encodedEmbedded = embeddedBitmap?.let {
                    VeloProtocol.encodeCompactAlbumArt(
                        it,
                        maxDimPx = VeloProtocol.ALBUM_ART_MAX_DIM_PX,
                        quality = VeloProtocol.ALBUM_ART_JPEG_QUALITY
                    )
                }
                if (!encodedEmbedded.isNullOrEmpty()) {
                    cachedArtTrackKey = trackKey
                    cachedArtBase64 = encodedEmbedded
                    artToSend = encodedEmbedded
                } else {
                    val uriCandidate = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
                        ?.takeIf { it.isNotBlank() }
                        ?: metadata?.getString(MediaMetadata.METADATA_KEY_ART_URI)
                            ?.takeIf { it.isNotBlank() }
                        ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
                            ?.takeIf { it.isNotBlank() }
                    if (uriCandidate != null && inFlightArtKey != "$trackKey|$uriCandidate") {
                        fetchArtworkAsync(trackKey, uriCandidate, title, artist, album, posMs, durationMs, isPlaying, speed, source)
                    }
                }
            }
        }

        // Only mark lastSentArtTrackKey when we actually have and send a non-null Base64 JPEG
        val sent = VeloLinkHub.enqueueSend(
            VeloProtocol.encodeMedia(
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
        )
        if (sent && !artToSend.isNullOrEmpty()) {
            lastSentArtTrackKey = trackKey
        }
    }

    private fun fetchArtworkAsync(
        trackKey: String,
        artUriString: String,
        title: String,
        artist: String,
        album: String,
        posMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        speed: Float,
        source: String
    ) {
        val fetchToken = "$trackKey|$artUriString"
        inFlightArtKey = fetchToken
        artFetchJob?.cancel()
        artFetchJob = scope.launch {
            try {
                val bitmap = loadBitmapFromUri(artUriString)
                val b64 = bitmap?.let {
                    val encoded = VeloProtocol.encodeCompactAlbumArt(
                        it,
                        maxDimPx = VeloProtocol.ALBUM_ART_MAX_DIM_PX,
                        quality = VeloProtocol.ALBUM_ART_JPEG_QUALITY
                    )
                    it.recycle()
                    encoded
                }
                if (inFlightArtKey != fetchToken) return@launch
                if (!b64.isNullOrEmpty() && currentConfig.sendMedia) {
                    cachedArtTrackKey = trackKey
                    cachedArtBase64 = b64
                    val latestController = activeController
                    val latestMeta = latestController?.metadata
                    val latestPlayback = latestController?.playbackState
                    val curTitle = latestMeta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                        ?: latestMeta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                        ?: title
                    val curArtist = latestMeta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                        ?: latestMeta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                        ?: latestMeta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                        ?: artist
                    val curAlbum = latestMeta?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: album
                    val curDur = latestMeta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: durationMs
                    val curPlaying = latestPlayback?.state == PlaybackState.STATE_PLAYING
                    val curSpeed = latestPlayback?.playbackSpeed?.takeIf { it > 0f } ?: speed
                    val curPos = if (latestPlayback != null) computeCurrentPosition(latestPlayback, curDur) else posMs
                    val curTrackKey = "${latestController?.packageName ?: source}|$curTitle|$curArtist|$curAlbum"

                    if (curTrackKey == trackKey) {
                        val sent = VeloLinkHub.enqueueSend(
                            VeloProtocol.encodeMedia(
                                title = curTitle,
                                artist = curArtist,
                                album = curAlbum,
                                positionMs = curPos,
                                durationMs = curDur,
                                isPlaying = curPlaying,
                                speed = curSpeed,
                                source = source,
                                artBase64 = b64
                            )
                        )
                        if (sent) {
                            lastSentArtTrackKey = trackKey
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                if (inFlightArtKey == fetchToken) {
                    inFlightArtKey = null
                }
            }
        }
    }

    private fun loadBitmapFromUri(uriString: String): Bitmap? {
        return try {
            val uri = Uri.parse(uriString)
            val scheme = uri.scheme?.lowercase().orEmpty()
            val stream: InputStream? = when (scheme) {
                "http", "https" -> {
                    val conn = (URL(uriString).openConnection() as? HttpURLConnection) ?: return null
                    conn.connectTimeout = 4000
                    conn.readTimeout = 4500
                    conn.instanceFollowRedirects = true
                    conn.connect()
                    if (conn.responseCode in 200..299) conn.inputStream else null
                }
                "content" -> contentResolver.openInputStream(uri)
                "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
                else -> null
            }
            stream?.use { input ->
                val bytes = readBytesLimited(input, MAX_ART_DOWNLOAD_BYTES) ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxSide / sample > VeloProtocol.ALBUM_ART_MAX_DIM_PX * 2) sample *= 2
                BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readBytesLimited(input: InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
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
                    clearArtCache()
                    controls.skipToNext()
                    onTrackSkippedScheduleResync()
                    true
                }
                "prev" -> {
                    clearArtCache()
                    controls.skipToPrevious()
                    onTrackSkippedScheduleResync()
                    true
                }
                "rw10", "rewind_10" -> {
                    controls.seekTo((currentPos - 10_000L).coerceAtLeast(0L))
                    true
                }
                "fw10", "forward_10" -> {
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
        private const val MAX_ART_DOWNLOAD_BYTES = 5 * 1024 * 1024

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
