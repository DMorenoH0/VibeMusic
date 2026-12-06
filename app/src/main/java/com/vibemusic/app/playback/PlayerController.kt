package com.vibemusic.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource
import com.vibemusic.app.data.provider.PlaybackProviderRegistry
import com.vibemusic.app.data.provider.PlaybackSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val mediaId: String? = null,
    val uri: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUri: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val volume: Float = 1f,
    val speed: Float = 1f,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val error: String? = null
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

data class QueueItem(
    val index: Int,
    val mediaId: String?,
    val title: String,
    val artist: String,
    val artworkUri: String?,
    val durationMs: Long
)

/**
 * Single process-wide connection to the Media3 session hosted by
 * [MusicPlaybackService]. The UI observes this object; playback itself keeps
 * running when the activity is destroyed.
 */
object PlayerController {

    private const val EXTRA_SOURCE = "vibe.source"
    private const val EXTRA_GENRE = "vibe.genre"
    private const val EXTRA_DOWNLOAD_URL = "vibe.downloadUrl"
    private const val EXTRA_DOWNLOAD_BLOCKED = "vibe.downloadBlockedReason"
    private const val EXTRA_ISRC = "vibe.isrc"
    private const val EXTRA_ORIGINAL_URI = "vibe.originalUri"
    private const val SESSION_SAVE_INTERVAL_MS = 4_000L
    private const val MAX_RECOVERY_ATTEMPTS = 2
    private const val RECOVERY_WINDOW_MS = 60_000L

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var ticker: Job? = null

    private var sessionStore: PlaybackSessionStore? = null
    private var lastSessionSave = 0L
    private var lastPersistedMediaId: String? = null
    private var restoring = false

    /**
     * Central resolution point. The controller only sees playable sources; it
     * never imports Audius, the local library or any concrete provider.
     */
    private val resolver = SourceResolver(PlaybackProviderRegistry.default())

    /** Guards against a slow resolution overwriting a newer play request. */
    private var playGeneration = 0L

    private val recoveryAttempts = HashMap<String, Int>()
    private val recoveryWindowStart = HashMap<String, Long>()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
    val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncState(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Resolve only the upcoming item. The current audio is never
            // replaced while it is playing.
            warmUpcoming()
        }

