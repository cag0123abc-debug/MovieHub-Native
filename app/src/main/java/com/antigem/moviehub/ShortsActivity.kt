@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.antigem.moviehub

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.File

@OptIn(UnstableApi::class)
class ShortsActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private lateinit var db: MovieDb
    private var folderId: Long = 0
    private var movies: List<Movie> = emptyList()
    private var index = 0
    private lateinit var titleText: TextView
    private lateinit var metaText: TextView
    private lateinit var folderTitle: TextView

    private val pickNew = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) ImportHelper.importIntoFolder(this, db, uris, folderId) {
            reload(keepIndex = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shorts)
        db = MovieDb(this)
        folderId = intent.getLongExtra("folderId", 0L)
        index = intent.getIntExtra("startIndex", 0)
        titleText = findViewById(R.id.shortTitle)
        metaText = findViewById(R.id.shortMeta)
        folderTitle = findViewById(R.id.shortsTitle)
        folderTitle.text = db.folder(folderId)?.name ?: "Shorts"

        val playerView: PlayerView = findViewById(R.id.playerView)
        playerView.useController = false
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        val p = ExoPlayer.Builder(this).build()
        p.repeatMode = Player.REPEAT_MODE_ONE
        player = p
        playerView.player = p

        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.prevBtn).setOnClickListener { step(-1) }
        findViewById<Button>(R.id.nextBtn).setOnClickListener { step(1) }
        findViewById<Button>(R.id.addShortBtn).setOnClickListener { pickNew.launch(arrayOf("video/*")) }

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velX: Float, velY: Float): Boolean {
                if (e1 == null) return false
                val dy = e2.y - e1.y
                if (Math.abs(dy) > 120 && Math.abs(velY) > 200) {
                    if (dy < 0) step(1) else step(-1) // swipe up = next, swipe down = previous
                    return true
                }
                return false
            }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val pl = player ?: return false
                if (pl.isPlaying) pl.pause() else pl.play()
                return true
            }
        })
        val touchHandler = View.OnTouchListener { _, ev -> detector.onTouchEvent(ev) }
        playerView.setOnTouchListener(touchHandler)
        findViewById<View>(android.R.id.content).setOnTouchListener(touchHandler)

        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        reload()
    }

    private fun reload(keepIndex: Boolean = false) {
        val name = db.folder(folderId)?.name
        if (name != null) folderTitle.text = name
        movies = db.moviesInFolder(folderId)
        if (movies.isEmpty()) {
            index = 0
            player?.stop(); player?.clearMediaItems()
            titleText.text = "No shorts yet"
            metaText.text = "Tap + Add shorts to import clips"
            return
        }
        if (!keepIndex) index = index.coerceIn(0, movies.lastIndex)
        else index = index.coerceIn(0, movies.lastIndex)
        loadAt(index)
    }

    private fun saveCurrentProgress() {
        val p = player ?: return
        val m = movies.getOrNull(index) ?: return
        try {
            val dur = if (p.duration > 0) p.duration else m.durationMs
            db.updateProgress(m.id, p.currentPosition, dur)
        } catch (e: Exception) { }
    }

    private fun loadAt(i: Int) {
        val p = player ?: return
        if (movies.isEmpty()) return
        index = i.coerceIn(0, movies.lastIndex)
        val m = movies[index]
        if (!File(m.filePath).exists()) {
            titleText.text = m.title
            metaText.text = "File missing"
            return
        }
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(m.filePath))))
        p.prepare(); p.playWhenReady = true
        titleText.text = m.title
        metaText.text = "${index + 1} / ${movies.size} · ${MovieStorage.humanSize(m.sizeBytes)}" +
            listOf(m.year, m.genre).filter { it.isNotBlank() }.joinToString("") { " · $it" }
    }

    private fun step(delta: Int) {
        if (movies.isEmpty()) {
            Toast.makeText(this, "No shorts yet — tap + Add shorts", Toast.LENGTH_SHORT).show()
            return
        }
        saveCurrentProgress()
        val next = (index + delta).coerceIn(0, movies.lastIndex)
        if (next == index) {
            Toast.makeText(this, if (delta > 0) "Last short" else "First short", Toast.LENGTH_SHORT).show()
            return
        }
        loadAt(next)
    }

    override fun onStop() { saveCurrentProgress(); super.onStop() }
    override fun onDestroy() {
        saveCurrentProgress()
        player?.release(); player = null
        super.onDestroy()
    }
}
