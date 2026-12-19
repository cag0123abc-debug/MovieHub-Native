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
    var userRating: Int = 0,
    var folderId: Long = 0,
    var deletedAt: Long = 0,
    var showId: Long = 0,
    var seasonNumber: Int = 0,
    var episodeNumber: Int = 0
)

data class TvShow(
    var id: Long = 0,
    var title: String = "",
    var synopsis: String = "",
    var year: String = "",
    var posterPath: String? = null,
    var createdAt: Long = System.currentTimeMillis()
)

data class Folder(
    var id: Long = 0,
    var name: String = "",
    var type: String = "movie", // "movie" | "short"
    var createdAt: Long = System.currentTimeMillis()
)

class MovieDb(context: Context) : SQLiteOpenHelper(context, "moviehub.db", null, 11) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE movies(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT, synopsis TEXT DEFAULT '', genre TEXT DEFAULT '', year TEXT DEFAULT '',
            poster_path TEXT, file_path TEXT UNIQUE, size_bytes INTEGER DEFAULT 0,
            hash TEXT, added_at INTEGER, updated_at INTEGER,
            pos_ms INTEGER DEFAULT 0, duration_ms INTEGER DEFAULT 0, watchlist INTEGER DEFAULT 0,
            source_uri TEXT, original_deleted INTEGER DEFAULT 1,
            favorite INTEGER DEFAULT 0, user_rating INTEGER DEFAULT 0,
            folder_id INTEGER DEFAULT 0, deleted_at INTEGER DEFAULT 0,
            show_id INTEGER DEFAULT 0, season_number INTEGER DEFAULT 0, episode_number INTEGER DEFAULT 0,
            intro_start_ms INTEGER DEFAULT -1, intro_end_ms INTEGER DEFAULT -1,
            outro_start_ms INTEGER DEFAULT -1, outro_end_ms INTEGER DEFAULT -1)""")
        db.execSQL("CREATE INDEX idx_hash ON movies(hash)")
        db.execSQL("CREATE TABLE folders(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, type TEXT DEFAULT 'movie', created_at INTEGER)")
        db.execSQL("CREATE TABLE tv_shows(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, synopsis TEXT DEFAULT '', year TEXT DEFAULT '', poster_path TEXT, created_at INTEGER)")
        db.execSQL("CREATE INDEX idx_movies_show_episode ON movies(show_id, season_number, episode_number)")
        db.execSQL("CREATE TABLE watch_history(id INTEGER PRIMARY KEY AUTOINCREMENT, movie_id INTEGER NOT NULL, started_at INTEGER NOT NULL, watched_ms INTEGER DEFAULT 0, completed INTEGER DEFAULT 0)")
        db.execSQL("CREATE INDEX idx_watch_history_started ON watch_history(started_at)")
        db.execSQL("CREATE TABLE movie_notes(movie_id INTEGER PRIMARY KEY, note TEXT NOT NULL DEFAULT '', updated_at INTEGER NOT NULL)")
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
        if (old < 4) {
            try { db.execSQL("ALTER TABLE movies ADD COLUMN folder_id INTEGER DEFAULT 0") } catch (e: Exception) { }
            try { db.execSQL("CREATE TABLE IF NOT EXISTS folders(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, type TEXT DEFAULT 'movie', created_at INTEGER)") } catch (e: Exception) { }
        }
        if (old < 5) {
            // v4 fresh installs were created without folder_id (bug) - add it now
            try { db.execSQL("ALTER TABLE movies ADD COLUMN folder_id INTEGER DEFAULT 0") } catch (e: Exception) { }
        }
        if (old < 6) {
            try { db.execSQL("ALTER TABLE movies ADD COLUMN deleted_at INTEGER DEFAULT 0") } catch (e: Exception) { }
        }
        if (old < 7) {
            try { db.execSQL("ALTER TABLE movies ADD COLUMN show_id INTEGER DEFAULT 0") } catch (e: Exception) { }
            try { db.execSQL("ALTER TABLE movies ADD COLUMN season_number INTEGER DEFAULT 0") } catch (e: Exception) { }
            try { db.execSQL("ALTER TABLE movies ADD COLUMN episode_number INTEGER DEFAULT 0") } catch (e: Exception) { }
            db.execSQL("CREATE TABLE IF NOT EXISTS tv_shows(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, synopsis TEXT DEFAULT '', year TEXT DEFAULT '', poster_path TEXT, created_at INTEGER)")
            try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_movies_show_episode ON movies(show_id, season_number, episode_number)") } catch (e: Exception) { }
        }
        if (old < 8) {
            try { db.execSQL("ALTER TABLE movies ADD COLUMN intro_start_ms INTEGER DEFAULT -1") } catch (e: Exception) { }
            try { db.execSQL("ALTER TABLE movies ADD COLUMN intro_end_ms INTEGER DEFAULT -1") } catch (e: Exception) { }
            try { db.execSQL("ALTER TABLE movies ADD COLUMN outro_start_ms INTEGER DEFAULT -1") } catch (e: Exception) { }
            try { db.execSQL("ALTER TABLE movies ADD COLUMN outro_end_ms INTEGER DEFAULT -1") } catch (e: Exception) { }
        }
        if (old < 9) {
            db.execSQL("CREATE TABLE IF NOT EXISTS watch_history(id INTEGER PRIMARY KEY AUTOINCREMENT, movie_id INTEGER NOT NULL, started_at INTEGER NOT NULL, watched_ms INTEGER DEFAULT 0, completed INTEGER DEFAULT 0)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_watch_history_started ON watch_history(started_at)")
            db.execSQL("CREATE TABLE IF NOT EXISTS movie_notes(movie_id INTEGER PRIMARY KEY, note TEXT NOT NULL DEFAULT '', updated_at INTEGER NOT NULL)")
        }
        if (old < 11) {
            // Final safety net: ensure schema by inspecting the actual table,
            // regardless of which intermediate build created the database.
            try { ensureMovieColumns(db) } catch (e: Exception) { }
            try { db.execSQL("CREATE TABLE IF NOT EXISTS folders(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, type TEXT DEFAULT 'movie', created_at INTEGER)") } catch (e: Exception) { }
            try { db.execSQL("CREATE TABLE IF NOT EXISTS tv_shows(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, synopsis TEXT DEFAULT '', year TEXT DEFAULT '', poster_path TEXT, created_at INTEGER)") } catch (e: Exception) { }
            try { db.execSQL("CREATE TABLE IF NOT EXISTS watch_history(id INTEGER PRIMARY KEY AUTOINCREMENT, movie_id INTEGER NOT NULL, started_at INTEGER NOT NULL, watched_ms INTEGER DEFAULT 0, completed INTEGER DEFAULT 0)") } catch (e: Exception) { }
            try { db.execSQL("CREATE TABLE IF NOT EXISTS movie_notes(movie_id INTEGER PRIMARY KEY, note TEXT NOT NULL DEFAULT '', updated_at INTEGER NOT NULL)") } catch (e: Exception) { }
        }
        if (old < 10) {
            // Self-heal databases created by intermediate phase builds whose fresh
            // schema lagged the migration ladder: add any missing columns/tables.
            ensureMovieColumns(db)
            db.execSQL("CREATE TABLE IF NOT EXISTS folders(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, type TEXT DEFAULT 'movie', created_at INTEGER)")
            db.execSQL("CREATE TABLE IF NOT EXISTS tv_shows(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, synopsis TEXT DEFAULT '', year TEXT DEFAULT '', poster_path TEXT, created_at INTEGER)")
            db.execSQL("CREATE TABLE IF NOT EXISTS watch_history(id INTEGER PRIMARY KEY AUTOINCREMENT, movie_id INTEGER NOT NULL, started_at INTEGER NOT NULL, watched_ms INTEGER DEFAULT 0, completed INTEGER DEFAULT 0)")
            db.execSQL("CREATE TABLE IF NOT EXISTS movie_notes(movie_id INTEGER PRIMARY KEY, note TEXT NOT NULL DEFAULT '', updated_at INTEGER NOT NULL)")
            try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_hash ON movies(hash)") } catch (e: Exception) { }
            try { try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_movies_show_episode ON movies(show_id, season_number, episode_number)") } catch (e: Exception) { } } catch (e: Exception) { }
            try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_watch_history_started ON watch_history(started_at)") } catch (e: Exception) { }
        }
    }

    private fun ensureMovieColumns(db: SQLiteDatabase) {
        val existing = mutableSetOf<String>()
        try {
            db.rawQuery("PRAGMA table_info(movies)", null).use { c ->
                while (c.moveToNext()) existing.add(c.getString(1))
            }
        } catch (e: Exception) { return }
        val wanted = linkedMapOf(
            "source_uri" to "TEXT",
            "original_deleted" to "INTEGER DEFAULT 1",
            "favorite" to "INTEGER DEFAULT 0",
            "user_rating" to "INTEGER DEFAULT 0",
            "folder_id" to "INTEGER DEFAULT 0",
            "deleted_at" to "INTEGER DEFAULT 0",
            "show_id" to "INTEGER DEFAULT 0",
            "season_number" to "INTEGER DEFAULT 0",
            "episode_number" to "INTEGER DEFAULT 0",
            "intro_start_ms" to "INTEGER DEFAULT -1",
            "intro_end_ms" to "INTEGER DEFAULT -1",
            "outro_start_ms" to "INTEGER DEFAULT -1",
            "outro_end_ms" to "INTEGER DEFAULT -1"
        )
        wanted.forEach { (col, def) ->
            if (col !in existing) {
                try { db.execSQL("ALTER TABLE movies ADD COLUMN $col $def") } catch (e: Exception) { }
            }
        }
    }

    private fun Movie.toValues() = ContentValues().apply {
        put("title", title); put("synopsis", synopsis); put("genre", genre); put("year", year)
        put("poster_path", posterPath); put("file_path", filePath); put("size_bytes", sizeBytes)
        put("hash", hash); put("added_at", addedAt); put("updated_at", updatedAt)
        put("pos_ms", posMs); put("duration_ms", durationMs); put("watchlist", watchlist)
        put("source_uri", sourceUri); put("original_deleted", originalDeleted)
        put("favorite", favorite); put("user_rating", userRating); put("folder_id", folderId)
        put("deleted_at", deletedAt); put("show_id", showId)
        put("season_number", seasonNumber); put("episode_number", episodeNumber)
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
    fun delete(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Permanently deleting media also removes its private notes and orphanable watch sessions.
            db.delete("movie_notes", "movie_id=?", arrayOf(id.toString()))
            db.delete("watch_history", "movie_id=?", arrayOf(id.toString()))
            db.delete("movies", "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
    fun moveToRecentlyDeleted(id: Long) {
        val v = ContentValues().apply { put("deleted_at", System.currentTimeMillis()) }
        writableDatabase.update("movies", v, "id=?", arrayOf(id.toString()))
    }
    fun restoreFromRecentlyDeleted(id: Long) {
        val v = ContentValues().apply { put("deleted_at", 0L) }
        writableDatabase.update("movies", v, "id=?", arrayOf(id.toString()))
    }
    fun recentlyDeleted(): List<Movie> = all(includeDeleted = true).filter { it.deletedAt > 0 }
    fun byId(id: Long): Movie? = all().firstOrNull { it.id == id }
    fun byHash(hash: String): Movie? = all(includeDeleted = true).firstOrNull { it.hash == hash && hash.isNotEmpty() }
    private var cachedHasDeletedAt: Boolean? = null
    private fun hasDeletedAtColumn(db: SQLiteDatabase): Boolean {
        cachedHasDeletedAt?.let { return it }
        val found = try {
            var ok = false
            db.rawQuery("PRAGMA table_info(movies)", null).use { c ->
                while (c.moveToNext()) { if (c.getString(1) == "deleted_at") ok = true }
            }
            ok
        } catch (e: Exception) { false }
        cachedHasDeletedAt = found
        return found
    }

    fun all(includeDeleted: Boolean = false): List<Movie> {
        val list = mutableListOf<Movie>(); val db = readableDatabase
        val selection = if (includeDeleted || !hasDeletedAtColumn(db)) null else "deleted_at=0"
        db.query("movies", null, selection, null, null, null, "added_at DESC").use { c ->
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
                    userRating = if (c.columnCount > 17) c.getInt(17) else 0,
                    folderId = if (c.columnCount > 18) c.getLong(18) else 0L,
                    deletedAt = if (c.columnCount > 19) c.getLong(19) else 0L,
                    showId = if (c.columnCount > 20) c.getLong(20) else 0L,
                    seasonNumber = if (c.columnCount > 21) c.getInt(21) else 0,
                    episodeNumber = if (c.columnCount > 22) c.getInt(22) else 0
                ))
            }
        }
        return list
    }

    fun recordViewingStart(movieId: Long): Long {
        val values = ContentValues().apply {
            put("movie_id", movieId); put("started_at", System.currentTimeMillis())
            put("watched_ms", 0L); put("completed", 0)
        }
        return writableDatabase.insert("watch_history", null, values)
    }
    fun updateViewingSession(sessionId: Long, watchedMs: Long, completed: Boolean) {
        val values = ContentValues().apply {
            put("watched_ms", watchedMs.coerceAtLeast(0L))
            put("completed", if (completed) 1 else 0)
        }
        writableDatabase.update("watch_history", values, "id=?", arrayOf(sessionId.toString()))
    }

    fun viewingHistory(): List<ViewingHistoryEntry> {
        val entries = mutableListOf<ViewingHistoryEntry>()
        readableDatabase.query("watch_history", null, null, null, null, null, "started_at ASC").use { cursor ->
            while (cursor.moveToNext()) entries.add(ViewingHistoryEntry(
                id = cursor.getLong(0), movieId = cursor.getLong(1), startedAt = cursor.getLong(2),
                watchedMs = cursor.getLong(3), completed = cursor.getInt(4) != 0
            ))
        }
        return entries
    }
    fun restoreViewingSession(movieId: Long, startedAt: Long, watchedMs: Long, completed: Boolean) {
        val values = ContentValues().apply {
            put("movie_id", movieId); put("started_at", startedAt)
            put("watched_ms", watchedMs.coerceAtLeast(0L)); put("completed", if (completed) 1 else 0)
        }
        val db = writableDatabase
        val existingId = db.rawQuery(
            "SELECT id FROM watch_history WHERE movie_id=? AND started_at=? LIMIT 1",
            arrayOf(movieId.toString(), startedAt.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (existingId == null) db.insert("watch_history", null, values)
        else db.update("watch_history", values, "id=?", arrayOf(existingId.toString()))
    }
    fun viewingNotes(): List<MovieNoteEntry> {
        val entries = mutableListOf<MovieNoteEntry>()
        readableDatabase.query("movie_notes", null, null, null, null, null, "updated_at ASC").use { cursor ->
            while (cursor.moveToNext()) entries.add(MovieNoteEntry(
                movieId = cursor.getLong(0), note = cursor.getString(1) ?: "", updatedAt = cursor.getLong(2)
            ))
        }
        return entries
    }
    fun restoreNote(movieId: Long, note: String, updatedAt: Long) {
        val values = ContentValues().apply {
            put("movie_id", movieId); put("note", note); put("updated_at", updatedAt)
        }
        writableDatabase.insertWithOnConflict("movie_notes", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun saveNote(movieId: Long, note: String) {
        val values = ContentValues().apply {
            put("movie_id", movieId); put("note", note); put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("movie_notes", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun note(movieId: Long): String {
        readableDatabase.query("movie_notes", arrayOf("note"), "movie_id=?", arrayOf(movieId.toString()), null, null, null).use {
            return if (it.moveToFirst()) it.getString(0) ?: "" else ""
        }
    }
    fun viewingStats(): ViewingStats {
        val db = readableDatabase
        var sessions = 0; var completed = 0; var watched = 0L; var last = 0L
        db.rawQuery("SELECT COUNT(*), COALESCE(SUM(completed),0), COALESCE(SUM(watched_ms),0), COALESCE(MAX(started_at),0) FROM watch_history", null).use {
            if (it.moveToFirst()) {
                sessions = it.getInt(0); completed = it.getInt(1); watched = it.getLong(2); last = it.getLong(3)
            }
        }
        val currentYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        var yearSessions = 0; var yearWatched = 0L
        val start = java.util.Calendar.getInstance().apply { set(currentYear, 0, 1, 0, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        db.rawQuery("SELECT COUNT(*), COALESCE(SUM(watched_ms),0) FROM watch_history WHERE started_at>=?", arrayOf(start.toString())).use {
            if (it.moveToFirst()) { yearSessions = it.getInt(0); yearWatched = it.getLong(1) }
        }
        return ViewingStats(sessions, completed, watched, last, yearSessions, yearWatched)
    }

    fun createShow(title: String, year: String = "", synopsis: String = ""): Long {
        val values = ContentValues().apply {
            put("title", title.trim()); put("year", year.trim()); put("synopsis", synopsis.trim())
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("tv_shows", null, values)
    }
    fun updateShow(show: TvShow) {
        val values = ContentValues().apply {
            put("title", show.title.trim()); put("year", show.year.trim())
            put("synopsis", show.synopsis); put("poster_path", show.posterPath)
        }
        writableDatabase.update("tv_shows", values, "id=?", arrayOf(show.id.toString()))
    }
    fun show(id: Long): TvShow? = shows().firstOrNull { it.id == id }
    fun shows(): List<TvShow> {
        val result = mutableListOf<TvShow>()
        readableDatabase.query("tv_shows", null, null, null, null, null, "title COLLATE NOCASE ASC").use { c ->
            while (c.moveToNext()) result.add(TvShow(
                id = c.getLong(0), title = c.getString(1) ?: "", synopsis = c.getString(2) ?: "",
                year = c.getString(3) ?: "", posterPath = c.getString(4), createdAt = c.getLong(5)
            ))
        }
        return result
    }
    fun deleteShow(id: Long) {
        writableDatabase.beginTransaction()
        try {
            val values = ContentValues().apply { put("show_id", 0); put("season_number", 0); put("episode_number", 0) }
            writableDatabase.update("movies", values, "show_id=?", arrayOf(id.toString()))
            writableDatabase.delete("tv_shows", "id=?", arrayOf(id.toString()))
            writableDatabase.setTransactionSuccessful()
        } finally { writableDatabase.endTransaction() }
    }
    fun episodesInShow(showId: Long): List<Movie> =
        all().filter { it.showId == showId }.sortedWith(compareBy<Movie> { it.seasonNumber }.thenBy { it.episodeNumber }.thenBy { it.title.lowercase() })

    fun createFolder(name: String, type: String): Long {
        val v = ContentValues().apply {
            put("name", name); put("type", type); put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("folders", null, v)
    }
    fun renameFolder(id: Long, name: String) {
        val v = ContentValues().apply { put("name", name) }
        writableDatabase.update("folders", v, "id=?", arrayOf(id.toString()))
    }
    fun deleteFolder(id: Long) {
        writableDatabase.beginTransaction()
        try {
            val v = ContentValues().apply { put("folder_id", 0) }
            writableDatabase.update("movies", v, "folder_id=?", arrayOf(id.toString()))
            writableDatabase.delete("folders", "id=?", arrayOf(id.toString()))
            writableDatabase.setTransactionSuccessful()
        } finally { writableDatabase.endTransaction() }
    }
    fun setMovieFolder(movieId: Long, folderId: Long) {
        val v = ContentValues().apply { put("folder_id", folderId) }
        writableDatabase.update("movies", v, "id=?", arrayOf(movieId.toString()))
    }
    fun folder(id: Long): Folder? = folders().firstOrNull { it.id == id }
    fun moviesInFolder(folderId: Long): List<Movie> = all().filter { it.folderId == folderId }
    fun folders(): List<Folder> {
        try {
            val count = readableDatabase.query("folders", null, null, null, null, null, null).use { it.count }
            if (count == 0) {
                createFolder("Movies", "movie")
                createFolder("Shorts", "short")
            }
        } catch (e: Exception) { }
        val list = mutableListOf<Folder>()
        readableDatabase.query("folders", null, null, null, null, null, "created_at ASC").use { c ->
            while (c.moveToNext()) {
                list.add(Folder(id = c.getLong(0), name = c.getString(1) ?: "",
                    type = c.getString(2) ?: "movie", createdAt = c.getLong(3)))
            }
        }
        return list
    }
}


data class ViewingStats(val sessions: Int, val completed: Int, val watchedMs: Long, val lastViewedAt: Long, val yearSessions: Int, val yearWatchedMs: Long)


data class ViewingHistoryEntry(val id: Long, val movieId: Long, val startedAt: Long, val watchedMs: Long, val completed: Boolean)
data class MovieNoteEntry(val movieId: Long, val note: String, val updatedAt: Long)
