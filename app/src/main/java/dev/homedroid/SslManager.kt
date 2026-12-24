package dev.homedroid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Local SSL certificate manager supporting:
 * - Locally generated X.509 v3 self-signed certificates (EC P-256 / RSA 2048, SANs, optional CA flag)
 * - Let's Encrypt ACME configuration via Caddy (HTTP-01 with router forwarding) or DNS-01 command guide
 * - Custom PEM certificate + private key import (including Let's Encrypt certs issued externally)
 *
 * Metadata is stored in `files/ssl-certs.json` (never contains private keys).
 * Certificates live in `files/certs/ssl-<id>.crt` and private keys in `files/certs/ssl-<id>.key` (`0600`).
 * Optional HTTPS site bindings are written to `etc/Caddyfile.d/homedroid-ssl.caddy` and loaded into Caddy
 * under [CaddySync.lock] with automatic rollback on rejection.
 */
class SslManager(
    private val ctx: Context,
    private val paths: Paths,
    private val domains: () -> Set<String> = { emptySet() },
) {
    private val storeFile = File(paths.root, SslCore.STORE_FILE)
    private val certDir = File(paths.root, "certs")
    private val managed = File(paths.etc, "Caddyfile.d/${SslCore.MANAGED_CADDY_FILE}")
    @Volatile private var applyError: String? = null

    fun handle(r: Request, seg: List<String>): Response = when {
        r.method == "GET" && seg.isEmpty() -> Response.json(listJson())
        r.method == "POST" && seg == listOf("self-signed") -> createSelfSigned(r.json())
        r.method == "POST" && seg == listOf("letsencrypt") -> createLetsEncrypt(r.json())
        r.method == "POST" && seg == listOf("import") -> importPem(r.json())
        r.method == "GET" && seg.size == 2 && seg[1] == "cert" -> downloadCert(seg[0])
        r.method == "POST" && seg.size == 2 && seg[1] == "renew" -> renew(seg[0])
        r.method == "POST" && seg.size == 2 && seg[1] == "bind" -> updateBinding(seg[0], r.json())
        r.method == "DELETE" && seg.size == 1 -> delete(seg[0])
        r.method == "POST" && seg.size == 2 && seg[1] == "delete" -> delete(seg[0])
        else -> Response.error(404, "No such SSL endpoint")
    }

    /** Non-blocking status view: reads only local JSON metadata and PEM files on disk. */
    fun listJson(): JSONObject = synchronized(this) {
        val entries = load()
        val items = JSONArray()
        val statuses = ArrayList<String>(entries.size)
        for (entry in entries.sortedByDescending { it.updatedAt }) {
            val info = readInfo(entry)
            val status = SslCore.effectiveStatus(entry, info)
            statuses += status
            items.put(entryJson(entry, info, status))
        }
        val localIps = runCatching { Device.localIps() }.getOrDefault(emptyList())
        val suggestedDomains = (listOf("localhost", "homedroid.local") + domains().sorted()).distinct()
        return@synchronized JSONObject()
            .put("certs", items)
            .put("summary", SslCore.summary(statuses))
            .put("certsDir", certDir.path)
            .put("managedConfig", managed.path)
            .put("applyError", applyError ?: JSONObject.NULL)
            .put("caddyRunning", isCaddyRunning())
            .put("defaults", JSONObject()
                .put("sslPort", SslCore.DEFAULT_SSL_PORT)
                .put("validityDays", SslCore.DEFAULT_SELF_SIGNED_DAYS)
                .put("keyAlgorithm", "EC")
                .put("suggestedIps", JSONArray((listOf("127.0.0.1") + localIps).distinct()))
                .put("suggestedDomains", JSONArray(suggestedDomains)))
    }

    private fun entryJson(entry: SslCore.CertEntry, info: SslCore.CertInfo?, status: String): JSONObject {
        val crt = SslCore.safeCertFile(certDir, entry.id, "crt")
        val key = SslCore.safeCertFile(certDir, entry.id, "key")
        val hasCert = crt?.isFile == true
        val hasKey = key?.isFile == true
        return entry.toJson()
            .put("status", status)
            .put("hasCertFile", hasCert)
            .put("hasKeyFile", hasKey)
            .put("info", info?.toJson() ?: JSONObject.NULL)
            .apply {
                if (entry.mode == SslCore.MODE_LETSENCRYPT && entry.challenge == SslCore.CHALLENGE_DNS) {
                    put("commandHint", SslCore.dnsChallengeGuide(entry))
                }
            }
    }

    /** Generates a local X.509 v3 self-signed certificate and saves cert + 0600 private key. */
    fun createSelfSigned(body: JSONObject): Response = synchronized(this) {
        val entries = load()
        if (entries.size >= SslCore.MAX_CERTS) {
            return@synchronized Response.error(409, "Maximum of ${SslCore.MAX_CERTS} certificates reached")
        }
        val rawDomains = body.optString("domains").ifBlank { body.optString("domain") }
        val parsedDomains = SslCore.parseDomains(rawDomains, allowWildcard = true)
            ?: return@synchronized Response.error(400, "Enter valid domain names (e.g. homedroid.local, localhost)")
        if (parsedDomains.isEmpty()) {
            return@synchronized Response.error(400, "Enter at least one domain name (e.g. homedroid.local)")
        }
        val parsedIps = SslCore.parseSanIps(body.optString("sanIps"))
            ?: return@synchronized Response.error(400, "Enter valid IPv4 or IPv6 SAN addresses (comma-separated)")
        val validityDays = body.optInt("validityDays", SslCore.DEFAULT_SELF_SIGNED_DAYS)
        if (!SslCore.validValidityDays(validityDays)) {
            return@synchronized Response.error(400, "Validity must be between ${SslCore.MIN_VALIDITY_DAYS} and ${SslCore.MAX_VALIDITY_DAYS} days")
        }
        val keyAlgorithm = body.optString("keyAlgorithm", "EC").trim().uppercase()
        if (keyAlgorithm !in SslCore.KEY_ALGORITHMS) {
            return@synchronized Response.error(400, "Key algorithm must be EC or RSA")
        }
        val isCa = body.optBoolean("isCa", false)
        val org = body.optString("organization", "Homedroid Local SSL").trim().take(64)
        val bindCaddy = body.optBoolean("bindCaddy", false)
        val sslPort = body.optInt("sslPort", SslCore.DEFAULT_SSL_PORT)
        val targetPort = body.optInt("targetPort", 8080)
        if (bindCaddy) {
            if (parsedDomains.any { it.startsWith("*.") }) {
                return@synchronized Response.error(400, "Wildcard certificates cannot be bound directly in Caddy without a specific hostname")
            }
            if (!SslCore.validSslPort(sslPort)) {
                return@synchronized Response.error(400, "SSL port must be between 1024 and 65535 (not 2019, 8800, or 8801)")
            }
            if (!SslCore.validTargetPort(targetPort)) {
                return@synchronized Response.error(400, "Target port must be between 1 and 65535")
            }
        }

        val generated = try {
            SslCore.generateSelfSigned(
                domains = parsedDomains,
                sanIps = parsedIps,
                validityDays = validityDays,
                keyAlgorithm = keyAlgorithm,
                isCa = isCa,
                organization = org,
            )
        } catch (e: Exception) {
            return@synchronized Response.error(500, "Could not generate certificate: ${e.message ?: e.javaClass.simpleName}")
        }

        val id = SslCore.uniqueId(parsedDomains.first(), entries.map { it.id }.toSet())
        val crt = SslCore.safeCertFile(certDir, id, "crt")
            ?: return@synchronized Response.error(400, "Invalid certificate ID")
        val key = SslCore.safeCertFile(certDir, id, "key")
            ?: return@synchronized Response.error(400, "Invalid certificate ID")

        certDir.mkdirs()
        if (!writeSecureFile(crt, generated.certPem, ownerOnly = false) ||
            !writeSecureFile(key, generated.keyPem, ownerOnly = true)
        ) {
            crt.delete(); key.delete()
            return@synchronized Response.error(500, "Could not write certificate files")
        }

        val now = System.currentTimeMillis()
        val entry = SslCore.CertEntry(
            id = id,
            mode = SslCore.MODE_SELF_SIGNED,
            primaryDomain = parsedDomains.first(),
            domains = parsedDomains,
            sanIps = parsedIps,
            keyAlgorithm = keyAlgorithm,
            validityDays = validityDays,
            isCa = isCa,
            bindCaddy = bindCaddy,
            sslPort = sslPort,
            targetPort = targetPort,
            createdAt = now,
            updatedAt = now,
        )
        val previous = entries.toList()
        entries += entry
        save(entries)
        if (bindCaddy) {
            val err = apply()
            if (err != null) {
                // Keep generated cert files saved, roll back Caddy binding so user can fix port/config.
                val rolledBack = previous + entry.copy(bindCaddy = false, lastError = err)
                save(rolledBack)
                apply()
                return@synchronized Response.error(409, "Certificate generated, but Caddy rejected the binding: $err")
            }
        }
        Response.json(entryJson(entry, generated.info, SslCore.effectiveStatus(entry, generated.info)))
    }

    /** Configures a Let's Encrypt certificate (HTTP-01 via Caddy ACME, or DNS-01 command guide + import). */
    fun createLetsEncrypt(body: JSONObject): Response = synchronized(this) {
        val entries = load()
        if (entries.size >= SslCore.MAX_CERTS) {
            return@synchronized Response.error(409, "Maximum of ${SslCore.MAX_CERTS} certificates reached")
        }
        val challenge = body.optString("challenge", SslCore.CHALLENGE_HTTP).trim().lowercase()
        if (challenge !in SslCore.CHALLENGES) {
            return@synchronized Response.error(400, "Challenge must be http-01 or dns-01")
        }
        val allowWildcard = challenge == SslCore.CHALLENGE_DNS
        val rawDomains = body.optString("domains").ifBlank { body.optString("domain") }
        val parsedDomains = SslCore.parseDomains(rawDomains, allowWildcard = allowWildcard, requirePublicFqdn = true)
            ?: return@synchronized Response.error(
                400,
                if (allowWildcard) "Enter valid public domain names (e.g. example.com, *.example.com)"
                else "HTTP-01 Let's Encrypt requires public domain names without wildcards (e.g. app.example.com)",
            )
        if (parsedDomains.isEmpty()) {
            return@synchronized Response.error(400, "Enter at least one public domain name")
        }
        val email = SslCore.normalizeEmail(body.optString("email"))
            ?: return@synchronized Response.error(400, "Enter a valid email address for Let's Encrypt notices")
        val dnsProvider = body.optString("dnsProvider", "").trim().lowercase()
            .let { if (it in SslCore.DNS_PROVIDERS) it else "manual" }
        val staging = body.optBoolean("staging", false)
        val bindCaddy = challenge == SslCore.CHALLENGE_HTTP && body.optBoolean("bindCaddy", true)
        val sslPort = body.optInt("sslPort", SslCore.DEFAULT_SSL_PORT)
        val targetPort = body.optInt("targetPort", 8080)
        if (bindCaddy) {
            if (!SslCore.validSslPort(sslPort)) {
                return@synchronized Response.error(400, "SSL port must be between 1024 and 65535 (not 2019, 8800, or 8801)")
            }
            if (!SslCore.validTargetPort(targetPort)) {
                return@synchronized Response.error(400, "Target port must be between 1 and 65535")
            }
        }

        val id = SslCore.uniqueId(parsedDomains.first(), entries.map { it.id }.toSet())
        val now = System.currentTimeMillis()
        val entry = SslCore.CertEntry(
            id = id,
            mode = SslCore.MODE_LETSENCRYPT,
            primaryDomain = parsedDomains.first(),
            domains = parsedDomains,
            email = email,
            challenge = challenge,
            dnsProvider = if (challenge == SslCore.CHALLENGE_DNS) dnsProvider else "",
            staging = staging,
            bindCaddy = bindCaddy,
            sslPort = sslPort,
            targetPort = targetPort,
            createdAt = now,
            updatedAt = now,
        )
        val previous = entries.toList()
        entries += entry
        save(entries)
        if (bindCaddy) {
            val err = apply()
            if (err != null) {
                save(previous)
                apply()
                return@synchronized Response.error(409, "Caddy rejected the Let's Encrypt config: $err")
            }
        }
        val info = readInfo(entry)
        Response.json(entryJson(entry, info, SslCore.effectiveStatus(entry, info)))
    }

    /** Imports an existing PEM certificate chain + private key (e.g. externally issued Let's Encrypt cert). */
    fun importPem(body: JSONObject): Response = synchronized(this) {
        val entries = load()
        if (entries.size >= SslCore.MAX_CERTS) {
            return@synchronized Response.error(409, "Maximum of ${SslCore.MAX_CERTS} certificates reached")
        }
        val (certPem, keyPem) = SslCore.validatePemPair(body.optString("certPem"), body.optString("keyPem"))
            .getOrElse { return@synchronized Response.error(400, it.message ?: "Invalid PEM certificate or key") }
        val info = SslCore.inspectPem(certPem)
            ?: return@synchronized Response.error(400, "Could not inspect X.509 certificate")

        val rawDomain = body.optString("domain").trim()
        val domainsList = if (rawDomain.isNotEmpty()) {
            SslCore.parseDomains(rawDomain, allowWildcard = true)
                ?: return@synchronized Response.error(400, "Invalid domain name")
        } else {
            info.sans.filter { SslCore.normalizeDomain(it, allowWildcard = true) != null }
                .ifEmpty { listOfNotNull(SslCore.normalizeDomain(info.commonName, allowWildcard = true)) }
                .ifEmpty { listOf("imported.local") }
        }
        val bindCaddy = body.optBoolean("bindCaddy", false)
        val sslPort = body.optInt("sslPort", SslCore.DEFAULT_SSL_PORT)
        val targetPort = body.optInt("targetPort", 8080)
        if (bindCaddy) {
            if (domainsList.any { it.startsWith("*.") }) {
                return@synchronized Response.error(400, "Wildcard certificates cannot be bound directly in Caddy without a specific hostname")
            }
            if (!SslCore.validSslPort(sslPort)) {
                return@synchronized Response.error(400, "SSL port must be between 1024 and 65535 (not 2019, 8800, or 8801)")
            }
            if (!SslCore.validTargetPort(targetPort)) {
                return@synchronized Response.error(400, "Target port must be between 1 and 65535")
            }
        }

        val id = SslCore.uniqueId(domainsList.first(), entries.map { it.id }.toSet())
        val crt = SslCore.safeCertFile(certDir, id, "crt")
            ?: return@synchronized Response.error(400, "Invalid certificate ID")
        val key = SslCore.safeCertFile(certDir, id, "key")
            ?: return@synchronized Response.error(400, "Invalid certificate ID")

        certDir.mkdirs()
        if (!writeSecureFile(crt, certPem, ownerOnly = false) ||
            !writeSecureFile(key, keyPem, ownerOnly = true)
        ) {
            crt.delete(); key.delete()
            return@synchronized Response.error(500, "Could not save imported certificate files")
        }

        val now = System.currentTimeMillis()
        val entry = SslCore.CertEntry(
            id = id,
            mode = SslCore.MODE_IMPORTED,
            primaryDomain = domainsList.first(),
            domains = domainsList,
            keyAlgorithm = info.keyAlgorithm,
            isCa = info.isCa,
            bindCaddy = bindCaddy,
            sslPort = sslPort,
            targetPort = targetPort,
            createdAt = now,
            updatedAt = now,
        )
        val previous = entries.toList()
        entries += entry
        save(entries)
        if (bindCaddy) {
            val err = apply()
            if (err != null) {
                save(previous + entry.copy(bindCaddy = false, lastError = err))
                apply()
                return@synchronized Response.error(409, "Certificate imported, but Caddy rejected the binding: $err")
            }
        }
        Response.json(entryJson(entry, info, SslCore.effectiveStatus(entry, info)))
    }

    /** Renews a self-signed cert in place, or reloads Caddy to retry/check Let's Encrypt issuance. */
    fun renew(id: String): Response = synchronized(this) {
        val entries = load()
        val idx = entries.indexOfFirst { it.id == id }
        if (idx < 0) return@synchronized Response.error(404, "No such certificate")
        val entry = entries[idx]
        val now = System.currentTimeMillis()
        when (entry.mode) {
            SslCore.MODE_SELF_SIGNED -> {
                val generated = try {
                    SslCore.generateSelfSigned(
                        domains = entry.domains,
                        sanIps = entry.sanIps,
                        validityDays = entry.validityDays,
                        keyAlgorithm = entry.keyAlgorithm,
                        isCa = entry.isCa,
                    )
                } catch (e: Exception) {
                    return@synchronized Response.error(500, "Could not renew certificate: ${e.message}")
                }
                val crt = SslCore.safeCertFile(certDir, entry.id, "crt")
                    ?: return@synchronized Response.error(400, "Invalid certificate ID")
                val key = SslCore.safeCertFile(certDir, entry.id, "key")
                    ?: return@synchronized Response.error(400, "Invalid certificate ID")
                certDir.mkdirs()
                if (!writeSecureFile(crt, generated.certPem, ownerOnly = false) ||
                    !writeSecureFile(key, generated.keyPem, ownerOnly = true)
                ) {
                    return@synchronized Response.error(500, "Could not write renewed certificate files")
                }
                val updated = entry.copy(updatedAt = now, lastError = "")
                entries[idx] = updated
                save(entries)
                if (updated.bindCaddy) apply()
                Response.json(entryJson(updated, generated.info, SslCore.effectiveStatus(updated, generated.info)))
            }
            SslCore.MODE_LETSENCRYPT -> {
                val err = if (entry.bindCaddy) apply(forceReload = true) else null
                val updated = entry.copy(updatedAt = now, lastError = err.orEmpty())
                entries[idx] = updated
                save(entries)
                val info = readInfo(updated)
                if (err != null) return@synchronized Response.error(409, "Caddy reload failed: $err")
                Response.json(entryJson(updated, info, SslCore.effectiveStatus(updated, info)))
            }
            else -> Response.error(400, "Imported certificates must be replaced by importing a renewed PEM pair")
        }
    }

    /** Updates Caddy HTTPS binding for an existing certificate and reloads Caddy atomically. */
    private fun updateBinding(id: String, body: JSONObject): Response = synchronized(this) {
        val entries = load()
        val idx = entries.indexOfFirst { it.id == id }
        if (idx < 0) return@synchronized Response.error(404, "No such certificate")
        val entry = entries[idx]
        val bindCaddy = body.optBoolean("bindCaddy", entry.bindCaddy)
        val sslPort = body.optInt("sslPort", entry.sslPort)
        val targetPort = body.optInt("targetPort", entry.targetPort)
        if (bindCaddy) {
            if (entry.domains.any { it.startsWith("*.") }) {
                return@synchronized Response.error(400, "Wildcard certificates cannot be bound directly in Caddy without a specific hostname")
            }
            if (!SslCore.validSslPort(sslPort)) {
                return@synchronized Response.error(400, "SSL port must be between 1024 and 65535 (not 2019, 8800, or 8801)")
            }
            if (!SslCore.validTargetPort(targetPort)) {
                return@synchronized Response.error(400, "Target port must be between 1 and 65535")
            }
        }
        val previous = entries.toList()
        val updated = entry.copy(
            bindCaddy = bindCaddy,
            sslPort = sslPort,
            targetPort = targetPort,
            updatedAt = System.currentTimeMillis(),
            lastError = "",
        )
        entries[idx] = updated
        save(entries)
        val err = apply()
        if (err != null) {
            save(previous)
            apply()
            return@synchronized Response.error(409, "Caddy rejected the config: $err")
        }
        val info = readInfo(updated)
        Response.json(entryJson(updated, info, SslCore.effectiveStatus(updated, info)))
    }

    /** Serves only the public X.509 certificate file (.crt) for trusting on client devices. */
    private fun downloadCert(id: String): Response {
        val entry = synchronized(this) { load().firstOrNull { it.id == id } }
            ?: return Response.error(404, "No such certificate")
        val crt = SslCore.safeCertFile(certDir, entry.id, "crt")
            ?: return Response.error(400, "Invalid certificate ID")
        if (!crt.isFile) return Response.error(404, "Public certificate file is not available yet")
        return Response(
            status = 200,
            body = crt.readBytes(),
            contentType = "application/x-x509-ca-cert",
            headers = mapOf(
                "Content-Disposition" to "attachment; filename=\"${entry.id}.crt\"",
                "Cache-Control" to "no-store",
            ),
        )
    }

    /** Deletes a certificate entry, its cert/key files, and removes any Caddy binding. */
    fun delete(id: String): Response = synchronized(this) {
        val entries = load()
        val removed = entries.firstOrNull { it.id == id } ?: return@synchronized Response.error(404, "No such certificate")
        entries.removeAll { it.id == id }
        save(entries)
        SslCore.safeCertFile(certDir, removed.id, "crt")?.delete()
        SslCore.safeCertFile(certDir, removed.id, "key")?.delete()
        if (removed.bindCaddy) {
            apply()?.let { return@synchronized Response.error(409, "Certificate deleted, but Caddy reload failed: $it") }
        }
        Response.ok()
    }

    /** Writes `etc/Caddyfile.d/homedroid-ssl.caddy` and reloads/adapts Caddy under [CaddySync.lock]. */
    @Synchronized
    fun apply(forceReload: Boolean = false): String? = synchronized(CaddySync.lock) {
        val entries = load()
        val logFile = File(paths.logs, "caddy-access.log").path.takeUnless { LogStore.memoryOnly }
        val config = SslCore.caddyConfig(entries, certDir, logFile)
        val oldConfig = managed.takeIf { it.exists() }?.readText()
        if (!forceReload && config == oldConfig) return@synchronized null
        val oldCaddyfile = paths.caddyfile.takeIf { it.exists() }?.readText()
            ?: return@synchronized "There's no Caddyfile yet"
        val caddyfile = DomainsCore.ensureCaddyfile(oldCaddyfile)
        managed.parentFile?.mkdirs()
        if (!writeDurably(managed, config.toByteArray()) || !writeDurably(paths.caddyfile, caddyfile.toByteArray())) {
            return@synchronized "Couldn't write the Caddy SSL config"
        }
        val error = loadIntoCaddy()
        if (error != null) {
            if (oldConfig != null) writeDurably(managed, oldConfig.toByteArray()) else managed.delete()
            writeDurably(paths.caddyfile, oldCaddyfile.toByteArray())
        }
        applyError = error
        error
    }

    private fun isCaddyRunning(): Boolean =
        ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == "caddy" }?.state == Supervisor.State.RUNNING

    private fun loadIntoCaddy(): String? {
        val caddyDaemon = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == "caddy" }
        val running = caddyDaemon != null && caddyDaemon.state == Supervisor.State.RUNNING
        if (running && runCaddy(listOf("reload", "--config", paths.caddyfile.path, "--adapter", "caddyfile", "--address", CaddyConfigCore.cliAddress(paths.caddyAdminSocket.path))) == null) {
            return null
        }
        val error = runCaddy(listOf("adapt", "--config", paths.caddyfile.path, "--adapter", "caddyfile"))
        if (error == null && running) {
            caddyDaemon.restart()
        }
        return error
    }

    private fun runCaddy(args: List<String>): String? = try {
        val pb = ProcessBuilder(listOf(paths.exe("caddy")) + args)
            .directory(paths.home)
            .redirectErrorStream(true)
        pb.environment().putAll(paths.env())
        pb.environment().putAll(CaddyConfigCore.env(paths.caddyAdminSocket.path))
        val p = pb.start()
        val out = StringBuilder()
        val reader = ProcessOutputCore.reader("caddy-ssl-out", p.inputStream) {
            synchronized(out) { if (out.length < 8192) out.append(it).append('\n') }
        }
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            "Caddy took too long"
        } else {
            reader.join(1000)
            if (p.exitValue() == 0) null
            else out.lines().lastOrNull { it.isNotBlank() }?.take(500) ?: "caddy failed"
        }
    } catch (e: Exception) {
        e.message ?: "Couldn't run caddy"
    }

    private fun readInfo(entry: SslCore.CertEntry): SslCore.CertInfo? {
        val crt = SslCore.safeCertFile(certDir, entry.id, "crt") ?: return null
        if (crt.isFile) return runCatching { SslCore.inspectPem(crt.readText()) }.getOrNull()
        // For Caddy-managed Let's Encrypt certs, check Caddy's ACME storage directory as well.
        if (entry.mode == SslCore.MODE_LETSENCRYPT) {
            val caDir = if (entry.staging) "acme-staging-v02.api.letsencrypt.org-directory" else "acme-v02.api.letsencrypt.org-directory"
            val host = entry.primaryDomain
            val acmeBase = File(paths.home, ".local/share/caddy/certificates/$caDir").canonicalFile
            val acmeCert = File(acmeBase, "$host/$host.crt").canonicalFile
            if (acmeCert.path.startsWith(acmeBase.path + File.separator) && acmeCert.isFile) {
                return runCatching { SslCore.inspectPem(acmeCert.readText()) }.getOrNull()
            }
        }
        return null
    }

    private fun load(): MutableList<SslCore.CertEntry> = try {
        val arr = JSONObject(storeFile.readText()).getJSONArray("certs")
        (0 until arr.length()).mapNotNull { SslCore.CertEntry.fromJson(arr.getJSONObject(it)) }.toMutableList()
    } catch (_: Exception) {
        mutableListOf()
    }

    private fun save(entries: List<SslCore.CertEntry>) {
        val payload = JSONObject().put("certs", JSONArray(entries.map { it.toJson() })).toString(2)
        writeDurably(storeFile, payload.toByteArray(Charsets.UTF_8))
    }

    private fun writeSecureFile(file: File, content: String, ownerOnly: Boolean): Boolean {
        val ok = writeDurably(file, content.toByteArray(Charsets.UTF_8))
        if (!ok) return false
        if (ownerOnly) {
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(false, false)
            file.setWritable(true, true)
            file.setExecutable(false, false)
        } else {
            file.setReadable(true, false)
            file.setWritable(false, false)
            file.setWritable(true, true)
        }
        return true
    }

    fun start() {
        Thread({ runCatching { apply() } }, "ssl-apply").apply { isDaemon = true; start() }
    }
}
