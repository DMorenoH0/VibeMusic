package com.vibemusic.app.playback

import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.provider.PlaybackProvider
import com.vibemusic.app.data.provider.PlaybackProviderRegistry
import com.vibemusic.app.data.provider.PlaybackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** A source resolved for one track identity at one point in time. */
data class ResolvedSource(
    val trackId: String,
    val providerId: String,
    val source: PlaybackSource,
    val resolvedAtMs: Long
) {
    fun isExpired(nowMs: Long): Boolean =
        source.expiresAtMs?.let { nowMs >= it } ?: false
}

/**
 * The only place that turns a [Track] into a playable [PlaybackSource].
 *
 * It sits between [PlayerController] and the [PlaybackProviderRegistry], so the
 * player never needs to know whether a song comes from Audius, a local file or
 * a future provider. Resolution is lazy: nothing is requested until playback
 * actually needs a source.
 *
 * Safety rules:
 * - only the provider that declares the track is asked;
 * - the provider must return a valid, scheme-appropriate source;
 * - failures are retried a bounded number of times and then cooled down, so a
 *   broken provider cannot create an infinite retry loop;
 * - expired or failed sources are discarded and resolved again on demand.
 */
class SourceResolver(
    private val registry: PlaybackProviderRegistry,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxAttempts: Int = 2,
    private val retryDelayMs: Long = 150L,
    private val failureThreshold: Int = 3,
    private val cooldownMs: Long = 60_000L
) {

    private val cache = ConcurrentHashMap<String, ResolvedSource>()
    private val failures = ConcurrentHashMap<String, Int>()
    private val blockedUntil = ConcurrentHashMap<String, Long>()

    fun key(track: Track): String = "${track.source.name}:${track.id}"

    fun providerFor(track: Track): PlaybackProvider? = registry.providerFor(track)

    fun hasProvider(track: Track): Boolean = providerFor(track) != null

    /** Cached source that is still valid, or null. Never performs I/O. */
    fun cachedSource(track: Track, nowMs: Long = clock()): PlaybackSource? {
        val key = key(track)
        val entry = cache[key] ?: return null
        if (entry.isExpired(nowMs)) {
            cache.remove(key)
            return null
        }
        return entry.source
    }

    /** Returns the track with a cached source applied, or the track unchanged. */
    fun materialize(track: Track): Track {
        val cached = cachedSource(track) ?: return track
        return if (cached.uri == track.uri) track else track.copy(uri = cached.uri)
    }

    /**
     * Resolves [track] with its provider.
     *
     * @param force bypasses the cache and the failure cooldown. It is used only
     *   after a playback error or an explicit user retry, never on the normal
     *   playback path.
     */
    suspend fun resolve(track: Track, force: Boolean = false): ResolvedSource? {
        val key = key(track)
        if (!force) {
            cachedSource(track)?.let { source ->
                return ResolvedSource(
                    trackId = track.id,
                    providerId = providerFor(track)?.providerId.orEmpty(),
                    source = source,
                    resolvedAtMs = clock()
                )
            }
            // A provider that failed repeatedly is given a quiet period instead
            // of being hammered on every transition.
            val blocked = blockedUntil[key] ?: 0L
            if (blocked > clock()) return null
        }

        val provider = providerFor(track) ?: return null
        var lastFailure: Throwable? = null

        repeat(maxAttempts) { attempt ->
            val source = try {
                withContext(Dispatchers.IO) { provider.resolve(track) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                lastFailure = failure
                null
            }

            if (source != null && isValid(track, source)) {
                val entry = ResolvedSource(
                    trackId = track.id,
                    providerId = provider.providerId,
                    source = source,
                    resolvedAtMs = clock()
                )
                cache[key] = entry
                failures.remove(key)
                blockedUntil.remove(key)
                return entry
            }

            if (attempt < maxAttempts - 1 && retryDelayMs > 0) {
                delay(retryDelayMs)
            }
        }

        if (lastFailure != null || providerFor(track) != null) {
            registerFailure(key)
        }
        return null
    }

    /** Drops the cached source for [track] without counting a failure. */
    fun invalidate(track: Track) {
        cache.remove(key(track))
    }

    /**
     * Called when Media3 reports a playback error. The cached source is
     * discarded and the failure is counted, so [resolve] can try again with a
     * fresh URL but cannot loop forever.
     */
    fun onPlaybackError(track: Track) {
        invalidate(track)
        registerFailure(key(track))
    }

    /** True while the provider is not in a cooldown period. */
    fun canAttempt(track: Track): Boolean =
        (blockedUntil[key(track)] ?: 0L) <= clock()

    /** Clears all cached sources and failure counters. */
    fun clear() {
        cache.clear()
        failures.clear()
        blockedUntil.clear()
    }

    /**
     * A source is usable only when its scheme matches its nature. Local files
     * must be file/content resources; remote sources must be HTTPS. This keeps
     * a buggy provider from handing Media3 an arbitrary or downgraded URL.
     */
    fun isValid(track: Track, source: PlaybackSource): Boolean {
        if (!source.isUsable) return false
        val scheme = schemeOf(source.uri)
        return if (source.isLocal) {
            scheme in LOCAL_SCHEMES
        } else {
            scheme == "https"
        }
    }

    private fun registerFailure(key: String) {
        val count = (failures[key] ?: 0) + 1
        failures[key] = count
        if (count >= failureThreshold) {
            blockedUntil[key] = clock() + cooldownMs
        }
    }

    private fun schemeOf(uri: String): String =
        uri.substringBefore(':', "").trim().lowercase()

    private companion object {
        val LOCAL_SCHEMES = setOf("file", "content", "android.resource")
    }
}
