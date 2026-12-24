package dev.homedroid

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.net.InetAddress
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Pure validation, X.509 v3 self-signed certificate generation, certificate inspection,
 * and Caddyfile generation for the local Let's Encrypt / self-signed SSL certificate manager.
 * Zero Android imports so it can be thoroughly unit tested on the JVM.
 */
object SslCore {
    const val STORE_FILE = "ssl-certs.json"
    const val MANAGED_CADDY_FILE = "homedroid-ssl.caddy"
    const val MAX_CERTS = 32
    const val MAX_PEM_BYTES = 64 * 1024
    const val DEFAULT_SELF_SIGNED_DAYS = 365
    const val MIN_VALIDITY_DAYS = 1
    const val MAX_VALIDITY_DAYS = 3650
    const val EXPIRING_SOON_DAYS = 30
    const val DEFAULT_SSL_PORT = 8443
    const val LETSENCRYPT_PROD_CA = "https://acme-v02.api.letsencrypt.org/directory"
    const val LETSENCRYPT_STAGING_CA = "https://acme-staging-v02.api.letsencrypt.org/directory"

    const val MODE_SELF_SIGNED = "self-signed"
    const val MODE_LETSENCRYPT = "letsencrypt"
    const val MODE_IMPORTED = "imported"

    const val CHALLENGE_HTTP = "http-01"
    const val CHALLENGE_DNS = "dns-01"

    val MODES = setOf(MODE_SELF_SIGNED, MODE_LETSENCRYPT, MODE_IMPORTED)
    val KEY_ALGORITHMS = setOf("EC", "RSA")
    val CHALLENGES = setOf(CHALLENGE_HTTP, CHALLENGE_DNS)
    val DNS_PROVIDERS = setOf("", "cloudflare", "duckdns", "manual")
    val RESERVED_PORTS = setOf(2019, 8800, 8801)

    private val ID_RX = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    private val LABEL_RX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val EMAIL_RX = Regex("^[^\\s@\"'\\\\<>\\u0000-\\u001f]+@[^\\s@\"'\\\\<>\\u0000-\\u001f]+\\.[^\\s@\"'\\\\<>\\u0000-\\u001f]+$")
    private val IPV6_CHARS_RX = Regex("^[0-9a-fA-F:.]+$")
    private val CERT_BLOCK_RX = Regex("-----BEGIN CERTIFICATE-----([\\s\\S]*?)-----END CERTIFICATE-----")
    private val PKCS8_KEY_RX = Regex("-----BEGIN PRIVATE KEY-----([\\s\\S]*?)-----END PRIVATE KEY-----")
    private val ANY_KEY_RX = Regex("-----BEGIN (?:RSA |EC )?PRIVATE KEY-----([\\s\\S]*?)-----END (?:RSA |EC )?PRIVATE KEY-----")
    private val ASN1_NULL = byteArrayOf(0x05, 0x00)
    private val ASN1_TRUE = byteArrayOf(0x01, 0x01, 0xFF.toByte())
    private val MIME_LF = byteArrayOf('\n'.code.toByte())
    private val RANDOM = SecureRandom()

    /** Generated certificate pair and metadata (in memory). */
    data class GeneratedCert(
        val certPem: String,
        val keyPem: String,
        val info: CertInfo,
    )

    /** Parsed public details extracted from an X.509 certificate PEM. */
    data class CertInfo(
        val subject: String,
        val issuer: String,
        val commonName: String,
        val selfSigned: Boolean,
        val sans: List<String>,
        val serialHex: String,
        val sha256Fingerprint: String,
        val notBefore: Long,
        val notAfter: Long,
        val daysRemaining: Long,
        val keyAlgorithm: String,
        val isCa: Boolean,
        val status: String,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("subject", subject)
            .put("issuer", issuer)
            .put("commonName", commonName)
            .put("selfSigned", selfSigned)
            .put("sans", JSONArray(sans))
            .put("serialHex", serialHex)
            .put("fingerprint", sha256Fingerprint)
            .put("notBefore", notBefore)
            .put("notAfter", notAfter)
            .put("daysRemaining", daysRemaining)
            .put("keyAlgorithm", keyAlgorithm)
            .put("isCa", isCa)
            .put("certStatus", status)
    }

