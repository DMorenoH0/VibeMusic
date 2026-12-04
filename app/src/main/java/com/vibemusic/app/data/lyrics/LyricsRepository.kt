package com.vibemusic.app.data.lyrics

import android.content.Context
import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.online.HttpJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.abs

/** One timed lyric line. [atMs] is -1 for unsynced plain text. */
data class LyricLine(val atMs: Long, val text: String)

data class Lyrics(
    val trackId: String,
    val lines: List<LyricLine>,
    val plain: String?,
    val synced: Boolean,
    val source: String
) {
    val isEmpty: Boolean get() = lines.isEmpty()
}

sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState
    data class Ready(val lyrics: Lyrics) : LyricsState
    data class Unavailable(val message: String) : LyricsState
}

/**
 * Parses the LRC format used by LRCLIB and most synced-lyrics sources.
 * Metadata tags such as `[ar:...]` never match the timestamp pattern, so they
 * are ignored safely.
 */
object LrcParser {

    private val timestamp = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(raw: String?): List<LyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        val lines = ArrayList<LyricLine>()
        raw.lineSequence().forEach { line ->
            val matches = timestamp.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val text = line.substring(matches.last().range.last + 1).trim()
            if (text.isEmpty()) return@forEach
            matches.forEach { match ->
                val minutes = match.groupValues[1].toLong()
                val seconds = match.groupValues[2].toLong()
                val fraction = fractionMs(match.groupValues[3])
                lines += LyricLine(minutes * 60_000L + seconds * 1_000L + fraction, text)
            }
        }
        return lines.sortedBy { it.atMs }
    }

    private fun fractionMs(raw: String): Long = when (raw.length) {
        0 -> 0L
        1 -> raw.toLong() * 100L
        2 -> raw.toLong() * 10L
        else -> raw.take(3).toLong()
    }
}

/**
 * Lyrics come from [LRCLIB](https://lrclib.net), a free and open lyrics
 * database that needs no account or API key. Requests only carry the song
 * title, artist, album and duration; nothing about the user is sent. Results
 * are cached on the device so a song is only looked up once.
 */
class LyricsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("vibe_lyrics", Context.MODE_PRIVATE)
    private val memory = object : LinkedHashMap<String, Lyrics>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics>?): Boolean =
            size > 32
    }

    fun cached(trackId: String): Lyrics? {
        memory[trackId]?.let { return it }
        val stored = prefs.getString(key(trackId), null) ?: return null
        val lyrics = decode(trackId, stored) ?: return null
        memory[trackId] = lyrics
        return lyrics
    }

    suspend fun fetch(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        cached(track.id)?.let { return@withContext it }
        if (track.title.isBlank() || track.artist.isBlank()) return@withContext null
        val result = fromGet(track) ?: fromSearch(track) ?: return@withContext null
        store(result)
        result
    }

    private fun fromGet(track: Track): Lyrics? {
        val url = buildString {
            append("https://lrclib.net/api/get?artist_name=")
            append(encode(track.artist))
            append("&track_name=")
            append(encode(track.title))
            if (track.album.isNotBlank()) {
                append("&album_name=")
                append(encode(track.album))
            }
            val seconds = track.durationMs / 1_000L
            if (seconds > 0) append("&duration=").append(seconds)
        }
        val body = runCatching { HttpJson.get(url, timeoutMs = 10_000) }.getOrNull() ?: return null
        val objectJson = runCatching { JSONObject(body) }.getOrNull() ?: return null
        return parse(objectJson, track.id, allowSynced = true)
    }

    /**
     * Search fallback for remixes and edits. The artist is taken from a
     * "Artist - Song" title when present, because the uploader on Audius is
     * often the remixer, not the original performer. A result whose length is
     * far from the recording is shown as plain text: its timestamps would
     * point at the wrong words.
     */
    private fun fromSearch(track: Track): Lyrics? {
        val title = candidateTitle(track.title)
        val artist = candidateArtist(track.title, track.artist)
        val url = buildString {
            append("https://lrclib.net/api/search?track_name=")
            append(encode(title))
            append("&artist_name=")
            append(encode(artist))
        }
        val body = runCatching { HttpJson.get(url, timeoutMs = 10_000) }.getOrNull() ?: return null
        val results = runCatching { JSONArray(body) }.getOrNull() ?: return null
        if (results.length() == 0) return null

        val wantedTitle = normalize(title)
        val wantedArtist = normalize(artist)
        val durationSec = track.durationMs / 1_000L
        var best: JSONObject? = null
        var bestScore = Long.MAX_VALUE
        var bestGapMs = 0L
        for (i in 0 until results.length()) {
            val candidate = results.optJSONObject(i) ?: continue
            val candidateTitle = normalize(candidate.optString("trackName"))
            val candidateArtist = normalize(candidate.optString("artistName"))
            if (candidateTitle.isBlank() || wantedTitle.isBlank()) continue
            val titleMatches = candidateTitle == wantedTitle ||
                candidateTitle.contains(wantedTitle) ||
                wantedTitle.contains(candidateTitle)
            val artistMatches = wantedArtist.isNotBlank() && candidateArtist.isNotBlank() &&
                (candidateArtist.contains(wantedArtist) || wantedArtist.contains(candidateArtist))
            if (!titleMatches || !artistMatches) continue
            val synced = candidate.optString("syncedLyrics").isNotBlank()
            val plain = candidate.optString("plainLyrics").isNotBlank()
            if (!synced && !plain) continue
            val candidateDuration = candidate.optLong("duration", 0L)
            val gapMs = if (durationSec > 0 && candidateDuration > 0) {
                abs(durationSec - candidateDuration) * 1_000L
            } else {
                0L
            }
            // Close durations win; a synced result is preferred at equal distance.
            val score = gapMs + if (synced) 0L else 5_000L
            if (score < bestScore) {
                bestScore = score
                best = candidate
                bestGapMs = gapMs
            }
        }
        val match = best ?: return null
        return parse(match, track.id, allowSynced = bestGapMs <= 10_000L)
    }

    private fun parse(objectJson: JSONObject, trackId: String, allowSynced: Boolean): Lyrics? {
        if (objectJson.optBoolean("instrumental", false)) {
            return Lyrics(
                trackId = trackId,
                lines = listOf(LyricLine(0L, "Instrumental")),
                plain = null,
                synced = false,
                source = "LRCLIB"
            )
        }
        val syncedRaw = objectJson.optString("syncedLyrics")
        val plainRaw = objectJson.optString("plainLyrics")
        val timed = if (allowSynced) LrcParser.parse(syncedRaw) else emptyList()
        if (timed.isNotEmpty()) {
            return Lyrics(
                trackId = trackId,
                lines = timed,
                plain = plainRaw.takeIf { it.isNotBlank() },
                synced = true,
                source = "LRCLIB"
            )
        }
        if (plainRaw.isBlank()) return null
        return Lyrics(
            trackId = trackId,
            lines = plainRaw.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { LyricLine(-1L, it) },
            plain = plainRaw,
            synced = false,
            source = "LRCLIB"
        )
    }

    /** Turns "Artist - Song (Remix)" into "Song". */
    private fun candidateTitle(raw: String): String = LyricsQuery.title(raw)

    /** The original artist when the upload title starts with "Artist - ". */
    private fun candidateArtist(rawTitle: String, fallback: String): String =
        LyricsQuery.artist(rawTitle, fallback)

    private fun normalize(value: String): String = LyricsQuery.normalize(value)

    private fun store(lyrics: Lyrics) {
        memory[lyrics.trackId] = lyrics
        val json = JSONObject().apply {
            put("synced", lyrics.synced)
            put("source", lyrics.source)
            put("plain", lyrics.plain ?: JSONObject.NULL)
            put(
                "lines",
                JSONArray().apply {
                    lyrics.lines.forEach { line ->
                        put(JSONObject().put("at", line.atMs).put("text", line.text))
                    }
                }
            )
        }
        prefs.edit().putString(key(lyrics.trackId), json.toString()).apply()
    }

    private fun decode(trackId: String, raw: String): Lyrics? = runCatching {
        val root = JSONObject(raw)
        val array = root.optJSONArray("lines") ?: return null
        val lines = ArrayList<LyricLine>(array.length())
        for (i in 0 until array.length()) {
            val line = array.optJSONObject(i) ?: continue
            val text = line.optString("text")
            if (text.isBlank()) continue
            lines += LyricLine(line.optLong("at", -1L), text)
        }
        if (lines.isEmpty()) return null
        Lyrics(
            trackId = trackId,
            lines = lines,
            plain = if (root.isNull("plain")) null else root.optString("plain"),
            synced = root.optBoolean("synced", false),
            source = root.optString("source", "LRCLIB")
        )
    }.getOrNull()

    private fun key(trackId: String): String = "track:$trackId"

    fun clear() {
        memory.clear()
        prefs.edit().clear().apply()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/**
 * Normalises catalogue titles before asking LRCLIB. Audius uploads often look
 * like "Original Artist - Song (Some Remix)", while lyrics databases index the
 * original recording.
 */
internal object LyricsQuery {

    fun title(raw: String): String {
        var title = raw
        val dash = title.lastIndexOf(" - ")
        if (dash > 0) title = title.substring(dash + 3)
        title = title.replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), " ")
        title = title.replace(Regex("""\s+-\s+.*$"""), " ")
        return title.trim().ifBlank { raw.trim() }
    }

    fun artist(rawTitle: String, fallback: String): String {
        val dash = rawTitle.lastIndexOf(" - ")
        if (dash > 0) {
            val prefix = rawTitle.substring(0, dash).trim()
            if (prefix.isNotBlank() && prefix.length <= 60) return prefix
        }
        return fallback
    }

    fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
}
