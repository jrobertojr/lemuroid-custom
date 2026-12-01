package com.swordfish.lemuroid.app.shared.hub

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

object LanDiscoveryHelper {
    const val LAN_DISCOVERY_PORT = 55436
    const val NSD_SERVICE_TYPE = "_videogame-np._tcp."

    private const val ROM_STATUS_OK = 0
    private const val ROM_STATUS_FORBIDDEN = 1
    private const val ROM_STATUS_NOT_FOUND = 2
    private const val MAX_CRC_BYTES = 128L * 1024L * 1024L
    private const val TRANSFER_BUFFER_BYTES = 32 * 1024
    private const val MAX_LINE_BYTES = 4096

    private val NON_ROM_EXTENSIONS =
        setOf(
            "txt",
            "nfo",
            "png",
            "jpg",
            "jpeg",
            "gif",
            "xml",
            "md",
            "diz",
            "url",
            "pdf",
            "htm",
            "html",
        )

    private val secureRandom = SecureRandom()

    fun generateSessionToken(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun getBroadcastAddresses(): List<InetAddress> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<InetAddress>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            if (interfaces != null) {
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (ifAddr in ni.interfaceAddresses) {
                        val bcast = ifAddr.broadcast ?: continue
                        if (bcast is Inet4Address) {
                            val host = bcast.hostAddress
                            if (host != null && seen.add(host)) {
                                result.add(bcast)
                            }
                        }
                    }
                }
            }
        }
        runCatching {
            val global = InetAddress.getByName("255.255.255.255")
            val host = global.hostAddress
            if (host != null && seen.add(host)) {
                result.add(global)
            }
        }
        return result
    }

    fun resolveLocalIpv4(): String? =
        runCatching {
            var fallback: String? = null
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (!addr.isLinkLocalAddress) {
                            return host
                        }
                        if (fallback == null) {
                            fallback = host
                        }
                    }
                }
            }
            fallback
        }.getOrNull()

    fun computeRomCrc32Hex(
        context: Context,
        fileUriString: String,
        isArcade: Boolean = false,
    ): String {
        val trimmed = fileUriString.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            val uri = Uri.parse(trimmed)
            if (isDiscDescriptorOrContainer(uri.lastPathSegment.orEmpty())) return@runCatching ""
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val path = uri.path
                if (!path.isNullOrBlank()) {
                    val file = File(path)
                    if (file.exists() && file.isFile) {
                        return@runCatching computeRomCrc32HexFromFile(file, isArcade)
                    }
                }
            } else if (uri.scheme == null) {
                val file = File(trimmed)
                if (file.exists() && file.isFile) {
                    return@runCatching computeRomCrc32HexFromFile(file, isArcade)
                }
            }

            if (!isArcade && trimmed.lowercase(Locale.ROOT).endsWith(".zip")) {
                val zipCrc =
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        computeZipStreamRomCrc32Hex(stream)
                    }
                return@runCatching zipCrc.orEmpty()
            }

            context.contentResolver.openInputStream(uri)?.use { stream ->
                computeStreamCrc32Hex(stream)
            }.orEmpty()
        }.getOrDefault("")
    }

    fun computeRomCrc32HexFromFile(
        file: File,
        isArcade: Boolean = false,
    ): String {
        if (!file.exists() || !file.isFile || isDiscDescriptorOrContainer(file.name)) return ""
        return runCatching {
            if (!isArcade && file.name.endsWith(".zip", ignoreCase = true)) {
                return@runCatching computeZipFileRomCrc32Hex(file)
            }
            FileInputStream(file).use { stream ->
                computeStreamCrc32Hex(stream)
            }
        }.getOrDefault("")
    }

    private fun computeZipFileRomCrc32Hex(file: File): String =
        runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                var bestCrc = -1L
                var bestSize = -1L
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (isIgnoredZipEntry(entry.name, entry.isDirectory)) continue
                    val crc = entry.crc
                    if (crc >= 0L) {
                        val size = entry.size
                        if (bestCrc < 0L || size > bestSize) {
                            bestCrc = crc
                            bestSize = size
                        }
                    }
                }
                if (bestCrc >= 0L) {
                    String.format(Locale.US, "%08X", bestCrc and 0xFFFFFFFFL)
                } else {
                    ""
                }
            }
        }.getOrDefault("")

    private fun computeZipStreamRomCrc32Hex(rawStream: InputStream): String =
        runCatching {
            ZipInputStream(BufferedInputStream(rawStream)).use { zis ->
                var bestCrc = ""
                var bestSize = -1L
                var remaining = MAX_CRC_BYTES
                while (true) {
                    val entry = zis.nextEntry ?: break
                    // Even ignored entries consume the shared decompression budget.
                    val counting = object : InputStream() {
                        var count = 0L
                        override fun read(): Int = zis.read().also { if (it >= 0) count++ }
                        override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                            zis.read(bytes, offset, length).also { if (it > 0) count += it }
                    }
                    val crc = computeStreamCrc32Hex(counting, remaining)
                    if (crc.isEmpty()) return@use "" // Never drain an oversized entry via closeEntry().
                    remaining -= counting.count
                    if (!isIgnoredZipEntry(entry.name, entry.isDirectory) && counting.count > bestSize) {
                        if (isDiscDescriptorOrContainer(entry.name)) return@use ""
                        bestCrc = crc
                        bestSize = counting.count
                    }
                    zis.closeEntry()
                }
                bestCrc
            }
        }.getOrDefault("")

    private fun isDiscDescriptorOrContainer(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(Locale.ROOT) in
            setOf("cue", "m3u", "m3u8", "ccd", "gdi", "chd", "cso", "pbp")

    private fun isIgnoredZipEntry(
        name: String,
        isDirectory: Boolean,
    ): Boolean {
        if (isDirectory) return true
        if (name.contains("__MACOSX", ignoreCase = true)) return true
        val baseName = name.substringAfterLast('/')
        if (baseName.startsWith("._") || baseName.isBlank()) return true
        val ext = baseName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in NON_ROM_EXTENSIONS
    }

    internal fun computeStreamCrc32Hex(stream: InputStream, maxBytes: Long = MAX_CRC_BYTES): String {
        require(maxBytes >= 0)
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (total < maxBytes) {
            val toRead = minOf(buf.size.toLong(), maxBytes - total).toInt()
            val n = stream.read(buf, 0, toRead)
            if (n < 0) return String.format(Locale.US, "%08X", crc.value)
            if (n == 0) {
                val byte = stream.read()
                if (byte < 0) return String.format(Locale.US, "%08X", crc.value)
                crc.update(byte)
                total++
            } else {
                crc.update(buf, 0, n)
                total += n
            }
        }
        // A prefix is not the content CRC. One-byte lookahead proves EOF at the limit.
        return if (stream.read() < 0) String.format(Locale.US, "%08X", crc.value) else ""
    }

    fun registerNsdService(
        context: Context,
        port: Int,
        serviceName: String,
        attributes: Map<String, String>,
    ): Closeable? {
        if (port <= 0) return null
        return runCatching {
            val nsdManager =
                context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
                    ?: return null
            val serviceInfo =
                NsdServiceInfo().apply {
                    this.serviceName = serviceName.trim().ifBlank { "VideoGame" }.take(60)
                    this.serviceType = NSD_SERVICE_TYPE
                    this.port = port
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        for ((key, value) in attributes) {
                            if (key.isNotBlank()) {
                                runCatching { setAttribute(key.take(32), value.take(200)) }
                            }
                        }
                    }
                }
            val unregistered = AtomicBoolean(false)
            val listener =
                object : NsdManager.RegistrationListener {
                    override fun onRegistrationFailed(
                        serviceInfo: NsdServiceInfo,
                        errorCode: Int,
                    ) {
                        Timber.w("LanDiscoveryHelper: NSD registration failed (code=%d)", errorCode)
                    }

                    override fun onUnregistrationFailed(
                        serviceInfo: NsdServiceInfo,
                        errorCode: Int,
                    ) {
                        Timber.d("LanDiscoveryHelper: NSD unregistration failed (code=%d)", errorCode)
                    }

                    override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                        Timber.i("LanDiscoveryHelper: NSD registered %s:%d", serviceInfo.serviceName, port)
                    }

                    override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                        Timber.d("LanDiscoveryHelper: NSD unregistered %s", serviceInfo.serviceName)
                    }
                }
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
            Closeable {
                if (unregistered.compareAndSet(false, true)) {
                    runCatching { nsdManager.unregisterService(listener) }
                }
            }
        }.onFailure { e ->
            Timber.d(e, "LanDiscoveryHelper: NSD registration unavailable")
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    fun discoverNsdRooms(
        context: Context,
        timeoutMs: Long = 800L,
    ): List<MultiplayerRoom> {
        val nsdManager =
            runCatching {
                context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
            }.getOrNull() ?: return emptyList()

        val rooms = ConcurrentHashMap<String, MultiplayerRoom>()
        val resolveExecutor =
            Executors.newSingleThreadExecutor { r ->
                Thread(r, "lan-nsd-resolve").apply { isDaemon = true }
            }
        val stopped = AtomicBoolean(false)

        val discoveryListener =
            object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) = Unit

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (stopped.get()) return
                    val type = serviceInfo.serviceType.orEmpty()
                    if (!type.contains("_videogame-np", ignoreCase = true)) return
                    resolveExecutor.execute {
                        if (stopped.get()) return@execute
                        val latch = CountDownLatch(1)
                        val resolveListener =
                            object : NsdManager.ResolveListener {
                                override fun onResolveFailed(
                                    info: NsdServiceInfo,
                                    errorCode: Int,
                                ) {
                                    latch.countDown()
                                }

                                override fun onServiceResolved(resolved: NsdServiceInfo) {
                                    try {
                                        val room = buildRoomFromNsdService(resolved)
                                        if (room != null) {
                                            rooms[room.id] = room
                                        }
                                    } finally {
                                        latch.countDown()
                                    }
                                }
                            }
                        runCatching {
                            nsdManager.resolveService(serviceInfo, resolveListener)
                            latch.await(450L, TimeUnit.MILLISECONDS)
                        }
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit

                override fun onDiscoveryStopped(serviceType: String) = Unit

                override fun onStartDiscoveryFailed(
                    serviceType: String,
                    errorCode: Int,
                ) {
                    Timber.d("LanDiscoveryHelper: NSD start discovery failed (code=%d)", errorCode)
                }

                override fun onStopDiscoveryFailed(
                    serviceType: String,
                    errorCode: Int,
                ) = Unit
            }

        try {
            nsdManager.discoverServices(NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            Thread.sleep(timeoutMs.coerceIn(100L, 5000L))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            Timber.d(e, "LanDiscoveryHelper: NSD discovery failed")
        } finally {
            stopped.set(true)
            runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
            resolveExecutor.shutdownNow()
        }
        return rooms.values.toList()
    }

    @Suppress("DEPRECATION")
    private fun buildRoomFromNsdService(resolved: NsdServiceInfo): MultiplayerRoom? {
        val hostAddr = resolved.host?.hostAddress?.takeIf { it.isNotBlank() } ?: return null
        val port = resolved.port
        if (port <= 0) return null

        val attrs = HashMap<String, String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            resolved.attributes?.forEach { (k, v) ->
                if (k != null && v != null) {
                    attrs[k] = String(v, Charsets.UTF_8)
                }
            }
        }
        val gameName = attrs["game"].orEmpty().ifBlank { "Partida LAN" }
        val roomId = attrs["id"].orEmpty().ifBlank { "lan_nsd_${hostAddr}_$port" }
        return MultiplayerRoom(
            id = roomId,
            hostName = attrs["host"].orEmpty().ifBlank { resolved.serviceName.orEmpty().ifBlank { "LAN" } },
            gameName = gameName,
            romVersionName = attrs["version"].orEmpty().ifBlank { gameName },
            gameCrc = attrs["crc"].orEmpty(),
            coreName = attrs["core"].orEmpty(),
            consoleId = attrs["consoleId"].orEmpty(),
            country = "LAN",
            ip = hostAddr,
            port = port,
            hasPassword = attrs["hasPassword"] == "1" || attrs["hasPassword"].equals("true", ignoreCase = true),
            connectable = true,
            isLan = true,
            romTransferPort = attrs["romPort"]?.toIntOrNull() ?: 0,
            romTransferToken = attrs["romToken"].orEmpty(),
        )
    }

    fun serveRomTcpConnection(
        context: Context,
        romUriStr: String,
        expectedToken: String,
        socket: Socket,
        isClosed: () -> Boolean,
    ) {
        serveStreamTcpConnection(
            expectedToken = expectedToken,
            socket = socket,
            isClosed = isClosed,
        ) {
            val uri = Uri.parse(romUriStr)
            val fileLength =
                runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }.getOrDefault(-1L)
            val input = context.contentResolver.openInputStream(uri) ?: return@serveStreamTcpConnection null
            fileLength to input
        }
    }

    fun serveFileTcpConnection(
        file: File,
        expectedToken: String,
        socket: Socket,
        isClosed: () -> Boolean,
    ) {
        serveStreamTcpConnection(
            expectedToken = expectedToken,
            socket = socket,
            isClosed = isClosed,
        ) {
            if (!file.exists() || !file.isFile) return@serveStreamTcpConnection null
            file.length() to FileInputStream(file)
        }
    }

    private fun serveStreamTcpConnection(
        expectedToken: String,
        socket: Socket,
        isClosed: () -> Boolean,
        openSource: () -> Pair<Long, InputStream>?,
    ) {
        try {
            socket.soTimeout = 10_000
            val rawIn = BufferedInputStream(socket.getInputStream())
            val firstLine = readAsciiLine(rawIn) ?: return

            if (firstLine.startsWith("VGR1 ")) {
                val providedToken = firstLine.removePrefix("VGR1 ").trim()
                val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                if (!constantTimeEquals(providedToken, expectedToken)) {
                    out.writeByte(ROM_STATUS_FORBIDDEN)
                    out.flush()
                    return
                }
                val source = openSource()
                if (source == null) {
                    out.writeByte(ROM_STATUS_NOT_FOUND)
                    out.flush()
                    return
                }
                val (fileLength, stream) = source
                stream.use { input ->
                    out.writeByte(ROM_STATUS_OK)
                    out.writeLong(fileLength)
                    val buf = ByteArray(TRANSFER_BUFFER_BYTES)
                    while (!isClosed()) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } else if (firstLine.startsWith("GET /rom")) {
                // Drain remaining HTTP request headers
                var headerCount = 0
                while (headerCount < 64) {
                    val line = readAsciiLine(rawIn)
                    if (line.isNullOrEmpty()) break
                    headerCount++
                }
                val out = BufferedOutputStream(socket.getOutputStream())
                val requestTarget = firstLine.split(' ').getOrNull(1).orEmpty()
                val providedToken = extractQueryParam(requestTarget, "token").orEmpty()
                if (!constantTimeEquals(providedToken, expectedToken)) {
                    out.write(
                        "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII),
                    )
                    out.flush()
                    return
                }
                val source = openSource()
                if (source == null) {
                    out.write(
                        "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII),
                    )
                    out.flush()
                    return
                }
                val (fileLength, stream) = source
                stream.use { input ->
                    val headers =
                        buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: application/octet-stream\r\n")
                            if (fileLength > 0L) append("Content-Length: $fileLength\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                    out.write(headers.toByteArray(Charsets.US_ASCII))
                    val buf = ByteArray(TRANSFER_BUFFER_BYTES)
                    while (!isClosed()) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } else if (firstLine.startsWith("GET ") || firstLine.startsWith("HEAD ")) {
                val out = BufferedOutputStream(socket.getOutputStream())
                out.write(
                    "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .toByteArray(Charsets.US_ASCII),
                )
                out.flush()
            }
        } catch (e: Exception) {
            Timber.d(e, "LanDiscoveryHelper: ROM TCP transfer ended")
        } finally {
            runCatching { socket.close() }
        }
    }

    fun downloadRomOverTcp(
        host: String,
        port: Int,
        token: String,
        output: OutputStream,
        onProgress: (Long, Long) -> Unit,
        isActiveCheck: () -> Unit,
    ): Long {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), 10_000)
            socket.soTimeout = 15_000

            val sockOut = BufferedOutputStream(socket.getOutputStream())
            sockOut.write("VGR1 $token\n".toByteArray(Charsets.US_ASCII))
            sockOut.flush()

            val dis = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val status = dis.readUnsignedByte()
            when (status) {
                ROM_STATUS_OK -> Unit
                ROM_STATUS_FORBIDDEN -> throw SecurityException("Token inválido")
                ROM_STATUS_NOT_FOUND -> throw FileNotFoundException("ROM não encontrada no host")
                else -> throw IOException("Resposta inesperada do servidor de ROM (status=$status)")
            }

            val totalLength = dis.readLong()
            if (totalLength == 0L) {
                onProgress(0L, 0L)
                output.flush()
                return 0L
            }

            val buf = ByteArray(TRANSFER_BUFFER_BYTES)
            var downloaded = 0L
            while (true) {
                isActiveCheck()
                val toRead =
                    if (totalLength > 0L) {
                        minOf(buf.size.toLong(), totalLength - downloaded).toInt()
                    } else {
                        buf.size
                    }
                if (toRead <= 0) break
                val n = dis.read(buf, 0, toRead)
                if (n <= 0) break
                output.write(buf, 0, n)
                downloaded += n
                onProgress(downloaded, totalLength)
                if (totalLength > 0L && downloaded >= totalLength) break
            }
            output.flush()
            if (totalLength > 0L && downloaded < totalLength) {
                throw EOFException("Transferência de ROM incompleta ($downloaded/$totalLength bytes)")
            }
            return downloaded
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder()
        var count = 0
        while (count < MAX_LINE_BYTES) {
            val b = input.read()
            if (b == -1) {
                return if (sb.isEmpty()) null else sb.toString()
            }
            if (b == '\n'.code) {
                break
            }
            if (b != '\r'.code) {
                sb.append(b.toChar())
            }
            count++
        }
        return sb.toString()
    }

    private fun extractQueryParam(
        requestTarget: String,
        paramName: String,
    ): String? {
        val query = requestTarget.substringAfter('?', "")
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val eqIdx = pair.indexOf('=')
            val key = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            if (key == paramName) {
                val rawValue = if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
                return runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue)
            }
        }
        return null
    }

    private fun constantTimeEquals(
        a: String,
        b: String,
    ): Boolean {
        if (b.isEmpty()) return false
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8),
        )
    }
}
