package com.antigem.moviehub

import android.app.AlertDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class TrashAdapter(
    var movies: List<Movie>,
    private val onRestore: (Movie) -> Unit,
    private val onDelete: (Movie) -> Unit
) : RecyclerView.Adapter<TrashAdapter.Holder>() {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.trashTitle)
        val meta: TextView = view.findViewById(R.id.trashMeta)
        val restore: Button = view.findViewById(R.id.restoreBtn)
        val delete: Button = view.findViewById(R.id.deleteForeverBtn)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_trash, parent, false))

    override fun getItemCount(): Int = movies.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val movie = movies[position]
        holder.title.text = movie.title
        val date = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(movie.deletedAt))
        holder.meta.text = "${MovieStorage.humanSize(movie.sizeBytes)} · Deleted $date"
        holder.restore.setOnClickListener { onRestore(movie) }
        holder.delete.setOnClickListener { onDelete(movie) }
    }
}

class TrashActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private lateinit var adapter: TrashAdapter
    private lateinit var emptyText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trash)
        db = MovieDb(this)
        emptyText = findViewById(R.id.trashEmpty)
        val list = findViewById<RecyclerView>(R.id.trashRv)
        adapter = TrashAdapter(emptyList(), ::restoreMovie, ::confirmDeleteMovie)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        findViewById<Button>(R.id.emptyTrashBtn).setOnClickListener { confirmEmptyTrash() }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val items = db.recentlyDeleted().sortedByDescending { it.deletedAt }
        adapter.movies = items
        adapter.notifyDataSetChanged()
        emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.emptyTrashBtn).isEnabled = items.isNotEmpty()
    }

    private fun restoreMovie(movie: Movie) {
        if (!File(movie.filePath).isFile) {
            AlertDialog.Builder(this).setTitle("Movie file is missing")
                .setMessage("MovieHub cannot restore this entry because its private video copy is missing. It will remain in Recently Deleted until you remove the entry.")
                .setPositiveButton("OK", null).show()
            return
        }
        db.restoreFromRecentlyDeleted(movie.id)
        Toast.makeText(this, "${movie.title} restored to your library", Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun confirmDeleteMovie(movie: Movie) {
        AlertDialog.Builder(this)
            .setTitle("Permanently delete movie?")
            .setMessage("This permanently deletes MovieHub's private copy and poster. Any original file outside MovieHub will be left untouched. This cannot be undone.")
            .setPositiveButton("Delete permanently") { _, _ ->
                Thread {
                    val success = permanentlyDelete(movie)
                    runOnUiThread {
                        Toast.makeText(this,
                            if (success) "Movie permanently deleted"
                            else "Could not delete the MovieHub copy. It remains in Recently Deleted.",
                            Toast.LENGTH_LONG).show()
                        refresh()
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmEmptyTrash() {
        val count = db.recentlyDeleted().size
        if (count == 0) return
        AlertDialog.Builder(this)
            .setTitle("Empty Recently Deleted?")
            .setMessage("Permanently delete up to $count MovieHub video copies and their posters? Original files outside MovieHub will not be touched.")
            .setPositiveButton("Empty trash") { _, _ ->
                Thread {
                    var removed = 0
                    var failed = 0
                    db.recentlyDeleted().forEach { movie ->
                        if (permanentlyDelete(movie)) removed++ else failed++
                    }
                    runOnUiThread {
                        Toast.makeText(this,
                            if (failed == 0) "Permanently deleted $removed movie(s)"
                            else "Deleted $removed; $failed could not be deleted and remain in Recently Deleted",
                            Toast.LENGTH_LONG).show()
                        refresh()
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun permanentlyDelete(movie: Movie): Boolean {
        val video = File(movie.filePath)
        val removed = try { !video.exists() || video.delete() } catch (e: Exception) { false }
        if (!removed) return false
        try { movie.posterPath?.let { File(it).delete() } } catch (e: Exception) { }
        db.delete(movie.id)
        return true
    }
}
