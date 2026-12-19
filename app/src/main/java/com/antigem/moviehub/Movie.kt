package com.antigem.moviehub

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Movie(
    var id: Long = 0,
    var title: String = "",
    var synopsis: String = "",
    var genre: String = "",
    var year: String = "",
    var posterPath: String? = null,
    var filePath: String = "",
    var sizeBytes: Long = 0,
    var hash: String = "",
    var addedAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    var posMs: Long = 0,
    var durationMs: Long = 0,
    var watchlist: Int = 0,
    var sourceUri: String? = null,
    var originalDeleted: Int = 1,
    var favorite: Int = 0,
    var userRating: Int = 0
)

class MovieDb(context: Context) : SQLiteOpenHelper(context, "moviehub.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE movies(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT, synopsis TEXT DEFAULT '', genre TEXT DEFAULT '', year TEXT DEFAULT '',
            poster_path TEXT, file_path TEXT UNIQUE, size_bytes INTEGER DEFAULT 0,
            hash TEXT, added_at INTEGER, updated_at INTEGER,
            pos_ms INTEGER DEFAULT 0, duration_ms INTEGER DEFAULT 0, watchlist INTEGER DEFAULT 0,
            source_uri TEXT, original_deleted INTEGER DEFAULT 1,
            favorite INTEGER DEFAULT 0, user_rating INTEGER DEFAULT 0)""")
        db.execSQL("CREATE INDEX idx_hash ON movies(hash)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) {
            try { db.execSQL("ALTER TABLE movies ADD COLUMN source_uri TEXT") } catch (e: Exception) { }
            try { db.execSQL("ALTER TABLE movies ADD COLUMN original_deleted INTEGER DEFAULT 1") } catch (e: Exception) { }
        }
        if (old < 3) {
            try { db.execSQL("ALTER TABLE movies ADD COLUMN favorite INTEGER DEFAULT 0") } catch (e: Exception) { }
            try { db.execSQL("ALTER TABLE movies ADD COLUMN user_rating INTEGER DEFAULT 0") } catch (e: Exception) { }
        }
    }

    private fun Movie.toValues() = ContentValues().apply {
        put("title", title); put("synopsis", synopsis); put("genre", genre); put("year", year)
        put("poster_path", posterPath); put("file_path", filePath); put("size_bytes", sizeBytes)
        put("hash", hash); put("added_at", addedAt); put("updated_at", updatedAt)
        put("pos_ms", posMs); put("duration_ms", durationMs); put("watchlist", watchlist)
        put("source_uri", sourceUri); put("original_deleted", originalDeleted)
        put("favorite", favorite); put("user_rating", userRating)
    }
    fun insert(m: Movie): Long {
        val id = writableDatabase.insertWithOnConflict("movies", null, m.toValues(), SQLiteDatabase.CONFLICT_IGNORE)
        m.id = id; return id
    }
    fun update(m: Movie) {
        m.updatedAt = System.currentTimeMillis()
        writableDatabase.update("movies", m.toValues(), "id=?", arrayOf(m.id.toString()))
    }
    fun updateProgress(id: Long, pos: Long, dur: Long) {
        val v = ContentValues().apply {
            put("pos_ms", pos); put("duration_ms", dur)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("movies", v, "id=?", arrayOf(id.toString()))
    }
    fun delete(id: Long) { writableDatabase.delete("movies", "id=?", arrayOf(id.toString())) }
    fun byId(id: Long): Movie? = all().firstOrNull { it.id == id }
    fun byHash(hash: String): Movie? = all().firstOrNull { it.hash == hash && hash.isNotEmpty() }
    fun all(): List<Movie> {
        val list = mutableListOf<Movie>(); val db = readableDatabase
        db.query("movies", null, null, null, null, null, "added_at DESC").use { c ->
            while (c.moveToNext()) {
                list.add(Movie(
                    id = c.getLong(0), title = c.getString(1) ?: "", synopsis = c.getString(2) ?: "",
                    genre = c.getString(3) ?: "", year = c.getString(4) ?: "",
                    posterPath = c.getString(5)?.takeIf { it.isNotEmpty() },
                    filePath = c.getString(6) ?: "", sizeBytes = c.getLong(7), hash = c.getString(8) ?: "",
                    addedAt = c.getLong(9), updatedAt = c.getLong(10), posMs = c.getLong(11),
                    durationMs = c.getLong(12), watchlist = c.getInt(13),
                    sourceUri = if (c.columnCount > 14) c.getString(14)?.takeIf { it.isNotEmpty() } else null,
                    originalDeleted = if (c.columnCount > 15) c.getInt(15) else 1,
                    favorite = if (c.columnCount > 16) c.getInt(16) else 0,
                    userRating = if (c.columnCount > 17) c.getInt(17) else 0
                ))
            }
        }
        return list
    }
}
