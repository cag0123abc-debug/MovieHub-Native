package com.antigem.moviehub

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File

class PlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private lateinit var db: MovieDb
    private var movieId: Long = -1
    private val handler = Handler(Looper.getMainLooper())
    private val saveTick = object : Runnable {
        override fun run() { saveProgress(); handler.postDelayed(this, 5000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = MovieDb(this)
        movieId = intent.getLongExtra("id", -1L)
        val movie = db.byId(movieId) ?: run { finish(); return }
        if (!File(movie.filePath).exists()) { finish(); return }

        val view = PlayerView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(-1, -1)
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        setContentView(view)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(movie.filePath))))
        if (movie.posMs > 3000) p.seekTo(movie.posMs)
        p.prepare(); p.playWhenReady = true
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    db.updateProgress(movieId, 0, p.duration.coerceAtLeast(0))
                }
            }
        })
    }

    override fun onStart() { super.onStart(); handler.post(saveTick) }
    override fun onStop() { saveProgress(); handler.removeCallbacks(saveTick); super.onStop() }
    override fun onDestroy() {
        saveProgress()
        player?.release(); player = null
        super.onDestroy()
    }

    private fun saveProgress() {
        val p = player ?: return
        try {
            val dur = if (p.duration > 0) p.duration else 0L
            val pos = if (p.playbackState == Player.STATE_ENDED) 0L else p.currentPosition
            if (movieId > 0) db.updateProgress(movieId, pos, dur)
        } catch (e: Exception) { }
    }
}
