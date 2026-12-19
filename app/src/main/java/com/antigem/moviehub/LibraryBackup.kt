package com.antigem.moviehub

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Portable, offline library backup. The archive contains the actual movie files,
 * poster images, folder definitions, and library metadata. Restore is merge-only:
 * existing movies are updated by SHA-256 identity and no existing video is overwritten.
 */
object LibraryBackup {
    data class Result(val movies: Int, val bytes: Long)

    fun export(context: Context, db: MovieDb, target: Uri, progress: (String) -> Unit): Result {
        val movies = db.all(includeDeleted = true)
        val folders = db.folders()
        val manifest = JSONObject().put("format", "moviehub-library").put("version", 3)
            .put("createdAt", System.currentTimeMillis())
        val folderArray = JSONArray()
        folders.forEach { f ->
            folderArray.put(JSONObject().put("id", f.id).put("name", f.name)
                .put("type", f.type).put("createdAt", f.createdAt))
        }
        manifest.put("folders", folderArray)
        val showArray = JSONArray()
        db.shows().forEach { show ->
            showArray.put(JSONObject().put("id", show.id).put("title", show.title)
                .put("synopsis", show.synopsis).put("year", show.year)
                .put("createdAt", show.createdAt))
        }
        manifest.put("shows", showArray)
        val movieArray = JSONArray()
        val validMovies = movies.filter { File(it.filePath).isFile }
        if (validMovies.size != movies.size) {
            val missing = movies.size - validMovies.size
            throw IllegalStateException("$missing movie file(s) are missing. Run Cleanup Center and repair/remove those entries before creating a complete backup.")
        }
        val indexedPaths = movies.map { File(it.filePath).absolutePath }.toSet()
        val orphanCount = MovieStorage.moviesDir(context).listFiles()
            ?.count { it.isFile && it.absolutePath !in indexedPaths } ?: 0
        if (orphanCount > 0) {
            throw IllegalStateException("$orphanCount unlisted video file(s) were found. Recover them in Cleanup Center before creating a complete backup.")
        }
        val backupHashes = validMovies.associate { it.id to sha256(File(it.filePath)) }
        validMovies.forEach { movie ->
            val backupHash = backupHashes.getValue(movie.id)
            val safeExtension = File(movie.filePath).extension.lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "bin" }
            val videoEntry = "movies/${backupHash}_${movie.id}.$safeExtension"
            val posterFile = movie.posterPath?.let(::File)?.takeIf { it.isFile }
            val posterEntry = posterFile?.let { "posters/${movie.id}_${it.name}" }
            movieArray.put(JSONObject().apply {
                put("id", movie.id); put("title", movie.title); put("synopsis", movie.synopsis)
                put("genre", movie.genre); put("year", movie.year); put("hash", backupHash)
                put("sizeBytes", movie.sizeBytes); put("addedAt", movie.addedAt)
                put("updatedAt", movie.updatedAt); put("posMs", movie.posMs)
                put("durationMs", movie.durationMs); put("watchlist", movie.watchlist)
                put("favorite", movie.favorite); put("userRating", movie.userRating)
                put("folderId", movie.folderId); put("deletedAt", movie.deletedAt)
                put("showId", movie.showId); put("seasonNumber", movie.seasonNumber)
                put("episodeNumber", movie.episodeNumber); put("videoEntry", videoEntry)
                put("posterEntry", posterEntry ?: JSONObject.NULL)
            })
        }
        manifest.put("movies", movieArray)
        val historyArray = JSONArray()
        db.viewingHistory().forEach { entry ->
            historyArray.put(JSONObject().put("id", entry.id).put("movieId", entry.movieId)
                .put("startedAt", entry.startedAt).put("watchedMs", entry.watchedMs)
                .put("completed", entry.completed))
        }
        manifest.put("viewingHistory", historyArray)
        val notesArray = JSONArray()
        db.viewingNotes().forEach { note ->
            notesArray.put(JSONObject().put("movieId", note.movieId).put("note", note.note)
                .put("updatedAt", note.updatedAt))
        }
        manifest.put("movieNotes", notesArray)

