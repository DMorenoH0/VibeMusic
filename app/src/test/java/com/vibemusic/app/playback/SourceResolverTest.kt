package com.vibemusic.app.playback

import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource
import com.vibemusic.app.data.provider.PlaybackCapability
import com.vibemusic.app.data.provider.PlaybackProvider
import com.vibemusic.app.data.provider.PlaybackProviderRegistry
import com.vibemusic.app.data.provider.PlaybackQuality
import com.vibemusic.app.data.provider.PlaybackSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceResolverTest {

    private var now = 1_000L

    private fun track(
        id: String = "audius:track:abc",
        uri: String = "https://api.audius.co/v1/tracks/abc/stream?app_name=VibeMusic",
        source: TrackSource = TrackSource.AUDIUS,
        title: String = "Song",
        artist: String = "Artist",
        album: String = "Album",
        durationMs: Long = 180_000,
        artworkUri: String? = "https://images.example/art.jpg",
        isrc: String? = "USABC1234567"
    ) = Track(
        id = id,
        uri = uri,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUri = artworkUri,
        source = source,
        isrc = isrc
    )

    private fun resolver(
        providers: List<PlaybackProvider>,
        attempts: Int = 2,
        threshold: Int = 3,
        cooldownMs: Long = 60_000L
    ) = SourceResolver(
        registry = PlaybackProviderRegistry(providers),
        clock = { now },
        maxAttempts = attempts,
        retryDelayMs = 0L,
        failureThreshold = threshold,
        cooldownMs = cooldownMs
    )

    private class FakeProvider(
        override val providerId: String = "fake",
        override val capabilities: Set<PlaybackCapability> = setOf(PlaybackCapability.FULL_TRACKS),
        private val claimed: (Track) -> Boolean = { it.source == TrackSource.AUDIUS },
        private val body: suspend (Track) -> PlaybackSource?
    ) : PlaybackProvider {

        var calls = 0
            private set

        override fun supports(track: Track): Boolean = claimed(track)

        override suspend fun resolve(track: Track, quality: PlaybackQuality?): PlaybackSource? {
            calls++
            return body(track)
        }
    }

    @Test
    fun `selects the provider that declares the track`() = runBlocking {
        val audius = FakeProvider(body = { PlaybackSource("https://api.audius.co/v1/tracks/abc/stream") })
        val local = FakeProvider(
            providerId = "local",
            claimed = { it.source == TrackSource.LOCAL },
            body = { PlaybackSource(it.uri, isLocal = true) }
        )
        val sourceResolver = resolver(listOf(audius, local))

        assertNotNull(sourceResolver.resolve(track()))
        assertNotNull(
            sourceResolver.resolve(
                track(id = "local:1", uri = "file:///tmp/a.mp3", source = TrackSource.LOCAL)
            )
        )
        assertEquals(1, audius.calls)
        assertEquals(1, local.calls)
    }

    @Test
    fun `leaves a track without a compatible provider unresolved`() = runBlocking {
        val audius = FakeProvider(body = { PlaybackSource("https://api.audius.co/v1/tracks/abc/stream") })
        val sourceResolver = resolver(listOf(audius))

        val result = sourceResolver.resolve(
            track(id = "online:1", uri = "https://example.com/p.mp3", source = TrackSource.ONLINE)
        )

        assertNull(result)
        assertEquals(0, audius.calls)
        assertFalse(sourceResolver.hasProvider(track(source = TrackSource.YOUTUBE)))
    }

    @Test
    fun `rejects blank and non secure remote sources`() = runBlocking {
        val blank = FakeProvider(body = { PlaybackSource("") })
        val insecure = FakeProvider(body = { PlaybackSource("http://example.com/a.mp3") })

        assertNull(resolver(listOf(blank)).resolve(track()))
        assertNull(resolver(listOf(insecure)).resolve(track()))
        assertEquals(2, blank.calls)
        assertEquals(2, insecure.calls)
    }

    @Test
    fun `accepts a local file only from a local provider`() = runBlocking {
        val local = FakeProvider(
            providerId = "local",
            claimed = { it.source == TrackSource.LOCAL },
            body = { PlaybackSource(it.uri, isLocal = true) }
        )
        val sourceResolver = resolver(listOf(local))
        val localTrack = track(id = "local:1", uri = "file:///tmp/a.mp3", source = TrackSource.LOCAL)

        val resolved = sourceResolver.resolve(localTrack)

        assertNotNull(resolved)
        assertEquals("file:///tmp/a.mp3", resolved!!.source.uri)
        assertTrue(resolved.source.isLocal)
    }

    @Test
    fun `caches a valid source and does not resolve twice`() = runBlocking {
        val provider = FakeProvider(body = { PlaybackSource("https://api.audius.co/v1/tracks/abc/stream") })
        val sourceResolver = resolver(listOf(provider))

        val first = sourceResolver.resolve(track())
        val second = sourceResolver.resolve(track())

        assertNotNull(first)
        assertEquals(first!!.source.uri, second!!.source.uri)
        assertEquals(1, provider.calls)
    }

    @Test
    fun `resolves again when a source expires`() = runBlocking {
        var served = 0
        val provider = FakeProvider(
            body = {
                served++
                PlaybackSource("https://api.audius.co/v1/tracks/abc/stream?v=$served", expiresAtMs = now + 100L)
            }
        )
        val sourceResolver = resolver(listOf(provider))

        val first = sourceResolver.resolve(track())
        now += 101L
        val second = sourceResolver.resolve(track())

        assertNotNull(first)
        assertNotNull(second)
        assertEquals(2, provider.calls)
        assertTrue(first!!.source.uri != second!!.source.uri)
    }

    @Test
    fun `retries a transient failure a bounded number of times`() = runBlocking {
        val provider = FakeProvider(body = { error("network down") })
        val sourceResolver = resolver(listOf(provider), attempts = 2)

        val result = sourceResolver.resolve(track())

        assertNull(result)
        assertEquals(2, provider.calls)
    }

    @Test
    fun `a failing provider is cooled down instead of retried forever`() = runBlocking {
        val provider = FakeProvider(body = { error("still down") })
        val sourceResolver = resolver(listOf(provider), attempts = 1, threshold = 2, cooldownMs = 10_000L)

        assertNull(sourceResolver.resolve(track()))
        assertEquals(1, provider.calls)

        assertNull(sourceResolver.resolve(track()))
        assertEquals(2, provider.calls)
        assertFalse(sourceResolver.canAttempt(track()))

        // While blocked, no extra call reaches the provider.
        assertNull(sourceResolver.resolve(track()))
        assertEquals(2, provider.calls)

        // After the cooldown a new probe is allowed.
        now += 10_001L
        assertTrue(sourceResolver.canAttempt(track()))
        assertNull(sourceResolver.resolve(track()))
        assertEquals(3, provider.calls)
    }

    @Test
    fun `force resolves again after a playback error`() = runBlocking {
        var served = 0
        val provider = FakeProvider(
            body = {
                served++
                if (served == 1) PlaybackSource("https://api.audius.co/v1/tracks/abc/stream")
                else PlaybackSource("https://api.audius.co/v1/tracks/abc/stream?fresh=1")
            }
        )
        val sourceResolver = resolver(listOf(provider))
        val song = track()

        val first = sourceResolver.resolve(song)
        sourceResolver.onPlaybackError(song)
        val recovered = sourceResolver.resolve(song, force = true)

        assertNotNull(first)
        assertNotNull(recovered)
        assertEquals(2, provider.calls)
        assertEquals("https://api.audius.co/v1/tracks/abc/stream?fresh=1", recovered!!.source.uri)
    }

    @Test
    fun `keeps the original identity and metadata`() = runBlocking {
        val original = track()
        val provider = FakeProvider(body = { PlaybackSource(original.uri) })
        val sourceResolver = resolver(listOf(provider))

        val resolved = sourceResolver.resolve(original)

        assertNotNull(resolved)
        assertEquals(original.id, resolved!!.trackId)
        assertEquals("fake", resolved.providerId)
        // The provider-neutral track is never mutated by resolution.
        assertEquals(original, sourceResolver.materialize(original))
    }

    @Test
    fun `materialize applies a cached source without new work`() = runBlocking {
        val provider = FakeProvider(body = { PlaybackSource("https://cdn.example/fresh.mp3") })
        val sourceResolver = resolver(listOf(provider))
        val original = track()

        assertSame(original, sourceResolver.materialize(original))
        sourceResolver.resolve(original)
        val materialized = sourceResolver.materialize(original)

        assertEquals("https://cdn.example/fresh.mp3", materialized.uri)
        assertEquals(original.id, materialized.id)
        assertEquals(original.title, materialized.title)
        assertEquals(original.source, materialized.source)
        assertEquals(1, provider.calls)
    }

    @Test
    fun `default registry resolves audius and local without changing their source`() = runBlocking {
        val sourceResolver = SourceResolver(PlaybackProviderRegistry.default(), clock = { now })

        val audius = track()
        val local = track(id = "local:1", uri = "file:///tmp/a.mp3", source = TrackSource.LOCAL)

        assertEquals(audius.uri, sourceResolver.resolve(audius)!!.source.uri)
        assertEquals(local.uri, sourceResolver.resolve(local)!!.source.uri)
        assertTrue(sourceResolver.resolve(local)!!.source.isLocal)
    }

    @Test
    fun `a recovered source must still be valid`() = runBlocking {
        val provider = FakeProvider(body = { PlaybackSource("ftp://example.com/a.mp3") })
        val sourceResolver = resolver(listOf(provider))

        assertNull(sourceResolver.resolve(track()))
        assertNull(sourceResolver.cachedSource(track()))
    }
}
