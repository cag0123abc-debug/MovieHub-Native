package com.antigem.moviehub

import android.content.ContentValues

/** Per-video skip points. A value of -1 means that point has not been configured. */
data class PlaybackMarkers(
    val introStartMs: Long = -1L,
    val introEndMs: Long = -1L,
    val outroStartMs: Long = -1L,
    val outroEndMs: Long = -1L
)

fun MovieDb.playbackMarkers(movieId: Long): PlaybackMarkers {
    readableDatabase.query(
        "movies",
        arrayOf("intro_start_ms", "intro_end_ms", "outro_start_ms", "outro_end_ms"),
        "id=?",
        arrayOf(movieId.toString()),
        null, null, null
    ).use { cursor ->
        if (!cursor.moveToFirst()) return PlaybackMarkers()
        return PlaybackMarkers(
            introStartMs = cursor.getLong(0),
            introEndMs = cursor.getLong(1),
            outroStartMs = cursor.getLong(2),
            outroEndMs = cursor.getLong(3)
        )
    }
}

/** Only the four known marker columns can be changed through this helper. */
fun MovieDb.setPlaybackMarker(movieId: Long, marker: String, positionMs: Long) {
    val column = when (marker) {
        "intro_start" -> "intro_start_ms"
        "intro_end" -> "intro_end_ms"
        "outro_start" -> "outro_start_ms"
        "outro_end" -> "outro_end_ms"
        else -> throw IllegalArgumentException("Unknown playback marker")
    }
    val values = ContentValues().apply { put(column, positionMs.coerceAtLeast(0L)) }
    writableDatabase.update("movies", values, "id=?", arrayOf(movieId.toString()))
}