        override fun onPlayerError(error: PlaybackException) {
            recoverOrReport(error)
        }
    }

    fun connect(context: Context) {
        appContext = context.applicationContext
        if (controller != null || controllerFuture != null) return
        sessionStore = PlaybackSessionStore(appContext)

        val token = SessionToken(
            appContext,
            ComponentName(appContext, MusicPlaybackService::class.java)
        )
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val mediaController = future.get()
                controller = mediaController
                mediaController.addListener(listener)
                _state.update { it.copy(connected = true, error = null) }
                syncState(mediaController)
                restoreSession(mediaController)
                startTicker()
            } catch (e: Exception) {
                controllerFuture = null
                _state.update {
                    it.copy(
                        connected = false,
                        error = "No se pudo iniciar el reproductor: ${e.message ?: "error desconocido"}"
                    )
                }
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    fun retryConnection() {
        val existing = controller
        if (existing != null) {
            _state.update { it.copy(error = null) }
            if (existing.mediaItemCount > 0) {
                val track = existing.currentMediaItem?.let(::trackOf)
                if (track != null && resolver.hasProvider(track)) {
                    // The user explicitly asked again: forget the previous
                    // failure and resolve a fresh source before preparing.
                    recoveryAttempts.remove(track.id)
                    recoveryWindowStart.remove(track.id)
                    resolver.invalidate(track)
                    val position = existing.currentPosition.coerceAtLeast(0)
                    scope.launch {
                        val resolved = resolver.resolve(track, force = true)
                        val live = controller ?: return@launch
                        if (resolved == null) {
                            _state.update {
                                it.copy(error = "No se pudo resolver la fuente de esta canción.")
                            }
                            return@launch
                        }
                        val index = live.currentMediaItemIndex
                        live.replaceMediaItem(index, mediaItemFor(track, resolved.source))
                        live.seekTo(index, position)
                        live.prepare()
                        live.play()
                    }
                } else {
                    existing.prepare()
                    existing.play()
                }
            }
            return
        }
        controllerFuture = null
        connect(appContext)
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val player = controller
                if (player != null && player.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = player.currentPosition.coerceAtLeast(0),
                            durationMs = player.duration.takeIf { d -> d > 0 } ?: it.durationMs,
                            bufferedMs = player.bufferedPosition.coerceAtLeast(0)
                        )
                    }
                }
                if (player != null) persistSession()
                delay(500)
            }
        }
    }

    private fun syncState(player: Player?) {
        if (player == null) return
        val metadata = player.currentMediaItem?.mediaMetadata
        val duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        _state.update {
            it.copy(
                connected = true,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                mediaId = player.currentMediaItem?.mediaId,
                uri = player.currentMediaItem?.localConfiguration?.uri?.toString(),
                title = metadata?.title?.toString().orEmpty(),
                artist = metadata?.artist?.toString().orEmpty(),
                album = metadata?.albumTitle?.toString().orEmpty(),
                artworkUri = metadata?.artworkUri?.toString(),
                positionMs = player.currentPosition.coerceAtLeast(0),
                durationMs = duration,
                bufferedMs = player.bufferedPosition.coerceAtLeast(0),
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                volume = player.volume,
                speed = player.playbackParameters.speed,
                hasNext = player.hasNextMediaItem(),
                hasPrevious = player.hasPreviousMediaItem()
            )
        }
        refreshQueue(player)
        val mediaId = player.currentMediaItem?.mediaId
        val force = mediaId != lastPersistedMediaId || !player.isPlaying
        lastPersistedMediaId = mediaId
        persistSession(force = force)
    }

    private fun refreshQueue(player: Player) {
        val items = ArrayList<QueueItem>(player.mediaItemCount)
        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            val metadata = item.mediaMetadata
            items += QueueItem(
                index = i,
                mediaId = item.mediaId,
                title = metadata.title?.toString().orEmpty(),
                artist = metadata.artist?.toString().orEmpty(),
                artworkUri = metadata.artworkUri?.toString(),
                durationMs = 0L
            )
        }
        _queue.value = items
    }

    private fun toMediaItem(track: Track, source: PlaybackSource? = null): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_SOURCE, track.source.name)
            // The provider source can expire; the original URI is the only
            // identity that may be persisted or restored.
            putString(EXTRA_ORIGINAL_URI, track.uri)
            track.genre?.let { putString(EXTRA_GENRE, it) }
            track.downloadUrl?.let { putString(EXTRA_DOWNLOAD_URL, it) }
            track.downloadBlockedReason?.let { putString(EXTRA_DOWNLOAD_BLOCKED, it) }
            track.isrc?.let { putString(EXTRA_ISRC, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setDurationMs(track.durationMs.takeIf { it > 0 })
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(extras)
            .apply { track.artworkUri?.let { setArtworkUri(Uri.parse(it)) } }
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(source?.uri ?: track.uri)
            .setMediaMetadata(metadata)
            .build()
    }

    /** Applies an already cached source, without performing any network work. */
    private fun mediaItemFor(track: Track, source: PlaybackSource? = null): MediaItem =
        toMediaItem(track, source ?: resolver.cachedSource(track))

    /** Rebuilds the track identity from a queue item, preferring the original URI. */
    private fun trackOf(item: MediaItem): Track {
        val metadata = item.mediaMetadata
        val extras = metadata.extras
        val resolvedUri = item.localConfiguration?.uri?.toString().orEmpty()
        val originalUri = extras?.getString(EXTRA_ORIGINAL_URI)
            ?.takeIf { it.isNotBlank() }
            ?: resolvedUri
        return Track(
            id = item.mediaId,
            uri = originalUri,
            title = metadata.title?.toString().orEmpty().ifBlank { "Pista sin título" },
            artist = metadata.artist?.toString().orEmpty(),
            album = metadata.albumTitle?.toString().orEmpty(),
            durationMs = metadata.durationMs?.takeIf { it > 0 } ?: 0L,
            artworkUri = metadata.artworkUri?.toString(),
            source = sourceOf(item),
            genre = extras?.getString(EXTRA_GENRE),
            downloadUrl = extras?.getString(EXTRA_DOWNLOAD_URL),
            downloadBlockedReason = extras?.getString(EXTRA_DOWNLOAD_BLOCKED),
            isrc = extras?.getString(EXTRA_ISRC)
        )
    }

    /**
     * Brings back the last queue after a cold start. Playback stays paused
     * until the user asks for it, exactly like a music app should.
     */
    private fun restoreSession(player: MediaController) {
        if (player.mediaItemCount > 0) return
        val snapshot = sessionStore?.load() ?: return
        val playable = snapshot.tracks.filter {
            it.uri.isNotBlank() &&
                it.source != TrackSource.ONLINE &&
                it.source != TrackSource.YOUTUBE
        }
        if (playable.isEmpty()) {
            sessionStore?.clear()
            return
        }
        val currentId = snapshot.tracks.getOrNull(snapshot.index)?.id
        val index = playable.indexOfFirst { it.id == currentId }.takeIf { it >= 0 } ?: 0
        restoring = true
        try {
            player.setMediaItems(playable.map(::mediaItemFor), index, snapshot.positionMs)
            player.setPlaybackSpeed(snapshot.speed)
            player.shuffleModeEnabled = snapshot.shuffle
            player.repeatMode = snapshot.repeatMode
            player.prepare()
            player.pause()
        } finally {
            restoring = false
        }
        _state.update { it.copy(speed = snapshot.speed) }
        lastPersistedMediaId = playable.getOrNull(index)?.id
    }

    private fun persistSession(force: Boolean = false) {
        if (restoring) return
        val player = controller ?: return
        val store = sessionStore ?: return
        if (player.mediaItemCount == 0) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSessionSave < SESSION_SAVE_INTERVAL_MS) return
        val tracks = (0 until player.mediaItemCount).mapNotNull { index ->
            val item = player.getMediaItemAt(index)
            if (item.localConfiguration?.uri?.toString().isNullOrBlank()) {
                return@mapNotNull null
            }
            trackOf(item)
        }
        if (tracks.isEmpty()) return
        val currentId = player.currentMediaItem?.mediaId
        val index = tracks.indexOfFirst { it.id == currentId }.takeIf { it >= 0 } ?: 0
        store.save(
            PlaybackSnapshot(
                tracks = tracks,
                index = index,
                positionMs = player.currentPosition.coerceAtLeast(0),
                speed = player.playbackParameters.speed.coerceIn(0.5f, 2f),
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode
            )
        )
        lastSessionSave = now
    }

    private fun sourceOf(item: MediaItem): TrackSource {
        val name = item.mediaMetadata.extras?.getString(EXTRA_SOURCE)
        TrackSource.entries.firstOrNull { it.name == name }?.let { return it }
        return when {
            item.mediaId.startsWith("audius:") -> TrackSource.AUDIUS
            item.localConfiguration?.uri?.scheme == "file" -> TrackSource.DOWNLOAD
            else -> TrackSource.LOCAL
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int) {
        val player = controller ?: run {
            _state.update { it.copy(error = "El reproductor aún se está iniciando. Inténtalo de nuevo.") }
            return
        }
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        // A new queue replaces the failed item: drop the previous error so the
        // player UI does not show a stale "file unavailable" banner.
        _state.update { it.copy(error = null) }
        val generation = ++playGeneration
        val start = tracks[safeIndex]
        // A deliberate new play request gives this track a fresh recovery
        // budget, even if an earlier session exhausted it.
        recoveryAttempts.remove(start.id)
        recoveryWindowStart.remove(start.id)

        if (!resolver.hasProvider(start)) {
            applyQueue(player, tracks, safeIndex, generation)
            return
        }

        // Lazy resolution: only the track that is about to play is resolved
        // now. The rest of the queue keeps its stored identity.
        scope.launch {
            val resolved = resolver.resolve(start)
            if (generation != playGeneration) return@launch
            val live = controller ?: return@launch
            applyQueue(live, tracks, safeIndex, generation, resolved?.source)
        }
    }

    private fun applyQueue(
        player: MediaController,
        tracks: List<Track>,
        startIndex: Int,
        generation: Long,
        startSource: PlaybackSource? = null
    ) {
        if (generation != playGeneration) return
        val items = tracks.mapIndexed { index, track ->
            if (index == startIndex) mediaItemFor(track, startSource)
            else mediaItemFor(track)
        }
        player.setMediaItems(items, startIndex, 0L)
        player.prepare()
        player.play()
    }

    /**
     * Resolves the next queue item before ExoPlayer reaches it. The current
     * item is left untouched, so warm-up can never interrupt playback.
     */
    private fun warmUpcoming() {
        val player = controller ?: return
        val nextIndex = player.currentMediaItemIndex + 1
        if (nextIndex !in 0 until player.mediaItemCount) return
        val item = player.getMediaItemAt(nextIndex)
        val track = trackOf(item)
        if (!resolver.hasProvider(track)) return

        scope.launch {
            val resolved = resolver.resolve(track) ?: return@launch
            val live = controller ?: return@launch
            // The queue may have changed while the source was resolving.
            if (live.currentMediaItemIndex + 1 != nextIndex) return@launch
            if (nextIndex >= live.mediaItemCount) return@launch
            if (live.getMediaItemAt(nextIndex).mediaId != item.mediaId) return@launch
            if (resolved.source.uri == item.localConfiguration?.uri?.toString()) return@launch
            live.replaceMediaItem(nextIndex, mediaItemFor(track, resolved.source))
        }
    }

    /**
     * One controlled recovery per Media3 error. The source is resolved again
     * with the same provider, the position is preserved and playback resumes.
     * After [MAX_RECOVERY_ATTEMPTS] the error is reported and the user decides;
     * the queue is never silently skipped.
     */
    private fun recoverOrReport(error: PlaybackException) {
        val player = controller
        val track = player?.currentMediaItem?.let(::trackOf)
        if (player == null || track == null || !resolver.hasProvider(track)) {
            _state.update { it.copy(error = friendlyError(error)) }
            return
        }

        val mediaId = track.id
        val now = System.currentTimeMillis()
        val windowStart = recoveryWindowStart[mediaId]
        if (windowStart == null || now - windowStart >= RECOVERY_WINDOW_MS) {
            // New window: the previous burst of errors no longer counts.
            recoveryAttempts.remove(mediaId)
            recoveryWindowStart[mediaId] = now
        }
        val attempts = recoveryAttempts[mediaId] ?: 0
        if (attempts >= MAX_RECOVERY_ATTEMPTS) {
            _state.update { it.copy(error = friendlyError(error)) }
            return
        }

        recoveryAttempts[mediaId] = attempts + 1
        resolver.onPlaybackError(track)
        val position = player.currentPosition.coerceAtLeast(0)
        val index = player.currentMediaItemIndex

        scope.launch {
            val resolved = resolver.resolve(track, force = true)
            val live = controller ?: return@launch
            if (resolved == null) {
                _state.update { it.copy(error = friendlyError(error)) }
                return@launch
            }
            if (live.currentMediaItem?.mediaId != mediaId) return@launch
            if (index !in 0 until live.mediaItemCount) return@launch
            live.replaceMediaItem(index, mediaItemFor(track, resolved.source))
            live.seekTo(index, position)
            live.prepare()
            live.play()
            _state.update { it.copy(error = null) }
        }
    }

    fun playTrack(track: Track, queue: List<Track> = listOf(track)) {
        val index = queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
        playQueue(if (queue.any { it.id == track.id }) queue else listOf(track), index)
    }

    fun togglePlayPause() {
        val player = controller ?: return
        when {
            player.playbackState == Player.STATE_IDLE -> {
                if (player.mediaItemCount > 0) {
                    player.prepare()
                    player.play()
                }
            }
            player.isPlaying -> player.pause()
            else -> player.play()
        }
    }

    fun next() {
        val player = controller ?: return
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
    }

    fun previous() {
        val player = controller ?: return
        if (player.currentPosition > 4_000L) {
            player.seekTo(0)
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0)
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0)) }
    }

    fun seekToFraction(fraction: Float) {
        val player = controller ?: return
        val duration = player.duration.takeIf { it > 0 } ?: return
        seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    fun setVolume(volume: Float) {
        controller?.volume = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = volume.coerceIn(0f, 1f)) }
    }

    /**
     * Changes the tempo without changing pitch, so podcasts and slow songs
     * stay intelligible. The range is intentionally conservative.
     */
    fun setSpeed(speed: Float) {
        val player = controller ?: return
        val safe = speed.coerceIn(0.5f, 2f)
        player.setPlaybackSpeed(safe)
        _state.update { it.copy(speed = safe) }
        persistSession(force = true)
    }

    fun toggleShuffle() {
        val player = controller ?: return
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        syncState(player)
    }

    fun cycleRepeat() {
        val player = controller ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncState(player)
    }

    fun enqueue(track: Track) {
        val player = controller ?: return
        val item = mediaItemFor(track)
        val current = player.currentMediaItemIndex
        if (player.mediaItemCount == 0) {
            player.setMediaItem(item)
            player.prepare()
        } else {
            player.addMediaItem(current + 1, item)
        }
    }

    /**
     * Appends to the end of the queue without touching the current item or the
     * next song, so playback is never interrupted.
     */
    fun enqueueLast(track: Track) {
        val player = controller ?: return
        val item = mediaItemFor(track)
        if (player.mediaItemCount == 0) {
            player.setMediaItem(item)
            player.prepare()
        } else {
            player.addMediaItem(item)
        }
        syncState(player)
    }

    fun jumpTo(index: Int) {
        val player = controller ?: return
        if (index in 0 until player.mediaItemCount) {
            player.seekToDefaultPosition(index)
            player.play()
        }
    }

    fun removeFromQueue(index: Int) {
        val player = controller ?: return
        if (index in 0 until player.mediaItemCount) {
            player.removeMediaItem(index)
            syncState(player)
        }
    }

    fun stopAndClear() {
        val player = controller ?: return
        player.stop()
        player.clearMediaItems()
        sessionStore?.clear()
        lastPersistedMediaId = null
        syncState(player)
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /** Drops the saved queue without touching the running player. */
    fun clearSavedSession() {
        sessionStore?.clear()
    }

    fun release() {
        controller?.removeListener(listener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        controllerFuture = null
        ticker?.cancel()
        ticker = null
        resolver.clear()
        recoveryAttempts.clear()
        recoveryWindowStart.clear()
        playGeneration++
        _state.value = PlayerUiState()
        _queue.value = emptyList()
    }

    private fun friendlyError(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            "El archivo ya no está disponible. Vuelve a escanear la biblioteca."
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
            "Sin permiso para leer este archivo. Revisa los permisos de audio."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Sin conexión. Este contenido necesita Internet."
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
            "Formato de audio no compatible."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
            "El archivo de audio está dañado o no es válido."
        else -> "No se pudo reproducir: ${error.errorCodeName}"
    }
}

