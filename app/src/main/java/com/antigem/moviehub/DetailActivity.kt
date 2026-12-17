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
import androidx.appcompat.app.AppCompatActivity
import java.io.File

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
        findViewById<EditText>(R.id.genreInput).setText(m.genre)
        findViewById<EditText>(R.id.synopsisInput).setText(m.synopsis)
        findViewById<CheckBox>(R.id.watchlistCheck).isChecked = m.watchlist == 1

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
            AlertDialog.Builder(this).setTitle("Delete movie?")
                .setMessage("This permanently deletes '${m.title}' from MovieHub and frees ${MovieStorage.humanSize(m.sizeBytes)}.")
                .setPositiveButton("Delete") { _, _ ->
                    try { File(m.filePath).delete() } catch (e: Exception) {}
                    if (m.originalDeleted == 0 && !m.sourceUri.isNullOrEmpty()) {
                        try { MovieStorage.tryDeleteAndVerifyOriginal(this, android.net.Uri.parse(m.sourceUri)) } catch (e: Exception) { }
                    }
                    try { m.posterPath?.let { File(it).delete() } } catch (e: Exception) {}
                    db.delete(m.id); finish()
                }
                .setNegativeButton("Cancel", null).show()
        }
    }

    private fun saveFields(quiet: Boolean = false) {
        val m = movie ?: return
        val title = findViewById<EditText>(R.id.titleInput).text.toString().trim()
        if (title.isEmpty() && !quiet) { Toast.makeText(this, "Title is required", Toast.LENGTH_SHORT).show(); return }
        if (title.isNotEmpty()) m.title = title
        m.year = findViewById<EditText>(R.id.yearInput).text.toString().trim()
        m.genre = findViewById<EditText>(R.id.genreInput).text.toString().trim()
        m.synopsis = findViewById<EditText>(R.id.synopsisInput).text.toString().trim()
        m.watchlist = if (findViewById<CheckBox>(R.id.watchlistCheck).isChecked) 1 else 0
        db.update(m)
    }
}