        var written = 0L
        context.contentResolver.openOutputStream(target, "w")?.use { raw ->
            ZipOutputStream(raw.buffered()).use { zip ->
                zip.setLevel(1)
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                validMovies.forEachIndexed { index, movie ->
                    val video = File(movie.filePath)
                    progress("Backing up ${index + 1}/${validMovies.size}: ${movie.title}")
                    written += addFile(zip, video, "movies/${backupHashes.getValue(movie.id)}_${movie.id}.${video.extension.lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "bin" }}", backupHashes.getValue(movie.id))
                    val poster = movie.posterPath?.let(::File)?.takeIf { it.isFile }
                    if (poster != null) written += addFile(zip, poster, "posters/${movie.id}_${poster.name}")
                }
                zip.finish()
            }
        } ?: throw IllegalStateException("Could not open the selected backup destination")
        return Result(validMovies.size, written)
    }

    private fun addFile(zip: ZipOutputStream, file: File, entryName: String, expectedHash: String? = null): Long {
        zip.putNextEntry(ZipEntry(entryName))
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                zip.write(buffer, 0, n)
                digest.update(buffer, 0, n)
                count += n
            }
        }
        zip.closeEntry()
        val writtenHash = digest.digest().joinToString("") { "%02x".format(it) }
        if (expectedHash != null && writtenHash != expectedHash) throw IllegalStateException("A movie changed while the backup was being created: ${file.name}")
        return count
    }

    fun restore(context: Context, db: MovieDb, source: Uri, progress: (String) -> Unit): Result {
        val staging = File(context.cacheDir, "restore_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            var manifest: JSONObject? = null
            var expanded = 0L
            val initialFreeBytes = MovieStorage.freeBytes(context)
            context.contentResolver.openInputStream(source)?.use { raw ->
                ZipInputStream(raw.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name
                        if (name.startsWith("/") || name.split('/').any { it == ".." } ||
                            !(name == "manifest.json" || name.startsWith("movies/") || name.startsWith("posters/"))) {
                            throw IllegalStateException("Backup contains an unexpected or unsafe file path")
                        }
                        val out = File(staging, name).canonicalFile
                        if (!out.path.startsWith(staging.canonicalPath + File.separator)) {
                            throw IllegalStateException("Backup contains an unsafe file path")
                        }
                        out.parentFile?.mkdirs()
                        if (name == "manifest.json") {
                            val manifestBytes = ByteArrayOutputStream()
                            val manifestBuffer = ByteArray(8192)
                            while (true) {
                                val n = zip.read(manifestBuffer)
                                if (n < 0) break
                                if (manifestBytes.size() + n > 10 * 1024 * 1024) {
                                    throw IllegalStateException("Backup manifest is too large")
                                }
                                manifestBytes.write(manifestBuffer, 0, n)
                            }
                            manifest = JSONObject(String(manifestBytes.toByteArray(), Charsets.UTF_8))
                        } else {
                            FileOutputStream(out).buffered().use { dest ->
                                val buffer = ByteArray(256 * 1024)
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    expanded += n
                                    if (expanded > 200L * 1024 * 1024 * 1024) {
                                        throw IllegalStateException("Backup expands beyond the 200 GB safety limit")
                                    }
                                    if (initialFreeBytes >= 0 && expanded > (initialFreeBytes - 64L * 1024 * 1024).coerceAtLeast(0L)) {
                                        throw IllegalStateException("Not enough free device storage to safely stage this backup. Free some space and try again.")
                                    }
                                    dest.write(buffer, 0, n)
                                }
                            }
                        }
                        zip.closeEntry()
                    }
                }
            } ?: throw IllegalStateException("Could not open the selected backup")
            val root = manifest ?: throw IllegalStateException("This is not a MovieHub library backup (manifest missing)")
            if (root.optString("format") != "moviehub-library" || root.optInt("version") !in 1..3) {
                throw IllegalStateException("This MovieHub backup version is not supported")
            }

            val movieArray = root.optJSONArray("movies") ?: JSONArray()
            val verifiedVideos = mutableMapOf<Int, File>()
            for (i in 0 until movieArray.length()) {
                val item = movieArray.optJSONObject(i)
                    ?: throw IllegalStateException("The backup contains an invalid movie record")
                val hash = item.optString("hash")
                if (!hash.matches(Regex("[a-f0-9]{64}"))) {
                    throw IllegalStateException("The backup contains an invalid movie identity")
                }
                val stagedVideo = safeStagedFile(staging, item.optString("videoEntry"), "movies/")
                    ?: throw IllegalStateException("The backup is missing a movie file entry")
                if (!stagedVideo.isFile || sha256(stagedVideo) != hash) {
                    throw IllegalStateException("A movie in the backup failed its integrity check: ${item.optString("title")}")
                }
                verifiedVideos[i] = stagedVideo
            }

            val showMap = mutableMapOf<Long, Long>()
            val showArray = root.optJSONArray("shows") ?: JSONArray()
            for (i in 0 until showArray.length()) {
                val item = showArray.optJSONObject(i) ?: continue
                val oldId = item.optLong("id")
                val title = item.optString("title").trim()
                if (title.isEmpty()) continue
                val backupYear = item.optString("year").trim()
                val existing = db.shows().firstOrNull { it.title.equals(title, true) && (backupYear.isEmpty() || it.year == backupYear) }
                val newId = if (existing != null) {
                    existing.synopsis = item.optString("synopsis", existing.synopsis)
                    existing.year = item.optString("year", existing.year)
                    db.updateShow(existing)
                    existing.id
                } else {
                    db.createShow(title, item.optString("year"), item.optString("synopsis"))
                }
                if (newId > 0) showMap[oldId] = newId
            }

            val folderMap = mutableMapOf<Long, Long>()
            val folderArray = root.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until folderArray.length()) {
                val f = folderArray.optJSONObject(i) ?: continue
                val oldId = f.optLong("id")
                val name = f.optString("name").trim()
                val type = f.optString("type", "movie")
                if (name.isEmpty()) continue
                val existing = db.folders().firstOrNull { it.name.equals(name, true) && it.type == type }
                folderMap[oldId] = existing?.id ?: db.createFolder(name, type)
            }

            var restored = 0
            var restoredBytes = 0L
            val movieIdMap = mutableMapOf<Long, Long>()
            for (i in 0 until movieArray.length()) {
                val item = movieArray.getJSONObject(i)
                val hash = item.optString("hash")
                val stagedVideo = verifiedVideos[i]
                    ?: throw IllegalStateException("A movie in the backup was not verified")
                progress("Restoring ${i + 1}/${movieArray.length()}: ${item.optString("title")}")
                val ext = stagedVideo.extension.ifBlank { "mp4" }
                val moviesDirectory = MovieStorage.moviesDir(context)
                val existing = db.byHash(hash)
                val existingVideo = existing?.let { File(it.filePath) }
                    ?.takeIf { it.isFile && sha256(it) == hash }
                var dest = File(moviesDirectory, "$hash.$ext")
                if (existingVideo == null && dest.exists() && sha256(dest) != hash) {
                    val suffix = existing?.id ?: System.currentTimeMillis()
                    dest = File(moviesDirectory, "${hash}_restored_$suffix.$ext")
                    if (dest.exists() && sha256(dest) != hash) {
                        throw IllegalStateException("A conflicting damaged file prevents restoring ${item.optString("title")}")
                    }
                }
                if (existingVideo == null && !dest.exists()) {
                    if (stagedVideo.renameTo(dest)) {
                        restoredBytes += dest.length()
                    } else if (!dest.exists() && dest.createNewFile()) {
                        try {
                            FileInputStream(stagedVideo).use { input ->
                                FileOutputStream(dest).use { output -> input.copyTo(output) }
                            }
                            restoredBytes += dest.length()
                        } catch (e: Exception) {
                            try { dest.delete() } catch (_: Exception) { }
                            throw e
                        }
                    }
                }
                val finalVideo = existingVideo ?: dest
                if (!finalVideo.isFile || sha256(finalVideo) != hash) {
                    throw IllegalStateException("A restored video failed its integrity check: ${item.optString("title")}")
                }
                val posterEntry = item.optString("posterEntry").takeIf { it.isNotBlank() && it != "null" }
                val stagedPoster = posterEntry?.let { safeStagedFile(staging, it, "posters/") }?.takeIf { it.isFile }
                val posterDest = stagedPoster?.let {
                    val safeName = it.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    File(MovieStorage.postersDir(context), "restore_${hash}_$safeName").also { target ->
                        if (!target.exists()) it.copyTo(target)
                    }
                }
                val folderId = folderMap[item.optLong("folderId")] ?: 0L
                if (existing != null) {
                    val previousFilePath = existing.filePath
                    existing.title = item.optString("title", existing.title)
                    existing.synopsis = item.optString("synopsis", existing.synopsis)
                    existing.genre = item.optString("genre", existing.genre)
                    existing.year = item.optString("year", existing.year)
                    existing.posMs = item.optLong("posMs", existing.posMs)
                    existing.durationMs = item.optLong("durationMs", existing.durationMs)
                    existing.watchlist = item.optInt("watchlist", existing.watchlist)
                    existing.favorite = item.optInt("favorite", existing.favorite)
                    existing.userRating = item.optInt("userRating", existing.userRating)
                    if (existingVideo == null) {
                        existing.filePath = finalVideo.absolutePath
                        existing.sizeBytes = finalVideo.length()
                    }
                    existing.folderId = folderId
                    if (item.has("deletedAt")) existing.deletedAt = item.optLong("deletedAt")
                    if (item.has("showId")) existing.showId = showMap[item.optLong("showId")] ?: 0L
                    if (item.has("seasonNumber")) existing.seasonNumber = item.optInt("seasonNumber")
                    if (item.has("episodeNumber")) existing.episodeNumber = item.optInt("episodeNumber")
                    if (posterDest != null) existing.posterPath = posterDest.absolutePath
                    db.update(existing)
                    movieIdMap[item.optLong("id")] = existing.id
                    if (existingVideo == null && previousFilePath != finalVideo.absolutePath) {
                        try { File(previousFilePath).delete() } catch (_: Exception) { }
                    }
                } else {
                    val inserted = db.insert(Movie(
                        title = item.optString("title", "Restored movie"),
                        synopsis = item.optString("synopsis"), genre = item.optString("genre"),
                        year = item.optString("year"), posterPath = posterDest?.absolutePath,
                        filePath = finalVideo.absolutePath, sizeBytes = finalVideo.length(), hash = hash,
                        addedAt = item.optLong("addedAt", System.currentTimeMillis()),
                        updatedAt = item.optLong("updatedAt", System.currentTimeMillis()),
                        posMs = item.optLong("posMs"), durationMs = item.optLong("durationMs"),
                        watchlist = item.optInt("watchlist"), favorite = item.optInt("favorite"),
                        userRating = item.optInt("userRating"), folderId = folderId,
                        showId = showMap[item.optLong("showId")] ?: 0L,
                        seasonNumber = item.optInt("seasonNumber"), episodeNumber = item.optInt("episodeNumber"),
                        sourceUri = null, originalDeleted = 1, deletedAt = item.optLong("deletedAt")
                    ))
                    if (inserted > 0) {
                        restored++
                        movieIdMap[item.optLong("id")] = inserted
                    } else {
                        val matched = db.byHash(hash)
                        if (matched != null) movieIdMap[item.optLong("id")] = matched.id
                    }
                }
            }

            // Restore personal data only after mapping archive movie IDs to local IDs.
            // v1/v2 archives remain compatible and simply have no personal-data arrays.
            val notesArray = root.optJSONArray("movieNotes") ?: JSONArray()
            for (i in 0 until notesArray.length()) {
                val item = notesArray.optJSONObject(i) ?: continue
                val localId = movieIdMap[item.optLong("movieId")] ?: continue
                db.restoreNote(localId, item.optString("note"), item.optLong("updatedAt", System.currentTimeMillis()))
            }
            val historyArray = root.optJSONArray("viewingHistory") ?: JSONArray()
            for (i in 0 until historyArray.length()) {
                val item = historyArray.optJSONObject(i) ?: continue
                val localId = movieIdMap[item.optLong("movieId")] ?: continue
                val startedAt = item.optLong("startedAt")
                if (startedAt > 0L) db.restoreViewingSession(
                    localId, startedAt, item.optLong("watchedMs"), item.optBoolean("completed")
                )
            }
            return Result(restored, restoredBytes)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun safeStagedFile(staging: File, entryName: String, requiredPrefix: String): File? {
        if (!entryName.startsWith(requiredPrefix) || entryName.startsWith("/") ||
            entryName.split('/').any { it == ".." }) return null
        val candidate = File(staging, entryName).canonicalFile
        return candidate.takeIf { it.path.startsWith(staging.canonicalPath + File.separator) }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
