package com.example.cast

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight local HTTP/1.1 server supporting RFC 7233 Byte-Range requests (`206 Partial Content`)
 * and CORS headers so a Google Cast receiver on the same LAN can stream and chapter-seek local
 * SAF `content://` videos and sidecar subtitles.
 */
class LocalCastMediaServer(private val context: Context) {

    private data class HostedAsset(
        val uri: Uri,
        val mimeType: String,
        val length: Long
    )

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null
    private val hostedAssets = ConcurrentHashMap<String, HostedAsset>()
    private val slideDir: File = File(context.applicationContext.cacheDir, "cast_slides")
    private val hostedSlides = ConcurrentHashMap<String, File>()
    private var activeSlideToken: String? = null

    val port: Int
        get() = serverSocket?.localPort ?: -1

    fun start(): Int {
        if (running.get() && serverSocket != null && !serverSocket!!.isClosed) {
            return serverSocket!!.localPort
        }
        val socket = ServerSocket(0)
        serverSocket = socket
        workerPool = Executors.newCachedThreadPool()
        running.set(true)
        acceptThread = Thread {
            while (running.get() && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    workerPool?.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (!running.get()) break
                }
            }
        }.apply {
            isDaemon = true
            name = "CastMediaServer-Accept"
            start()
        }
        return socket.localPort
    }

    fun stop() {
        running.set(false)
        hostedAssets.clear()
        hostedSlides.clear()
        activeSlideToken = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        workerPool?.shutdownNow()
        workerPool = null
        acceptThread = null
    }

    fun hostMedia(uri: Uri, mimeTypeHint: String? = null): String? {
        val lanIp = findLanIpv4Address() ?: return null
        val boundPort = start()
        val length = resolveAssetLength(uri)
        val mime = mimeTypeHint?.takeIf { it.isNotBlank() }
            ?: context.contentResolver.getType(uri)
            ?: inferMimeType(uri)
        val token = UUID.randomUUID().toString()
        hostedAssets[token] = HostedAsset(uri = uri, mimeType = mime, length = length)
        return "http://$lanIp:$boundPort/media/$token"
    }

    fun hostSlideImage(imageFile: File): String? {
        val canonicalFile = runCatching { imageFile.canonicalFile }.getOrNull() ?: return null
        val canonicalSlideDir = runCatching { slideDir.canonicalFile }.getOrNull() ?: return null
        if (!canonicalFile.exists() || !canonicalFile.isFile) return null
        if (!canonicalFile.path.startsWith(canonicalSlideDir.path + File.separator)) {
            return null
        }
        val lanIp = findLanIpv4Address() ?: return null
        val boundPort = start()
        val token = UUID.randomUUID().toString()
        val previous = activeSlideToken
        activeSlideToken = token
        hostedSlides[token] = canonicalFile
        if (previous != null && previous != token && hostedSlides.size > 6) {
            hostedSlides.remove(previous)
        }
        return "http://$lanIp:$boundPort/slides/$token.png"
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            socket.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val out = BufferedOutputStream(socket.getOutputStream())

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore("?")

            var rangeHeader: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(":").trim()
                }
            }

            if (method == "OPTIONS") {
                val headers = buildString {
                    append("HTTP/1.1 204 No Content\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
                    append("Access-Control-Allow-Headers: Range, Content-Type\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(headers.toByteArray())
                out.flush()
                return
            }

            if (path.startsWith("/slides/")) {
                val slideToken = path.removePrefix("/slides/").removeSuffix(".png").trim()
                val slideFile = hostedSlides[slideToken]
                if (slideFile == null || !slideFile.exists()) {
                    out.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    return
                }
                val fileLength = slideFile.length()
                val headers = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: image/png\r\n")
                    append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    if (fileLength > 0) {
                        append("Content-Length: $fileLength\r\n")
                    }
                    append("Connection: close\r\n\r\n")
                }
                out.write(headers.toByteArray())
                if (method != "HEAD") {
                    streamAssetBytes(Uri.fromFile(slideFile), 0L, fileLength, out)
                }
                out.flush()
                return
            }

            val token = path.removePrefix("/media/").trim()
            val asset = hostedAssets[token]
            if (asset == null) {
                out.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            val totalLength = asset.length
            val parsedRange = parseRange(rangeHeader, totalLength)
            val statusLine = if (parsedRange != null) {
                "HTTP/1.1 206 Partial Content\r\n"
            } else {
                "HTTP/1.1 200 OK\r\n"
            }

            val start = parsedRange?.first ?: 0L
            val end = parsedRange?.second ?: (if (totalLength > 0) totalLength - 1L else -1L)
            val contentLength = if (end >= start && totalLength > 0) (end - start + 1L) else totalLength

            val responseHeaders = buildString {
                append(statusLine)
                append("Content-Type: ${asset.mimeType}\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                if (contentLength > 0) {
                    append("Content-Length: $contentLength\r\n")
                }
                if (parsedRange != null && totalLength > 0) {
                    append("Content-Range: bytes $start-$end/$totalLength\r\n")
                }
                append("Connection: close\r\n\r\n")
            }
            out.write(responseHeaders.toByteArray())

            if (method != "HEAD") {
                streamAssetBytes(asset.uri, start, contentLength, out)
            }
            out.flush()
        }
    }

    private fun streamAssetBytes(
        uri: Uri,
        offset: Long,
        bytesToSend: Long,
        out: BufferedOutputStream
    ) {
        val rawStream = when (uri.scheme) {
            "file" -> FileInputStream(File(uri.path ?: return))
            else -> context.contentResolver.openInputStream(uri)
        } ?: return

        BufferedInputStream(rawStream, 65_536).use { input ->
            if (offset > 0) {
                var remainingSkip = offset
                while (remainingSkip > 0) {
                    val skipped = input.skip(remainingSkip)
                    if (skipped <= 0) {
                        if (input.read() == -1) return
                        remainingSkip--
                    } else {
                        remainingSkip -= skipped
                    }
                }
            }

            val buffer = ByteArray(65_536)
            var remaining = if (bytesToSend > 0) bytesToSend else Long.MAX_VALUE
            while (remaining > 0) {
                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read == -1) break
                out.write(buffer, 0, read)
                if (bytesToSend > 0) {
                    remaining -= read
                }
            }
        }
    }

    private fun parseRange(header: String?, totalLength: Long): Pair<Long, Long>? {
        if (header.isNullOrBlank() || totalLength <= 0) return null
        if (!header.startsWith("bytes=")) return null
        val rangeSpec = header.removePrefix("bytes=").substringBefore(",").trim()
        val dashIdx = rangeSpec.indexOf('-')
        if (dashIdx < 0) return null
        val startPart = rangeSpec.substring(0, dashIdx).trim()
        val endPart = rangeSpec.substring(dashIdx + 1).trim()
        val start = startPart.toLongOrNull() ?: 0L
        val end = endPart.toLongOrNull()?.coerceAtMost(totalLength - 1L) ?: (totalLength - 1L)
        if (start < 0 || start > end) return null
        return start to end
    }

    private fun resolveAssetLength(uri: Uri): Long {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).length() } ?: -1L
        }
        runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length >= 0) return afd.length
            }
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx)
                }
            }
        }
        return -1L
    }

    private fun inferMimeType(uri: Uri): String {
        val str = uri.toString().lowercase()
        return when {
            str.endsWith(".mkv") -> "video/x-matroska"
            str.endsWith(".webm") -> "video/webm"
            str.endsWith(".mov") -> "video/quicktime"
            str.endsWith(".vtt") -> "text/vtt"
            str.endsWith(".srt") -> "application/x-subrip"
            else -> "video/mp4"
        }
    }

    fun findLanIpv4Address(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback || intf.isVirtual) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
