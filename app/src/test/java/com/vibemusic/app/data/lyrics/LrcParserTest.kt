package com.vibemusic.app.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun `parses minutes seconds and hundredths`() {
        val lines = LrcParser.parse("[00:12.34]Hello\n[01:02.50]World")

        assertEquals(2, lines.size)
        assertEquals(12_340L, lines[0].atMs)
        assertEquals("Hello", lines[0].text)
        assertEquals(62_500L, lines[1].atMs)
        assertEquals("World", lines[1].text)
    }

    @Test
    fun `supports one two and three digit fractions`() {
        val lines = LrcParser.parse(
            "[00:01.5]A\n[00:02.25]B\n[00:03.125]C\n[00:04]D"
        )

        assertEquals(1_500L, lines[0].atMs)
        assertEquals(2_250L, lines[1].atMs)
        assertEquals(3_125L, lines[2].atMs)
        assertEquals(4_000L, lines[3].atMs)
    }

    @Test
    fun `a line can carry several timestamps`() {
        val lines = LrcParser.parse("[00:01.00][00:10.50]Chorus")

        assertEquals(2, lines.size)
        assertEquals(1_000L, lines[0].atMs)
        assertEquals(10_500L, lines[1].atMs)
        assertTrue(lines.all { it.text == "Chorus" })
    }

    @Test
    fun `sorts by time even when the file is out of order`() {
        val lines = LrcParser.parse("[00:20.00]Later\n[00:05.00]Earlier")

        assertEquals("Earlier", lines[0].text)
        assertEquals("Later", lines[1].text)
    }

    @Test
    fun `ignores metadata tags and empty lines`() {
        val lines = LrcParser.parse("[ar:Artist]\n[ti:Title]\n[00:01.00]\n[00:02.00]Real line")

        assertEquals(1, lines.size)
        assertEquals("Real line", lines[0].text)
    }

    @Test
    fun `empty or blank input yields no lines`() {
        assertTrue(LrcParser.parse(null).isEmpty())
        assertTrue(LrcParser.parse("").isEmpty())
        assertTrue(LrcParser.parse("   \n  ").isEmpty())
    }
}
