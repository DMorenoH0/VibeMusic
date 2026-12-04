package com.vibemusic.app.playback

import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionCodecTest {

    private fun track(
        id: String,
        source: TrackSource = TrackSource.AUDIUS,
        artwork: String? = "https://img.example/$id.jpg"
    ) = Track(
        id = id,
        uri = "https://api.audius.co/v1/tracks/$id/stream?app_name=VibeMusic",
        title = "Song $id",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000L,
        artworkUri = artwork,
        source = source,
        genre = "Electronic",
        downloadUrl = "https://api.audius.co/v1/tracks/$id/download?app_name=VibeMusic",
        isrc = "USABC1234567"
    )

    @Test
    fun `round trip keeps queue, index, position and speed`() {
        val snapshot = PlaybackSnapshot(
            tracks = listOf(track("a"), track("b"), track("c")),
            index = 1,
            positionMs = 42_500L,
            speed = 1.25f,
            shuffle = true,
            repeatMode = 2
        )

        val decoded = PlaybackSessionCodec.decode(PlaybackSessionCodec.encode(snapshot))

        assertNotNull(decoded)
        decoded!!
        assertEquals(3, decoded.tracks.size)
        assertEquals("b", decoded.tracks[1].id)
        assertEquals(1, decoded.index)
        assertEquals(42_500L, decoded.positionMs)
        assertEquals(1.25f, decoded.speed, 0.0001f)
        assertTrue(decoded.shuffle)
        assertEquals(2, decoded.repeatMode)
        assertEquals("Electronic", decoded.tracks[0].genre)
        assertEquals("USABC1234567", decoded.tracks[0].isrc)
    }

    @Test
    fun `nullable metadata survives the round trip`() {
        val snapshot = PlaybackSnapshot(
            tracks = listOf(track("a", artwork = null)),
            index = 0,
            positionMs = 0L,
            speed = 1f,
            shuffle = false,
            repeatMode = 0
        )

        val decoded = PlaybackSessionCodec.decode(PlaybackSessionCodec.encode(snapshot))!!

        assertNull(decoded.tracks[0].artworkUri)
        assertFalse(decoded.shuffle)
    }

    @Test
    fun `index and speed are clamped to safe values`() {
        val raw = """
            {"version":1,"index":99,"positionMs":0,"speed":9.5,"shuffle":false,"repeatMode":0,
             "tracks":[
               {"id":"a","uri":"https://x/a","title":"A","artist":"","album":"","durationMs":0,"source":"LOCAL"},
               {"id":"b","uri":"https://x/b","title":"B","artist":"","album":"","durationMs":0,"source":"LOCAL"}
             ]}
        """.trimIndent()

        val decoded = PlaybackSessionCodec.decode(raw)!!

        assertEquals(1, decoded.index)
        assertEquals(2f, decoded.speed, 0.0001f)
    }

    @Test
    fun `broken payloads return null instead of crashing`() {
        assertNull(PlaybackSessionCodec.decode(null))
        assertNull(PlaybackSessionCodec.decode(""))
        assertNull(PlaybackSessionCodec.decode("not json"))
        assertNull(PlaybackSessionCodec.decode("{}"))
        assertNull(PlaybackSessionCodec.decode("""{"tracks":[]}"""))
        assertNull(PlaybackSessionCodec.decode("""{"tracks":[{"id":"","uri":""}]}"""))
    }

    @Test
    fun `queue length is capped`() {
        val tracks = (1..PlaybackSessionCodec.MAX_TRACKS + 10).map { track("t$it") }
        val snapshot = PlaybackSnapshot(tracks, 0, 0L, 1f, false, 0)

        val decoded = PlaybackSessionCodec.decode(PlaybackSessionCodec.encode(snapshot))!!

        assertEquals(PlaybackSessionCodec.MAX_TRACKS, decoded.tracks.size)
    }
}
