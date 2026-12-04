package com.vibemusic.app.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsQueryTest {

    @Test
    fun `strips remixer prefix and bracketed suffix`() {
        assertEquals(
            "Die Young",
            LyricsQuery.title("KE\$HA - Die Young (Gaby Bau Rmix)")
        )
        assertEquals("KE\$HA", LyricsQuery.artist("KE\$HA - Die Young (Gaby Bau Rmix)", "GabyBau"))
    }

    @Test
    fun `handles a remix short from another uploader`() {
        val raw = "Bad Bunny - Baile Inolvidable (Ordonez Remix Short)"
        assertEquals("Baile Inolvidable", LyricsQuery.title(raw))
        assertEquals("Bad Bunny", LyricsQuery.artist(raw, "Crypto Ravers"))
    }

    @Test
    fun `keeps plain titles and falls back to the track artist`() {
        assertEquals("One More Time", LyricsQuery.title("One More Time"))
        assertEquals("SantoRitmo", LyricsQuery.artist("One More Time", "SantoRitmo"))
    }

    @Test
    fun `normalisation ignores case accents and punctuation`() {
        assertEquals("baile inolvidable", LyricsQuery.normalize("BAILE INoLVIDABLE"))
        assertEquals("ke ha die young", LyricsQuery.normalize("KE\$HA - Die Young!"))
    }
}
