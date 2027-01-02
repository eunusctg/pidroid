package dev.homedroid

import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

/** What an image needs to run: its default command, environment and working directory. */
class ImageConfig(
    val entrypoint: List<String>,
    val cmd: List<String>,
    val env: Map<String, String>,
    val workdir: String,
) {
    companion object {
        fun read(rootfs: File): ImageConfig? {
            val f = File(rootfs, Oci.CONFIG_FILE)
            if (!f.exists()) return null
            val c = JSONObject(f.readText())
            fun list(key: String) = c.optJSONArray(key)?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
            val env = list("Env").associate { it.substringBefore('=') to it.substringAfter('=', "") }
            return ImageConfig(list("Entrypoint"), list("Cmd"), env, c.optString("WorkingDir").ifEmpty { "/" })
        }

        private val TINI_BIN = Regex("""(?:.*/)?tini(?:-static)?""")
        private val TINI_VALUE_FLAGS = setOf('e', 'p')

        /**
         * Removes a leading `tini` init wrapper from OCI `entrypoint + cmd`. Under Android/proot
         * (and unprivileged child processes without a controlling TTY), `tini` is not PID 1 and
         * aborts immediately with `tcsetpgrp failed: Permission denied`, while [Supervisor]
         * already handles process supervision and reaping directly.
         */
        fun stripInit(argv: List<String>): List<String> {
            val first = argv.firstOrNull() ?: return argv
            if (!TINI_BIN.matches(first)) return argv
            var i = 1
            while (i < argv.size) {
                val arg = argv[i]
                if (arg == "--") {
                    i++
                    break
                }
                if (!arg.startsWith("-") || arg == "-") break
                if (arg.startsWith("--")) {
                    i++
                    continue
                }
                // Short flag cluster (e.g. -s, -sg, -e, -e143).
                var takesNext = false
                for (j in 1 until arg.length) {
                    val ch = arg[j]
                    if (ch in TINI_VALUE_FLAGS) {
                        // Attached value (e.g. -e143) consumes the rest of this token;
                        // standalone flag (e.g. -e) consumes the next token.
                        takesNext = (j == arg.length - 1)
                        break
                    }
                }
                i++
                if (takesNext && i < argv.size) i++
            }
            return if (i < argv.size) argv.subList(i, argv.size) else argv
        }
    }
}

/**
 * Pulls container images (Docker Hub, ghcr.io, any registry with anonymous pulls) into a
 * directory, without a container runtime: layers are streamed through gunzip (or [zstd]) into
 * [Tar], which applies whiteouts and stays inside the rootfs. Each layer's digest is verified.
 */
