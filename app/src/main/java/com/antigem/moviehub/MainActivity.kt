package com.antigem.moviehub

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private lateinit var continueAdapter: MovieAdapter
    private lateinit var libraryAdapter: MovieAdapter
    private lateinit var continueRv: RecyclerView
    private lateinit var emptyText: TextView
    private var watchlistOnly = false
    private var query = ""
    private var genreFilter = ""
    private var featured: Movie? = null
    private lateinit var chipsAdapter: GenreChipAdapter
    private lateinit var heroTitle: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroBadge: TextView
    private lateinit var heroPoster: android.widget.ImageView
    private lateinit var heroPlayBtn: Button
    private lateinit var heroDetailBtn: Button
    private var gridSpan = 3
    private var sortIndex = 0

    private val pickDocs = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importUris(uris)
    }
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            try {
                contentResolver.takePersistableUriPermission(treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: Exception) { }
            val videos = MovieStorage.collectTreeVideos(this, treeUri)
            if (videos.isEmpty()) Toast.makeText(this, "No videos found in that folder", Toast.LENGTH_LONG).show()
            else importUris(videos)
        }
    }
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) exportMetadata(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        db = MovieDb(this)
        // Clean interrupted-import leftovers
        MovieStorage.tmpDir(this).listFiles()?.forEach { it.delete() }

        continueRv = findViewById(R.id.continueRv)
        val libraryRv: RecyclerView = findViewById(R.id.libraryRv)
        emptyText = findViewById(R.id.emptyText)
        val search: EditText = findViewById(R.id.searchInput)

        continueAdapter = MovieAdapter(R.layout.item_continue, emptyList(),
            onClick = { playMovie(it) }, onLongClick = { openDetail(it) })
        libraryAdapter = MovieAdapter(R.layout.item_movie, emptyList(),
            onClick = { playMovie(it) }, onLongClick = { openDetail(it) })
        continueRv.adapter = continueAdapter
        continueRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        val chipsRv: RecyclerView = findViewById(R.id.chipsRv)
        chipsAdapter = GenreChipAdapter(listOf(""), "") { g -> genreFilter = g; refresh() }
        chipsRv.adapter = chipsAdapter
        chipsRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        heroTitle = findViewById(R.id.heroTitle)
        heroMeta = findViewById(R.id.heroMeta)
        heroBadge = findViewById(R.id.heroBadge)
        heroPoster = findViewById(R.id.heroPoster)
        heroPlayBtn = findViewById(R.id.heroPlayBtn)
        heroDetailBtn = findViewById(R.id.heroDetailBtn)
        heroPlayBtn.setOnClickListener {
            val f = featured
            if (f == null) pickDocs.launch(arrayOf("video/*"))
            else startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", f.id))
        }
        heroDetailBtn.setOnClickListener { featured?.let { openDetail(it) } }
        libraryRv.adapter = libraryAdapter
        gridSpan = (resources.configuration.screenWidthDp / 170).coerceIn(2, 6)
        libraryRv.layoutManager = GridLayoutManager(this, gridSpan)

        findViewById<Button>(R.id.importBtn).setOnClickListener {
            pickDocs.launch(arrayOf("video/*"))
        }
        val wlBtn = findViewById<Button>(R.id.watchlistBtn)
        wlBtn.setOnClickListener {
            watchlistOnly = !watchlistOnly
            wlBtn.text = if (watchlistOnly) "★ Watchlist" else "☆ Watchlist"
            refresh()
        }
        findViewById<Button>(R.id.storageBtn).setOnClickListener { showStorage() }
        findViewById<Button>(R.id.folderBtn).setOnClickListener { pickFolder.launch(null) }
        val prefs = getSharedPreferences("moviehub", MODE_PRIVATE)
        val presetSpinner = findViewById<android.widget.Spinner>(R.id.presetSpinner)
        val presetLabels = CompressPreset.values().map { it.label }.toTypedArray()
        presetSpinner.adapter = android.widget.ArrayAdapter(this,
            android.R.layout.simple_spinner_item, presetLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        presetSpinner.setSelection(CompressPreset.fromPrefs(this).ordinal)
        presetSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                CompressPreset.save(this@MainActivity, CompressPreset.values()[pos])
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        val sortSpinner = findViewById<android.widget.Spinner>(R.id.sortSpinner)
        val sortOptions = arrayOf("Newest first", "Title A-Z", "Largest first", "Last watched")
        sortSpinner.adapter = android.widget.ArrayAdapter(this,
            android.R.layout.simple_spinner_item, sortOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        sortIndex = prefs.getInt("sort", 0)
        sortSpinner.setSelection(sortIndex)
        sortSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                sortIndex = pos
                getSharedPreferences("moviehub", MODE_PRIVATE).edit().putInt("sort", pos).apply()
                refresh()
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        handleShareIntent(intent)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { query = s?.toString()?.trim()?.lowercase() ?: ""; refresh() }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    override fun onResume() {
        super.onResume()
        val span = (resources.configuration.screenWidthDp / 170).coerceIn(2, 6)
        if (span != gridSpan) {
            gridSpan = span
            findViewById<RecyclerView>(R.id.libraryRv).layoutManager = GridLayoutManager(this, span)
        }
        refresh()
    }

    private fun playMovie(m: Movie) {
        startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", m.id))
    }

    private fun openDetail(m: Movie) {
        startActivity(Intent(this, DetailActivity::class.java).putExtra("id", m.id))
    }

    private fun refresh() {
        val all = db.all()
        val genres = all.map { it.genre.trim() }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }
        if (genreFilter.isNotEmpty() && genreFilter !in genres) genreFilter = ""
        chipsAdapter.submit(listOf("") + genres, genreFilter)
        val filtered = all.filter { m ->
            val matchesQ = query.isEmpty() || m.title.lowercase().contains(query) ||
                m.genre.lowercase().contains(query) || m.year.contains(query)
            val matchesG = genreFilter.isEmpty() || m.genre.trim().equals(genreFilter, ignoreCase = true)
            matchesQ && matchesG && (!watchlistOnly || m.watchlist == 1)
        }
        val sorted = when (sortIndex) {
            1 -> filtered.sortedBy { it.title.lowercase() }
            2 -> filtered.sortedByDescending { it.sizeBytes }
            3 -> filtered.sortedByDescending { it.updatedAt }
            else -> filtered
        }
        libraryAdapter.submit(sorted)
        val cont = all.filter { it.posMs > 5000 && (it.durationMs == 0L || it.posMs < it.durationMs * 0.97) }
            .sortedByDescending { it.updatedAt }
        continueAdapter.submit(cont)
        updateHero(cont.firstOrNull() ?: all.firstOrNull())
        continueRv.visibility = if (cont.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.continueLabel).visibility = continueRv.visibility
        emptyText.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateHero(f: Movie?) {
        featured = f
        if (f == null) {
            heroBadge.text = "🎬 WELCOME TO MOVIEHUB"
            heroTitle.text = "Your library lives here"
            heroMeta.text = "Import a movie and it will feature here"
            heroPoster.setImageBitmap(null)
            heroPlayBtn.text = "+  Import a movie"
            heroDetailBtn.visibility = View.GONE
        } else {
            val resuming = f.posMs > 5000
            heroBadge.text = if (resuming) "▶ CONTINUE WATCHING" else "▶ FEATURED"
            heroTitle.text = f.title
            heroMeta.text = listOf(f.year, f.genre).filter { it.isNotBlank() }.joinToString(" · ") +
                if (resuming && f.durationMs > 0) "  ·  Resume at ${fmtTime(f.posMs)} of ${fmtTime(f.durationMs)}" else ""
            val bmp = loadBitmapScaled(f.posterPath, 1200, 800)
            if (bmp != null) heroPoster.setImageBitmap(bmp) else heroPoster.setImageBitmap(null)
            heroPlayBtn.text = if (resuming) "▶  Resume" else "▶  Play"
            heroDetailBtn.visibility = View.VISIBLE
        }
    }

    private fun importUris(uris: List<Uri>) {
        uris.forEach { u ->
            try {
                contentResolver.takePersistableUriPermission(u,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: Exception) { }
        }
        val preset = CompressPreset.fromPrefs(this)
        val dialogView = layoutInflater.inflate(R.layout.dialog_progress, null)
        val status = dialogView.findViewById<TextView>(R.id.status)
        val bar = dialogView.findViewById<ProgressBar>(R.id.bar)
        val dialog = AlertDialog.Builder(this).setTitle("Moving into MovieHub").setView(dialogView)
            .setCancelable(false).create()
        dialog.show()
        var ok = 0; var dup = 0; var failed = 0; var keptOriginals = 0
        Thread {
            uris.forEachIndexed { idx, uri ->
                runOnUiThread { status.text = "Importing ${idx + 1}/${uris.size}…" }
                try {
                    val res = MovieStorage.importUri(this, uri, preset) { pct ->
                        runOnUiThread { if (pct >= 0) bar.progress = pct }
                    }
                    if (res.duplicate || db.byHash(res.hash) != null) { dup++ }
                    else {
                        val (title, year) = MovieStorage.guessTitle(res.displayName)
                        val poster = res.postedPath ?: MovieStorage.extractPoster(this, res.file, res.hash)
                        db.insert(Movie(title = title, year = year, posterPath = poster,
                            filePath = res.file.absolutePath, sizeBytes = res.size, hash = res.hash,
                            sourceUri = uri.toString(), originalDeleted = if (res.originalDeleted) 1 else 0))
                        ok++; if (!res.originalDeleted) keptOriginals++
                    }
                } catch (e: Exception) {
                    failed++
                    runOnUiThread { status.text = "Error: ${e.message}" }
                }
            }
            runOnUiThread {
                dialog.dismiss(); refresh()
                val msg = buildString {
                    append("Imported: $ok")
                    if (dup > 0) append("\nAlready in library: $dup")
                    if (failed > 0) append("\nFailed: $failed")
                    if (keptOriginals > 0) append("\nNote: $keptOriginals original file(s) could not be deleted by Android and were kept (extra space used).")
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun showStorage() {
        val total = MovieStorage.totalBytes(this)
        val count = db.all().size
        val free = MovieStorage.freeBytes(this)
        val msg = "Movies in MovieHub: $count\nSpace used: ${MovieStorage.humanSize(total)}" +
            (if (free >= 0) "\nFree space on device: ${MovieStorage.humanSize(free)}" else "")
        AlertDialog.Builder(this).setTitle("Storage")
            .setMessage(msg + "\n\nTip: open a movie to delete it and reclaim space.")
            .setPositiveButton("Export library backup (JSON)") { _, _ -> createBackup.launch("moviehub-backup.json") }
            .setNeutralButton("Cleanup center") { _, _ -> startActivity(Intent(this, CleanupActivity::class.java)) }
            .setNegativeButton("Close", null).show()
    }

    private fun exportMetadata(uri: Uri) {
        try {
            val arr = JSONArray()
            db.all().forEach { m ->
                arr.put(JSONObject().apply {
                    put("title", m.title); put("synopsis", m.synopsis); put("genre", m.genre); put("year", m.year)
                    put("hash", m.hash); put("sizeBytes", m.sizeBytes); put("posMs", m.posMs); put("durationMs", m.durationMs)
                    put("watchlist", m.watchlist)
                })
            }
            contentResolver.openOutputStream(uri)?.use { it.write(arr.toString(2).toByteArray()) }
            Toast.makeText(this, "Backup exported", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_LONG).show() }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        try {
            if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                @Suppress("UNCHECKED_CAST")
                val list: ArrayList<Uri>? = if (android.os.Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                if (list != null) uris.addAll(list)
            } else if (intent.action == Intent.ACTION_SEND) {
                val single: Uri? = if (android.os.Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                if (single != null) uris.add(single)
            }
        } catch (e: Exception) { }
        if (uris.isNotEmpty()) importUris(uris)
    }
}
