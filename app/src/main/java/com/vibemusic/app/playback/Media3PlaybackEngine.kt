package com.vibemusic.app.playback

import android.content.Context
import com.vibemusic.app.data.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * Media3/ExoPlayer implementation of [PlaybackEngine].
 *
 * It does not add behaviour: every call is forwarded to [PlayerController].
 * That keeps the 3.2.0 playback path intact while the rest of the app starts
 * depending on the interface instead of the concrete object.
 */
object Media3PlaybackEngine : PlaybackEngine {

    override val state: StateFlow<PlayerUiState>
        get() = PlayerController.state

    override val queue: StateFlow<List<QueueItem>>
        get() = PlayerController.queue

    override fun connect(context: Context) = PlayerController.connect(context)

    override fun retryConnection() = PlayerController.retryConnection()

    override fun playTrack(track: Track, queue: List<Track>) =
        PlayerController.playTrack(track, queue)

    override fun playQueue(tracks: List<Track>, startIndex: Int) =
        PlayerController.playQueue(tracks, startIndex)

    override fun togglePlayPause() = PlayerController.togglePlayPause()

    override fun next() = PlayerController.next()

    override fun previous() = PlayerController.previous()

    override fun seekTo(positionMs: Long) = PlayerController.seekTo(positionMs)

    override fun seekToFraction(fraction: Float) =
        PlayerController.seekToFraction(fraction)

    override fun setVolume(volume: Float) = PlayerController.setVolume(volume)

    override fun setSpeed(speed: Float) = PlayerController.setSpeed(speed)

    override fun toggleShuffle() = PlayerController.toggleShuffle()

    override fun cycleRepeat() = PlayerController.cycleRepeat()

    override fun enqueue(track: Track) = PlayerController.enqueue(track)

    override fun enqueueLast(track: Track) = PlayerController.enqueueLast(track)

    override fun jumpTo(index: Int) = PlayerController.jumpTo(index)

    override fun removeFromQueue(index: Int) =
        PlayerController.removeFromQueue(index)

    override fun stopAndClear() = PlayerController.stopAndClear()

    override fun clearError() = PlayerController.clearError()

    override fun clearSavedSession() = PlayerController.clearSavedSession()
}