    /** Stored metadata entry inside `ssl-certs.json` (never holds private key material). */
    data class CertEntry(
        val id: String,
        val mode: String,
        val primaryDomain: String,
        val domains: List<String>,
        val sanIps: List<String> = emptyList(),
        val keyAlgorithm: String = "EC",
        val validityDays: Int = DEFAULT_SELF_SIGNED_DAYS,
        val isCa: Boolean = false,
        val email: String = "",
        val challenge: String = CHALLENGE_HTTP,
        val dnsProvider: String = "",
        val staging: Boolean = false,
        val bindCaddy: Boolean = false,
        val sslPort: Int = DEFAULT_SSL_PORT,
        val targetPort: Int = 8080,
        val createdAt: Long = System.currentTimeMillis(),
        val updatedAt: Long = createdAt,
        val lastError: String = "",
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("mode", mode)
            .put("primaryDomain", primaryDomain)
            .put("domains", JSONArray(domains))
            .put("sanIps", JSONArray(sanIps))
            .put("keyAlgorithm", keyAlgorithm)
            .put("validityDays", validityDays)
            .put("isCa", isCa)
            .put("email", email)
            .put("challenge", challenge)
            .put("dnsProvider", dnsProvider)
            .put("staging", staging)
            .put("bindCaddy", bindCaddy)
            .put("sslPort", sslPort)
            .put("targetPort", targetPort)
            .put("createdAt", createdAt)
            .put("updatedAt", updatedAt)
            .put("lastError", lastError.ifEmpty { JSONObject.NULL })

        companion object {
            fun fromJson(o: JSONObject): CertEntry? {
                val id = o.optString("id").trim()
                if (!validId(id)) return null
                val mode = o.optString("mode").trim().lowercase()
                if (mode !in MODES) return null
                val primary = o.optString("primaryDomain").trim().lowercase()
                if (primary.isEmpty()) return null
                val domains = jsonStringList(o.optJSONArray("domains")).ifEmpty { listOf(primary) }
                val sanIps = jsonStringList(o.optJSONArray("sanIps"))
                val keyAlg = o.optString("keyAlgorithm", "EC").uppercase().let { if (it in KEY_ALGORITHMS) it else "EC" }
                val validity = o.optInt("validityDays", DEFAULT_SELF_SIGNED_DAYS).coerceIn(MIN_VALIDITY_DAYS, MAX_VALIDITY_DAYS)
                val challenge = o.optString("challenge", CHALLENGE_HTTP).lowercase().let { if (it in CHALLENGES) it else CHALLENGE_HTTP }
                val dnsProvider = o.optString("dnsProvider", "").lowercase().let { if (it in DNS_PROVIDERS) it else "" }
                return CertEntry(
                    id = id,
                    mode = mode,
                    primaryDomain = primary,
                    domains = domains,
                    sanIps = sanIps,
                    keyAlgorithm = keyAlg,
                    validityDays = validity,
                    isCa = o.optBoolean("isCa", false),
                    email = o.optString("email", ""),
                    challenge = challenge,
                    dnsProvider = dnsProvider,
                    staging = o.optBoolean("staging", false),
                    bindCaddy = o.optBoolean("bindCaddy", false),
                    sslPort = o.optInt("sslPort", DEFAULT_SSL_PORT),
                    targetPort = o.optInt("targetPort", 8080),
                    createdAt = o.optLong("createdAt", 0L),
                    updatedAt = o.optLong("updatedAt", 0L),
                    lastError = if (o.isNull("lastError")) "" else o.optString("lastError", ""),
                )
            }
        }
    }

    fun validId(raw: String): Boolean = ID_RX.matches(raw.trim())

    fun slug(raw: String): String {
        val cleaned = raw.trim().lowercase()
            .removePrefix("*.")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(48)
        return cleaned.ifEmpty { "cert-${Math.abs(RANDOM.nextInt(100000))}" }
    }

