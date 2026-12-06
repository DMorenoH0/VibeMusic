package com.vibemusic.app.data.provider

import com.vibemusic.app.data.model.Track

/**
 * What a provider can actually do. Capabilities are declared, never inferred
 * from a successful metadata call.
 */
enum class PlaybackCapability {
    /** Full-length audio, not a short preview. */
    FULL_TRACKS,

    /** Short previews only. */
    PREVIEWS,

    /** The provider grants an explicit download for at least some tracks. */
    AUTHORIZED_DOWNLOADS,

    /** The provider can read a user's library with an authorised account. */
    ACCOUNT_SYNC,

    /** Playback happens in the provider's official player, outside our engine. */
    OFFICIAL_PLAYBACK
}

/** A resolved, ready-to-use audio location. It is never persisted as identity. */
data class PlaybackSource(
    val uri: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val expiresAtMs: Long? = null,
    val qualityLabel: String? = null,
    val isLocal: Boolean = false
) {
    val isUsable: Boolean get() = uri.isNotBlank()
}

/** One quality a provider may serve. */
data class PlaybackQuality(
    val id: String,
    val label: String,
    val bitrateKbps: Int? = null,
    val lossless: Boolean = false
)

/** An explicit permission to download one track. */
data class AuthorizedDownload(
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap()
) {
    val isUsable: Boolean get() = url.isNotBlank()
}

/**
 * Resolves a track to audio and says what may be downloaded.
 *
 * Implementations must return only locations they are allowed to serve. They
 * must not scrape, bypass gates or turn a preview into a full track.
 */
interface PlaybackProvider {

    val providerId: String

    val capabilities: Set<PlaybackCapability>

    /** Whether this provider is responsible for [track]. */
    fun supports(track: Track): Boolean

    /** The source to play now, or null when it cannot be resolved. */
    suspend fun resolve(track: Track, quality: PlaybackQuality? = null): PlaybackSource?

    /** Qualities this provider can offer for [track]. */
    fun qualityOptions(track: Track): List<PlaybackQuality> = emptyList()

    /** A download the provider explicitly authorises, or null. */
    fun authorizedDownload(track: Track): AuthorizedDownload? = null
}
