package com.vibemusic.app.playback

import android.content.Context
import com.vibemusic.app.data.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * The single playback surface the UI is allowed to use.
 *
 * [PlayerController] remains the Media3 implementation for now, but screens and
 * the view model talk to this contract instead. A second implementation (for
 * example a fake in tests or a future engine) can then replace it without
 * touching the UI. The contract deliberately keeps the existing [PlayerUiState]
 * and [QueueItem] models, so adopting it is a mechanical, behaviour-preserving
 * change rather than a new queue format.
 */
interface PlaybackEngine {

    val state: StateFlow<PlayerUiState>

    val queue: StateFlow<List<QueueItem>>

    fun connect(context: Context)

    fun retryConnection()

    fun playTrack(track: Track, queue: List<Track> = listOf(track))

    fun playQueue(tracks: List<Track>, startIndex: Int)

    fun togglePlayPause()

    fun next()

    fun previous()

    fun seekTo(positionMs: Long)

    fun seekToFraction(fraction: Float)

    fun setVolume(volume: Float)

    fun setSpeed(speed: Float)

    fun toggleShuffle()

    fun cycleRepeat()

    fun enqueue(track: Track)

    fun enqueueLast(track: Track)

    fun jumpTo(index: Int)

    fun removeFromQueue(index: Int)

    fun stopAndClear()

    fun clearError()

    fun clearSavedSession()
}