    /** Allocates a collision-free certificate ID inside [existingIds]. */
    fun uniqueId(primaryDomain: String, existingIds: Set<String>): String {
        val base = slug(primaryDomain)
        if (base !in existingIds) return base
        for (i in 2..99) {
            val candidate = "${base.take(58)}-$i"
            if (candidate !in existingIds) return candidate
        }
        return "${base.take(48)}-${RANDOM.nextInt(10000, 99999)}"
    }

    /** Normalizes a DNS hostname (or `localhost`, or optional `*.example.com` wildcard). */
    fun normalizeDomain(raw: String, allowWildcard: Boolean = false): String? {
        val s = raw.trim().lowercase().removeSuffix(".")
        if (s.isEmpty() || s.length > 253) return null
        if (s == "localhost") return s
        val wildcard = s.startsWith("*.")
        if (wildcard && !allowWildcard) return null
        val host = if (wildcard) s.removePrefix("*.") else s
        if ('.' !in host) {
            // Allow single-label .local or plain LAN hostname only for self-signed? No, require valid label.
            return host.takeIf { !wildcard && LABEL_RX.matches(it) }
        }
        val labels = host.split('.')
        if (!labels.all { LABEL_RX.matches(it) }) return null
        if (labels.last().all { it.isDigit() }) return null
        return s
    }

    /** Parses comma/whitespace-separated domain names; returns null if any entry is invalid. */
    fun parseDomains(raw: String, allowWildcard: Boolean = false, requirePublicFqdn: Boolean = false): List<String>? {
        val tokens = raw.split(',', ' ', '\n', '\r', '\t').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val out = ArrayList<String>(tokens.size)
        for (tok in tokens) {
            val norm = normalizeDomain(tok, allowWildcard) ?: return null
            if (requirePublicFqdn) {
                val base = norm.removePrefix("*.")
                if (base == "localhost" || base.endsWith(".local") || base.endsWith(".localhost") || '.' !in base) {
                    return null
                }
            }
            if (norm !in out) out += norm
        }
        return out
    }

    /** Parses IPv4/IPv6 literal addresses without performing any DNS lookups. */
    fun parseSanIps(raw: String): List<String>? {
        val tokens = raw.split(',', ' ', '\n', '\r', '\t').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val out = ArrayList<String>(tokens.size)
        for (tok in tokens) {
            if (parseIpBytes(tok) == null) return null
            if (tok !in out) out += tok
        }
        return out
    }

