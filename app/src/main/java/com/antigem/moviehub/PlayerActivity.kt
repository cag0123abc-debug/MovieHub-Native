@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.antigem.moviehub

import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.Toast
import android.widget.TextView
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setMargins
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var overlayControls: LinearLayout? = null
    private var speedBtn: Button? = null
    private lateinit var db: MovieDb
    private var movieId: Long = -1
    private val handler = Handler(Looper.getMainLooper())
    private val saveTick = object : Runnable {
        override fun run() { checkAutoSkip(); saveProgress(); handler.postDelayed(this, 5000) }
    }
    private val speeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.5f)
    private var speedIndex = 0
    private var viewingSessionId: Long = -1L
    private var watchedMs: Long = 0L
    private var lastWatchCheckpoint: Long = 0L
    private var sessionCompleted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = MovieDb(this)
        movieId = intent.getLongExtra("id", -1L)
        val movie = db.byId(movieId) ?: run { finish(); return }
        if (!File(movie.filePath).exists()) { finish(); return }
        viewingSessionId = db.recordViewingStart(movieId)
        lastWatchCheckpoint = SystemClock.elapsedRealtime()
        val prefs = getSharedPreferences("moviehub_playback", MODE_PRIVATE)
        val savedSpeed = prefs.getFloat("speed", 1.0f)
        speedIndex = speeds.indexOfFirst { it == savedSpeed }.takeIf { it >= 0 } ?: 0

        val root = FrameLayout(this)
        val view = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        playerView = view
        root.addView(view)

        // Compact title identity keeps the viewer oriented without covering playback controls.
        val titlePlate = TextView(this).apply {
            text = movie.title
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(18, 12, 18, 12)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = resources.getDrawable(R.drawable.bg_ghost_btn, null)
            alpha = 0.94f
            layoutParams = FrameLayout.LayoutParams(
                (resources.displayMetrics.widthPixels * 0.58f).toInt().coerceAtMost(520),
                -2, Gravity.TOP or Gravity.START
            ).apply { setMargins(24) }
        }
        root.addView(titlePlate)

        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(movie.filePath))))
        if (movie.posMs > 3000) p.seekTo(movie.posMs)
        p.playbackParameters = PlaybackParameters(speeds[speedIndex])
        p.prepare(); p.playWhenReady = true
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    sessionCompleted = true
                    db.updateProgress(movieId, 0, p.duration.coerceAtLeast(0))
                    updateViewingTime()
                }
            }
        })

        // Speed button (top right)
        val sBtn = Button(this).apply {
            text = "1.0×"; isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            background = resources.getDrawable(R.drawable.bg_ghost_btn, null)
            minWidth = (48 * resources.displayMetrics.density).toInt()
            b.minHeight = (44 * resources.displayMetrics.density).toInt()
            layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(24) }
            setOnClickListener { cycleSpeed() }
        }
        speedBtn = sBtn
        root.addView(sBtn)

        // Bottom-center controls: -10s, Tracks, +10s
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 150 }
        }
        fun ctrlBtn(label: String, action: () -> Unit): Button {
            val b = Button(this@PlayerActivity).apply {
                text = label; isAllCaps = false
                setTextColor(0xFFFFFFFF.toInt())
                background = resources.getDrawable(R.drawable.bg_ghost_btn, null)
                setOnClickListener { action() }
            }
            minHeight = (44 * resources.displayMetrics.density).toInt()
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.marginStart = (6 * resources.displayMetrics.density).toInt()
            lp.marginEnd = (6 * resources.displayMetrics.density).toInt()
            b.layoutParams = lp
            return b
        }
        controls.addView(ctrlBtn("-10s") { seekBy(-10_000) })
        controls.addView(ctrlBtn("Audio / Subs") { showTrackPicker() })
        controls.addView(ctrlBtn("Markers") { showMarkerPicker() })
        controls.addView(ctrlBtn("+10s") { seekBy(10_000) })
        overlayControls = controls
        root.addView(controls)

        setContentView(root)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    private fun cycleSpeed() {
        val p = player ?: return
        speedIndex = (speedIndex + 1) % speeds.size
        val s = speeds[speedIndex]
        p.playbackParameters = PlaybackParameters(s)
        getSharedPreferences("moviehub_playback", MODE_PRIVATE).edit().putFloat("speed", s).apply()
        speedBtn?.text = (if (s == 1.0f) "1.0×" else "${s}×")
    }

    private fun seekBy(ms: Long) {
        val p = player ?: return
        val dur = if (p.duration > 0) p.duration else Long.MAX_VALUE
        p.seekTo((p.currentPosition + ms).coerceIn(0, dur))
    }

    private fun showMarkerPicker() {
        val labels = arrayOf(
            "Mark intro start at current position",
            "Mark intro end at current position",
            "Mark outro start at current position",
            "Mark outro end at current position",
            if (getSharedPreferences("moviehub_playback", MODE_PRIVATE).getBoolean("auto_skip", false))
                "Turn automatic intro/outro skipping off" else "Turn automatic intro/outro skipping on"
        )
        val keys = arrayOf("intro_start", "intro_end", "outro_start", "outro_end")
        AlertDialog.Builder(this).setTitle("Playback markers").setItems(labels) { _, which ->
            if (which in keys.indices) {
                val position = player?.currentPosition ?: 0L
                db.setPlaybackMarker(movieId, keys[which], position)
                Toast.makeText(this, labels[which] + ": " + position / 1000 + "s", Toast.LENGTH_SHORT).show()
            } else {
                val prefs = getSharedPreferences("moviehub_playback", MODE_PRIVATE)
                val enabled = !prefs.getBoolean("auto_skip", false)
                prefs.edit().putBoolean("auto_skip", enabled).apply()
                Toast.makeText(this, if (enabled) "Automatic skipping enabled" else "Automatic skipping disabled", Toast.LENGTH_SHORT).show()
            }
        }.setNegativeButton("Close", null).show()
    }

    private fun checkAutoSkip() {
        val p = player ?: return
        if (!getSharedPreferences("moviehub_playback", MODE_PRIVATE).getBoolean("auto_skip", false)) return
        if (p.playbackState != Player.STATE_READY || !p.isPlaying) return
        val position = p.currentPosition
        val markers = db.playbackMarkers(movieId)
        val target = when {
            markers.introStartMs >= 0 && markers.introEndMs > markers.introStartMs && position >= markers.introStartMs && position < markers.introEndMs -> markers.introEndMs
            markers.outroStartMs >= 0 && markers.outroEndMs > markers.outroStartMs && position >= markers.outroStartMs && position < markers.outroEndMs -> markers.outroEndMs
            else -> -1L
        }
        if (target > position) p.seekTo(target)
    }

    private fun showTrackPicker() {
        val p = player ?: return
        val tracks = p.currentTracks
        val audioLabels = mutableListOf<String>()
        val audioChoices = mutableListOf<Pair<Int, Int>>() // groupIdx, trackIdx
        val textLabels = mutableListOf("Subtitles off")
        val textChoices = mutableListOf<Pair<Int, Int>?>(null)
        for (gi in tracks.groups.indices) {
            val g = tracks.groups[gi]
            for (ti in 0 until g.length) {
                val fmt = g.getTrackFormat(ti)
                val label = fmt.label?.takeIf { it.isNotBlank() }
                    ?: fmt.language?.takeIf { it.isNotBlank() }?.uppercase()
                    ?: "Track ${ti + 1}"
                when (g.type) {
                    C.TRACK_TYPE_AUDIO -> { audioLabels.add("🎵 $label"); audioChoices.add(gi to ti) }
                    C.TRACK_TYPE_TEXT -> { textLabels.add("💬 $label"); textChoices.add(gi to ti) }
                }
            }
        }
        val allLabels = audioLabels + textLabels
        if (allLabels.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Tracks").setMessage("No audio/subtitle tracks found.").setPositiveButton("OK", null).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Audio / Subtitles")
            .setItems(allLabels.toTypedArray()) { _, which ->
                val params = p.trackSelectionParameters.buildUpon()
                if (which < audioChoices.size) {
                    val (gi, ti) = audioChoices[which]
                    params.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    params.addOverride(TrackSelectionOverride(tracks.groups[gi].mediaTrackGroup, ti))
                } else {
                    val choice = textChoices.getOrNull(which - audioChoices.size)
                    params.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    if (choice == null) {
                        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    } else {
                        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        params.addOverride(TrackSelectionOverride(tracks.groups[choice.first].mediaTrackGroup, choice.second))
                    }
                }
                p.trackSelectionParameters = params.build()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && player != null) {
            try {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (e: Exception) { }
        }
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inPip, newConfig)
        overlayControls?.visibility = if (inPip) View.GONE else View.VISIBLE
        speedBtn?.visibility = if (inPip) View.GONE else View.VISIBLE
        playerView?.useController = !inPip
    }

    override fun onStart() { super.onStart(); handler.post(saveTick) }
    override fun onStop() { saveProgress(); handler.removeCallbacks(saveTick); super.onStop() }
    override fun onDestroy() {
        saveProgress()
        player?.release(); player = null
        super.onDestroy()
    }

    private fun updateViewingTime() {
        val now = SystemClock.elapsedRealtime()
        val p = player
        if (p?.isPlaying == true && lastWatchCheckpoint > 0L) {
            watchedMs += (now - lastWatchCheckpoint).coerceAtLeast(0L)
        }
        lastWatchCheckpoint = now
        if (viewingSessionId > 0L) {
            try { db.updateViewingSession(viewingSessionId, watchedMs, sessionCompleted) } catch (_: Exception) { }
        }
    }

    private fun saveProgress() {
        val p = player ?: return
        try {
            updateViewingTime()
            val dur = if (p.duration > 0) p.duration else 0L
            val pos = if (p.playbackState == Player.STATE_ENDED) 0L else p.currentPosition
            if (movieId > 0) db.updateProgress(movieId, pos, dur)
        } catch (e: Exception) { }
    }
}
