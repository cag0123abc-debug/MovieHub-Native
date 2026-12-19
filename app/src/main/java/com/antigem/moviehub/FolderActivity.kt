package com.antigem.moviehub

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

class FolderActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private var folderId: Long = 0
    private var folder: Folder? = null
    private var contents: List<Movie> = emptyList()
    private lateinit var adapter: MovieAdapter
    private lateinit var nameText: TextView
    private lateinit var metaText: TextView
    private lateinit var emptyText: TextView

    private val pickNew = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) ImportHelper.importIntoFolder(this, db, uris, folderId) { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_folder)
        db = MovieDb(this)
        folderId = intent.getLongExtra("folderId", 0L)
        nameText = findViewById(R.id.folderNameText)
        metaText = findViewById(R.id.folderMetaText)
        emptyText = findViewById(R.id.folderEmpty)
        val rv: RecyclerView = findViewById(R.id.folderRv)
        adapter = MovieAdapter(R.layout.item_movie, emptyList(),
            onClick = { m ->
                val f = folder
                if (f != null && f.type == "short") {
                    val idx = contents.indexOfFirst { it.id == m.id }
                    startActivity(Intent(this, ShortsActivity::class.java)
                        .putExtra("folderId", folderId).putExtra("startIndex", idx.coerceAtLeast(0)))
                } else {
                    startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", m.id))
                }
            },
            onLongClick = { m ->
                startActivity(Intent(this, DetailActivity::class.java).putExtra("id", m.id))
            })
        rv.adapter = adapter
        val span = (resources.configuration.screenWidthDp / 170).coerceIn(2, 6)
        rv.layoutManager = GridLayoutManager(this, span)

        findViewById<Button>(R.id.watchBtn).setOnClickListener {
            startActivity(Intent(this, ShortsActivity::class.java)
                .putExtra("folderId", folderId).putExtra("startIndex", 0))
        }
        findViewById<Button>(R.id.addExistingBtn).setOnClickListener { showAddExisting() }
        findViewById<Button>(R.id.importNewBtn).setOnClickListener { pickNew.launch(arrayOf("video/*")) }
        findViewById<Button>(R.id.renameBtn).setOnClickListener { showRename() }
        findViewById<Button>(R.id.deleteFolderBtn).setOnClickListener { confirmDeleteFolder() }
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val f = db.folder(folderId)
        if (f == null) { finish(); return }
        folder = f
        contents = db.moviesInFolder(folderId)
        val isShort = f.type == "short"
        nameText.text = (if (isShort) "⚡ " else "🎬 ") + f.name
        val total = contents.sumOf { it.sizeBytes }
        metaText.text = (if (isShort) "Shorts folder · " else "Movies folder · ") +
            "${contents.size} item(s)" + if (total > 0) " · ${MovieStorage.humanSize(total)}" else ""
        findViewById<Button>(R.id.watchBtn).visibility = if (isShort) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.folderHint).text =
            if (isShort) "Tap opens the vertical swipe viewer · hold for details"
            else "Tap to play · hold for details"
        adapter.submit(contents)
        emptyText.visibility = if (contents.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showAddExisting() {
        val candidates = db.all().filter { it.folderId != folderId }
        if (candidates.isEmpty()) {
            Toast.makeText(this, "No other movies in your library yet — import some first", Toast.LENGTH_LONG).show()
            return
        }
        val checked = BooleanArray(candidates.size)
        val labels = candidates.map { m ->
            m.title + " · " + MovieStorage.humanSize(m.sizeBytes) +
                if (m.folderId > 0) " (in ${db.folder(m.folderId)?.name ?: "folder"})" else ""
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Add movies to ${folder?.name ?: "folder"}")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Add selected") { _, _ ->
                val chosen = candidates.filterIndexed { i, _ -> checked[i] }
                if (chosen.isEmpty()) return@setPositiveButton
                chosen.forEach { db.setMovieFolder(it.id, folderId) }
                Toast.makeText(this, "Added ${chosen.size} movie(s)", Toast.LENGTH_SHORT).show()
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRename() {
        val f = folder ?: return
        val input = EditText(this).apply { setText(f.name); setSelection(f.name.length) }
        AlertDialog.Builder(this)
            .setTitle("Rename folder")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) { db.renameFolder(folderId, name); refresh() }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteFolder() {
        val f = folder ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete folder '${f.name}'?")
            .setMessage("Only the grouping is removed — the movies stay in your library.")
            .setPositiveButton("Delete folder") { _, _ ->
                db.deleteFolder(folderId)
                if (db.folders().none { it.type == f.type }) {
                    db.createFolder(if (f.type == "short") "Shorts" else "Movies", f.type)
                }
                Toast.makeText(this, "Folder deleted — movies kept in library", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
