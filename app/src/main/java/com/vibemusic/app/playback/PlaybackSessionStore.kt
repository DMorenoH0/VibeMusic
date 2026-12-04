package com.vibemusic.app.playback

import android.content.Context
import com.vibemusic.app.data.model.Track
import com.vibemusic.app.data.model.TrackSource
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything needed to put the user back where they left off. Only metadata
 * already visible in the player is stored; there are no credentials, no
 * listening history and no analytics.
 */
data class PlaybackSnapshot(
    val tracks: List<Track>,
    val index: Int,
    val positionMs: Long,
    val speed: Float,
    val shuffle: Boolean,
    val repeatMode: Int
)

/**
 * Pure JSON codec, kept separate from [PlaybackSessionStore] so it can be
 * unit-tested on the JVM without an Android context.
 */
object PlaybackSessionCodec {

    const val MAX_TRACKS = 200
    private const val VERSION = 1

    fun encode(snapshot: PlaybackSnapshot): String {
        val array = JSONArray()
        snapshot.tracks.take(MAX_TRACKS).forEach { track ->
            array.put(
                JSONObject().apply {
                    put("id", track.id)
                    put("uri", track.uri)
                    put("title", track.title)
                    put("artist", track.artist)
                    put("album", track.album)
                    put("durationMs", track.durationMs)
                    put("artworkUri", track.artworkUri ?: JSONObject.NULL)
                    put("source", track.source.name)
                    put("genre", track.genre ?: JSONObject.NULL)
                    put("downloadUrl", track.downloadUrl ?: JSONObject.NULL)
                    put("downloadBlockedReason", track.downloadBlockedReason ?: JSONObject.NULL)
                    put("isrc", track.isrc ?: JSONObject.NULL)
                }
            )
        }
        return JSONObject().apply {
            put("version", VERSION)
            put("index", snapshot.index)
            put("positionMs", snapshot.positionMs)
            put("speed", snapshot.speed.toDouble())
            put("shuffle", snapshot.shuffle)
            put("repeatMode", snapshot.repeatMode)
            put("tracks", array)
        }.toString()
    }

    fun decode(raw: String?): PlaybackSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val array = root.optJSONArray("tracks") ?: return null
            val tracks = ArrayList<Track>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val uri = item.optString("uri").takeIf { it.isNotBlank() } ?: continue
                tracks += Track(
                    id = id,
                    uri = uri,
                    title = item.optString("title").ifBlank { "Pista sin título" },
                    artist = item.optString("artist"),
                    album = item.optString("album"),
                    durationMs = item.optLong("durationMs").coerceAtLeast(0L),
                    artworkUri = item.stringOrNull("artworkUri"),
                    source = sourceOf(item.optString("source")),
                    genre = item.stringOrNull("genre"),
                    downloadUrl = item.stringOrNull("downloadUrl"),
                    downloadBlockedReason = item.stringOrNull("downloadBlockedReason"),
                    isrc = item.stringOrNull("isrc")
                )
            }
            if (tracks.isEmpty()) return null
            PlaybackSnapshot(
                tracks = tracks,
                index = root.optInt("index").coerceIn(0, tracks.lastIndex),
                positionMs = root.optLong("positionMs").coerceAtLeast(0L),
                speed = root.optDouble("speed", 1.0).toFloat().coerceIn(0.5f, 2f),
                shuffle = root.optBoolean("shuffle", false),
                repeatMode = root.optInt("repeatMode", 0)
            )
        }.getOrNull()
    }

    private fun sourceOf(name: String): TrackSource =
        TrackSource.entries.firstOrNull { it.name == name } ?: TrackSource.LOCAL

    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}

/**
 * Private snapshot of the last queue. Restoring it is what makes the player
 * come back at launch, paused, on the same song and second.
 */
class PlaybackSessionStore(context: Context) {

    private val prefs = context.getSharedPreferences("vibe_playback_session", Context.MODE_PRIVATE)

    fun save(snapshot: PlaybackSnapshot) {
        prefs.edit().putString(KEY, PlaybackSessionCodec.encode(snapshot)).apply()
    }

    fun load(): PlaybackSnapshot? = PlaybackSessionCodec.decode(prefs.getString(KEY, null))

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "snapshot"
    }
}