class Oci(
    private val arch: String,
    private val zstd: ((InputStream) -> InputStream)? = null,
) {
    /** Pulls [ref] (like ghcr.io/org/app:tag) into [dest], replacing what is there. */
    fun pull(ref: String, dest: File, log: (String) -> Unit, onProgress: ((done: Long, total: Long?) -> Unit)? = null) {
        val image = parse(ref)
        log("Pulling $ref")
        var manifest = fetchJson(image, "manifests/${image.reference}", MANIFEST_TYPES, log)
        var resolvedDigest: String? = null
        if (manifest.has("manifests")) {
            val list = manifest.getJSONArray("manifests")
            val match = (0 until list.length()).map(list::getJSONObject).firstOrNull { m ->
                val p = m.optJSONObject("platform") ?: return@firstOrNull false
                p.optString("os") == "linux" && p.optString("architecture") == arch &&
                    (arch != "arm" || p.optString("variant", "v7") == "v7")
            } ?: throw IOException("$ref has no linux/$arch image")
            resolvedDigest = match.getString("digest")
            manifest = fetchJson(image, "manifests/$resolvedDigest", MANIFEST_TYPES, log)
        }
        val configDigest = manifest.getJSONObject("config").getString("digest")
        if (resolvedDigest == null) resolvedDigest = configDigest
        val config = fetchJson(image, "blobs/$configDigest", "*/*", log)

        val partial = File(dest.path + ".partial")
        partial.deleteRecursivelyNoFollow()
        val tar = Tar(partial, oci = true)
        val layers = manifest.getJSONArray("layers")
        val total = totalLayerBytes(layers)
        var doneBefore = 0L
        onProgress?.invoke(0, total)
        for (i in 0 until layers.length()) {
            val layer = layers.getJSONObject(i)
            val digest = layer.getString("digest")
            val type = layer.optString("mediaType")
            if (!supportsLayer(type)) throw IOException("unsupported layer type $type")
            val expectedSize = layer.optLong("size", 0L).takeIf { it > 0L }
            log("  layer ${i + 1}/${layers.length()}: ${(expectedSize ?: 0L) shr 20} MB")
            openResumableStream(image, "blobs/$digest", expectedSize, log).use { raw ->
                // Counts the compressed bytes read from the registry, which is what the manifest's sizes are.
                val counted = if (onProgress == null) raw
                else JobProgressCore.CountingInputStream(raw) { n -> onProgress(doneBefore + n, total) }
                extractLayer(counted, type, digest, tar::extract, zstd)
            }
            doneBefore += expectedSize ?: 0L
        }
        File(partial, CONFIG_FILE).writeText(config.getJSONObject("config").toString())
        writeMeta(partial, ref, resolvedDigest ?: configDigest)
        dest.deleteRecursivelyNoFollow()
        if (!partial.renameTo(dest)) throw IOException("could not move image into place")
        log("  done")
    }

    private class ImageRef(val registry: String, val repo: String, val reference: String) {
        var token: String? = null
    }

    private fun parse(ref: String): ImageRef {
        var name = ref
        var reference = "latest"
        val at = name.indexOf('@')
        if (at >= 0) {
            reference = name.substring(at + 1)
            name = name.substring(0, at)
        } else {
            val colon = name.lastIndexOf(':')
            if (colon > name.lastIndexOf('/')) {
                reference = name.substring(colon + 1)
                name = name.substring(0, colon)
            }
        }
        val first = name.substringBefore('/')
        val hasRegistry = name.contains('/') && (first.contains('.') || first.contains(':') || first == "localhost")
        var registry = if (hasRegistry) first else "docker.io"
        var repo = if (hasRegistry) name.substringAfter('/') else name
        if (registry == "docker.io") {
            registry = "registry-1.docker.io"
            if (!repo.contains('/')) repo = "library/$repo"
        }
        return ImageRef(registry, repo, reference)
    }

    private fun fetchJson(image: ImageRef, path: String, accept: String, log: ((String) -> Unit)? = null) =
        open(image, path, accept, log).use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) }

    /** GET from the registry, handling anonymous token auth, blob redirects, and transient DNS/network drops. */
    private fun open(image: ImageRef, path: String, accept: String, log: ((String) -> Unit)? = null): InputStream {
        var url = URL("https://${image.registry}/v2/${image.repo}/$path")
        var withAuth = true
        var retries = 0
        repeat(20) {
            val c = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 25_000
                readTimeout = 180_000
                setRequestProperty("Accept", accept)
                if (withAuth) image.token?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            val code = try {
                c.responseCode
            } catch (e: IOException) {
                c.disconnect()
                if (!isTransientNetworkError(e) || ++retries > MAX_RETRIES) throw e
                val delayMs = retryDelayMs(retries)
                log?.invoke("  retrying ($retries/$MAX_RETRIES) after ${e.message ?: e.javaClass.simpleName}")
                Thread.sleep(delayMs)
                return@repeat
            }
            when (code) {
                200 -> return c.inputStream
                301, 302, 303, 307, 308 -> {
                    // Blob storage URLs are pre-signed; the registry token must not follow.
                    url = URL(url, c.getHeaderField("Location"))
                    withAuth = false
                    c.disconnect()
                }
                401 -> {
                    if (image.token != null || !withAuth) throw IOException("${image.repo}: not authorized")
                    image.token = token(c.getHeaderField("WWW-Authenticate") ?: throw IOException("no auth challenge"), image, log)
                    c.disconnect()
                }
                429, 500, 502, 503, 504 -> {
                    // Rate limited or briefly unavailable: wait as asked, then retry.
                    if (++retries > MAX_RETRIES) throw IOException("${image.repo} $path: HTTP $code, try again later")
                    val wait = c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 300) ?: (15L * retries)
                    c.disconnect()
                    Thread.sleep(wait * 1000)
                }
                else -> throw IOException("${image.repo} $path: HTTP $code")
            }
        }
        throw IOException("too many redirects or retries for ${image.repo}")
    }

    /**
     * Opens a layer blob stream that automatically resumes with HTTP `Range: bytes=<offset>-`
     * when large layers (such as Discourse's 782 MB layer) drop mid-stream with
     * `unexpected end of stream`, timeouts, or socket resets. Uses zero extra temp disk space
     * while still validating the full SHA-256 digest across all bytes.
     */
    private fun openResumableStream(
        image: ImageRef,
        path: String,
        expectedSize: Long?,
        log: ((String) -> Unit)? = null,
    ): InputStream {
        var cachedRedirectUrl: URL? = null
        val opener: (Long) -> Pair<InputStream, Boolean> = { offset ->
            val (stream, isPartial, finalUrl) = openAtOffset(
                image = image,
                path = path,
                accept = "*/*",
                offset = offset,
                directUrl = if (offset > 0L) cachedRedirectUrl else null,
                log = log,
            )
            cachedRedirectUrl = finalUrl
            stream to isPartial
        }
        return ResumableBlobInputStream(
            expectedSize = expectedSize,
            maxRetries = MAX_STREAM_RETRIES,
            openAt = opener,
            onRetry = { attempt, offset, err ->
                val doneMb = offset shr 20
                val totalLabel = expectedSize?.let { " / ${it shr 20} MB" }.orEmpty()
                log?.invoke("  resuming at $doneMb MB$totalLabel ($attempt/$MAX_STREAM_RETRIES) after ${err.message ?: err.javaClass.simpleName}")
                Thread.sleep(retryDelayMs(attempt))
            },
        )
    }

    private data class BlobOpenResult(val stream: InputStream, val partial: Boolean, val directUrl: URL?)

    private fun openAtOffset(
        image: ImageRef,
        path: String,
        accept: String,
        offset: Long,
        directUrl: URL?,
        log: ((String) -> Unit)? = null,
    ): BlobOpenResult {
        val registryUrl = URL("https://${image.registry}/v2/${image.repo}/$path")
        var url = directUrl ?: registryUrl
        var withAuth = directUrl == null
        var retries = 0
        var refreshedRedirect = false
        repeat(24) {
            val c = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 25_000
                readTimeout = 180_000
                setRequestProperty("Accept", accept)
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                if (withAuth) image.token?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            val code = try {
                c.responseCode
            } catch (e: IOException) {
                c.disconnect()
                // If a cached pre-signed URL broke, fall back to the registry URL once to get a fresh URL.
                if (directUrl != null && !refreshedRedirect && url == directUrl) {
                    refreshedRedirect = true
                    url = registryUrl
                    withAuth = true
                    return@repeat
                }
                if (!isTransientNetworkError(e) || ++retries > MAX_RETRIES) throw e
                log?.invoke("  retrying ($retries/$MAX_RETRIES) after ${e.message ?: e.javaClass.simpleName}")
                Thread.sleep(retryDelayMs(retries))
                return@repeat
            }
            when (code) {
                200 -> return BlobOpenResult(c.inputStream, partial = false, directUrl = if (withAuth) null else url)
                206 -> {
                    val contentRange = c.getHeaderField("Content-Range")
                    val matchesOffset = contentRange == null || parseContentRangeStart(contentRange) == offset
                    if (!matchesOffset) {
                        c.disconnect()
                        throw IOException("unexpected Content-Range '$contentRange' for offset $offset")
                    }
                    return BlobOpenResult(c.inputStream, partial = true, directUrl = if (withAuth) null else url)
                }
                301, 302, 303, 307, 308 -> {
                    url = URL(url, c.getHeaderField("Location"))
                    withAuth = false
                    c.disconnect()
                }
                401, 403 -> {
                    c.disconnect()
                    if (!withAuth && !refreshedRedirect) {
                        // Pre-signed CDN link expired mid-pull; restart redirect from the registry.
                        refreshedRedirect = true
                        url = registryUrl
                        withAuth = true
                        image.token = null
                        return@repeat
                    }
                    if (code == 401 && withAuth && !refreshedRedirect) {
                        refreshedRedirect = true
                        image.token = null
                        val retryConn = (registryUrl.openConnection() as HttpURLConnection).apply {
                            instanceFollowRedirects = false
                            connectTimeout = 25_000
                            readTimeout = 60_000
                            setRequestProperty("Accept", accept)
                        }
                        val challenge = try {
                            retryConn.responseCode
                            retryConn.getHeaderField("WWW-Authenticate")
                        } finally {
                            retryConn.disconnect()
                        } ?: throw IOException("no auth challenge")
                        image.token = token(challenge, image, log)
                        return@repeat
                    }
                    throw IOException("${image.repo}: not authorized (HTTP $code)")
                }
                416 -> {
                    c.disconnect()
                    throw IOException("range not satisfiable at byte $offset for ${image.repo} $path")
                }
                429, 500, 502, 503, 504 -> {
                    if (++retries > MAX_RETRIES) throw IOException("${image.repo} $path: HTTP $code, try again later")
                    val wait = c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 300) ?: (10L * retries)
                    c.disconnect()
                    Thread.sleep(wait * 1000)
                }
                else -> {
                    c.disconnect()
                    throw IOException("${image.repo} $path: HTTP $code")
                }
            }
        }
        throw IOException("too many redirects or retries for ${image.repo}")
    }

    private fun token(challenge: String, image: ImageRef, log: ((String) -> Unit)? = null): String {
        val params = Regex("""(\w+)="([^"]*)"""").findAll(challenge).associate { it.groupValues[1] to it.groupValues[2] }
        val realm = params["realm"] ?: throw IOException("bad auth challenge")
        val service = params["service"]?.let { "&service=$it" }.orEmpty()
        val scope = params["scope"] ?: "repository:${image.repo}:pull"
        val authUrl = URL("$realm?scope=$scope$service")
        var retries = 0
        while (true) {
            val c = (authUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
            }
            val body = try {
                val code = c.responseCode
                if (code == 429 || code in 500..504) {
                    c.disconnect()
                    if (++retries > MAX_RETRIES) throw IOException("token request failed: HTTP $code")
                    Thread.sleep(retryDelayMs(retries))
                    continue
                }
                if (code != 200) throw IOException("token request failed: HTTP $code")
                c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } catch (e: IOException) {
                c.disconnect()
                if (!isTransientNetworkError(e) || ++retries > MAX_RETRIES) throw e
                log?.invoke("  retrying auth ($retries/$MAX_RETRIES) after ${e.message ?: e.javaClass.simpleName}")
                Thread.sleep(retryDelayMs(retries))
                continue
            }
            val o = JSONObject(body)
            return o.optString("token").ifEmpty { o.getString("access_token") }
        }
    }

    companion object {
        const val CONFIG_FILE = ".homedroid-image.json"
        const val META_FILE = ".homedroid-image-meta.json"
        internal const val MAX_RETRIES = 5
        internal const val MAX_STREAM_RETRIES = 12

        /** Parses the start byte of an HTTP `Content-Range: bytes START-END/TOTAL` header. */
        internal fun parseContentRangeStart(header: String): Long? =
            Regex("""^\s*bytes\s+(\d+)-""").find(header)?.groupValues?.get(1)?.toLongOrNull()

        /** True for temporary DNS, timeout, TLS/socket reset, or truncated-stream errors worth retrying. */
        internal fun isTransientNetworkError(t: Throwable): Boolean {
            if (t is UnknownHostException ||
                t is SocketTimeoutException ||
                t is ConnectException ||
                t is InterruptedIOException ||
                t is EOFException ||
                t is ProtocolException ||
                t is SocketException ||
                t is SSLException
            ) return true
            val msg = t.message?.lowercase().orEmpty()
            return "unexpected end of stream" in msg ||
                "connection reset" in msg ||
                "broken pipe" in msg ||
                "software caused connection abort" in msg ||
                "premature eof" in msg
        }

        /** Linear backoff delay in milliseconds between transient pull retries (capped at 10 s). */
        internal fun retryDelayMs(attempt: Int): Long = (attempt.coerceAtLeast(1) * 2_000L).coerceAtMost(10_000L)

        /**
         * Reads a blob stream and transparently resumes via [openAt]`(bytesRead)` whenever a
         * transient stream drop or premature EOF occurs before [expectedSize].
         */
        internal class ResumableBlobInputStream(
            private val expectedSize: Long?,
            private val maxRetries: Int,
            private val openAt: (offset: Long) -> Pair<InputStream, Boolean>,
            private val onRetry: (attempt: Int, offset: Long, error: IOException) -> Unit = { _, _, _ -> },
        ) : InputStream() {
            private var current: InputStream? = null
            private var bytesRead = 0L
            private var retries = 0
            private var closed = false
            private val singleByte = ByteArray(1)

            private fun ensureStream(): InputStream {
                current?.let { return it }
                val (stream, isPartial) = openAt(bytesRead)
                if (bytesRead > 0L && !isPartial) {
                    skipFully(stream, bytesRead)
                }
                current = stream
                return stream
            }

            private fun skipFully(stream: InputStream, count: Long) {
                var remaining = count
                val buf = ByteArray(1 shl 16)
                while (remaining > 0L) {
                    val toRead = minOf(remaining, buf.size.toLong()).toInt()
                    val n = stream.read(buf, 0, toRead)
                    if (n < 0) throw EOFException("unexpected end of stream while skipping to $count")
                    remaining -= n
                }
            }

            override fun read(): Int {
                val n = read(singleByte, 0, 1)
                return if (n < 0) -1 else singleByte[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (closed) throw IOException("stream closed")
                if (len == 0) return 0
                if (expectedSize != null && bytesRead >= expectedSize) return -1
                while (true) {
                    try {
                        val s = ensureStream()
                        val n = s.read(b, off, len)
                        if (n > 0) {
                            bytesRead += n
                            return n
                        }
                        if (n == 0) continue
                        // Premature EOF before expectedSize -> retry & resume from exact bytesRead.
                        if (expectedSize != null && bytesRead < expectedSize) {
                            throw EOFException("unexpected end of stream at $bytesRead/$expectedSize bytes")
                        }
                        return -1
                    } catch (e: IOException) {
                        closeCurrent()
                        if (closed || !isTransientNetworkError(e) || ++retries > maxRetries) throw e
                        onRetry(retries, bytesRead, e)
                    }
                }
            }

            private fun closeCurrent() {
                current?.let { runCatching { it.close() } }
                current = null
            }

            override fun close() {
                closed = true
                closeCurrent()
            }
        }

        /** Persists pulled image ref and resolved manifest/config digest alongside [CONFIG_FILE]. */
        fun writeMeta(dir: File, ref: String, digest: String) {
            File(dir, META_FILE).writeText(JSONObject().put("ref", ref).put("digest", digest).toString())
        }

        /** The image reference recorded when [rootfs] was pulled, or null for older installs. */
        fun installedRef(rootfs: File): String? {
            val f = File(rootfs, META_FILE)
            if (!f.isFile) return null
            return try {
                JSONObject(f.readText()).optString("ref").ifEmpty { null }
            } catch (_: Exception) {
                null
            }
        }

        /** True when [dir] already holds [expectedRef] with an intact image config. */
        fun isUpToDate(dir: File, expectedRef: String): Boolean =
            File(dir, CONFIG_FILE).exists() && installedRef(dir) == expectedRef

        /** Sum of the layers' compressed sizes, or null when the manifest leaves one out. */
        internal fun totalLayerBytes(layers: org.json.JSONArray): Long? {
            var sum = 0L
            for (i in 0 until layers.length()) {
                val size = layers.optJSONObject(i)?.optLong("size", 0L) ?: 0L
                if (size <= 0) return null
                sum += size
            }
            return sum.takeIf { it > 0 }
        }

        internal fun supportsLayer(mediaType: String): Boolean =
            mediaType.endsWith("gzip") || mediaType.endsWith("zstd") || mediaType.endsWith(".tar")

        /** Decompresses (when needed) a single OCI layer blob into [extractTar] and checks [expectedDigest]. */
        internal fun extractLayer(
            raw: InputStream,
            mediaType: String,
            expectedDigest: String,
            extractTar: (InputStream) -> Unit,
            zstd: ((InputStream) -> InputStream)? = null,
        ) {
            if (!supportsLayer(mediaType)) throw IOException("unsupported layer type $mediaType")
            val md = MessageDigest.getInstance("SHA-256")
            val counted = DigestInputStream(raw.buffered(1 shl 16), md)
            if (mediaType.endsWith("zstd")) {
                val decompressor = zstd ?: throw IOException("zstd layer requires a zstd decompressor")
                val decoded = decompressor(counted)
                try {
                    extractTar(decoded)
                } catch (t: Throwable) {
                    runCatching { counted.close() }
                    runCatching { decoded.close() }
                    throw t
                }
                decoded.close()
            } else {
                val input: InputStream = if (mediaType.endsWith("gzip")) GZIPInputStream(counted, 1 shl 16) else counted
                extractTar(input)
            }
            // Finish reading so the digest covers the whole blob.
            val buf = ByteArray(1 shl 16)
            while (counted.read(buf) >= 0) {
                // Drain remaining bytes so SHA-256 covers the entire blob.
            }
            val actual = "sha256:" + md.digest().joinToString("") { "%02x".format(it) }
            if (actual != expectedDigest) throw IOException("layer $expectedDigest is corrupt")
        }

        private val MANIFEST_TYPES = listOf(
            "application/vnd.oci.image.index.v1+json",
            "application/vnd.docker.distribution.manifest.list.v2+json",
            "application/vnd.oci.image.manifest.v1+json",
            "application/vnd.docker.distribution.manifest.v2+json",
        ).joinToString()

        /** Registry architecture name for the ABI the app runs as. */
        fun archFor(nativeLibDir: File) = when (nativeLibDir.name) {
            "arm64" -> "arm64"
            "arm" -> "arm"
            "x86_64" -> "amd64"
            else -> throw IOException("unsupported CPU ${nativeLibDir.name}")
        }

        private fun File.deleteRecursivelyNoFollow() {
            if (exists()) ProcessBuilder("/system/bin/rm", "-rf", path).start().waitFor()
        }
    }
}
