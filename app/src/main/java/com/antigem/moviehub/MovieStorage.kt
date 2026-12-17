package com.antigem.moviehub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch

object MovieStorage {
    fun moviesDir(ctx: Context): File = File(ctx.filesDir, "movies").apply { mkdirs() }
    fun postersDir(ctx: Context): File = File(ctx.filesDir, "posters").apply { mkdirs() }
    fun tmpDir(ctx: Context): File = File(ctx.filesDir, "tmp").apply { mkdirs() }

    fun humanSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble(); var u = 0
        while (v >= 1024 && u < units.lastIndex) { v /= 1024; u++ }
        return String.format("%.1f %s", v, units[u])
    }
    fun totalBytes(ctx: Context): Long = moviesDir(ctx).walkTopDown().filter { it.isFile }.sumOf { it.length() }
    fun freeBytes(ctx: Context): Long =
        try { android.os.StatFs(ctx.filesDir.path).availableBytes } catch (e: Exception) { -1L }

    data class ImportResult(val file: File, val hash: String, val postedPath: String?, val size: Long,
                            val displayName: String, val originalDeleted: Boolean, val duplicate: Boolean)

    fun displayName(ctx: Context, uri: Uri): Pair<String, Long> {
        var name = "movie.mp4"; var size = -1L
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) c.getString(ni)?.let { name = it }
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (e: Exception) { }
        return name to size
    }

    /** Recursively collect video document URIs under a SAF tree grant. Tree grants allow reliable delete of originals. */
    fun collectTreeVideos(ctx: Context, treeUri: Uri): List<Uri> {
        val out = mutableListOf<Uri>()
        val videoExts = setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "mpeg", "mpg")
        fun walk(dirId: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
            try {
                ctx.contentResolver.query(childrenUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE),
                    null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: ""
                        val mime = c.getString(2) ?: ""
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                        when {
                            mime == DocumentsContract.Document.MIME_TYPE_DIR -> walk(id)
                            mime.startsWith("video/") ||
                                name.substringAfterLast('.', "").lowercase() in videoExts -> out.add(docUri)
                        }
                    }
                }
            } catch (e: Exception) { }
        }
        walk(DocumentsContract.getTreeDocumentId(treeUri))
        return out
    }

    private fun sha256(file: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) { val n = input.read(buf); if (n <= 0) break; d.update(buf, 0, n) }
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Copy -> verify size -> (optional) transcode smaller -> hash -> move into movies/
     * -> delete original with verification. Throws on copy failure; compression failure falls back to the copy.
     */
    fun importUri(ctx: Context, uri: Uri, compress: Boolean, onProgress: (Int) -> Unit): ImportResult {
        val (disp, expected) = displayName(ctx, uri)
        val ext = disp.substringAfterLast('.', "mp4").lowercase().filter { it.isLetterOrDigit() }.take(5).ifEmpty { "mp4" }
        val part = File(tmpDir(ctx), "import_${System.currentTimeMillis()}.part")
        var copied = 0L
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(part).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n); copied += n
                    if (expected > 0) onProgress((((copied * 100) / expected) / 2).toInt().coerceIn(0, 50)) else onProgress(-1)
                }
                out.flush()
            }
        } ?: throw IllegalStateException("Could not open selected file")
        if (expected > 0 && part.length() != expected) {
            val got = part.length(); part.delete()
            throw IllegalStateException("Copy incomplete (${humanSize(got)} of ${humanSize(expected)})")
        }

        var working = part
        var workingExt = ext
        if (compress) {
            val outTmp = File(tmpDir(ctx), "compressed_${System.currentTimeMillis()}.mp4")
            val ok = try { transcodeSmaller(ctx, part, outTmp) { p -> onProgress(50 + p / 2) } } catch (e: Exception) { false }
            if (ok && outTmp.length() in 1 until part.length()) {
                part.delete(); working = outTmp; workingExt = "mp4"
            } else {
                outTmp.delete() // fall back to full-quality copy; never larger
            }
        }

        val hash = sha256(working)
        val dest = File(moviesDir(ctx), "$hash.$workingExt")
        if (dest.exists()) {
            working.delete()
            return ImportResult(dest, hash, null, dest.length(), disp, false, true)
        }
        if (!working.renameTo(dest)) { working.copyTo(dest, overwrite = true); working.delete() }
        val poster = extractPoster(ctx, dest, hash)
        val deleted = tryDeleteAndVerifyOriginal(ctx, uri)
        return ImportResult(dest, hash, poster, dest.length(), disp, deleted, false)
    }

    /** Try every deletion route, then verify the source is really gone. */
    fun tryDeleteAndVerifyOriginal(ctx: Context, uri: Uri): Boolean {
        var deleted = false
        try { deleted = DocumentsContract.deleteDocument(ctx.contentResolver, uri) } catch (e: Exception) { }
        if (!deleted) {
            try { deleted = ctx.contentResolver.delete(uri, null, null) > 0 } catch (e: Exception) { }
        }
        if (!deleted) return false
        // Verify: a deleted document no longer resolves.
        return try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { !it.moveToFirst() } ?: true
        } catch (e: Exception) { true }
    }

    @OptIn(UnstableApi::class)
    private fun transcodeSmaller(ctx: Context, src: File, dest: File, onProgress: (Int) -> Unit): Boolean {
        val latch = CountDownLatch(1)
        val success = java.util.concurrent.atomic.AtomicBoolean(false)
        val transformer = Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    success.set(true); latch.countDown()
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exception: ExportException) {
                    success.set(false); latch.countDown()
                }
            })
            .build()
        val poll = Thread {
            val holder = ProgressHolder()
            while (latch.count > 0) {
                try {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress)
                    }
                } catch (e: Exception) { }
                try { Thread.sleep(300) } catch (e: InterruptedException) { break }
            }
        }
        poll.isDaemon = true; poll.start()
        transformer.start(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src))).build(), dest.absolutePath)
        latch.await()
        try { poll.join(2000) } catch (e: Exception) { }
        return success.get() && dest.exists() && dest.length() > 0
    }

    /** Re-encode an already-imported movie in place. Keeps the result only if smaller. Returns true if shrunk. */
    fun shrinkMovie(ctx: Context, m: Movie, onProgress: (Int) -> Unit): Boolean {
        val src = File(m.filePath)
        if (!src.exists()) return false
        val tmp = File(tmpDir(ctx), "shrink_${m.id}_${System.currentTimeMillis()}.mp4")
        val ok = try { transcodeSmaller(ctx, src, tmp, onProgress) } catch (e: Exception) { false }
        if (!ok || tmp.length() !in 1 until src.length()) { tmp.delete(); return false }
        val newHash = sha256(tmp)
        val dest = File(moviesDir(ctx), "$newHash.mp4")
        if (dest.absolutePath == src.absolutePath) { tmp.delete(); return false }
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        val oldPath = m.filePath
        m.filePath = dest.absolutePath; m.hash = newHash; m.sizeBytes = dest.length()
        if (m.posterPath == null) m.posterPath = extractPoster(ctx, dest, newHash)
        if (oldPath != dest.absolutePath) try { File(oldPath).delete() } catch (e: Exception) { }
        return true
    }

    fun extractPoster(ctx: Context, video: File, hash: String): String? {
        return try {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(video.absolutePath)
                val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val timeUs = if (durMs > 5000) durMs * 1000 / 10 else 1_000_000L
                val bmp: Bitmap? = r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp == null) return null
                val out = File(postersDir(ctx), "$hash.jpg")
                FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                out.absolutePath
            } finally { try { r.release() } catch (e: Exception) {} }
        } catch (e: Exception) { null }
    }

    fun guessTitle(displayName: String): Pair<String, String> {
        val noExt = displayName.substringBeforeLast('.', displayName)
        val year = Regex("""(19[0-9]{2}|20[0-9]{2})""").find(noExt)?.value ?: ""
        val clean = noExt.replace(Regex("""[._]+"""), " ")
            .replace(Regex("""\b(19[0-9]{2}|20[0-9]{2})\b"""), "")
            .replace(Regex("""\s+"""), " ").trim()
        return (clean.ifEmpty { noExt }) to year
    }
}

fun loadBitmapScaled(path: String?, reqW: Int = 400, reqH: Int = 600): Bitmap? {
    if (path.isNullOrEmpty()) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > reqW && bounds.outHeight / sample > reqH) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Exception) { null }
}

fun fmtTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
