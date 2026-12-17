package com.antigem.moviehub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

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

    /** Copy -> verify (size + SHA-256 while copying) -> rename into movies/. Delete original only after success. Throws on failure. */
    fun importUri(ctx: Context, uri: Uri, onProgress: (Int) -> Unit): ImportResult {
        val (disp, expected) = displayName(ctx, uri)
        val ext = disp.substringAfterLast('.', "mp4").lowercase().filter { it.isLetterOrDigit() }.take(5).ifEmpty { "mp4" }
        val part = File(tmpDir(ctx), "import_${System.currentTimeMillis()}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(part).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n); digest.update(buf, 0, n); copied += n
                    if (expected > 0) onProgress(((copied * 100) / expected).toInt().coerceIn(0, 100)) else onProgress(-1)
                }
                out.flush()
            }
        } ?: throw IllegalStateException("Could not open selected file")
        if (expected > 0 && part.length() != expected) {
            part.delete(); throw IllegalStateException("Copy incomplete (${humanSize(part.length())} of ${humanSize(expected)})")
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        val dest = File(moviesDir(ctx), "$hash.$ext")
        if (dest.exists()) { part.delete(); return ImportResult(dest, hash, null, dest.length(), disp, false, true) }
        if (!part.renameTo(dest)) { part.copyTo(dest, overwrite = true); part.delete() }
        val poster = extractPoster(ctx, dest, hash)
        val deleted = tryDeleteOriginal(ctx, uri)
        return ImportResult(dest, hash, poster, dest.length(), disp, deleted, false)
    }

    private fun tryDeleteOriginal(ctx: Context, uri: Uri): Boolean =
        try { DocumentsContract.deleteDocument(ctx.contentResolver, uri) } catch (e: Exception) { false }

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
