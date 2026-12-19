package com.antigem.moviehub

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

data class CleanupItem(val kind: String, val title: String, val sub: String, val action: String, val movie: Movie)

class CleanupAdapter(
    var items: List<CleanupItem>,
    private val onAction: (CleanupItem) -> Unit,
    private val onOpen: (Movie) -> Unit
) : RecyclerView.Adapter<CleanupAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.title)
        val sub: TextView = v.findViewById(R.id.sub)
        val btn: Button = v.findViewById(R.id.actionBtn)
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_cleanup, parent, false))
    override fun getItemCount() = items.size
    override fun onBindViewHolder(h: VH, pos: Int) {
        val item = items[pos]
        h.title.text = item.title
        h.sub.text = item.sub
        h.btn.text = item.action
        h.btn.setOnClickListener { onAction(item) }
        h.itemView.setOnClickListener { if (item.kind != "missing" && item.kind != "orphan") onOpen(item.movie) }
    }
}

class CleanupActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private lateinit var adapter: CleanupAdapter
    private lateinit var emptyText: TextView
    @Volatile private var shrinkCancelled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_cleanup)
        db = MovieDb(this)
        emptyText = findViewById(R.id.cleanupEmpty)
        val rv: RecyclerView = findViewById(R.id.cleanupRv)
        adapter = CleanupAdapter(emptyList(),
            onAction = { item -> handleAction(item) },
            onOpen = { startActivity(Intent(this, DetailActivity::class.java).putExtra("id", it.id)) })
        rv.adapter = adapter
        rv.layoutManager = LinearLayoutManager(this)
        findViewById<Button>(R.id.shrinkBtn).setOnClickListener { shrinkLibrary() }
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun buildItems(): List<CleanupItem> {
        val all = db.all()
        val items = mutableListOf<CleanupItem>()
        all.filter { it.originalDeleted == 0 && !it.sourceUri.isNullOrEmpty() }.sortedByDescending { it.sizeBytes }
            .forEach { m ->
                items.add(CleanupItem("kept", "Original kept: ${m.title}",
                    "${MovieStorage.humanSize(m.sizeBytes)} — the copy in gallery/Files was not deleted. Tap Retry to delete it now.",
                    "Retry delete", m))
            }
        all.filter { !File(it.filePath).exists() }.forEach { m ->
            items.add(CleanupItem("missing", "Missing file: ${m.title}",
                "The movie file is gone from app storage. Remove this library entry.",
                "Remove entry", m))
        }
        val indexedPaths = all.map { File(it.filePath).absolutePath }.toSet()
        MovieStorage.moviesDir(this).listFiles()?.filter { it.isFile && it.absolutePath !in indexedPaths }
            ?.forEach { file ->
                items.add(CleanupItem("orphan", "Unlisted video: ${file.name}",
                    "${MovieStorage.humanSize(file.length())} — a completed video copy exists in MovieHub storage but has no library record. Recover it instead of losing it.",
                    "Recover", Movie(title = file.nameWithoutExtension, filePath = file.absolutePath,
                        sizeBytes = file.length(), hash = file.nameWithoutExtension)))
            }
        val byTitle = all.groupBy { it.title.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .filter { it.key.isNotEmpty() && it.value.size > 1 }
        byTitle.values.forEach { group ->
            group.forEach { m ->
                items.add(CleanupItem("duplicate", "Possible duplicate: ${m.title}",
                    "${MovieStorage.humanSize(m.sizeBytes)} · ${m.year} — same title appears ${group.size} times. Tap to review.",
                    "Review", m))
            }
        }
        all.sortedByDescending { it.sizeBytes }.take(10).forEach { m ->
            items.add(CleanupItem("largest", m.title,
                "${MovieStorage.humanSize(m.sizeBytes)} · biggest movies first. Tap to open.",
                "Open", m))
        }
        return items
    }

    private fun refresh() {
        val items = buildItems()
        adapter.items = items; adapter.notifyDataSetChanged()
        emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun handleAction(item: CleanupItem) {
        val m = item.movie
        when (item.kind) {
            "kept" -> {
                val uri = try { Uri.parse(m.sourceUri) } catch (e: Exception) { null }
                if (uri == null) { Toast.makeText(this, "Original location unknown", Toast.LENGTH_SHORT).show(); return }
                Toast.makeText(this, "Deleting original…", Toast.LENGTH_SHORT).show()
                Thread {
                    val ok = MovieStorage.tryDeleteAndVerifyOriginal(this, uri)
                    runOnUiThread {
                        if (ok) { m.originalDeleted = 1; db.update(m); Toast.makeText(this, "Original deleted — space freed", Toast.LENGTH_LONG).show() }
                        else Toast.makeText(this, "Android still won't delete it. Open it in Files and delete manually.", Toast.LENGTH_LONG).show()
                        refresh()
                    }
                }.start()
            }
            "missing" -> {
                AlertDialog.Builder(this).setTitle("Remove entry?")
                    .setMessage("'${m.title}' has no file. Remove its library entry?")
                    .setPositiveButton("Remove") { _, _ -> db.delete(m.id); refresh() }
                    .setNegativeButton("Cancel", null).show()
            }
            "orphan" -> {
                AlertDialog.Builder(this).setTitle("Recover imported video?")
                    .setMessage("MovieHub found a video file that is not linked to a library entry. It will be verified and added without deleting any original outside MovieHub.")
                    .setPositiveButton("Recover") { _, _ ->
                        Thread {
                            try {
                                val file = File(m.filePath)
                                if (!file.isFile) throw IllegalStateException("The video file is no longer available")
                                val hash = MovieStorage.hashFile(file)
                                if (db.byHash(hash) != null) {
                                    throw IllegalStateException("A movie with the same video content is already in your library. No file was changed.")
                                }
                                val poster = MovieStorage.extractPoster(this, file, hash)
                                val recovered = Movie(title = m.title.ifBlank { "Recovered movie" },
                                    posterPath = poster, filePath = file.absolutePath, sizeBytes = file.length(), hash = hash,
                                    originalDeleted = 1, sourceUri = null)
                                val id = db.insert(recovered)
                                if (id <= 0L) throw IllegalStateException("Could not create the library entry")
                                runOnUiThread {
                                    Toast.makeText(this, "Video recovered to your library", Toast.LENGTH_LONG).show()
                                    refresh()
                                }
                            } catch (e: Exception) {
                                runOnUiThread {
                                    AlertDialog.Builder(this).setTitle("Recovery failed")
                                        .setMessage(e.message ?: "Could not recover this video")
                                        .setPositiveButton("OK", null).show()
                                }
                            }
                        }.start()
                    }
                    .setNegativeButton("Cancel", null).show()
            }
            else -> startActivity(Intent(this, DetailActivity::class.java).putExtra("id", m.id))
        }
    }

    private fun shrinkLibrary() {
        val preset = CompressPreset.fromPrefs(this)
        if (preset == CompressPreset.OFF) {
            Toast.makeText(this, "Compression is set to Off — pick Compact/Balanced/Quality on the main screen first", Toast.LENGTH_LONG).show()
            return
        }
        val movies = db.all().sortedByDescending { it.sizeBytes }
        if (movies.isEmpty()) { Toast.makeText(this, "Library is empty", Toast.LENGTH_SHORT).show(); return }
        shrinkCancelled = false
        val dialogView = layoutInflater.inflate(R.layout.dialog_progress, null)
        val status = dialogView.findViewById<TextView>(R.id.status)
        val bar = dialogView.findViewById<ProgressBar>(R.id.bar)
        val dialog = AlertDialog.Builder(this).setTitle("Shrinking library (" + CompressPreset.fromPrefs(this).label + ")")
            .setView(dialogView)
            .setNegativeButton("Cancel after current") { _, _ -> shrinkCancelled = true }
            .create()
        dialog.show()
        Thread {
            var savedTotal = 0L; var shrunk = 0
            movies.forEachIndexed { idx, m ->
                if (shrinkCancelled) return@forEachIndexed
                runOnUiThread { status.text = "Shrinking ${m.title} (${idx + 1}/${movies.size})…"; bar.progress = 0 }
                val before = m.sizeBytes
                val ok = try {
                    MovieStorage.shrinkMovie(this, m, preset) { p -> runOnUiThread { bar.progress = p } }
                } catch (e: Exception) { false }
                if (ok) {
                    db.update(m); savedTotal += (before - m.sizeBytes); shrunk++
                }
            }
            runOnUiThread {
                dialog.dismiss(); refresh()
                Toast.makeText(this,
                    if (shrunk == 0) "Nothing got smaller — library already optimally compressed."
                    else "Shrunk $shrunk movie(s), saved ${MovieStorage.humanSize(savedTotal)}.",
                    Toast.LENGTH_LONG).show()
            }
        }.start()
    }
}
