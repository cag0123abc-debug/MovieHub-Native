package com.antigem.moviehub

import android.app.AlertDialog
import android.net.Uri
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

object ImportHelper {
    fun importIntoFolder(activity: AppCompatActivity, db: MovieDb, uris: List<Uri>, folderId: Long, onDone: () -> Unit) {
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
        val dialog = AlertDialog.Builder(activity).setTitle("Importing into folder")
            .setView(dialogView).setCancelable(false).create()
        dialog.show()
        var ok = 0; var dup = 0; var failed = 0; var kept = 0
        Thread {
            uris.forEachIndexed { idx, uri ->
                val est = MovieStorage.estimateCompressedSize(activity, uri, preset)
                activity.runOnUiThread {
                    status.text = "Importing ${idx + 1}/${uris.size}" +
                        if (est != null) " · ~$est at ${preset.label}" else "…"
                }
                try {
                    val res = MovieStorage.importUri(activity, uri, preset) { pct ->
                        activity.runOnUiThread { if (pct >= 0) bar.progress = pct }
                    }
                    if (res.duplicate || db.byHash(res.hash) != null) {
                        dup++
                        if (res.duplicate) {
                            val existing = db.byHash(res.hash)
                            if (existing != null && folderId > 0 && existing.folderId != folderId) {
                                db.setMovieFolder(existing.id, folderId)
                            }
                        }
                    } else {
                        val (title, year) = MovieStorage.guessTitle(res.displayName)
                        val poster = res.postedPath ?: MovieStorage.extractPoster(activity, res.file, res.hash)
                        db.insert(Movie(title = title, year = year, posterPath = poster,
                            filePath = res.file.absolutePath, sizeBytes = res.size, hash = res.hash,
                            sourceUri = uri.toString(), originalDeleted = if (res.originalDeleted) 1 else 0,
                            folderId = folderId))
                        ok++; if (!res.originalDeleted) kept++
                    }
                } catch (e: Exception) { failed++ }
            }
            activity.runOnUiThread {
                dialog.dismiss()
                val msg = buildString {
                    append("Imported: $ok")
                    if (dup > 0) append("\nAlready in library: $dup")
                    if (failed > 0) append("\nFailed: $failed")
                    if (kept > 0) append("\n$kept original(s) kept (Android would not delete them)")
                }
                Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                onDone()
            }
        }.start()
    }
}
