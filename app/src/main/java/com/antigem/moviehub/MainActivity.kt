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
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private lateinit var continueAdapter: MovieAdapter
    private lateinit var recentAdapter: MovieAdapter
    private lateinit var foldersAdapter: FolderAdapter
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
    private lateinit var heroSynopsis: TextView
    private lateinit var homeScroll: androidx.core.widget.NestedScrollView
    private val navButtonPairs = mutableListOf<Pair<Button, String>>()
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
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) exportLibraryBackup(uri)
    }
    private val pickBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreLibraryBackup(uri)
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
        recentAdapter = MovieAdapter(R.layout.item_continue, emptyList(),
            onClick = { playMovie(it) }, onLongClick = { openDetail(it) })
        libraryAdapter = MovieAdapter(R.layout.item_movie, emptyList(),
            onClick = { playMovie(it) }, onLongClick = { openDetail(it) },
            onSelectionChanged = { count -> updateBatchBar(count) })
        continueRv.adapter = continueAdapter
        continueRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        val recentRv: RecyclerView = findViewById(R.id.recentRv)
        recentRv.adapter = recentAdapter
        recentRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        findViewById<Button>(R.id.selectBtn).setOnClickListener {
            libraryAdapter.setSelectionMode(!libraryAdapter.selectionMode)
        }
        findViewById<Button>(R.id.batchCancelBtn).setOnClickListener { libraryAdapter.setSelectionMode(false) }
        findViewById<Button>(R.id.batchWatchlistBtn).setOnClickListener { batchWatchlist() }
        findViewById<Button>(R.id.batchDeleteBtn).setOnClickListener { batchDelete() }
        findViewById<Button>(R.id.batchCompressBtn).setOnClickListener { batchCompress() }
        foldersAdapter = FolderAdapter(emptyList()) { f -> openFolder(f) }
        val foldersRv: RecyclerView = findViewById(R.id.foldersRv)
        foldersRv.adapter = foldersAdapter
        foldersRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        findViewById<Button>(R.id.newFolderBtn).setOnClickListener { showCreateFolderDialog() }
        val chipsRv: RecyclerView = findViewById(R.id.chipsRv)
        chipsAdapter = GenreChipAdapter(listOf(""), "") { g -> genreFilter = g; refresh() }
        chipsRv.adapter = chipsAdapter
        chipsRv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        heroTitle = findViewById(R.id.heroTitle)
        heroMeta = findViewById(R.id.heroMeta)
        heroSynopsis = findViewById(R.id.heroSynopsis)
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
        libraryRv.isNestedScrollingEnabled = false

        findViewById<Button>(R.id.importBtn).setOnClickListener {
            pickDocs.launch(arrayOf("video/*"))
        }
        val wlBtn = findViewById<Button>(R.id.watchlistBtn)
        wlBtn.setOnClickListener {
            watchlistOnly = !watchlistOnly
            wlBtn.text = if (watchlistOnly) "★ Watchlist" else "☆ Watchlist"
            refresh()
            scrollToView(R.id.libraryRv)
        }
        findViewById<Button>(R.id.storageBtn).setOnClickListener { showStorage() }
        findViewById<Button>(R.id.tvShowsBtn).setOnClickListener { startActivity(Intent(this, ShowLibraryActivity::class.java)) }
        findViewById<Button>(R.id.statsBtn).setOnClickListener { showViewingStats() }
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
        val sortOptions = arrayOf("Newest first", "Title A-Z", "Largest first", "Last watched", "Title Z-A", "Recently updated")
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
        setupResponsiveNav()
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

    private fun openFolder(f: Folder) {
        val target = if (f.type == "short") ShortsActivity::class.java else FolderActivity::class.java
        startActivity(Intent(this, target).putExtra("folderId", f.id))
    }

    private fun showCreateFolderDialog() {
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val nameInput = android.widget.EditText(this).apply { hint = "Folder name (e.g. MARVEL)" }
        val radioGroup = android.widget.RadioGroup(this)
        val movieRadio = android.widget.RadioButton(this).apply { text = "🎬 Movies folder"; id = android.view.View.generateViewId() }
        val shortRadio = android.widget.RadioButton(this).apply { text = "⚡ Shorts folder (vertical swipe feed)"; id = android.view.View.generateViewId() }
        radioGroup.addView(movieRadio); radioGroup.addView(shortRadio)
        movieRadio.isChecked = true
        container.addView(nameInput); container.addView(radioGroup)
        AlertDialog.Builder(this)
            .setTitle("New folder")
            .setView(container)
            .setPositiveButton("Create") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isEmpty()) { Toast.makeText(this, "Give the folder a name", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                val type = if (shortRadio.isChecked) "short" else "movie"
                val id = db.createFolder(name, type)
                refresh()
                openFolder(Folder(id = id, name = name, type = type))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openDetail(m: Movie) {
        startActivity(Intent(this, DetailActivity::class.java).putExtra("id", m.id))
    }

    private fun refresh() {
        val all = db.all()
        val movieItems = all.filter { it.showId == 0L }
        val genres = movieItems.map { it.genre.trim() }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }
        if (genreFilter.isNotEmpty() && genreFilter !in genres) genreFilter = ""
        chipsAdapter.submit(listOf("") + genres, genreFilter)
        findViewById<RecyclerView>(R.id.chipsRv).visibility = if (genres.isEmpty()) View.GONE else View.VISIBLE
        val filtered = movieItems.filter { m ->
            val matchesQ = query.isEmpty() || m.title.lowercase().contains(query) ||
                m.genre.lowercase().contains(query) || m.year.contains(query) ||
                m.synopsis.lowercase().contains(query)
            val matchesG = genreFilter.isEmpty() || m.genre.trim().equals(genreFilter, ignoreCase = true)
            matchesQ && matchesG && (!watchlistOnly || m.watchlist == 1)
        }
        val sorted = when (sortIndex) {
            1 -> filtered.sortedBy { it.title.lowercase() }
            2 -> filtered.sortedByDescending { it.sizeBytes }
            3 -> filtered.sortedByDescending { it.updatedAt }
            4 -> filtered.sortedByDescending { it.title.lowercase() }
            5 -> filtered.sortedByDescending { it.updatedAt }
            else -> filtered
        }
        libraryAdapter.submit(sorted)
        val libraryTitle = findViewById<TextView>(R.id.libraryHeaderText)
        val libraryCount = findViewById<TextView>(R.id.libraryCountText)
        libraryTitle.text = if (watchlistOnly) "Your Watchlist" else "Your Library"
        libraryCount.text = if (watchlistOnly) {
            "${sorted.size} saved title(s) · your personal watch-later shelf"
        } else {
            "${sorted.size} movie(s) · ${movieItems.size} in your collection"
        }
        emptyText.text = if (watchlistOnly) {
            if (movieItems.isEmpty()) "Your library is empty. Import a movie to start building your watchlist."
            else "Your watchlist is empty. Open a movie and tap Add to Watchlist to save it here."
        } else if (query.isNotEmpty() || genreFilter.isNotEmpty()) {
            "No movies match these filters. Try another search or genre."
        } else {
            "No movies yet.\\nTap + Import to move a movie into MovieHub."
        }
        emptyText.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        val cont = all.filter { it.posMs > 5000 && (it.durationMs == 0L || it.posMs < it.durationMs * 0.97) }
            .sortedByDescending { it.updatedAt }
        continueAdapter.submit(cont)
        val folderList = db.folders()
        val counts = all.groupBy { it.folderId }.mapValues { it.value.size }
        foldersAdapter.submit(folderList, counts)
        val recentMovies = movieItems.sortedByDescending { it.addedAt }.take(10)
        recentAdapter.submit(recentMovies)
        val recentRv: RecyclerView = findViewById(R.id.recentRv)
        recentRv.visibility = if (recentMovies.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.recentLabel).visibility = recentRv.visibility
        updateHero(cont.firstOrNull() ?: movieItems.firstOrNull())
        continueRv.visibility = if (cont.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.continueLabel).visibility = continueRv.visibility
    }


    private fun setupResponsiveNav() {
        homeScroll = findViewById(R.id.homeScroll)
        val isTablet = resources.configuration.smallestScreenWidthDp >= 600
        findViewById<View>(R.id.sidebarNav)?.visibility = if (isTablet) View.VISIBLE else View.GONE
        findViewById<View>(R.id.bottomNav)?.visibility = if (isTablet) View.GONE else View.VISIBLE

        fun bind(id: Int, dest: String, action: () -> Unit) {
            val b = findViewById<Button>(id) ?: return
            navButtonPairs.add(b to dest)
            b.setOnClickListener { setSelectedNav(dest); action() }
        }
        bind(R.id.navHomeBtn, "home") { navHomeAction() }
        bind(R.id.navLibraryBtn, "library") { navLibraryAction() }
        bind(R.id.navSearchBtn, "search") { navSearchAction() }
        bind(R.id.navMoreBtn, "more") { showMoreMenu() }
        bind(R.id.sideHomeBtn, "home") { navHomeAction() }
        bind(R.id.sideLibraryBtn, "library") { navLibraryAction() }
        bind(R.id.sideSearchBtn, "search") { navSearchAction() }
        bind(R.id.sideMoreBtn, "more") { showMoreMenu() }
        findViewById<Button>(R.id.sideTvBtn)?.setOnClickListener {
            startActivity(Intent(this, ShowLibraryActivity::class.java))
        }
        findViewById<Button>(R.id.sideStatsBtn)?.setOnClickListener { showViewingStats() }

        // Quick access row
        findViewById<Button>(R.id.qaMoviesBtn)?.setOnClickListener { setSelectedNav("library"); navLibraryAction() }
        findViewById<Button>(R.id.qaTvBtn)?.setOnClickListener {
            startActivity(Intent(this, ShowLibraryActivity::class.java))
        }
        findViewById<Button>(R.id.qaWatchlistBtn)?.setOnClickListener {
            findViewById<Button>(R.id.watchlistBtn)?.performClick()
        }
        findViewById<Button>(R.id.qaFoldersBtn)?.setOnClickListener { scrollToView(R.id.foldersRv) }
        findViewById<Button>(R.id.qaStatsBtn)?.setOnClickListener { showViewingStats() }
        findViewById<Button>(R.id.recentSeeAllBtn)?.setOnClickListener { setSelectedNav("library"); navLibraryAction() }

        setSelectedNav("home")
    }

    private fun setSelectedNav(dest: String) {
        navButtonPairs.forEach { (btn, d) ->
            val selected = d == dest
            btn.setTextColor(android.graphics.Color.parseColor(if (selected) "#965CFF" else "#A7AEC2"))
            btn.background = resources.getDrawable(
                if (selected) R.drawable.bg_chip_selected else R.drawable.bg_ghost_btn, null)
        }
    }

    private fun navHomeAction() {
        homeScroll.smoothScrollTo(0, 0)
    }

    private fun navLibraryAction() {
        scrollToView(R.id.libraryRv)
    }

    private fun navSearchAction() {
        homeScroll.smoothScrollTo(0, 0)
        val searchInput = findViewById<EditText>(R.id.searchInput)
        searchInput.requestFocus()
        homeScroll.post {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(searchInput, 0)
        }
    }

    private fun scrollToView(viewId: Int) {
        val target = findViewById<View>(viewId) ?: return
        homeScroll.post {
            val y = (target.top - 16).coerceAtLeast(0)
            homeScroll.smoothScrollTo(0, y)
        }
    }

    private fun showMoreMenu() {
        val items = arrayOf(
            "🎲  Surprise Me", "📺  TV Shows", "☆  Watchlist", "📁  Folders",
            "📊  Viewing stats", "🧹  Cleanup Center", "🗑  Recently Deleted", "💾  Storage & Backup"
        )
        AlertDialog.Builder(this)
            .setTitle("More")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showSurpriseMe()
                    1 -> startActivity(Intent(this, ShowLibraryActivity::class.java))
                    2 -> findViewById<Button>(R.id.watchlistBtn)?.performClick()
                    3 -> scrollToView(R.id.foldersRv)
                    4 -> showViewingStats()
                    5 -> startActivity(Intent(this, CleanupActivity::class.java))
                    6 -> startActivity(Intent(this, TrashActivity::class.java))
                    7 -> showStorage()
                }
            }
            .show()
    }

    private fun showSurpriseMe() {
        val candidates = db.all().filter { it.showId == 0L }
        val pick = candidates.randomOrNull()
        if (pick == null) {
            Toast.makeText(this, "Add a movie first and MovieHub can pick one for you.", Toast.LENGTH_LONG).show()
            return
        }
        openDetail(pick)
    }

    private fun updateHero(f: Movie?) {
        featured = f
        if (f == null) {
            heroBadge.text = "🎬 WELCOME TO MOVIEHUB"
            heroTitle.text = "Your library lives here"
            heroMeta.text = "Import a movie and it will feature here"
            heroSynopsis.visibility = View.GONE
            heroPoster.setImageBitmap(null)
            heroPlayBtn.text = "+  Import a movie"
            heroDetailBtn.visibility = View.GONE
        } else {
            val resuming = f.posMs > 5000
            heroBadge.text = if (resuming) "▶ CONTINUE WATCHING" else "▶ FEATURED"
            heroTitle.text = f.title
            val metaParts = mutableListOf<String>()
            if (f.year.isNotBlank()) metaParts.add(f.year)
            if (f.genre.isNotBlank()) metaParts.add(f.genre)
            if (f.durationMs > 0) metaParts.add(fmtTime(f.durationMs))
            heroMeta.text = metaParts.joinToString(" · ") +
                if (resuming && f.durationMs > 0) "  ·  Resume at ${fmtTime(f.posMs)} of ${fmtTime(f.durationMs)}" else ""
            if (f.synopsis.isNotBlank()) {
                heroSynopsis.text = f.synopsis
                heroSynopsis.visibility = View.VISIBLE
            } else {
                heroSynopsis.visibility = View.GONE
            }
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
        val errors = mutableListOf<String>()
        val failedUris = mutableListOf<Uri>()
        Thread {
            uris.forEachIndexed { idx, uri ->
                try {
                    val est = MovieStorage.estimateCompressedSize(this, uri, preset)
                    runOnUiThread {
                        status.text = "Importing ${idx + 1}/${uris.size}" +
                            if (est != null) " · ~$est at ${preset.label}" else "…"
                    }
                    val res = MovieStorage.importUri(this, uri, preset) { pct ->
                        runOnUiThread { if (pct >= 0) bar.progress = pct }
                    }
                    val existingMovie = db.byHash(res.hash)
                    if (existingMovie != null) {
                        if (existingMovie.deletedAt > 0) db.restoreFromRecentlyDeleted(existingMovie.id)
                        dup++
                    } else {
                        val (title, year) = MovieStorage.guessTitle(res.displayName)
                        val poster = res.postedPath ?: MovieStorage.extractPoster(this, res.file, res.hash)
                        val imported = Movie(title = title, year = year, posterPath = poster,
                            filePath = res.file.absolutePath, sizeBytes = res.size, hash = res.hash,
                            sourceUri = uri.toString(), originalDeleted = 0)
                        val insertedId = db.insert(imported)
                        if (insertedId <= 0L) {
                            throw IllegalStateException("The video was copied, but MovieHub could not save its library record. The original file was left untouched; recover the copied file from Cleanup Center.")
                        }
                        // Delete the source only after the database record is safely committed.
                        val originalDeleted = MovieStorage.tryDeleteAndVerifyOriginal(this, uri)
                        imported.originalDeleted = if (originalDeleted) 1 else 0
                        db.update(imported)
                        ok++
                        if (!originalDeleted) keptOriginals++
                    }
                } catch (e: Throwable) {
                    failed++
                    synchronized(failedUris) { failedUris.add(uri) }
                    val detail = "${e.javaClass.simpleName}: ${e.message ?: "no message"}"
                    synchronized(errors) { errors.add(detail) }
                    runOnUiThread { status.text = "Error: $detail" }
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
                if (failed > 0) {
                    val full = msg + "\n\nDetails:\n" + errors.joinToString("\n\n")
                    try {
                        java.io.File(filesDir, "import_errors.txt").writeText(full)
                    } catch (e: Exception) { }
                    AlertDialog.Builder(this)
                        .setTitle("Import had problems")
                        .setMessage(full)
                        .setPositiveButton("Retry failed (${failedUris.size})") { _, _ ->
                            val retry = synchronized(failedUris) { failedUris.toList() }
                            if (retry.isNotEmpty()) importUris(retry)
                        }
                        .setNegativeButton("Close", null)
                        .show()
                } else {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }


    private fun showViewingStats() {
        val s = db.viewingStats()
        fun duration(ms: Long): String {
            val totalMinutes = ms / 60_000L
            val hours = totalMinutes / 60L
            val minutes = totalMinutes % 60L
            return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
        }
        val last = if (s.lastViewedAt > 0L) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(s.lastViewedAt)) else "No viewing history yet"
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val message = "ALL TIME\nSessions: ${s.sessions}\nCompleted sessions: ${s.completed}\nTime watched: ${duration(s.watchedMs)}\n\n$year RECAP\nSessions: ${s.yearSessions}\nTime watched: ${duration(s.yearWatchedMs)}\n\nLast watched: $last"
        AlertDialog.Builder(this).setTitle("Your MovieHub viewing stats").setMessage(message).setPositiveButton("Close", null).show()
    }

    private fun showStorage() {
        val total = MovieStorage.totalBytes(this)
        val count = db.all().size
        val trashedCount = db.recentlyDeleted().size
        val free = MovieStorage.freeBytes(this)
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            setBackgroundResource(R.drawable.bg_card)
        }
        container.addView(TextView(this).apply {
            text = "YOUR LIBRARY"
            textSize = 10f
            letterSpacing = 0.14f
            setTextColor(getColor(R.color.accent))
        })
        container.addView(TextView(this).apply {
            text = "$count movies  ·  $trashedCount recently deleted"
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.textPrimary))
            setPadding(0, dp(5), 0, dp(12))
        })
        val metrics = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundResource(R.drawable.bg_sidebar)
        }
        fun metric(label: String, value: String) {
            metrics.addView(TextView(this@MainActivity).apply {
                text = label.uppercase()
                textSize = 10f
                letterSpacing = 0.1f
                setTextColor(getColor(R.color.textMuted))
            })
            metrics.addView(TextView(this@MainActivity).apply {
                text = value
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(getColor(R.color.textPrimary))
                setPadding(0, dp(2), 0, dp(10))
            })
        }
        metric("Media stored in MovieHub", MovieStorage.humanSize(total))
        if (free >= 0) metric("Device space available", MovieStorage.humanSize(free))
        container.addView(metrics)
        container.addView(TextView(this).apply {
            text = "Backups include your video files, posters, folders and library details. Restore merges with your current library instead of replacing it."
            textSize = 12f
            setTextColor(getColor(R.color.textSecondary))
            setPadding(0, dp(12), 0, dp(8))
        })
        fun actionBtn(label: String, primary: Boolean = false, action: () -> Unit) {
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                minHeight = dp(46)
                setTextColor(if (primary) 0xFFFFFFFF.toInt() else getColor(R.color.textPrimary))
                setBackgroundResource(if (primary) R.drawable.bg_primary_btn else R.drawable.bg_ghost_btn)
            }
            b.setOnClickListener { action() }
            container.addView(b, android.widget.LinearLayout.LayoutParams(-1, dp(46)).apply {
                topMargin = dp(7)
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle("Storage & Backup").setView(container)
            .setNegativeButton("Close", null).create()
        actionBtn("Export full library backup", true) {
            dialog.dismiss()
            createBackup.launch("MovieHub-library-backup.zip")
        }
        actionBtn("Restore library backup") {
            dialog.dismiss()
            pickBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/json", "application/octet-stream"))
        }
        actionBtn("Recently Deleted") {
            dialog.dismiss()
            startActivity(Intent(this, TrashActivity::class.java))
        }
        actionBtn("Cleanup Center") {
            dialog.dismiss()
            startActivity(Intent(this, CleanupActivity::class.java))
        }
        dialog.show()
    }

    private fun exportLibraryBackup(uri: Uri) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_progress, null)
        val status = dialogView.findViewById<TextView>(R.id.status)
        val bar = dialogView.findViewById<ProgressBar>(R.id.bar)
        val dialog = AlertDialog.Builder(this).setTitle("Creating full library backup")
            .setView(dialogView).setCancelable(false).create()
        dialog.show()
        Thread {
            try {
                val result = LibraryBackup.export(this, db, uri) { message ->
                    runOnUiThread { status.text = message; bar.isIndeterminate = true }
                }
                runOnUiThread {
                    dialog.dismiss()
                    Toast.makeText(this, "Backup complete: ${result.movies} videos, ${MovieStorage.humanSize(result.bytes)} of media", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dialog.dismiss()
                    AlertDialog.Builder(this).setTitle("Backup failed")
                        .setMessage(e.message ?: "The library backup could not be completed.")
                        .setPositiveButton("OK", null).show()
                }
            }
        }.start()
    }

    private fun restoreLibraryBackup(uri: Uri) {
        val selectedName = MovieStorage.displayName(this, uri).first.lowercase()
        val selectedMime = contentResolver.getType(uri)?.lowercase() ?: ""
        if (selectedName.endsWith(".json") || selectedMime.contains("json")) {
            restoreLegacyMetadata(uri)
            return
        }
        AlertDialog.Builder(this).setTitle("Restore library backup?")
            .setMessage("MovieHub will merge movies, TV shows, episodes, and viewing progress into your current library. Existing video files will not be deleted or overwritten. Matching records will have their saved details updated.")
            .setPositiveButton("Restore") { _, _ ->
                val dialogView = layoutInflater.inflate(R.layout.dialog_progress, null)
                val status = dialogView.findViewById<TextView>(R.id.status)
                val bar = dialogView.findViewById<ProgressBar>(R.id.bar)
                val dialog = AlertDialog.Builder(this).setTitle("Restoring library")
                    .setView(dialogView).setCancelable(false).create()
                dialog.show()
                Thread {
                    try {
                        val result = LibraryBackup.restore(this, db, uri) { message ->
                            runOnUiThread { status.text = message; bar.isIndeterminate = true }
                        }
                        runOnUiThread {
                            dialog.dismiss(); refresh()
                            Toast.makeText(this, "Restore complete: ${result.movies} new video(s) added; TV show and episode details merged; ${MovieStorage.humanSize(result.bytes)} copied", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            dialog.dismiss()
                            AlertDialog.Builder(this).setTitle("Restore failed")
                                .setMessage(e.message ?: "The backup could not be restored.")
                                .setPositiveButton("OK", null).show()
                        }
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun restoreLegacyMetadata(uri: Uri) {
        AlertDialog.Builder(this).setTitle("Restore older metadata backup?")
            .setMessage("This is a legacy JSON backup. It restores saved details and viewing progress for movie files that are already present on this device; it does not contain the video files or posters.")
            .setPositiveButton("Restore metadata") { _, _ ->
                Thread {
                    var restored = 0
                    var skipped = 0
                    try {
                        val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: throw IllegalStateException("Could not open the selected backup")
                        val array = JSONArray(raw)
                        for (i in 0 until array.length()) {
                            val item = array.optJSONObject(i) ?: continue
                            val hash = item.optString("hash")
                            if (hash.isBlank()) { skipped++; continue }
                            val existing = db.byHash(hash)
                            if (existing != null) {
                                if (item.has("title")) existing.title = item.optString("title")
                                if (item.has("synopsis")) existing.synopsis = item.optString("synopsis")
                                if (item.has("genre")) existing.genre = item.optString("genre")
                                if (item.has("year")) existing.year = item.optString("year")
                                if (item.has("posMs")) existing.posMs = item.optLong("posMs")
                                if (item.has("durationMs")) existing.durationMs = item.optLong("durationMs")
                                if (item.has("watchlist")) existing.watchlist = item.optInt("watchlist")
                                if (item.has("favorite")) existing.favorite = item.optInt("favorite")
                                if (item.has("userRating")) existing.userRating = item.optInt("userRating")
                                db.update(existing)
                                restored++
                            } else {
                                val file = MovieStorage.moviesDir(this).listFiles()
                                    ?.firstOrNull { it.name.startsWith(hash) && it.isFile }
                                if (file == null) skipped++
                                else {
                                    val poster = MovieStorage.extractPoster(this, file, hash)
                                    val inserted = db.insert(Movie(
                                        title = item.optString("title", "Restored movie"),
                                        synopsis = item.optString("synopsis"), genre = item.optString("genre"),
                                        year = item.optString("year"), posterPath = poster,
                                        filePath = file.absolutePath, sizeBytes = file.length(), hash = hash,
                                        posMs = item.optLong("posMs"), durationMs = item.optLong("durationMs"),
                                        watchlist = item.optInt("watchlist"), favorite = item.optInt("favorite"),
                                        userRating = item.optInt("userRating"), originalDeleted = 1
                                    ))
                                    if (inserted > 0) restored++ else skipped++
                                }
                            }
                        }
                        runOnUiThread {
                            refresh()
                            Toast.makeText(this, "Legacy backup restored: $restored movie(s), $skipped skipped", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            AlertDialog.Builder(this).setTitle("Metadata restore failed")
                                .setMessage(e.message ?: "The JSON backup could not be read.")
                                .setPositiveButton("OK", null).show()
                        }
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun updateBatchBar(count: Int) {
        val bar = findViewById<View>(R.id.batchBar) ?: return
        bar.visibility = if (libraryAdapter.selectionMode) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.batchCount)?.text = "$count selected"
    }

    private fun selectedMovies(): List<Movie> {
        val ids = libraryAdapter.selectedIds.toSet()
        return db.all().filter { it.id in ids }
    }

    private fun batchWatchlist() {
        val movies = selectedMovies()
        if (movies.isEmpty()) return
        movies.forEach { it.watchlist = 1; db.update(it) }
        libraryAdapter.setSelectionMode(false)
        Toast.makeText(this, "Added ${movies.size} to watchlist", Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun batchDelete() {
        val movies = selectedMovies()
        if (movies.isEmpty()) return
        AlertDialog.Builder(this).setTitle("Move ${movies.size} movie(s) to Recently Deleted?")
            .setMessage("The selected movies will be hidden from your library but kept safely inside MovieHub. You can restore them later or permanently delete them from Recently Deleted. Original files outside MovieHub will be left untouched.")
            .setPositiveButton("Move to Recently Deleted") { _, _ ->
                movies.forEach { db.moveToRecentlyDeleted(it.id) }
                libraryAdapter.setSelectionMode(false)
                Toast.makeText(this, "Moved ${movies.size} movie(s) to Recently Deleted", Toast.LENGTH_LONG).show()
                refresh()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun batchCompress() {
        val preset = CompressPreset.fromPrefs(this)
        if (preset == CompressPreset.OFF) {
            Toast.makeText(this, "Compression preset is Off — choose Compact/Balanced/Quality first", Toast.LENGTH_LONG).show()
            return
        }
        val movies = selectedMovies()
        if (movies.isEmpty()) return
        val dialogView = layoutInflater.inflate(R.layout.dialog_progress, null)
        val status = dialogView.findViewById<TextView>(R.id.status)
        val bar = dialogView.findViewById<ProgressBar>(R.id.bar)
        val dialog = AlertDialog.Builder(this).setTitle("Compressing selected (${preset.label})")
            .setView(dialogView).setCancelable(false).create()
        dialog.show()
        Thread {
            var shrunk = 0; var saved = 0L
            movies.forEachIndexed { idx, m ->
                runOnUiThread { status.text = "Compressing ${m.title} (${idx + 1}/${movies.size})…"; bar.progress = 0 }
                val before = m.sizeBytes
                val ok = try { MovieStorage.shrinkMovie(this, db, m, preset) { p -> runOnUiThread { bar.progress = p } } }
                    catch (e: Exception) { false }
                if (ok) { shrunk++; saved += (before - m.sizeBytes) }
            }
            runOnUiThread {
                dialog.dismiss()
                libraryAdapter.setSelectionMode(false)
                Toast.makeText(this, if (shrunk == 0) "Nothing got smaller."
                    else "Compressed $shrunk movie(s), saved ${MovieStorage.humanSize(saved)}.", Toast.LENGTH_LONG).show()
                refresh()
            }
        }.start()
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
