package com.antigem.moviehub

import android.app.AlertDialog
import android.net.Uri
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

object ImportHelper {
    fun importIntoFolder(activity: AppCompatActivity, db: MovieDb, uris: List<Uri>, folderId: Long, showId: Long = 0L, seasonNumber: Int = 0, startingEpisode: Int = 1, onDone: () -> Unit) {
        uris.forEach { u ->
            try {
                activity.contentResolver.takePersistableUriPermission(u,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: Exception) { }
        }
        val preset = CompressPreset.fromPrefs(activity)
        val dialogView = activity.layoutInflater.inflate(R.layout.dialog_progress, null)
        val status = dialogView.findViewById<TextView>(R.id.status)
        val bar = dialogView.findViewById<ProgressBar>(R.id.bar)
        val dialogTitle = if (showId > 0) "Importing episodes into ${db.show(showId)?.title ?: "TV show"}" else "Importing into folder"
        val dialog = AlertDialog.Builder(activity).setTitle(dialogTitle)
            .setView(dialogView).setCancelable(false).create()
        dialog.show()
        var ok = 0; var dup = 0; var failed = 0; var kept = 0
        val errors = mutableListOf<String>()
        var nextEpisode = startingEpisode
        val failedUris = mutableListOf<Uri>()
        Thread {
            uris.forEachIndexed { idx, uri ->
                try {
                    val est = MovieStorage.estimateCompressedSize(activity, uri, preset)
                    activity.runOnUiThread {
                        status.text = "Importing ${idx + 1}/${uris.size}" +
                            if (est != null) " · ~$est at ${preset.label}" else "…"
                    }
                    val res = MovieStorage.importUri(activity, uri, preset) { pct ->
                        activity.runOnUiThread { if (pct >= 0) bar.progress = pct }
                    }
                    val existingMovie = db.byHash(res.hash)
                    if (existingMovie != null) {
                        if (existingMovie.deletedAt > 0) db.restoreFromRecentlyDeleted(existingMovie.id)
                        if (showId > 0) {
                            existingMovie.deletedAt = 0L
                            existingMovie.showId = showId
                            existingMovie.seasonNumber = seasonNumber
                            existingMovie.episodeNumber = nextEpisode++
                            db.update(existingMovie)
                        }
                        dup++
                        if (folderId > 0 && existingMovie.folderId != folderId) {
                            db.setMovieFolder(existingMovie.id, folderId)
                        }
                    } else {
                        val (title, year) = MovieStorage.guessTitle(res.displayName)
                        val poster = res.postedPath ?: MovieStorage.extractPoster(activity, res.file, res.hash)
                        val imported = Movie(title = title, year = year, posterPath = poster,
                            filePath = res.file.absolutePath, sizeBytes = res.size, hash = res.hash,
                            sourceUri = uri.toString(), originalDeleted = 0, folderId = folderId,
                            showId = showId, seasonNumber = if (showId > 0) seasonNumber else 0,
                            episodeNumber = if (showId > 0) nextEpisode++ else 0)
                        val insertedId = db.insert(imported)
                        if (insertedId <= 0L) {
                            throw IllegalStateException("The video was copied, but its library record could not be saved. The original was left untouched; recover the copied file from Cleanup Center.")
                        }
                        val originalDeleted = MovieStorage.tryDeleteAndVerifyOriginal(activity, uri)
                        imported.originalDeleted = if (originalDeleted) 1 else 0
                        db.update(imported)
                        ok++; if (!originalDeleted) kept++
                    }
                } catch (e: Throwable) {
                    failed++
                    synchronized(failedUris) { failedUris.add(uri) }
                    val detail = "${e.javaClass.simpleName}: ${e.message ?: "no message"}"
                    synchronized(errors) { errors.add(detail) }
                    activity.runOnUiThread { status.text = "Error: $detail" }
                }
            }
            activity.runOnUiThread {
                dialog.dismiss()
                val msg = buildString {
                    append("Imported: $ok")
                    if (dup > 0) append("\nAlready in library: $dup")
                    if (failed > 0) append("\nFailed: $failed")
                    if (kept > 0) append("\n$kept original(s) kept (Android would not delete them)")
                }
                if (failed > 0) {
                    val full = msg + "\n\nDetails:\n" + errors.joinToString("\n\n")
                    try { java.io.File(activity.filesDir, "import_errors.txt").writeText(full) } catch (e: Exception) { }
                    AlertDialog.Builder(activity)
                        .setTitle("Import had problems")
                        .setMessage(full)
                        .setPositiveButton("Retry failed (${failedUris.size})") { _, _ ->
                            val retry = synchronized(failedUris) { failedUris.toList() }
                            if (retry.isNotEmpty()) importIntoFolder(activity, db, retry, folderId, showId, seasonNumber, nextEpisode, onDone)
                        }
                        .setNegativeButton("Close", null)
                        .show()
                } else {
                    Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                }
                onDone()
            }
        }.start()
    }
}
