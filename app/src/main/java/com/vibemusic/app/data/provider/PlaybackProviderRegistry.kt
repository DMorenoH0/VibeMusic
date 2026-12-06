package com.vibemusic.app.data.provider

import com.vibemusic.app.data.model.Track

/**
 * Single place that maps a track to the [PlaybackProvider] responsible for it.
 * The engine asks this registry, so it never branches on a provider name.
 */
class PlaybackProviderRegistry(
    providers: List<PlaybackProvider>
) {

    val providers: List<PlaybackProvider> = providers

    fun providerFor(track: Track): PlaybackProvider? =
        providers.firstOrNull { it.supports(track) }

    suspend fun resolve(
        track: Track,
        quality: PlaybackQuality? = null
    ): PlaybackSource? = providerFor(track)?.resolve(track, quality)

    fun authorizedDownload(track: Track): AuthorizedDownload? =
        providerFor(track)?.authorizedDownload(track)

    companion object {
        /** The providers available in the current, authorised catalogue. */
        fun default(): PlaybackProviderRegistry = PlaybackProviderRegistry(
            listOf(
                AudiusPlaybackProvider(),
                LocalPlaybackProvider()
            )
        )
    }
}