    /** Converts a literal IPv4 or IPv6 string to raw network bytes without DNS resolution. */
    fun parseIpBytes(raw: String): ByteArray? {
        val s = raw.trim().removePrefix("[").removeSuffix("]")
        if (s.isEmpty() || s.length > 45) return null
        // Pure numeric IPv4 check
        if ('.' in s && ':' !in s) {
            val parts = s.split('.')
            if (parts.size != 4) return null
            val bytes = ByteArray(4)
            for (i in 0 until 4) {
                val p = parts[i]
                if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
                val v = p.toInt()
                if (v !in 0..255) return null
                bytes[i] = v.toByte()
            }
            return bytes
        }
        // IPv6 literal check (only hex/colon/dot characters, so InetAddress.getByName never queries DNS)
        if (':' in s && IPV6_CHARS_RX.matches(s)) {
            return try {
                InetAddress.getByName(s).address.takeIf { it.size == 16 }
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    /** Validates an ACME contact email address. */
    fun normalizeEmail(raw: String): String? {
        val s = raw.trim().lowercase()
        if (s.isEmpty() || s.length > 254) return null
        return s.takeIf { EMAIL_RX.matches(it) }
    }

    fun validValidityDays(days: Int): Boolean = days in MIN_VALIDITY_DAYS..MAX_VALIDITY_DAYS

    fun validSslPort(port: Int, reservedPorts: Set<Int> = RESERVED_PORTS): Boolean =
        port in 1024..65535 && port !in reservedPorts

    fun validTargetPort(port: Int, reservedPorts: Set<Int> = RESERVED_PORTS): Boolean =
        port in 1..65535 && port !in reservedPorts

    /** Confines a cert or key file strictly within [certDir] using canonical path boundary checks. */
    fun safeCertFile(certDir: File, id: String, ext: String): File? {
        if (!validId(id)) return null
        if (ext != "crt" && ext != "key") return null
        return try {
            val base = certDir.canonicalPath
            val target = File(certDir, "ssl-$id.$ext").canonicalFile
            if (target.path.startsWith(base + File.separator)) target else null
        } catch (_: Exception) {
            null
        }
    }

    /** Validates a PEM certificate chain and private key, confirming the cert parses as X.509 and matches PKCS#8 keys. */
    fun validatePemPair(certPem: String, keyPem: String): Result<Pair<String, String>> {
        val c = certPem.trim()
        val k = keyPem.trim()
        if (c.isEmpty() || k.isEmpty()) {
            return Result.failure(IllegalArgumentException("Provide both the SSL certificate and private key in PEM format"))
        }
        if (c.toByteArray(Charsets.UTF_8).size > MAX_PEM_BYTES || k.toByteArray(Charsets.UTF_8).size > MAX_PEM_BYTES) {
            return Result.failure(IllegalArgumentException("Certificate or private key exceeds the 64 KB limit"))
        }
        if (!CERT_BLOCK_RX.containsMatchIn(c)) {
            return Result.failure(IllegalArgumentException("Certificate must be valid PEM (BEGIN CERTIFICATE)"))
        }
        if (!ANY_KEY_RX.containsMatchIn(k)) {
            return Result.failure(IllegalArgumentException("Private key must be valid PEM (BEGIN PRIVATE KEY / RSA PRIVATE KEY / EC PRIVATE KEY)"))
        }
        val cert = try {
            parseCertificate(c)
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Could not parse X.509 certificate: ${e.message ?: "invalid format"}"))
        }
        val pkcs8Match = PKCS8_KEY_RX.find(k)
        if (pkcs8Match != null) {
            val matchError = verifyPkcs8KeyMatchesCert(pkcs8Match.groupValues[1], cert)
            if (matchError != null) return Result.failure(IllegalArgumentException(matchError))
        }
        return Result.success("$c\n" to "$k\n")
    }

    private fun verifyPkcs8KeyMatchesCert(base64Body: String, cert: X509Certificate): String? = try {
        val der = Base64.getMimeDecoder().decode(base64Body.trim())
        val pubAlg = cert.publicKey.algorithm
        val privateKey = KeyFactory.getInstance(pubAlg).generatePrivate(PKCS8EncodedKeySpec(der))
        val sigAlg = if (pubAlg.equals("EC", ignoreCase = true)) "SHA256withECDSA" else "SHA256withRSA"
        val probe = "homedroid-ssl-key-check".toByteArray(Charsets.UTF_8)
        val sigBytes = Signature.getInstance(sigAlg).run {
            initSign(privateKey)
            update(probe)
            sign()
        }
        val ok = Signature.getInstance(sigAlg).run {
            initVerify(cert.publicKey)
            update(probe)
            verify(sigBytes)
        }
        if (ok) null else "Private key does not match the provided certificate"
    } catch (_: Exception) {
        "Private key could not be verified against the certificate"
    }

    /** Parses the first X.509 certificate from a PEM string. */
    fun parseCertificate(certPem: String): X509Certificate {
        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificate(ByteArrayInputStream(certPem.toByteArray(Charsets.UTF_8))) as X509Certificate
    }

    /** Inspects an X.509 certificate PEM and computes human-friendly metadata + expiry state. */
    fun inspectPem(certPem: String, nowMs: Long = System.currentTimeMillis()): CertInfo? = try {
        val cert = parseCertificate(certPem)
        val subject = cert.subjectX500Principal.name
        val issuer = cert.issuerX500Principal.name
        val cn = extractCn(subject)
        val sans = extractSans(cert)
        val selfSigned = subject == issuer
        val notBefore = cert.notBefore.time
        val notAfter = cert.notAfter.time
        val daysRemaining = TimeUnit.MILLISECONDS.toDays(notAfter - nowMs)
        val status = when {
            nowMs >= notAfter -> "expired"
            daysRemaining <= EXPIRING_SOON_DAYS -> "expiring"
            else -> "valid"
        }
        val fpRaw = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        val fp = fpRaw.joinToString(":") { "%02X".format(it) }
        CertInfo(
            subject = subject,
            issuer = issuer,
            commonName = cn.ifEmpty { sans.firstOrNull().orEmpty() },
            selfSigned = selfSigned,
            sans = sans,
            serialHex = cert.serialNumber.toString(16).uppercase(Locale.US),
            sha256Fingerprint = fp,
            notBefore = notBefore,
            notAfter = notAfter,
            daysRemaining = daysRemaining,
            keyAlgorithm = cert.publicKey.algorithm,
            isCa = cert.basicConstraints >= 0,
            status = status,
        )
    } catch (_: Exception) {
        null
    }

    /** Computes display status for a stored certificate entry and its optional parsed certificate info. */
    fun effectiveStatus(entry: CertEntry, info: CertInfo?): String = when {
        entry.lastError.isNotEmpty() -> "error"
        info != null -> info.status
        entry.mode == MODE_LETSENCRYPT -> "pending"
        else -> "error"
    }

    /**
     * Generates a standards-compliant X.509 v3 self-signed certificate with SANs, BasicConstraints,
     * KeyUsage, and ExtendedKeyUsage (serverAuth) using only the JDK/Android security APIs.
     */
    fun generateSelfSigned(
        domains: List<String>,
        sanIps: List<String> = emptyList(),
        validityDays: Int = DEFAULT_SELF_SIGNED_DAYS,
        keyAlgorithm: String = "EC",
        isCa: Boolean = false,
        organization: String = "Homedroid Local SSL",
        nowMs: Long = System.currentTimeMillis(),
    ): GeneratedCert {
        require(domains.isNotEmpty()) { "At least one domain name is required" }
        require(validValidityDays(validityDays)) { "Validity must be between $MIN_VALIDITY_DAYS and $MAX_VALIDITY_DAYS days" }
        val alg = keyAlgorithm.trim().uppercase(Locale.US)
        require(alg in KEY_ALGORITHMS) { "Key algorithm must be EC or RSA" }
        val parsedIps = sanIps.map { raw ->
            parseIpBytes(raw) ?: throw IllegalArgumentException("Invalid SAN IP address: $raw")
        }

        val keyPair = when (alg) {
            "EC" -> KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"), RANDOM)
            }.generateKeyPair()
            else -> KeyPairGenerator.getInstance("RSA").apply {
                initialize(2048, RANDOM)
            }.generateKeyPair()
        }

        val sigAlgDer = when (alg) {
            "EC" -> Der.seq(Der.oid(1, 2, 840, 10045, 4, 3, 2)) // ecdsa-with-SHA256
            else -> Der.seq(Der.oid(1, 2, 840, 113549, 1, 1, 11), ASN1_NULL) // sha256WithRSAEncryption
        }
        val jcaSigAlg = if (alg == "EC") "SHA256withECDSA" else "SHA256withRSA"

        val primaryCn = domains.first()
        val rdns = mutableListOf<ByteArray>()
        rdns += Der.set(Der.seq(Der.oid(2, 5, 4, 3), Der.utf8(primaryCn)))
        val org = organization.trim().take(64)
        if (org.isNotEmpty()) {
            rdns += Der.set(Der.seq(Der.oid(2, 5, 4, 10), Der.utf8(org)))
        }
        val dn = Der.seq(*rdns.toTypedArray())

        // Backdate notBefore by 5 minutes to tolerate small clock skew on LAN clients.
        val notBeforeDate = Date(nowMs - TimeUnit.MINUTES.toMillis(5))
        val notAfterDate = Date(nowMs + TimeUnit.DAYS.toMillis(validityDays.toLong()))
        val validity = Der.seq(asn1Time(notBeforeDate), asn1Time(notAfterDate))

        val serialBytes = ByteArray(16).also(RANDOM::nextBytes)
        val serial = BigInteger(1, serialBytes).let { if (it.signum() == 0) BigInteger.ONE else it }

        val extensions = mutableListOf<ByteArray>()
        // BasicConstraints (2.5.29.19), critical
        val bcValue = if (isCa) Der.seq(ASN1_TRUE) else Der.tlv(0x30, ByteArray(0))
        extensions += Der.seq(Der.oid(2, 5, 29, 19), ASN1_TRUE, Der.tlv(0x04, bcValue))

        // KeyUsage (2.5.29.15), critical
        val kuBits = when {
            isCa -> byteArrayOf(0x01, 0x06) // keyCertSign (5) | cRLSign (6)
            alg == "RSA" -> byteArrayOf(0x05, 0xA0.toByte()) // digitalSignature (0) | keyEncipherment (2)
            else -> byteArrayOf(0x07, 0x80.toByte()) // digitalSignature (0)
        }
        extensions += Der.seq(Der.oid(2, 5, 29, 15), ASN1_TRUE, Der.tlv(0x04, Der.tlv(0x03, kuBits)))

        // ExtendedKeyUsage (2.5.29.37): serverAuth for leaf certificates
        if (!isCa) {
            val ekuValue = Der.seq(Der.oid(1, 3, 6, 1, 5, 5, 7, 3, 1))
            extensions += Der.seq(Der.oid(2, 5, 29, 37), Der.tlv(0x04, ekuValue))
        }

        // SubjectAlternativeName (2.5.29.17)
        val sanItems = mutableListOf<ByteArray>()
        for (domain in domains) {
            sanItems += Der.tlv(0x82, domain.toByteArray(Charsets.US_ASCII))
        }
        for (ipBytes in parsedIps) {
            sanItems += Der.tlv(0x87, ipBytes)
        }
        if (sanItems.isNotEmpty()) {
            extensions += Der.seq(Der.oid(2, 5, 29, 17), Der.tlv(0x04, Der.seq(*sanItems.toTypedArray())))
        }

        val tbs = Der.seq(
            Der.tlv(0xA0, Der.tlv(0x02, byteArrayOf(2))), // v3
            Der.tlv(0x02, serial.toByteArray()),
            sigAlgDer,
            dn,
            validity,
            dn,
            keyPair.public.encoded,
            Der.tlv(0xA3, Der.seq(*extensions.toTypedArray())),
        )

        val signature = Signature.getInstance(jcaSigAlg).run {
            initSign(keyPair.private)
            update(tbs)
            sign()
        }
        val certDer = Der.seq(tbs, sigAlgDer, Der.tlv(0x03, byteArrayOf(0) + signature))
        val certPem = toPem("CERTIFICATE", certDer)
        val keyPem = toPem("PRIVATE KEY", keyPair.private.encoded)
        val info = checkNotNull(inspectPem(certPem, nowMs)) { "Generated certificate failed self-inspection" }
        return GeneratedCert(certPem = certPem, keyPem = keyPem, info = info)
    }

    /** Generates `etc/Caddyfile.d/homedroid-ssl.caddy` for entries that have [CertEntry.bindCaddy] enabled. */
    fun caddyConfig(entries: List<CertEntry>, certDir: File, logFile: String?): String = buildString {
        append("# Managed by Homedroid SSL Manager; changes here are overwritten.\n")
        val bound = entries.filter { it.bindCaddy }.sortedBy { it.id }
        if (bound.isEmpty()) {
            append("# No standalone SSL bindings configured.\n")
            return@buildString
        }
        for (entry in bound) {
            val addresses = entry.domains.filter { !it.startsWith("*.") }.ifEmpty { listOf(entry.primaryDomain) }
            if (addresses.any { it.startsWith("*.") }) continue
            val siteHeader = addresses.joinToString(", ") { "https://$it:${entry.sslPort}" }
            when (entry.mode) {
                MODE_LETSENCRYPT -> {
                    val caUrl = if (entry.staging) LETSENCRYPT_STAGING_CA else LETSENCRYPT_PROD_CA
                    append('\n').append(siteHeader).append(" {\n")
                    if (logFile != null) append("\timport homedroid-log\n")
                    append("\ttls {\n")
                    append("\t\tissuer acme {\n")
                    append("\t\t\tdir ").append(DomainsCore.quote(caUrl)).append('\n')
                    if (entry.email.isNotEmpty()) {
                        append("\t\t\temail ").append(DomainsCore.quote(entry.email)).append('\n')
                    }
                    append("\t\t}\n")
                    append("\t}\n")
                    append("\treverse_proxy 127.0.0.1:").append(entry.targetPort).append('\n')
                    append("}\n")
                }
                MODE_SELF_SIGNED, MODE_IMPORTED -> {
                    val crt = safeCertFile(certDir, entry.id, "crt") ?: continue
                    val key = safeCertFile(certDir, entry.id, "key") ?: continue
                    if (!crt.isFile || !key.isFile) continue
                    append('\n').append(siteHeader).append(" {\n")
                    if (logFile != null) append("\timport homedroid-log\n")
                    append("\ttls ").append(DomainsCore.quote(crt.path)).append(' ').append(DomainsCore.quote(key.path)).append('\n')
                    append("\treverse_proxy 127.0.0.1:").append(entry.targetPort).append('\n')
                    append("}\n")
                }
            }
        }
    }

    /** Generates a copy-pasteable `certbot` / `acme.sh` DNS-01 command hint for unrooted Android users. */
    fun dnsChallengeGuide(entry: CertEntry): String {
        val domainArgs = entry.domains.joinToString(" ") { "-d $it" }
        val stagingFlag = if (entry.staging) " --test-cert" else ""
        return when (entry.dnsProvider) {
            "cloudflare" -> "certbot certonly --dns-cloudflare --dns-cloudflare-credentials ~/.secrets/cf.ini $domainArgs --email ${entry.email} --agree-tos --non-interactive$stagingFlag"
            "duckdns" -> "acme.sh --issue --dns dns_duckdns $domainArgs${if (entry.staging) " --staging" else ""}"
            else -> "certbot certonly --manual --preferred-challenges dns $domainArgs --email ${entry.email} --agree-tos$stagingFlag"
        }
    }

    /** Summarizes certificate health counts for the UI header chips. */
    fun summary(statuses: List<String>): JSONObject {
        val counts = statuses.groupingBy { it }.eachCount()
        return JSONObject()
            .put("total", statuses.size)
            .put("valid", counts["valid"] ?: 0)
            .put("expiring", counts["expiring"] ?: 0)
            .put("expired", counts["expired"] ?: 0)
            .put("pending", counts["pending"] ?: 0)
            .put("error", counts["error"] ?: 0)
    }

    private fun toPem(label: String, der: ByteArray): String {
        val encoded = Base64.getMimeEncoder(64, MIME_LF).encodeToString(der)
        return "-----BEGIN $label-----\n$encoded\n-----END $label-----\n"
    }

    private fun asn1Time(date: Date): ByteArray {
        val tz = TimeZone.getTimeZone("UTC")
        val yearFmt = SimpleDateFormat("yyyy", Locale.US).apply { timeZone = tz }
        val year = yearFmt.format(date).toInt()
        return if (year < 2050) {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = tz }
            Der.tlv(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
        } else {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = tz }
            Der.tlv(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII))
        }
    }

    private fun extractCn(dn: String): String {
        val m = Regex("(?:^|,\\s*)CN=([^,]+)").find(dn) ?: return ""
        return m.groupValues[1].trim().removeSurrounding("\"")
    }

    private fun extractSans(cert: X509Certificate): List<String> = try {
        cert.subjectAlternativeNames.orEmpty().mapNotNull { entry ->
            when (entry.getOrNull(0) as? Int) {
                2, 7 -> entry.getOrNull(1) as? String // dNSName or iPAddress
                else -> null
            }
        }.distinct()
    } catch (_: Exception) {
        emptyList()
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim()
            if (v.isNotEmpty() && v !in out) out += v
        }
        return out
    }
}
