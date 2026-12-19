package com.antigem.moviehub

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupSmokeTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun cleanDb() {
        context.deleteDatabase("moviehub.db")
    }

    @Test
    fun freshInstallLaunches() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("MainActivity finishing on fresh launch", activity.isFinishing)
            }
        }
    }

    @Test
    fun launchesAfterMigratingV5Database() {
        LegacyDb(context, 5).use { helper ->
            val db = helper.writableDatabase
            db.insert("movies", null, ContentValues().apply {
                put("title", "Legacy Movie"); put("file_path", "/nonexistent/movie.mp4")
                put("size_bytes", 1234L); put("hash", "abc123")
            })
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertFalse(it.isFinishing) }
        }
        val movies = MovieDb(context).all()
        assertEquals(1, movies.size)
        assertEquals("Legacy Movie", movies[0].title)
    }

    @Test
    fun launchesAfterMigratingV9Database() {
        LegacyDb(context, 9).use { helper ->
            val db = helper.writableDatabase
            db.insert("movies", null, ContentValues().apply {
                put("title", "Episode One"); put("file_path", "/nonexistent/ep.mp4")
                put("size_bytes", 999L); put("hash", "def456"); put("show_id", 0L)
            })
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertFalse(it.isFinishing) }
        }
        val movies = MovieDb(context).all()
        assertEquals(1, movies.size)
    }

    /** Recreates database schemas exactly as older builds shipped them. */
    private class LegacyDb(context: Context, private val legacyVersion: Int) :
        SQLiteOpenHelper(context, "moviehub.db", null, legacyVersion) {
        override fun onCreate(db: SQLiteDatabase) {
            if (legacyVersion >= 9) {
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
                db.execSQL("CREATE TABLE tv_shows(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, synopsis TEXT DEFAULT '', year TEXT DEFAULT '', poster_path TEXT, created_at INTEGER)")
            } else {
                db.execSQL("""CREATE TABLE movies(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    title TEXT, synopsis TEXT DEFAULT '', genre TEXT DEFAULT '', year TEXT DEFAULT '',
                    poster_path TEXT, file_path TEXT UNIQUE, size_bytes INTEGER DEFAULT 0,
                    hash TEXT, added_at INTEGER, updated_at INTEGER,
                    pos_ms INTEGER DEFAULT 0, duration_ms INTEGER DEFAULT 0, watchlist INTEGER DEFAULT 0,
                    source_uri TEXT, original_deleted INTEGER DEFAULT 1,
                    favorite INTEGER DEFAULT 0, user_rating INTEGER DEFAULT 0,
                    folder_id INTEGER DEFAULT 0)""")
            }
            db.execSQL("CREATE INDEX idx_hash ON movies(hash)")
            db.execSQL("CREATE TABLE folders(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, type TEXT DEFAULT 'movie', created_at INTEGER)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }
}
