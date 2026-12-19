package com.antigem.moviehub

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

class DetailActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private var movie: Movie? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)
        db = MovieDb(this)
        val id = intent.getLongExtra("id", -1L)
        val m = db.byId(id)
        if (m == null) { finish(); return }
        movie = m

        val bmp = loadBitmapScaled(m.posterPath, 800, 600)
        if (bmp != null) findViewById<ImageView>(R.id.poster).setImageBitmap(bmp)
        findViewById<TextView>(R.id.sizeText).text =
            "${MovieStorage.humanSize(m.sizeBytes)}" + if (m.posMs > 0) " · Resume at ${fmtTime(m.posMs)}" else ""
        findViewById<EditText>(R.id.titleInput).setText(m.title)
        findViewById<EditText>(R.id.yearInput).setText(m.year)
        if (m.showId > 0) {
            findViewById<View>(R.id.episodeNumberRow).visibility = View.VISIBLE
            findViewById<EditText>(R.id.seasonNumberInput).setText(m.seasonNumber.toString())
            findViewById<EditText>(R.id.episodeNumberInput).setText(m.episodeNumber.toString())
            findViewById<Button>(R.id.playBtn).text = "▶ Play episode"
        }
        findViewById<EditText>(R.id.genreInput).setText(m.genre)
        findViewById<EditText>(R.id.synopsisInput).setText(m.synopsis)
        findViewById<EditText>(R.id.notesInput).setText(db.note(m.id))
        findViewById<CheckBox>(R.id.watchlistCheck).isChecked = m.watchlist == 1
        findViewById<CheckBox>(R.id.favoriteCheck).isChecked = m.favorite == 1
        findViewById<android.widget.RatingBar>(R.id.ratingBar).rating = m.userRating.toFloat()
        findViewById<Button>(R.id.posterBtn).setOnClickListener { showPosterPicker(m) }
        findViewById<Button>(R.id.metadataLookupBtn).setOnClickListener { beginMetadataLookup(m) }
        updateFolderBtn(m)
        findViewById<Button>(R.id.folderBtn).setOnClickListener { showFolderPicker(m) }

        findViewById<Button>(R.id.playBtn).setOnClickListener {
            saveFields(quiet = true)
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", m.id))
        }
        findViewById<Button>(R.id.finishedBtn).setOnClickListener {
            val dur = if (m.durationMs > 0) m.durationMs else 1L
            db.updateProgress(m.id, dur, dur)
            Toast.makeText(this, "Marked finished — removed from Continue Watching", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<Button>(R.id.resetBtn).setOnClickListener {
            db.updateProgress(m.id, 0, m.durationMs)
            Toast.makeText(this, "Progress reset — will play from the beginning", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<Button>(R.id.saveBtn).setOnClickListener { saveFields(); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show(); finish() }
        findViewById<Button>(R.id.deleteBtn).setOnClickListener {
            AlertDialog.Builder(this).setTitle("Move movie to Recently Deleted?")
                .setMessage("The movie and poster will be hidden from your library but kept safely inside MovieHub. You can restore it later or permanently delete it from Recently Deleted. Any original file outside MovieHub will be left untouched.")
                .setPositiveButton("Move to Recently Deleted") { _, _ ->
                    db.moveToRecentlyDeleted(m.id)
                    Toast.makeText(this, "Moved to Recently Deleted", Toast.LENGTH_SHORT).show()
                    finish()
                }
                .setNegativeButton("Cancel", null).show()
        }
    }

    private fun beginMetadataLookup(m: Movie) {
        val prefs = getSharedPreferences("moviehub_metadata", MODE_PRIVATE)
        val existingKey = prefs.getString("omdb_key", "").orEmpty()
        val keyInput = EditText(this).apply {
            hint = "OMDb API key (free key from omdbapi.com)"
            setSingleLine(true)
            setText(existingKey)
        }
        val dialog = AlertDialog.Builder(this).setTitle("Optional metadata lookup")
            .setMessage("MovieHub can look up the title, year, genre, and synopsis using OMDb. Your movie title will be sent to that service. An API key is required; MovieHub does not upload your video.")
            .setView(keyInput)
            .setPositiveButton("Continue") { _, _ ->
                val key = keyInput.text.toString().trim()
                if (key.isBlank()) { Toast.makeText(this, "Enter an OMDb API key to continue", Toast.LENGTH_LONG).show(); return@setPositiveButton }
                prefs.edit().putString("omdb_key", key).apply()
                fetchMetadata(m.title, key)
            }.setNegativeButton("Cancel", null).create()
        dialog.show()
    }

    private fun fetchMetadata(title: String, key: String) {
        if (title.isBlank()) { Toast.makeText(this, "Add a title first", Toast.LENGTH_SHORT).show(); return }
        Toast.makeText(this, "Looking up title…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val query = URLEncoder.encode(title, "UTF-8")
                val apiKey = URLEncoder.encode(key, "UTF-8")
                val connection = (URL("https://www.omdbapi.com/?apikey=$apiKey&t=$query&plot=short").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 10000; readTimeout = 10000
                }
                val payload = try { connection.inputStream.bufferedReader().use { it.readText() } } finally { connection.disconnect() }
                val result = JSONObject(payload)
                if (!result.optBoolean("Response", false)) throw IllegalStateException(result.optString("Error", "No matching title found"))
                runOnUiThread {
                    findViewById<EditText>(R.id.titleInput).setText(result.optString("Title", title))
                    findViewById<EditText>(R.id.yearInput).setText(result.optString("Year", ""))
                    findViewById<EditText>(R.id.genreInput).setText(result.optString("Genre", ""))
                    findViewById<EditText>(R.id.synopsisInput).setText(result.optString("Plot", ""))
                    Toast.makeText(this, "Details loaded. Review them and tap Save changes.", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Metadata lookup failed: ${e.message ?: "network error"}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun updateFolderBtn(m: Movie) {
        val f = if (m.folderId > 0) db.folder(m.folderId) else null
        findViewById<Button>(R.id.folderBtn).text =
            "📁 Folder: " + (f?.let { "${it.name} ${if (it.type == "short") "(Shorts)" else ""}" } ?: "none — tap to add")
    }

    private fun showFolderPicker(m: Movie) {
        val folders = db.folders()
        val labels = arrayOf("No folder") + folders.map { it.name + if (it.type == "short") " ⚡" else "" }
        var checked = 0
        if (m.folderId > 0) {
            val idx = folders.indexOfFirst { it.id == m.folderId }
            if (idx >= 0) checked = idx + 1
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Move to folder")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val targetId = if (which == 0) 0L else folders[which - 1].id
                m.folderId = targetId
                db.setMovieFolder(m.id, targetId)
                updateFolderBtn(m)
                Toast.makeText(this,
                    if (targetId == 0L) "Removed from folder" else "Moved to ${folders[which - 1].name}",
                    Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveFields(quiet: Boolean = false) {
        val m = movie ?: return
        val title = findViewById<EditText>(R.id.titleInput).text.toString().trim()
        if (title.isEmpty() && !quiet) { Toast.makeText(this, "Title is required", Toast.LENGTH_SHORT).show(); return }
        if (title.isNotEmpty()) m.title = title
        m.year = findViewById<EditText>(R.id.yearInput).text.toString().trim()
        if (m.showId > 0) {
            m.seasonNumber = findViewById<EditText>(R.id.seasonNumberInput).text.toString().toIntOrNull()?.takeIf { it > 0 } ?: m.seasonNumber
            m.episodeNumber = findViewById<EditText>(R.id.episodeNumberInput).text.toString().toIntOrNull()?.takeIf { it > 0 } ?: m.episodeNumber
        }
        m.genre = findViewById<EditText>(R.id.genreInput).text.toString().trim()
        m.synopsis = findViewById<EditText>(R.id.synopsisInput).text.toString().trim()
        db.saveNote(m.id, findViewById<EditText>(R.id.notesInput).text.toString())
        m.watchlist = if (findViewById<CheckBox>(R.id.watchlistCheck).isChecked) 1 else 0
        m.favorite = if (findViewById<CheckBox>(R.id.favoriteCheck).isChecked) 1 else 0
        m.userRating = findViewById<android.widget.RatingBar>(R.id.ratingBar).rating.toInt()
        db.update(m)
    }

    private fun showPosterPicker(m: Movie) {
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val preview = android.widget.ImageView(this).apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(-1, 520)
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF1A2238.toInt())
        }
        val seek = android.widget.SeekBar(this).apply { max = 1000; progress = 100 }
        val hint = TextView(this).apply {
            text = "Drag to scrub the movie, then Use this frame"
            setTextColor(0xFF666666.toInt())
        }
        container.addView(preview); container.addView(seek); container.addView(hint)
        var fraction = 0.1f
        fun loadFrame(f: Float) {
            val bmp = MovieStorage.frameAtFraction(java.io.File(m.filePath), f)
            if (bmp != null) preview.setImageBitmap(bmp)
        }
        loadFrame(fraction)
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                fraction = p / 1000f
                if (fromUser) loadFrame(fraction)
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        android.app.AlertDialog.Builder(this)
            .setTitle("Choose poster frame")
            .setView(container)
            .setPositiveButton("Use this frame") { _, _ ->
                val path = MovieStorage.extractPosterAtFraction(this, java.io.File(m.filePath), fraction, m.hash)
                if (path != null) {
                    m.posterPath = path; db.update(m)
                    findViewById<android.widget.ImageView>(R.id.poster)
                        .setImageBitmap(loadBitmapScaled(path, 800, 600))
                    Toast.makeText(this, "Poster updated", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(this, "Could not extract frame", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
