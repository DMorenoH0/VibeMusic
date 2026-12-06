package com.vibemusic.app.data.provider

import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource

/**
 * Audius playback: the official API endpoint is both the playable location and
 * the stable identity. Resolving it is deliberately a no-op compared with 3.2.0,
 * so introducing the provider layer cannot change how Audius sounds.
 *
 * Only URLs under the official API host are accepted. A malformed or spoofed
 * track cannot turn this provider into an open redirect.
 */
class AudiusPlaybackProvider : PlaybackProvider {

    override val providerId: String = "audius"

    override val capabilities: Set<PlaybackCapability> = setOf(
        PlaybackCapability.FULL_TRACKS,
        PlaybackCapability.AUTHORIZED_DOWNLOADS
    )

    override fun supports(track: Track): Boolean =
        track.source == TrackSource.AUDIUS

    override suspend fun resolve(track: Track, quality: PlaybackQuality?): PlaybackSource? {
        if (!supports(track)) return null
        val uri = track.uri.trim()
        if (!uri.startsWith(API_TRACKS)) return null
        return PlaybackSource(
            uri = uri,
            mimeType = "audio/mpeg",
            qualityLabel = quality?.label ?: "Original",
            isLocal = false
        )
    }

    override fun qualityOptions(track: Track): List<PlaybackQuality> =
        if (supports(track)) listOf(PlaybackQuality("original", "Original")) else emptyList()

    override fun authorizedDownload(track: Track): AuthorizedDownload? {
        if (!supports(track)) return null
        val url = track.downloadUrl?.trim().orEmpty()
        if (!url.startsWith(API_TRACKS)) return null
        return AuthorizedDownload(url = url, mimeType = "audio/mpeg")
    }

    private companion object {
        const val API_TRACKS = "https://api.audius.co/v1/tracks/"
    }
}
