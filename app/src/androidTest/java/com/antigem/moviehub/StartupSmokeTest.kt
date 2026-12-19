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
import org.junit.Assert.assertTrue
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


    @Test
    fun dbCrudHistoryMarkersTrashAndShows() {
        val db = MovieDb(context)
        val id = db.insert(Movie(title = "Test Movie", filePath = "/nonexistent/a.mp4",
            hash = "hash-crud", sizeBytes = 42L))
        assertTrue(id > 0)
        assertEquals("Test Movie", db.byId(id)?.title)
        assertEquals(id, db.byHash("hash-crud")?.id)
        db.updateProgress(id, 5000L, 60000L)
        assertEquals(5000L, db.byId(id)?.posMs)

        val folders = db.folders()
        assertTrue("default Movies folder", folders.any { it.name == "Movies" })
        assertTrue("default Shorts folder", folders.any { it.name == "Shorts" })
        val fid = db.createFolder("MARVEL", "movie")
        db.setMovieFolder(id, fid)
        assertEquals(fid, db.byId(id)?.folderId)
        assertEquals(1, db.moviesInFolder(fid).size)

        db.moveToRecentlyDeleted(id)
        assertTrue(db.all().none { it.id == id })
        assertEquals(1, db.recentlyDeleted().size)
        db.restoreFromRecentlyDeleted(id)
        assertTrue(db.all().any { it.id == id })

        val sid = db.recordViewingStart(id)
        assertTrue(sid > 0)
        db.updateViewingSession(sid, 123000L, true)
        val stats = db.viewingStats()
        assertEquals(1, stats.sessions)
        assertEquals(123000L, stats.watchedMs)

        assertEquals(-1L, db.playbackMarkers(id).introStartMs)
        db.setPlaybackMarker(id, "intro_start", 1500L)
        assertEquals(1500L, db.playbackMarkers(id).introStartMs)

        val showId = db.createShow("My Show", "2026")
        assertTrue(showId > 0)
        assertEquals("My Show", db.show(showId)?.title)
    }

    @Test
    fun allActivitiesLaunch() {
        val db = MovieDb(context)
        val movieId = db.insert(Movie(title = "Launch Test", filePath = "/nonexistent/b.mp4",
            hash = "hash-launch", sizeBytes = 10L))
        val folderId = db.createFolder("Launch Folder", "movie")
        val shortFolderId = db.createFolder("Launch Shorts", "short")
        val showId = db.createShow("Launch Show", "2026")

        ActivityScenario.launch<DetailActivity>(
            android.content.Intent(context, DetailActivity::class.java).putExtra("id", movieId)
        ).use { s -> s.onActivity { assertFalse(it.isFinishing) } }

        ActivityScenario.launch<FolderActivity>(
            android.content.Intent(context, FolderActivity::class.java).putExtra("folderId", folderId)
        ).use { s -> s.onActivity { assertFalse(it.isFinishing) } }

        ActivityScenario.launch<ShortsActivity>(
            android.content.Intent(context, ShortsActivity::class.java).putExtra("folderId", shortFolderId)
        ).use { s -> s.onActivity { assertFalse(it.isFinishing) } }

        ActivityScenario.launch<CleanupActivity>(CleanupActivity::class.java)
            .use { s -> s.onActivity { assertFalse(it.isFinishing) } }
        ActivityScenario.launch<ShowLibraryActivity>(ShowLibraryActivity::class.java)
            .use { s -> s.onActivity { assertFalse(it.isFinishing) } }
        ActivityScenario.launch<TrashActivity>(TrashActivity::class.java)
            .use { s -> s.onActivity { assertFalse(it.isFinishing) } }
        ActivityScenario.launch<ShowDetailActivity>(
            android.content.Intent(context, ShowDetailActivity::class.java).putExtra("showId", showId)
        ).use { s -> s.onActivity { assertFalse(it.isFinishing) } }
    }

    @Test
    fun playerFinishesGracefullyOnMissingFile() {
        val db = MovieDb(context)
        val movieId = db.insert(Movie(title = "Ghost", filePath = "/nonexistent/gone.mp4",
            hash = "hash-ghost", sizeBytes = 10L))
        // Activity finishes itself in onCreate; reaching DESTROYED without an
        // exception from launch() proves graceful handling (onActivity would
        // race the destroy and throw by design).
        ActivityScenario.launch<PlayerActivity>(
            android.content.Intent(context, PlayerActivity::class.java).putExtra("id", movieId)
        ).use { s -> assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, s.state) }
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
