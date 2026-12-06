package com.vibemusic.app.data.provider

import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiusPlaybackProviderTest {

    private val provider = AudiusPlaybackProvider()

    private fun track(
        uri: String = "https://api.audius.co/v1/tracks/abc/stream?app_name=VibeMusic",
        downloadUrl: String? = "https://api.audius.co/v1/tracks/abc/download?app_name=VibeMusic",
        source: TrackSource = TrackSource.AUDIUS,
        blocked: String? = null
    ) = Track(
        id = "audius:track:abc",
        uri = uri,
        title = "Song",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000,
        source = source,
        downloadUrl = downloadUrl,
        downloadBlockedReason = blocked
    )

    @Test
    fun `supports only audius tracks`() {
        assertTrue(provider.supports(track()))
        assertFalse(provider.supports(track(source = TrackSource.LOCAL)))
        assertFalse(provider.supports(track(source = TrackSource.ONLINE)))
    }

    @Test
    fun `resolves the official audius stream unchanged`() = runBlocking {
        val source = provider.resolve(track())
        assertNotNull(source)
        assertEquals(
            "https://api.audius.co/v1/tracks/abc/stream?app_name=VibeMusic",
            source!!.uri
        )
        assertFalse(source.isLocal)
    }

    @Test
    fun `refuses a blank or foreign uri`() = runBlocking {
        assertNull(provider.resolve(track(uri = "")))
        assertNull(provider.resolve(track(uri = "https://example.com/audio.mp3")))
        assertNull(provider.resolve(track(uri = "file:///tmp/song.mp3")))
    }

    @Test
    fun `refuses a track from another provider`() = runBlocking {
        assertNull(provider.resolve(track(source = TrackSource.LOCAL)))
    }

    @Test
    fun `offers one declared quality`() {
        val qualities = provider.qualityOptions(track())
        assertEquals(1, qualities.size)
        assertEquals("original", qualities.first().id)
        assertTrue(provider.qualityOptions(track(source = TrackSource.LOCAL)).isEmpty())
    }

    @Test
    fun `authorises a download only with an official url`() {
        val grant = provider.authorizedDownload(track())
        assertNotNull(grant)
        assertEquals(
            "https://api.audius.co/v1/tracks/abc/download?app_name=VibeMusic",
            grant!!.url
        )

        assertNull(provider.authorizedDownload(track(downloadUrl = null)))
        assertNull(provider.authorizedDownload(track(downloadUrl = "")))
        assertNull(provider.authorizedDownload(track(downloadUrl = "https://example.com/song.mp3")))
    }

    @Test
    fun `never authorises a download for another provider`() {
        assertNull(provider.authorizedDownload(track(source = TrackSource.LOCAL)))
    }
}

class LocalPlaybackProviderTest {

    private val provider = LocalPlaybackProvider()

    private fun track(
        uri: String = "file:///storage/emulated/0/Music/song.mp3",
        source: TrackSource = TrackSource.LOCAL
    ) = Track(
        id = "local:1",
        uri = uri,
        title = "Song",
        artist = "Artist",
        album = "Album",
        durationMs = 120_000,
        source = source
    )

    @Test
    fun `supports local download import and demo`() {
        assertTrue(provider.supports(track(source = TrackSource.LOCAL)))
        assertTrue(provider.supports(track(source = TrackSource.DOWNLOAD)))
        assertTrue(provider.supports(track(source = TrackSource.IMPORTED)))
        assertTrue(provider.supports(track(source = TrackSource.DEMO)))
        assertFalse(provider.supports(track(source = TrackSource.AUDIUS)))
        assertFalse(provider.supports(track(source = TrackSource.ONLINE)))
        assertFalse(provider.supports(track(source = TrackSource.YOUTUBE)))
    }

    @Test
    fun `resolves file and content uris as local`() = runBlocking {
        val file = provider.resolve(track())
        assertNotNull(file)
        assertTrue(file!!.isLocal)
        assertEquals("file:///storage/emulated/0/Music/song.mp3", file.uri)

        val content = provider.resolve(track(uri = "content://media/external/audio/media/42"))
        assertNotNull(content)
        assertTrue(content!!.isLocal)
    }

    @Test
    fun `refuses a blank uri`() = runBlocking {
        assertNull(provider.resolve(track(uri = "")))
    }

    @Test
    fun `never offers a download of its own`() {
        assertNull(provider.authorizedDownload(track()))
        assertTrue(provider.qualityOptions(track()).isEmpty())
    }
}

class PlaybackProviderRegistryTest {

    private val registry = PlaybackProviderRegistry.default()

    private fun audius() = Track(
        id = "audius:track:abc",
        uri = "https://api.audius.co/v1/tracks/abc/stream?app_name=VibeMusic",
        title = "Song",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000,
        source = TrackSource.AUDIUS,
        downloadUrl = "https://api.audius.co/v1/tracks/abc/download?app_name=VibeMusic"
    )

    private fun local() = Track(
        id = "local:1",
        uri = "file:///tmp/song.mp3",
        title = "Song",
        artist = "Artist",
        album = "Album",
        durationMs = 120_000,
        source = TrackSource.LOCAL
    )

    @Test
    fun `selects the provider that owns the track`() {
        assertEquals("audius", registry.providerFor(audius())?.providerId)
        assertEquals("local", registry.providerFor(local())?.providerId)
    }

    @Test
    fun `leaves an unknown provider unresolved`() = runBlocking {
        val online = local().copy(
            id = "online:1",
            source = TrackSource.ONLINE,
            uri = "https://example.com/preview.mp3"
        )
        assertNull(registry.providerFor(online))
        assertNull(registry.resolve(online))
    }

    @Test
    fun `resolves through the selected provider`() = runBlocking {
        assertEquals(
            "https://api.audius.co/v1/tracks/abc/stream?app_name=VibeMusic",
            registry.resolve(audius())?.uri
        )
        assertEquals(
            "file:///tmp/song.mp3",
            registry.resolve(local())?.uri
        )
    }

    @Test
    fun `exposes only the download the provider authorises`() {
        assertNotNull(registry.authorizedDownload(audius()))
        assertNull(registry.authorizedDownload(local()))
    }
}
