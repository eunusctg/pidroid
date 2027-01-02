package dev.homedroid

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

class OciTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun writeMetaAndInstalledRefHandleValidMissingAndInvalidFiles() {
        val dir = tmp.newFolder("rootfs")
        assertNull(Oci.installedRef(dir))

        val ref = "ghcr.io/seerr-team/seerr:v3.5.2"
        Oci.writeMeta(dir, ref, "sha256:deadbeef")
        assertEquals(ref, Oci.installedRef(dir))
        val meta = JSONObject(File(dir, Oci.META_FILE).readText())
        assertEquals("sha256:deadbeef", meta.getString("digest"))

        File(dir, Oci.META_FILE).writeText("""{"ref":""}""")
        assertNull(Oci.installedRef(dir))

        File(dir, Oci.META_FILE).writeText("{not json")
        assertNull(Oci.installedRef(dir))
    }

    @Test fun imageConfigReadsAlongsideMetaAndIsUpToDateRequiresBoth() {
        val dir = tmp.newFolder("img")
        val ref = "ghcr.io/immich-app/immich-server:v3.2.4"

        // Missing config -> not up to date even if meta exists.
        Oci.writeMeta(dir, ref, "sha256:1234")
        assertFalse(Oci.isUpToDate(dir, ref))

        // Config present alongside meta -> ImageConfig reads cleanly and isUpToDate checks exact ref.
        File(dir, Oci.CONFIG_FILE).writeText(
            """{"Entrypoint":["/bin/start"],"Cmd":["--port","2283"],"Env":["PORT=2283"],"WorkingDir":"/app"}"""
        )
        val cfg = ImageConfig.read(dir)
        assertNotNull(cfg)
        assertEquals(listOf("/bin/start"), cfg!!.entrypoint)
        assertEquals(listOf("--port", "2283"), cfg.cmd)
        assertEquals(mapOf("PORT" to "2283"), cfg.env)
        assertEquals("/app", cfg.workdir)

        assertTrue(Oci.isUpToDate(dir, ref))
        assertFalse(Oci.isUpToDate(dir, "ghcr.io/immich-app/immich-server:v3.3.0"))

        // Legacy install without META_FILE -> never treated as up to date.
        File(dir, Oci.META_FILE).delete()
        assertFalse(Oci.isUpToDate(dir, ref))
    }

    @Test fun archForMapsSupportedAbisAndRejectsUnknown() {
        assertEquals("arm64", Oci.archFor(File("/data/app/lib/arm64")))
        assertEquals("arm", Oci.archFor(File("/data/app/lib/arm")))
        assertEquals("amd64", Oci.archFor(File("/data/app/lib/x86_64")))
        assertThrows(IOException::class.java) { Oci.archFor(File("/data/app/lib/mips")) }
    }

    @Test fun extractLayerSupportsZstdStreamsAndVerifiesDigest() {
        val rawBytes = "hello-zstd-tar-payload".toByteArray()
        val digest = "sha256:" + MessageDigest.getInstance("SHA-256").digest(rawBytes)
            .joinToString("") { "%02x".format(it) }
        var extracted = ""
        Oci.extractLayer(
            raw = ByteArrayInputStream(rawBytes),
            mediaType = "application/vnd.oci.image.layer.v1.tar+zstd",
            expectedDigest = digest,
            extractTar = { input ->
                // Simulate Tar stopping before trailing padding; close() drains the rest.
                val buf = ByteArray(5)
                val n = input.read(buf)
                extracted = String(buf, 0, n)
            },
            zstd = { input ->
                object : FilterInputStream(input) {
                    override fun close() {
                        val rest = ByteArray(64)
                        while (`in`.read(rest) >= 0) Unit
                    }
                }
            },
        )
        assertEquals("hello", extracted)
    }

    @Test fun extractLayerRejectsMissingOrFailingZstdAndCorruptDigest() {
        val rawBytes = "payload".toByteArray()
        val digest = "sha256:" + MessageDigest.getInstance("SHA-256").digest(rawBytes)
            .joinToString("") { "%02x".format(it) }

        assertThrows(IOException::class.java) {
            Oci.extractLayer(
                raw = ByteArrayInputStream(rawBytes),
                mediaType = "application/vnd.oci.image.layer.v1.tar+zstd",
                expectedDigest = digest,
                extractTar = {},
                zstd = null,
            )
        }

        assertThrows(IOException::class.java) {
            Oci.extractLayer(
                raw = ByteArrayInputStream(rawBytes),
                mediaType = "application/vnd.oci.image.layer.v1.tar+zstd",
                expectedDigest = "sha256:" + "0".repeat(64),
                extractTar = { it.readBytes() },
                zstd = { input -> object : FilterInputStream(input) { override fun close() {} } },
            )
        }

        assertThrows(IOException::class.java) {
            Oci.extractLayer(
                raw = ByteArrayInputStream(rawBytes),
                mediaType = "application/vnd.oci.image.layer.v1.tar+zstd",
                expectedDigest = digest,
                extractTar = { it.readBytes() },
                zstd = { input ->
                    object : FilterInputStream(input) {
                        override fun close(): Unit = throw IOException("zstd exited with 1")
                    }
                },
            )
        }
    }

    @Test fun totalLayerBytesSumsCompressedSizesAndIsNullWhenAnyIsMissing() {
        fun layers(vararg sizes: Long?) = org.json.JSONArray().also { a ->
            sizes.forEach { a.put(JSONObject().apply { if (it != null) put("size", it) }) }
        }
        assertEquals(31_000_000L, Oci.totalLayerBytes(layers(1_000_000, 30_000_000)))
        assertEquals(5L, Oci.totalLayerBytes(layers(5)))
        assertNull(Oci.totalLayerBytes(layers(1_000, null)))
        assertNull(Oci.totalLayerBytes(layers(1_000, 0)))
        assertNull(Oci.totalLayerBytes(org.json.JSONArray()))
    }

    @Test fun layerReadProgressCountsTheWholeBlobEvenWhenTheTarStopsEarly() {
        val blob = ByteArray(200_000) { (it % 251).toByte() }
        val digest = "sha256:" + MessageDigest.getInstance("SHA-256").digest(blob).joinToString("") { "%02x".format(it) }
        val seen = mutableListOf<Long>()
        val counted = JobProgressCore.CountingInputStream(ByteArrayInputStream(blob)) { seen += it }
        Oci.extractLayer(counted, "application/vnd.oci.image.layer.v1.tar", digest, { input -> input.read(ByteArray(10)) })
        assertEquals(blob.size.toLong(), seen.last())
        assertTrue("running totals only grow", seen.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test fun transientNetworkErrorAndRetryDelayCoverDnsTimeoutsAndDrops() {
        assertTrue(Oci.isTransientNetworkError(java.net.UnknownHostException("registry-1.docker.io")))
        assertTrue(Oci.isTransientNetworkError(java.net.SocketTimeoutException("timeout")))
        assertTrue(Oci.isTransientNetworkError(java.net.ConnectException("refused")))
        assertTrue(Oci.isTransientNetworkError(java.io.EOFException("eof")))
        assertTrue(Oci.isTransientNetworkError(java.net.ProtocolException("unexpected end of stream")))
        assertTrue(Oci.isTransientNetworkError(java.net.SocketException("Connection reset")))
        assertTrue(Oci.isTransientNetworkError(javax.net.ssl.SSLException("Read error")))
        assertTrue(Oci.isTransientNetworkError(IOException("unexpected end of stream")))
        assertFalse(Oci.isTransientNetworkError(IOException("HTTP 404")))
        assertFalse(Oci.isTransientNetworkError(IllegalArgumentException("bad url")))

        assertEquals(0L, Oci.parseContentRangeStart("bytes 0-99/100"))
        assertEquals(540_000_000L, Oci.parseContentRangeStart("bytes 540000000-820000000/820000001"))
        assertNull(Oci.parseContentRangeStart("invalid"))

        assertEquals(2_000L, Oci.retryDelayMs(0))
        assertEquals(2_000L, Oci.retryDelayMs(1))
        assertEquals(6_000L, Oci.retryDelayMs(3))
        assertEquals(10_000L, Oci.retryDelayMs(8))
    }

    @Test fun resumableBlobInputStreamRecoversFromMidStreamDropsAndPrematureEof() {
        val full = ByteArray(1000) { ((it * 31) % 251).toByte() }
        val offsets = mutableListOf<Long>()
        var call = 0
        val stream = Oci.Companion.ResumableBlobInputStream(
            expectedSize = full.size.toLong(),
            maxRetries = 4,
            openAt = { offset ->
                offsets += offset
                when (call++) {
                    // First attempt delivers 300 bytes then throws ProtocolException("unexpected end of stream").
                    0 -> object : InputStream() {
                        private var pos = offset.toInt()
                        override fun read(): Int = if (pos >= 300) throw java.net.ProtocolException("unexpected end of stream") else full[pos++].toInt() and 0xFF
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (pos >= 300) throw java.net.ProtocolException("unexpected end of stream")
                            val n = minOf(len, 300 - pos)
                            System.arraycopy(full, pos, b, off, n)
                            pos += n
                            return n
                        }
                    } to true
                    // Second attempt simulates server returning 200 OK (non-partial) and truncating at 650 bytes (premature EOF).
                    1 -> ByteArrayInputStream(full, 0, 650) to false
                    // Third attempt returns 206 Partial Content for the remainder.
                    else -> ByteArrayInputStream(full, offset.toInt(), full.size - offset.toInt()) to true
                }
            },
        )
        val out = stream.use { it.readBytes() }
        assertArrayEquals(full, out)
        assertEquals(listOf(0L, 300L, 650L), offsets)
    }

    @Test fun resumableBlobInputStreamStopsAfterMaxRetries() {
        val stream = Oci.Companion.ResumableBlobInputStream(
            expectedSize = 100L,
            maxRetries = 2,
            openAt = {
                object : InputStream() {
                    override fun read(): Int = throw java.net.ProtocolException("unexpected end of stream")
                } to true
            },
        )
        assertThrows(java.net.ProtocolException::class.java) {
            stream.use { it.readBytes() }
        }
    }

    @Test fun stripInitRemovesLeadingTiniWrapperAndFlags() {
        assertEquals(listOf("/usr/local/bin/conduit"), ImageConfig.stripInit(listOf("/tini", "--", "/usr/local/bin/conduit")))
        assertEquals(listOf("/usr/local/bin/conduit"), ImageConfig.stripInit(listOf("/sbin/tini", "-s", "--", "/usr/local/bin/conduit")))
        assertEquals(listOf("conduit"), ImageConfig.stripInit(listOf("/usr/bin/tini", "-g", "-e", "143", "--", "conduit")))
        assertEquals(listOf("conduit"), ImageConfig.stripInit(listOf("/usr/bin/tini", "-ge143", "--", "conduit")))
        assertEquals(listOf("conduit"), ImageConfig.stripInit(listOf("/usr/bin/tini", "-p", "SIGTERM", "--", "conduit")))
        assertEquals(listOf("conduit"), ImageConfig.stripInit(listOf("tini", "--", "conduit")))
        assertEquals(listOf("/usr/local/bin/conduit"), ImageConfig.stripInit(listOf("/usr/bin/tini", "/usr/local/bin/conduit")))
        assertEquals(listOf("conduit"), ImageConfig.stripInit(listOf("/usr/bin/tini", "-e", "143", "conduit")))
        assertEquals(listOf("conduit"), ImageConfig.stripInit(listOf("/usr/bin/tini-static", "-s", "conduit")))
        // Edge cases: leave unchanged when nothing follows tini or when argv does not start with tini.
        assertEquals(listOf("/usr/bin/tini", "--"), ImageConfig.stripInit(listOf("/usr/bin/tini", "--")))
        assertEquals(listOf("/usr/local/bin/conduit"), ImageConfig.stripInit(listOf("/usr/local/bin/conduit")))
        assertEquals(listOf("/bin/sh", "-ec", "echo tini"), ImageConfig.stripInit(listOf("/bin/sh", "-ec", "echo tini")))
        assertEquals(emptyList<String>(), ImageConfig.stripInit(emptyList()))
    }
}
