package com.vibemusic.app.data.provider

import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource

/**
 * Local files, downloads and imported audio. These never go through a network
 * resolver and never offer a download of their own.
 */
class LocalPlaybackProvider : PlaybackProvider {

    override val providerId: String = "local"

    override val capabilities: Set<PlaybackCapability> = setOf(
        PlaybackCapability.FULL_TRACKS
    )

    override fun supports(track: Track): Boolean = when (track.source) {
        TrackSource.DEMO,
        TrackSource.LOCAL,
        TrackSource.DOWNLOAD,
        TrackSource.IMPORTED -> true

        else -> false
    }

    override suspend fun resolve(track: Track, quality: PlaybackQuality?): PlaybackSource? {
        if (!supports(track)) return null
        val uri = track.uri.trim()
        if (uri.isBlank()) return null
        return PlaybackSource(
            uri = uri,
            mimeType = null,
            qualityLabel = null,
            isLocal = true
        )
    }

    override fun qualityOptions(track: Track): List<PlaybackQuality> = emptyList()

    override fun authorizedDownload(track: Track): AuthorizedDownload? = null
}
