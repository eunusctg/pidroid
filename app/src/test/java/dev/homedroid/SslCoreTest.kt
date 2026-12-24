package dev.homedroid

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class SslCoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun domainAndIpValidation() {
        assertEquals("localhost", SslCore.normalizeDomain("LOCALHOST."))
        assertEquals("app.example.com", SslCore.normalizeDomain("  App.Example.COM. "))
        assertEquals("*.example.com", SslCore.normalizeDomain("*.Example.com", allowWildcard = true))
        assertNull(SslCore.normalizeDomain("*.example.com", allowWildcard = false))
        assertNull(SslCore.normalizeDomain("bad domain.com"))
        assertNull(SslCore.normalizeDomain("a..example.com"))
        assertNull(SslCore.normalizeDomain("192.168.1.1"))

        assertEquals(listOf("example.com", "app.example.com"), SslCore.parseDomains("example.com, app.example.com example.com"))
        assertNull(SslCore.parseDomains("localhost", requirePublicFqdn = true))
        assertNull(SslCore.parseDomains("phone.local", requirePublicFqdn = true))
        assertEquals(listOf("app.example.com"), SslCore.parseDomains("app.example.com", requirePublicFqdn = true))

        assertEquals(listOf("127.0.0.1", "::1", "192.168.1.50"), SslCore.parseSanIps("127.0.0.1, ::1 192.168.1.50"))
        assertNull(SslCore.parseSanIps("not-an-ip"))
        assertNull(SslCore.parseSanIps("999.1.1.1"))
    }

    @Test
    fun emailPortAndIdValidation() {
        assertEquals("admin@example.com", SslCore.normalizeEmail("  Admin@Example.com "))
        assertNull(SslCore.normalizeEmail("bad\"@example.com"))
        assertNull(SslCore.normalizeEmail("no-at-sign.com"))
        assertNull(SslCore.normalizeEmail("a\nb@example.com"))

        assertTrue(SslCore.validSslPort(8443))
        assertFalse(SslCore.validSslPort(443))
        assertFalse(SslCore.validSslPort(8800))
        assertFalse(SslCore.validSslPort(2019))
        assertTrue(SslCore.validTargetPort(8080))
        assertFalse(SslCore.validTargetPort(0))
        assertFalse(SslCore.validTargetPort(8800))

        assertTrue(SslCore.validId("homedroid-local"))
        assertFalse(SslCore.validId("../evil"))
        assertFalse(SslCore.validId("a/b"))
        assertFalse(SslCore.validId(""))
    }

    @Test
    fun safeCertFileConfinesPaths() {
        val dir = temp.newFolder("certs")
        val ok = SslCore.safeCertFile(dir, "my-site", "crt")
        assertNotNull(ok)
        assertTrue(ok!!.path.startsWith(dir.canonicalPath + File.separator))
        assertNull(SslCore.safeCertFile(dir, "../escape", "crt"))
        assertNull(SslCore.safeCertFile(dir, "my-site", "pem"))
    }

    @Test
    fun generateSelfSignedEcAndRsaWithSans() {
        val now = 1_750_000_000_000L
        val ec = SslCore.generateSelfSigned(
            domains = listOf("homedroid.local", "localhost"),
            sanIps = listOf("127.0.0.1", "192.168.1.42", "::1"),
            validityDays = 365,
            keyAlgorithm = "EC",
            isCa = false,
            nowMs = now,
        )
        assertTrue(ec.certPem.contains("BEGIN CERTIFICATE"))
        assertTrue(ec.keyPem.contains("BEGIN PRIVATE KEY"))
        assertTrue(ec.info.selfSigned)
        assertFalse(ec.info.isCa)
        assertEquals("EC", ec.info.keyAlgorithm)
        assertEquals("valid", ec.info.status)
        assertTrue(ec.info.sans.contains("homedroid.local"))
        assertTrue(ec.info.sans.contains("localhost"))
        assertTrue(ec.info.sans.contains("127.0.0.1"))
        assertTrue(ec.info.sans.contains("192.168.1.42"))
        assertTrue(ec.info.sha256Fingerprint.contains(":"))

        val rsa = SslCore.generateSelfSigned(
            domains = listOf("ca.local"),
            validityDays = 825,
            keyAlgorithm = "RSA",
            isCa = true,
            nowMs = now,
        )
        assertEquals("RSA", rsa.info.keyAlgorithm)
        assertTrue(rsa.info.isCa)
        assertTrue(rsa.info.daysRemaining >= 824)
    }

    @Test
    fun validatePemPairChecksMatchingPrivateKey() {
        val first = SslCore.generateSelfSigned(listOf("one.local"))
        val second = SslCore.generateSelfSigned(listOf("two.local"))

        val good = SslCore.validatePemPair(first.certPem, first.keyPem)
        assertTrue(good.isSuccess)

        val mismatched = SslCore.validatePemPair(first.certPem, second.keyPem)
        assertTrue(mismatched.isFailure)
        assertTrue(mismatched.exceptionOrNull()?.message.orEmpty().contains("does not match"))

        assertTrue(SslCore.validatePemPair("", first.keyPem).isFailure)
        assertTrue(SslCore.validatePemPair("not pem", first.keyPem).isFailure)
        assertTrue(SslCore.validatePemPair(first.certPem, "not key").isFailure)
    }

    @Test
    fun expiryStatusAndSummary() {
        val now = 1_750_000_000_000L
        val expiring = SslCore.generateSelfSigned(listOf("soon.local"), validityDays = 10, nowMs = now)
        assertEquals("expiring", expiring.info.status)

        val expired = SslCore.inspectPem(expiring.certPem, nowMs = now + TimeUnit.DAYS.toMillis(20))
        assertNotNull(expired)
        assertEquals("expired", expired!!.status)

        val entry = SslCore.CertEntry(
            id = "le-app",
            mode = SslCore.MODE_LETSENCRYPT,
            primaryDomain = "app.example.com",
            domains = listOf("app.example.com"),
            email = "admin@example.com",
        )
        assertEquals("pending", SslCore.effectiveStatus(entry, null))
        assertEquals("error", SslCore.effectiveStatus(entry.copy(lastError = "port unreachable"), null))

        val sum = SslCore.summary(listOf("valid", "valid", "expiring", "expired", "pending"))
        assertEquals(5, sum.getInt("total"))
        assertEquals(2, sum.getInt("valid"))
        assertEquals(1, sum.getInt("expiring"))
        assertEquals(1, sum.getInt("expired"))
        assertEquals(1, sum.getInt("pending"))
    }

    @Test
    fun caddyConfigGeneratesBoundSitesAndSkipsWildcards() {
        val dir = temp.newFolder("certs")
        val self = SslCore.generateSelfSigned(listOf("local.example.test"))
        File(dir, "ssl-self-1.crt").writeText(self.certPem)
        File(dir, "ssl-self-1.key").writeText(self.keyPem)

        val entries = listOf(
            SslCore.CertEntry(
                id = "self-1",
                mode = SslCore.MODE_SELF_SIGNED,
                primaryDomain = "local.example.test",
                domains = listOf("local.example.test"),
                bindCaddy = true,
                sslPort = 8443,
                targetPort = 8080,
            ),
            SslCore.CertEntry(
                id = "le-1",
                mode = SslCore.MODE_LETSENCRYPT,
                primaryDomain = "app.example.com",
                domains = listOf("app.example.com"),
                email = "admin@example.com",
                staging = true,
                bindCaddy = true,
                sslPort = 9443,
                targetPort = 3000,
            ),
            SslCore.CertEntry(
                id = "wild-1",
                mode = SslCore.MODE_LETSENCRYPT,
                primaryDomain = "*.example.com",
                domains = listOf("*.example.com"),
                challenge = SslCore.CHALLENGE_DNS,
                bindCaddy = true,
            ),
            SslCore.CertEntry(
                id = "unbound-1",
                mode = SslCore.MODE_SELF_SIGNED,
                primaryDomain = "idle.local",
                domains = listOf("idle.local"),
                bindCaddy = false,
            ),
        )
        val cfg = SslCore.caddyConfig(entries, dir, "/data/logs/caddy-access.log")
        assertTrue(cfg.contains("https://local.example.test:8443 {"))
        assertTrue(cfg.contains("ssl-self-1.crt"))
        assertTrue(cfg.contains("https://app.example.com:9443 {"))
        assertTrue(cfg.contains(SslCore.LETSENCRYPT_STAGING_CA))
        assertTrue(cfg.contains("email \"admin@example.com\""))
        assertTrue(cfg.contains("reverse_proxy 127.0.0.1:3000"))
        assertFalse(cfg.contains("*.example.com"))
        assertFalse(cfg.contains("idle.local"))
    }

    @Test
    fun entryJsonRoundTrip() {
        val original = SslCore.CertEntry(
            id = "app-example",
            mode = SslCore.MODE_LETSENCRYPT,
            primaryDomain = "app.example.com",
            domains = listOf("app.example.com", "www.example.com"),
            sanIps = emptyList(),
            email = "admin@example.com",
            challenge = SslCore.CHALLENGE_DNS,
            dnsProvider = "cloudflare",
            staging = true,
            bindCaddy = false,
            sslPort = 8443,
            targetPort = 8080,
            createdAt = 100L,
            updatedAt = 200L,
        )
        val parsed = SslCore.CertEntry.fromJson(JSONObject(original.toJson().toString()))
        assertEquals(original, parsed)
        assertTrue(SslCore.dnsChallengeGuide(original).contains("dns-cloudflare"))
        assertTrue(SslCore.dnsChallengeGuide(original).contains("--test-cert"))
    }
}
