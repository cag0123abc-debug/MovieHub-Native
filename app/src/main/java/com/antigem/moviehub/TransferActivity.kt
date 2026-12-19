package com.antigem.moviehub

import android.app.Activity
import android.os.Bundle
import android.media.MediaMetadataRetriever
import java.net.InetAddress
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom

/** Explicitly started, PIN-protected, local-network-only browser upload receiver. */
class TransferActivity : Activity() {
    private var server: ServerSocket? = null
    private var worker: Thread? = null
    private lateinit var status: TextView
    private lateinit var startButton: Button
    private val port = 8765
    private var pin = ""
    @Volatile private var failedPins = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
        }
        root.addView(TextView(this).apply {
            text = "LOCAL NETWORK TRANSFER"
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
        })
        status = TextView(this).apply {
            text = "Start a temporary receiver to send videos from another device on the same Wi-Fi network."
            textSize = 16f
            setPadding(0, 24, 0, 24)
            setTextColor(0xFFCBD5E1.toInt())
        }
        root.addView(status)
        startButton = Button(this).apply {
            text = "Start secure receiver"
            isAllCaps = false
            setOnClickListener { if (server == null) startReceiver() else stopReceiver() }
        }
        root.addView(startButton)
        root.addView(Button(this).apply {
            text = "Close"
            isAllCaps = false
            setOnClickListener { finish() }
        })
        root.setBackgroundColor(0xFF0B0F19.toInt())
        setContentView(root)
    }

    private fun localAddress(): String? {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        for (network in interfaces) {
            if (!network.isUp || network.isLoopback || !network.name.startsWith("wlan", ignoreCase = true)) continue
            val addresses = network.inetAddresses
            while (addresses.hasMoreElements()) {
                val address = addresses.nextElement()
                if (address is Inet4Address && !address.isLoopbackAddress) return address.hostAddress
            }
        }
        return null
    }

    private fun startReceiver() {
        try {
            pin = (10000000 + SecureRandom().nextInt(90000000)).toString()
            failedPins = 0
            val address = localAddress()
            if (address == null) {
                status.text = "Connect this device to Wi-Fi, then try again. The receiver only binds to the Wi-Fi interface."
                return
            }
            // Bind only to the Wi-Fi interface instead of every network interface.
            val socket = ServerSocket(port, 1, InetAddress.getByName(address))
            socket.soTimeout = 1000
            server = socket
            status.text = "On your other device, open:\nhttp://$address:$port\n\nPIN: $pin\n\nChoose a video and upload it. Keep both devices on the same Wi-Fi network. The receiver stops when you leave this screen."
            startButton.text = "Stop receiver"
            worker = Thread { serve(socket) }.apply { name = "MovieHubLocalTransfer"; start() }
        } catch (e: Exception) {
            server = null
            status.text = "Could not start receiver: ${e.message ?: "network error"}"
        }
    }

    private fun stopReceiver() {
        try { server?.close() } catch (_: Exception) { }
        server = null
        worker = null
        if (::startButton.isInitialized) startButton.text = "Start secure receiver"
        if (::status.isInitialized) status.text = "Receiver stopped."
    }

    private fun serve(socket: ServerSocket) {
        while (!socket.isClosed) {
            try {
                val client = socket.accept()
                client.use { handleClient(it) }
            } catch (_: java.net.SocketTimeoutException) {
            } catch (_: Exception) {
                if (!socket.isClosed) runOnUiThread { status.text = "Transfer connection failed. The receiver is still available." }
            }
        }
    }

    private fun handleClient(client: java.net.Socket) {
        client.soTimeout = 120000
        val input = BufferedInputStream(client.getInputStream())
        val output = BufferedOutputStream(client.getOutputStream())
        val headerBytes = java.io.ByteArrayOutputStream()
        var matched = 0
        val marker = byteArrayOf(13, 10, 13, 10)
        while (headerBytes.size() < 16384 && matched < 4) {
            val b = input.read()
            if (b < 0) return
            headerBytes.write(b)
            matched = if (b.toByte() == marker[matched]) matched + 1 else if (b.toByte() == marker[0]) 1 else 0
        }
        if (matched != 4) { respond(output, 400, "Bad request"); return }
        val headers = headerBytes.toString(Charsets.ISO_8859_1.name()).split("\r\n")
        val request = headers.firstOrNull().orEmpty()
        if (request.startsWith("GET / ") || request.startsWith("GET /index")) {
            val page = """<!doctype html><html><meta name="viewport" content="width=device-width,initial-scale=1"><body style="font:18px system-ui;max-width:520px;margin:40px auto;padding:16px;background:#101827;color:white"><h2>MovieHub transfer</h2><p>Select a video to send to this device.</p><input id="pin" placeholder="8-digit PIN" inputmode="numeric" maxlength="8" style="padding:12px;width:90%"><br><br><input id="file" type="file" accept="video/*" style="width:100%"><br><br><button onclick="send()" style="padding:14px">Upload video</button><p id="status"></p><script>async function send(){let f=document.getElementById('file').files[0],p=document.getElementById('pin').value,s=document.getElementById('status');if(!f||!/^\d{8}$/.test(p)){s.textContent='Choose a video and enter the 8-digit PIN.';return}s.textContent='Uploading…';try{let r=await fetch('/upload',{method:'POST',headers:{'X-MovieHub-Pin':p,'X-Filename':encodeURIComponent(f.name),'Content-Type':'application/octet-stream'},body:f});s.textContent=await r.text()}catch(e){s.textContent='Upload failed: '+e}}</script></body></html>"""
            val bytes = page.toByteArray(Charsets.UTF_8)
            output.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            output.write(bytes); output.flush(); return
        }
        if (!request.startsWith("POST /upload ")) { respond(output, 404, "Not found"); return }
        val map = headers.drop(1).mapNotNull {
            val split = it.indexOf(':')
            if (split <= 0) null else it.substring(0, split).trim().lowercase() to it.substring(split + 1).trim()
        }.toMap()
        if (map["x-moviehub-pin"] != pin) {
            failedPins++
            respond(output, 403, "Incorrect PIN")
            if (failedPins >= 5) runOnUiThread { stopReceiver(); status.text = "Receiver stopped after too many incorrect PIN attempts. Start it again to create a new PIN." }
            return
        }
        val length = map["content-length"]?.toLongOrNull()
        val freeBytes = MovieStorage.freeBytes(this)
        val availableForUpload = if (freeBytes > 0L) (freeBytes - 128L * 1024L * 1024L).coerceAtLeast(0L) else 0L
        if (length == null || length <= 0L || length > 50L * 1024L * 1024L * 1024L ||
            (freeBytes > 0L && length > availableForUpload)) {
            respond(output, 400, "Invalid file size or not enough free storage"); return
        }
        val rawName = try { URLDecoder.decode(map["x-filename"] ?: "MovieHub-video.mp4", "UTF-8") } catch (_: Exception) { "MovieHub-video.mp4" }
        val safeName = File(rawName.substringAfterLast('/').substringAfterLast('\\')).name.take(120).ifBlank { "MovieHub-video.mp4" }
        val extension = safeName.substringAfterLast('.', "mp4").lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "mp4" }
        val temp = File(cacheDir, "lan-${System.currentTimeMillis()}.${extension}.part")
        try {
            FileOutputStream(temp).use { stream ->
                val buffer = ByteArray(64 * 1024)
                var remaining = length
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (count < 0) throw IllegalStateException("Connection ended before the complete file arrived")
                    stream.write(buffer, 0, count)
                    remaining -= count
                }
                stream.fd.sync()
            }
            // A browser video picker is only a hint; verify the payload before importing it.
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(temp.absolutePath)
                val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                if (hasVideo != "yes" || width <= 0 || height <= 0) {
                    throw IllegalStateException("The uploaded file is not a readable video")
                }
            } finally { retriever.release() }
            val digest = MessageDigest.getInstance("SHA-256")
            temp.inputStream().use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) { val count = stream.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val db = MovieDb(this)
            val existing = db.byHash(hash)
            if (existing != null) {
                temp.delete()
                respond(output, 200, "Already in your MovieHub library: ${existing.title}")
                return
            }
            val target = File(MovieStorage.moviesDir(this), "${hash}.${extension}")
            if (!temp.renameTo(target)) throw IllegalStateException("Could not move the received video into MovieHub storage")
            val (title, year) = MovieStorage.guessTitle(safeName)
            val poster = MovieStorage.extractPoster(this, target, hash)
            val id = db.insert(Movie(title = title, year = year, posterPath = poster, filePath = target.absolutePath,
                sizeBytes = target.length(), hash = hash, originalDeleted = 1))
            if (id <= 0L) { target.delete(); throw IllegalStateException("Could not add the received video to the library") }
            runOnUiThread { Toast.makeText(this, "Received: $title", Toast.LENGTH_LONG).show() }
            respond(output, 200, "Received successfully: $title")
        } catch (e: Exception) {
            temp.delete()
            respond(output, 500, "Transfer failed: ${e.message ?: "storage error"}")
        }
    }

    private fun respond(output: BufferedOutputStream, code: Int, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val label = if (code == 200) "OK" else "Error"
        output.write("HTTP/1.1 $code $label\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        output.write(body); output.flush()
    }

    override fun onStop() {
        // Do not leave the local upload server running after the user leaves this screen.
        stopReceiver()
        super.onStop()
    }

    override fun onDestroy() {
        stopReceiver()
        super.onDestroy()
    }
}
