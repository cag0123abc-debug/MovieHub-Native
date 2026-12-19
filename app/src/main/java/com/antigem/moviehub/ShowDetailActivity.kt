package com.antigem.moviehub

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

class ShowDetailActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private var showId: Long = 0
    private lateinit var adapter: MovieAdapter

    private val pickEpisodes = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) askEpisodeNumbering(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_show_detail)
        db = MovieDb(this)
        showId = intent.getLongExtra("showId", 0L)
        val show = db.show(showId)
        if (show == null) { finish(); return }
        findViewById<TextView>(R.id.showDetailHeading).text = "📺 " + show.title
        findViewById<EditText>(R.id.showTitleInput).setText(show.title)
        findViewById<EditText>(R.id.showYearInput).setText(show.year)
        findViewById<EditText>(R.id.showSynopsisInput).setText(show.synopsis)

        val rv = findViewById<RecyclerView>(R.id.episodesRv)
        adapter = MovieAdapter(R.layout.item_movie, emptyList(),
            onClick = { movie -> startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", movie.id)) },
            onLongClick = { movie -> startActivity(Intent(this, DetailActivity::class.java).putExtra("id", movie.id)) })
        rv.layoutManager = GridLayoutManager(this, (resources.configuration.screenWidthDp / 170).coerceIn(2, 5))
        rv.adapter = adapter

        findViewById<Button>(R.id.saveShowBtn).setOnClickListener { saveShow() }
        findViewById<Button>(R.id.importEpisodesBtn).setOnClickListener {
            pickEpisodes.launch(arrayOf("video/*"))
        }
        refresh()
    }

    override fun onResume() { super.onResume(); if (::db.isInitialized) refresh() }

    private fun saveShow() {
        val title = findViewById<EditText>(R.id.showTitleInput).text.toString().trim()
        if (title.isEmpty()) {
            Toast.makeText(this, "Show title is required", Toast.LENGTH_SHORT).show()
            return
        }
        val show = db.show(showId) ?: return
        show.title = title
        show.year = findViewById<EditText>(R.id.showYearInput).text.toString().trim()
        show.synopsis = findViewById<EditText>(R.id.showSynopsisInput).text.toString().trim()
        db.updateShow(show)
        findViewById<TextView>(R.id.showDetailHeading).text = "📺 " + show.title
        Toast.makeText(this, "Show details saved", Toast.LENGTH_SHORT).show()
    }

    private fun askEpisodeNumbering(uris: List<android.net.Uri>) {
        val existingEpisodes = db.episodesInShow(showId)
        val defaultSeason = (existingEpisodes.maxOfOrNull { it.seasonNumber } ?: 1).coerceAtLeast(1)
        val nextForSeason = (existingEpisodes.filter { it.seasonNumber == defaultSeason }.maxOfOrNull { it.episodeNumber } ?: 0) + 1
        val seasonInput = EditText(this).apply {
            hint = "Season number"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(defaultSeason.toString())
        }
        val episodeInput = EditText(this).apply {
            hint = "First episode number"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(nextForSeason.toString())
        }
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(36, 8, 36, 0)
            addView(seasonInput); addView(episodeInput)
        }
        AlertDialog.Builder(this).setTitle("Number these episodes")
            .setMessage("Selected files are assigned episode numbers in the order Android returns them. You can edit individual episode titles afterward.")
            .setView(layout)
            .setPositiveButton("Continue") { _, _ ->
                val season = seasonInput.text.toString().toIntOrNull()
                val firstEpisode = episodeInput.text.toString().toIntOrNull()
                if (season == null || season < 1 || firstEpisode == null || firstEpisode < 1) {
                    Toast.makeText(this, "Enter positive season and episode numbers", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                ImportHelper.importIntoFolder(this, db, uris, 0L, showId, season, firstEpisode) { refresh() }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun refresh() {
        val show = db.show(showId) ?: run { finish(); return }
        val episodes = db.episodesInShow(showId)
        adapter.submit(episodes)
        findViewById<TextView>(R.id.episodesMeta).text = "Episodes · ${episodes.size}"
        findViewById<View>(R.id.episodesEmpty).visibility = if (episodes.isEmpty()) View.VISIBLE else View.GONE
    }
}