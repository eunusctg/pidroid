package dev.homedroid

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Shared lock serializing Caddyfile + Caddy reload updates between [Domains] and [WebHosting]. */
object CaddySync {
    val lock = Any()
}

/**
 * Pure validation, Caddyfile generation, SSL/TLS config, and multi-language runtime helpers
 * for the aaPanel-style Web Hosting panel ([WebHosting]), free of Android dependencies.
 */
object WebHostingCore {
    const val MAX_SITES = 64
    const val MAX_HEADERS = 32
    const val MAX_FILE_EDIT_BYTES = 512 * 1024
    const val MAX_CERT_BYTES = 64 * 1024
    const val PHP_PORT_MIN = 19100
    const val PHP_PORT_MAX = 19999
    const val DEFAULT_SSL_PORT = 8443

    val TYPES = setOf("static", "spa", "php", "node", "python", "go", "proxy", "redirect")
    val WORKER_TYPES = setOf("php", "node", "python", "go")
    val REWRITES = setOf("none", "spa", "wordpress", "laravel", "flarum", "php_cms", "clean_html")
    val FRAMEWORKS = setOf("", "static", "wordpress", "laravel", "flarum", "php_cms", "nextjs", "react", "express", "fastapi")
    val CACHE_POLICIES = setOf("off", "1h", "7d", "30d")
    val SSL_MODES = setOf("off", "internal", "acme", "custom")

    data class SoftwarePreset(
        val id: String,
        val name: String,
        val category: String,
        val siteType: String,
        val framework: String,
        val rewritePreset: String,
        val startCommand: String,
        val stackBadge: String,
        val description: String,
    )

    val SOFTWARE_CATALOG: List<SoftwarePreset> = listOf(
        SoftwarePreset(
            id = "wordpress",
            name = "WordPress",
            category = "cms",
            siteType = "php",
            framework = "wordpress",
            rewritePreset = "wordpress",
            startCommand = "",
            stackBadge = "PHP 8.4 · MySQL",
            description = "World's most popular CMS & blog platform. Installs PHP 8.4 + extensions and extracts latest WordPress core.",
        ),
        SoftwarePreset(
            id = "laravel",
            name = "Laravel",
            category = "cms",
            siteType = "php",
            framework = "laravel",
            rewritePreset = "laravel",
            startCommand = "",
            stackBadge = "PHP 8.4 · Composer",
            description = "Modern PHP web framework with /public routing, Composer setup, APP_KEY generation & Artisan migrate.",
        ),
        SoftwarePreset(
            id = "flarum",
            name = "Flarum",
            category = "cms",
            siteType = "php",
            framework = "flarum",
            rewritePreset = "flarum",
            startCommand = "",
            stackBadge = "PHP 8.4 · Composer",
            description = "Fast, lightweight discussion forum with /public routing, Composer create-project & DB migration.",
        ),
        SoftwarePreset(
            id = "php_cms",
            name = "Custom PHP CMS",
            category = "cms",
            siteType = "php",
            framework = "php_cms",
            rewritePreset = "php_cms",
            startCommand = "",
            stackBadge = "PHP 8.4 · MySQL/PG",
            description = "Front-controller PHP 8.4 hosting with pretty URLs, PATH_INFO, and MySQL/PostgreSQL/SQLite/Redis drivers.",
        ),
        SoftwarePreset(
            id = "nextjs",
            name = "Next.js",
            category = "js",
            siteType = "node",
            framework = "nextjs",
            rewritePreset = "none",
            startCommand = "npm run start",
            stackBadge = "Node.js · React SSR",
            description = "Full-stack React framework. Installs Node.js, runs npm install & next build, and launches the production server.",
        ),
        SoftwarePreset(
            id = "react",
            name = "React (Vite SPA)",
            category = "js",
            siteType = "spa",
            framework = "react",
            rewritePreset = "spa",
            startCommand = "",
            stackBadge = "Node.js · Vite SPA",
            description = "React 19 + Vite single-page app built directly into Caddy's root with History API fallback.",
        ),
        SoftwarePreset(
            id = "express",
            name = "Express API",
            category = "js",
            siteType = "node",
            framework = "express",
            rewritePreset = "none",
            startCommand = "node server.js",
            stackBadge = "Node.js · REST",
            description = "Lightweight Node.js + Express backend API supervised inside Alpine behind Caddy.",
        ),
        SoftwarePreset(
            id = "fastapi",
            name = "FastAPI",
            category = "python",
            siteType = "python",
            framework = "fastapi",
            rewritePreset = "none",
            startCommand = "./.venv/bin/uvicorn app:app --host 127.0.0.1 --port \$PORT",
            stackBadge = "Python 3 · Uvicorn",
            description = "High-performance Python ASGI API in an isolated .venv managed by Caddy reverse proxy.",
        ),
        SoftwarePreset(
            id = "static",
            name = "Static HTML Site",
            category = "cms",
            siteType = "static",
            framework = "static",
            rewritePreset = "clean_html",
            startCommand = "",
            stackBadge = "Caddy · HTML/CSS/JS",
            description = "Zero-runtime static website with clean extensionless URLs, Gzip/Zstd & optional HTTPS.",
        ),
    )

    fun softwarePreset(id: String): SoftwarePreset? =
        SOFTWARE_CATALOG.firstOrNull { it.id == id.trim().lowercase() }

    fun softwareCatalogJson(): JSONArray = JSONArray().apply {
        for (item in SOFTWARE_CATALOG) {
            put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("category", item.category)
                    .put("siteType", item.siteType)
                    .put("framework", item.framework)
                    .put("rewritePreset", item.rewritePreset)
                    .put("startCommand", item.startCommand)
                    .put("stackBadge", item.stackBadge)
                    .put("description", item.description)
            )
        }
    }

    fun usesPublicDir(rewritePreset: String): Boolean = rewritePreset in setOf("laravel", "flarum")

    private val ID_RX = Regex("[a-z0-9][a-z0-9-]{0,63}")
    private val SEGMENT_RX = Regex("[A-Za-z0-9._@+-]+")
    private val HOST_RX = Regex("^(?:localhost|[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+)$")
    private val HEADER_NAME_RX = Regex("-?[A-Za-z0-9!#$%&'*+.^_`|~-]{1,100}")
    private val INDEX_FILE_RX = Regex("[A-Za-z0-9._-]{1,64}")
    private val PROXY_RX = Regex("^(?:https?://)?(?:127\\.0\\.0\\.1|localhost|\\[::1\\]|[a-zA-Z0-9.-]+):(\\d{1,5})$")
    private val BASIC_USER_RX = Regex("[A-Za-z0-9._-]{1,64}")
    private val BCRYPT_RX = Regex("^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$")
    private val EMAIL_RX = Regex("^[^\\s@\"'\\\\]+@[^\\s@\"'\\\\]+\\.[^\\s@\"'\\\\]+$")
    private val COMPOSER_PKG_RX = Regex("^[a-z0-9](?:[a-z0-9_.-]*[a-z0-9])?/[a-z0-9](?:[a-z0-9_.-]*[a-z0-9])?(?::[A-Za-z0-9.^~*=<>|_-]+)?$")
    private val RESERVED_PORTS = setOf(2019, 8800, 8801)

    fun slug(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(48)

    fun uniqueSiteName(preferredName: String, existing: List<JSONObject>): String {
        val base = preferredName.trim().take(72).ifEmpty { "Site" }
        val usedIds = existing.map { it.optString("id") }.toSet()
        if (slug(base) !in usedIds) return base
        for (i in 2..99) {
            val candidate = "$base $i"
            if (slug(candidate) !in usedIds) return candidate
        }
        return "$base ${System.currentTimeMillis() % 10000}"
    }

    fun nextAvailablePort(existing: List<JSONObject>, defaultWebPort: Int = 8080, sshPort: Int = 8022): Int {
        val used = existing.map { it.optInt("port", defaultWebPort) }.toMutableSet()
        existing.forEach { if (it.optString("sslMode", "off") != "off") used.add(it.optInt("sslPort", DEFAULT_SSL_PORT)) }
        used.add(defaultWebPort)
        used.add(sshPort)
        used.addAll(RESERVED_PORTS)
        for (p in 8085..8999) if (p !in used) return p
        for (p in 9000..18999) if (p !in used) return p
        throw IllegalStateException("No free HTTP site ports available")
    }

    fun defaultStartCommand(type: String, framework: String = ""): String = when {
        type == "node" && framework == "nextjs" -> "npm run start"
        type == "node" -> "node server.js"
        type == "python" && framework == "fastapi" -> "./.venv/bin/uvicorn app:app --host 127.0.0.1 --port \$PORT"
        type == "python" -> "python3 app.py"
        type == "go" -> "go run ."
        else -> ""
    }

    fun safeStartCommand(raw: String, type: String, framework: String = ""): String? {
        val trimmed = raw.trim().ifEmpty { defaultStartCommand(type, framework) }
        if (trimmed.isEmpty() || trimmed.length > 240) return null
        if (trimmed.any { it.isISOControl() || it == '\u0000' }) return null
        return trimmed
    }

    fun validComposerPackage(raw: String): String? {
        val s = raw.trim()
        return s.takeIf { s.length <= 120 && COMPOSER_PKG_RX.matches(s) }
    }

    /** Safe relative path inside `~/www`, "" for `~/www` itself, or null if unsafe. */
    fun safeRootDir(raw: String): String? {
        val trimmed = raw.trim().trim('/')
        if (trimmed.isEmpty()) return ""
        if ('\u0000' in trimmed || '\\' in trimmed) return null
        val parts = trimmed.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || !SEGMENT_RX.matches(it) }) return null
        return parts.joinToString("/")
    }

    /** Parses comma/whitespace-separated hostnames, returning normalized unique hosts or null on invalid entry. */
    fun parseDomains(raw: String): List<String>? {
        val tokens = raw.split(',', ' ', '\n', '\t').map { it.trim().lowercase().removeSuffix(".") }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        if (tokens.any { it.length > 253 || !HOST_RX.matches(it) }) return null
        return tokens.distinct()
    }

    /** Validates proxy upstream such as `127.0.0.1:3000` or `http://127.0.0.1:3000`. */
    fun normalizeProxyTarget(raw: String): String? {
        val s = raw.trim()
        val m = PROXY_RX.matchEntire(s) ?: return null
        val port = m.groupValues[1].toIntOrNull() ?: return null
        if (port !in 1..65535 || port in RESERVED_PORTS) return null
        return s.removePrefix("http://")
    }

    fun validRedirectUrl(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty() || s.length > 1000) return null
        if (s.any { it.isWhitespace() || it.isISOControl() || it == '"' || it == '\\' || it == '{' || it == '}' }) return null
        if (!(s.startsWith("https://") || s.startsWith("http://") || s.startsWith("/"))) return null
        return s
    }

    fun parseIndexFiles(raw: String): List<String> {
        val items = raw.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() && INDEX_FILE_RX.matches(it) }.distinct()
        return if (items.isEmpty()) listOf("index.html", "index.htm", "index.php") else items.take(12)
    }

    fun validateHeaders(h: JSONObject?): Result<JSONObject> {
        val out = JSONObject()
        if (h == null) return Result.success(out)
        if (h.length() > MAX_HEADERS) return Result.failure(IllegalArgumentException("Too many response headers (max $MAX_HEADERS)"))
        for (name in h.keys()) {
            val value = h.optString(name)
            if (!HEADER_NAME_RX.matches(name)) return Result.failure(IllegalArgumentException("\"${name.take(40)}\" is not a valid header name"))
            if (value.length > 1000 || value.any { it.isISOControl() || it == '\\' || it == '"' }) {
                return Result.failure(IllegalArgumentException("Header value for $name cannot contain quotes, backslashes, or line breaks"))
            }
            out.put(name, value)
        }
        return Result.success(out)
    }

    fun validateCustomCert(certPem: String, keyPem: String): Result<Pair<String, String>> {
        val c = certPem.trim()
        val k = keyPem.trim()
        if (c.isEmpty() || k.isEmpty()) return Result.failure(IllegalArgumentException("Paste both the SSL certificate and private key PEM"))
        if (c.toByteArray().size > MAX_CERT_BYTES || k.toByteArray().size > MAX_CERT_BYTES) {
            return Result.failure(IllegalArgumentException("Certificate or key exceeds 64 KB limit"))
        }
        if ("-----BEGIN CERTIFICATE-----" !in c || "-----END CERTIFICATE-----" !in c) {
            return Result.failure(IllegalArgumentException("Certificate must be PEM format (BEGIN CERTIFICATE)"))
        }
        if ("-----BEGIN " !in k || "PRIVATE KEY-----" !in k || "-----END " !in k) {
            return Result.failure(IllegalArgumentException("Key must be PEM format (BEGIN PRIVATE KEY / RSA PRIVATE KEY)"))
        }
        return Result.success("$c\n" to "$k\n")
    }

    /** Allocates an internal loopback port for a runtime site worker without colliding with existing worker sites. */
    fun nextPhpPort(existing: List<JSONObject>, excludeId: String? = null): Int {
        val used = existing.filter { it.optString("id") != excludeId }.mapNotNull { it.optInt("phpPort", 0).takeIf { p -> p > 0 } }.toSet()
        for (p in PHP_PORT_MIN..PHP_PORT_MAX) if (p !in used) return p
        throw IllegalStateException("No free app worker ports left")
    }

    /** Normalizes and validates a site payload for `websites.json`. */
    fun normalizeSite(
        input: JSONObject,
        existing: List<JSONObject>,
        old: JSONObject?,
        defaultWebPort: Int = 8080,
        sshPort: Int = 8022,
        hashPassword: (String) -> String,
        externalDomainsOnDefaultPort: Set<String> = emptySet(),
    ): Result<JSONObject> {
        fun fail(msg: String) = Result.failure<JSONObject>(IllegalArgumentException(msg))

        val name = input.optString("name").trim().ifEmpty { old?.optString("name").orEmpty() }
        if (name.isEmpty() || name.length > 80) return fail("Enter a site name (1–80 characters)")

        val id = old?.optString("id")?.takeIf { ID_RX.matches(it) }
            ?: slug(name).ifEmpty { "site-${System.currentTimeMillis() % 100000}" }

        if (old == null && existing.any { it.optString("id") == id }) {
            return fail("A site with ID \"$id\" already exists; choose a different name")
        }

        val type = input.optString("type", old?.optString("type") ?: "static").trim().lowercase()
        if (type !in TYPES) return fail("Unknown site type \"$type\"")
        val framework = input.optString("framework", old?.optString("framework").orEmpty())
            .trim().lowercase().let { if (it in FRAMEWORKS) it else "" }

        val domainsRaw = if (input.has("domains")) {
            when (val v = input.opt("domains")) {
                is JSONArray -> (0 until v.length()).joinToString(",") { v.optString(it) }
                else -> input.optString("domains")
            }
        } else {
            val arr = old?.optJSONArray("domains")
            if (arr != null) (0 until arr.length()).joinToString(",") { arr.optString(it) } else ""
        }
        val domains = parseDomains(domainsRaw) ?: return fail("Enter valid domain names (e.g. mysite.local or blog.example.com)")

        val port = input.optInt("port", old?.optInt("port", defaultWebPort) ?: defaultWebPort)
        if (port !in 1024..65535 || port in RESERVED_PORTS || port == sshPort) {
            return fail("Choose a port between 1024 and 65535 that piDroid does not reserve")
        }

        val sslMode = input.optString("sslMode", old?.optString("sslMode") ?: "off").trim().lowercase()
        if (sslMode !in SSL_MODES) return fail("Unknown SSL mode \"$sslMode\"")
        val sslPort = if (sslMode == "off") {
            old?.optInt("sslPort", DEFAULT_SSL_PORT) ?: DEFAULT_SSL_PORT
        } else {
            input.optInt("sslPort", old?.optInt("sslPort", DEFAULT_SSL_PORT) ?: DEFAULT_SSL_PORT)
        }
        if (sslMode != "off") {
            if (sslPort !in 1024..65535 || sslPort in RESERVED_PORTS || sslPort == sshPort || sslPort == port) {
                return fail("Choose an HTTPS SSL port (1024–65535) different from the HTTP listen port and piDroid's reserved ports")
            }
            if (sslMode == "acme" && domains.none { '.' in it && it != "localhost" }) {
                return fail("Let's Encrypt / ACME SSL requires at least one public domain name (e.g. app.example.com)")
            }
        }
        val sslEmail = input.optString("sslEmail", old?.optString("sslEmail").orEmpty()).trim().let { em ->
            if (em.isEmpty()) "" else if (EMAIL_RX.matches(em) && em.length <= 120) em else return fail("Enter a valid SSL email address or leave it blank")
        }
        val keepHttp = if (input.has("keepHttp")) input.optBoolean("keepHttp", true) else (old?.optBoolean("keepHttp", true) ?: true)
        val forceHttps = if (input.has("forceHttps")) input.optBoolean("forceHttps") else (old?.optBoolean("forceHttps") ?: false)

        if (domains.isEmpty() && port == defaultWebPort) {
            return fail("Enter at least one domain name, or use a dedicated port other than $defaultWebPort")
        }

        // Check duplicate domain+port or exclusive port collision with another site (HTTP and HTTPS listeners).
        for (other in existing) {
            if (other.optString("id") == id) continue
            val oPort = other.optInt("port", defaultWebPort)
            val oSslMode = other.optString("sslMode", "off")
            val oSslPort = other.optInt("sslPort", DEFAULT_SSL_PORT)
            val oDomains = other.optJSONArray("domains")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            if (domains.isEmpty() && oPort == port && oDomains.isEmpty()) {
                return fail("Port $port is already used by site \"${other.optString("name")}\"")
            }
            if (oPort == port) {
                val overlap = domains.intersect(oDomains.toSet())
                if (overlap.isNotEmpty()) return fail("Domain ${overlap.first()} on port $port is already used by \"${other.optString("name")}\"")
            }
            if (sslMode != "off" && oSslMode != "off" && oSslPort == sslPort) {
                if (domains.isEmpty() && oDomains.isEmpty()) {
                    return fail("SSL port $sslPort is already used by site \"${other.optString("name")}\"")
                }
                val overlap = domains.intersect(oDomains.toSet())
                if (overlap.isNotEmpty()) return fail("Domain ${overlap.first()} on SSL port $sslPort is already used by \"${other.optString("name")}\"")
            }
        }
        if (port == defaultWebPort && externalDomainsOnDefaultPort.isNotEmpty()) {
            val conflict = domains.intersect(externalDomainsOnDefaultPort)
            if (conflict.isNotEmpty()) {
                return fail("Domain ${conflict.first()} is already managed in Domains on port $defaultWebPort")
            }
        }

        val hasRootDir = type !in setOf("proxy", "redirect")
        val defaultRoot = if (hasRootDir) slug(name).ifEmpty { id } else ""
        val rootDir = safeRootDir(
            if (input.has("rootDir")) input.optString("rootDir") else (old?.optString("rootDir") ?: defaultRoot)
        ) ?: return fail("Document root must stay inside ~/www (no .. or absolute paths)")

        val startCommand = if (type in setOf("node", "python", "go")) {
            safeStartCommand(input.optString("startCommand", old?.optString("startCommand").orEmpty()), type, framework)
                ?: return fail("Enter a valid start command (1–240 characters, no control characters)")
        } else ""

        val indexFiles = parseIndexFiles(
            if (input.has("indexFiles")) {
                when (val v = input.opt("indexFiles")) {
                    is JSONArray -> (0 until v.length()).joinToString(" ") { v.optString(it) }
                    else -> input.optString("indexFiles")
                }
            } else {
                old?.optJSONArray("indexFiles")?.let { a -> (0 until a.length()).joinToString(" ") { a.optString(it) } }
                    ?: if (type == "php") "index.php index.html" else "index.html index.htm"
            }
        )

        val proxyTarget = if (type == "proxy") {
            normalizeProxyTarget(input.optString("proxyTarget", old?.optString("proxyTarget").orEmpty()))
                ?: return fail("Enter a valid upstream host:port for Reverse Proxy (e.g. 127.0.0.1:3000)")
        } else ""

        val redirectUrl = if (type == "redirect") {
            validRedirectUrl(input.optString("redirectUrl", old?.optString("redirectUrl").orEmpty()))
                ?: return fail("Enter a valid redirect URL starting with https://, http://, or /")
        } else ""
        val redirectCode = input.optInt("redirectCode", old?.optInt("redirectCode", 301) ?: 301).let { if (it == 302) 302 else 301 }

        val defaultRewrite = when {
            input.has("rewritePreset") -> input.optString("rewritePreset")
            old != null && old.has("rewritePreset") -> old.optString("rewritePreset")
            framework in setOf("wordpress", "laravel", "flarum", "php_cms") -> framework
            framework == "react" && type in setOf("static", "spa") -> "spa"
            type == "spa" -> "spa"
            else -> "none"
        }
        val rewritePreset = defaultRewrite.trim().lowercase().let { if (it in REWRITES) it else "none" }
        val cacheControl = input.optString("cacheControl", old?.optString("cacheControl") ?: "off")
            .trim().lowercase().let { if (it in CACHE_POLICIES) it else "off" }

        val headers = validateHeaders(input.optJSONObject("headers") ?: old?.optJSONObject("headers")).getOrElse { return Result.failure(it) }

        val basicEnabled = if (input.has("basicAuthEnabled")) input.optBoolean("basicAuthEnabled") else old?.optString("basicAuthHash").orEmpty().isNotEmpty()
        var basicUser = ""
        var basicHash = ""
        if (basicEnabled) {
            basicUser = input.optString("basicAuthUser", old?.optString("basicAuthUser").orEmpty()).trim()
            if (!BASIC_USER_RX.matches(basicUser)) return fail("Basic Auth username must be 1–64 letters, digits, ., _, or -")
            val newPass = input.optString("basicAuthPass")
            basicHash = when {
                newPass.isNotEmpty() -> {
                    if (newPass.length < 4 || newPass.length > 128) return fail("Basic Auth password must be 4–128 characters")
                    hashPassword(newPass).trim().also {
                        if (!BCRYPT_RX.matches(it)) return fail("Failed to hash Basic Auth password")
                    }
                }
                old != null && old.optString("basicAuthHash").isNotEmpty() -> old.optString("basicAuthHash")
                else -> return fail("Enter a password to enable Basic Auth")
            }
        }

        val phpPort = if (type in WORKER_TYPES) {
            old?.optInt("phpPort", 0)?.takeIf { it in PHP_PORT_MIN..PHP_PORT_MAX } ?: nextPhpPort(existing, id)
        } else 0

        val now = System.currentTimeMillis()
        val obj = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("domains", JSONArray(domains))
            .put("port", port)
            .put("sslMode", sslMode)
            .put("sslPort", sslPort)
            .put("sslEmail", sslEmail)
            .put("keepHttp", keepHttp)
            .put("forceHttps", forceHttps)
            .put("type", type)
            .put("framework", framework)
            .put("rootDir", rootDir)
            .put("startCommand", startCommand)
            .put("indexFiles", JSONArray(indexFiles))
            .put("enabled", if (input.has("enabled")) input.optBoolean("enabled", true) else (old?.optBoolean("enabled", true) ?: true))
            .put("directoryListing", if (input.has("directoryListing")) input.optBoolean("directoryListing") else (old?.optBoolean("directoryListing") ?: false))
            .put("compression", if (input.has("compression")) input.optBoolean("compression", true) else (old?.optBoolean("compression", true) ?: true))
            .put("spaFallback", if (input.has("spaFallback")) input.optBoolean("spaFallback") else (old?.optBoolean("spaFallback") ?: (type == "spa")))
            .put("rewritePreset", rewritePreset)
            .put("cacheControl", cacheControl)
            .put("corsEnabled", if (input.has("corsEnabled")) input.optBoolean("corsEnabled") else (old?.optBoolean("corsEnabled") ?: false))
            .put("securityHeaders", if (input.has("securityHeaders")) input.optBoolean("securityHeaders", true) else (old?.optBoolean("securityHeaders", true) ?: true))
            .put("headers", headers)
            .put("proxyTarget", proxyTarget)
            .put("redirectUrl", redirectUrl)
            .put("redirectCode", redirectCode)
            .put("basicAuthUser", basicUser)
            .put("basicAuthHash", basicHash)
            .put("phpPort", phpPort)
            .put("note", input.optString("note", old?.optString("note").orEmpty()).filter { !it.isISOControl() }.take(240))
            .put("createdAt", old?.optLong("createdAt", now) ?: now)
            .put("updatedAt", now)
        return Result.success(obj)
    }

    /** Public JSON representation for dashboard (strips password hash, exposes `basicAuthEnabled` & cert state). */
    fun toPublicJson(site: JSONObject, wwwBaseDir: File, workerRunning: Boolean, certDir: File? = null): JSONObject {
        val rootDir = site.optString("rootDir")
        val absRoot = if (rootDir.isEmpty()) wwwBaseDir else File(wwwBaseDir, rootDir)
        val id = site.optString("id")
        val hasCustomCert = certDir != null && File(certDir, "$id.crt").isFile && File(certDir, "$id.key").isFile
        return JSONObject(site.toString()).apply {
            val hasAuth = optString("basicAuthHash").isNotEmpty()
            remove("basicAuthHash")
            put("basicAuthEnabled", hasAuth)
            put("absRoot", absRoot.path)
            put("rootExists", absRoot.isDirectory)
            put("phpRunning", workerRunning)
            put("workerRunning", workerRunning)
            put("hasCustomCert", hasCustomCert)
            put("hasComposerJson", File(absRoot, "composer.json").isFile)
            put("hasPackageJson", File(absRoot, "package.json").isFile)
            put("hasWordPress", File(absRoot, "wp-includes/version.php").isFile)
            put("hasArtisan", File(absRoot, "artisan").isFile)
            put("hasFlarum", File(absRoot, "flarum").isFile)
            put("hasNodeModules", File(absRoot, "node_modules").isDirectory)
            put("hasNextBuild", File(absRoot, ".next").isDirectory)
        }
    }

    /** Generates Caddyfile.d/homedroid-sites.caddy from [sites], [wwwDir], optional [firewallRules], and optional [certDir]. */
    fun caddyConfig(
        sites: List<JSONObject>,
        wwwDir: String,
        logFile: String?,
        hasFirewallSnippet: Boolean = false,
        firewallRules: String? = null,
        certDir: String? = null,
    ): String = buildString {
        append("# Managed by piDroid Web Hosting (aaPanel-style). Changes here are overwritten.\n\n")
        if (logFile == null) {
            append("(pidroid-site-log) {\n\tlog {\n\t\toutput discard\n\t}\n}\n\n")
        } else {
            append("(pidroid-site-log) {\n\tlog {\n\t\toutput file ").append(DomainsCore.quote(logFile)).append(" {\n")
            append("\t\t\troll_size 5MiB\n\t\t\troll_keep 3\n\t\t}\n\t\tformat json\n\t}\n}\n\n")
        }
        val selfContainedFirewall = firewallRules != null
        if (firewallRules != null) {
            append("(pidroid-firewall) {\n").append(firewallRules).append("}\n\n")
        }
        for (site in sites.sortedBy { it.optString("id") }) {
            append(
                siteBlock(
                    site = site,
                    wwwDir = wwwDir,
                    hasFirewallSnippet = selfContainedFirewall || hasFirewallSnippet,
                    firewallSnippetName = if (selfContainedFirewall) "pidroid-firewall" else "homedroid-firewall",
                    certDir = certDir,
                )
            )
            append('\n')
        }
    }

    /** Renders a single site block (also shown in the aaPanel Site Config Preview). */
    fun siteBlock(
        site: JSONObject,
        wwwDir: String,
        hasFirewallSnippet: Boolean = false,
        firewallSnippetName: String = "homedroid-firewall",
        certDir: String? = null,
    ): String = buildString {
        val id = site.optString("id")
        val name = site.optString("name", id)
        val port = site.optInt("port", 8080)
        val sslMode = site.optString("sslMode", "off")
        val sslPort = site.optInt("sslPort", DEFAULT_SSL_PORT)
        val sslEmail = site.optString("sslEmail")
        val keepHttp = site.optBoolean("keepHttp", true)
        val forceHttps = site.optBoolean("forceHttps", false)
        val domains = site.optJSONArray("domains")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

        val httpAddresses = if (domains.isEmpty()) listOf(":$port") else domains.map { "http://$it:$port" }
        val httpsAddresses = if (domains.isEmpty()) listOf("https://:$sslPort") else domains.map { "https://$it:$sslPort" }

        fun appendSiteDirectives(isTlsBlock: Boolean) {
            append("\timport pidroid-site-log\n")
            if (isTlsBlock) {
                when (sslMode) {
                    "internal" -> append("\ttls internal\n")
                    "acme" -> if (sslEmail.isNotEmpty()) append("\ttls ").append(DomainsCore.quote(sslEmail)).append('\n') else append("\ttls\n")
                    "custom" -> if (certDir != null) {
                        val crt = File(certDir, "$id.crt")
                        val key = File(certDir, "$id.key")
                        if (crt.isFile && key.isFile) {
                            append("\ttls ").append(DomainsCore.quote(crt.path)).append(' ').append(DomainsCore.quote(key.path)).append('\n')
                        } else {
                            append("\ttls internal\n")
                        }
                    } else {
                        append("\ttls internal\n")
                    }
                }
            }
            if (!site.optBoolean("enabled", true)) {
                append("\trespond \"Site paused in piDroid Web Hosting\" 503\n")
                return
            }
            if (hasFirewallSnippet) append("\timport ").append(firewallSnippetName).append('\n')

            val authUser = site.optString("basicAuthUser")
            val authHash = site.optString("basicAuthHash")
            if (authUser.isNotEmpty() && authHash.isNotEmpty()) {
                append("\tbasic_auth {\n\t\t").append(authUser).append(' ').append(authHash).append("\n\t}\n")
            }
            if (site.optBoolean("compression", true)) {
                append("\tencode zstd gzip\n")
            }

            // Security, CORS, cache, and custom headers
            val headersOut = linkedMapOf<String, String>()
            if (site.optBoolean("securityHeaders", true)) {
                headersOut["X-Content-Type-Options"] = "nosniff"
                headersOut["X-Frame-Options"] = "SAMEORIGIN"
                headersOut["Referrer-Policy"] = "strict-origin-when-cross-origin"
                if (isTlsBlock) headersOut["Strict-Transport-Security"] = "max-age=31536000; includeSubDomains"
                headersOut["-Server"] = ""
            }
            if (site.optBoolean("corsEnabled", false)) {
                headersOut["Access-Control-Allow-Origin"] = "*"
                headersOut["Access-Control-Allow-Methods"] = "GET, POST, PUT, PATCH, DELETE, OPTIONS"
                headersOut["Access-Control-Allow-Headers"] = "Content-Type, Authorization, X-Requested-With"
            }
            when (site.optString("cacheControl", "off")) {
                "1h" -> headersOut["Cache-Control"] = "public, max-age=3600"
                "7d" -> headersOut["Cache-Control"] = "public, max-age=604800"
                "30d" -> headersOut["Cache-Control"] = "public, max-age=2592000"
            }
            site.optJSONObject("headers")?.let { custom ->
                for (k in custom.keys()) headersOut[k] = custom.optString(k)
            }
            if (headersOut.isNotEmpty()) {
                append("\theader {\n\t\tdefer\n")
                for ((k, v) in headersOut) {
                    append("\t\t").append(k)
                    if (!k.startsWith('-')) append(' ').append(DomainsCore.quote(v))
                    append('\n')
                }
                append("\t}\n")
            }
            if (site.optBoolean("corsEnabled", false)) {
                append("\t@cors_preflight method OPTIONS\n")
                append("\thandle @cors_preflight {\n\t\trespond 204\n\t}\n")
            }

            val type = site.optString("type", "static")
            val rootRel = site.optString("rootDir")
            val baseDir = if (rootRel.isEmpty()) wwwDir else "$wwwDir/$rootRel"
            val rewrite = site.optString("rewritePreset", "none")
            val effectiveRoot = if (usesPublicDir(rewrite) && type in setOf("static", "spa", "php")) "$baseDir/public" else baseDir
            val indexList = site.optJSONArray("indexFiles")?.let { a -> (0 until a.length()).map { a.getString(it) } }
                ?: listOf("index.html", "index.htm")

            when (type) {
                "redirect" -> {
                    val url = site.optString("redirectUrl")
                    val code = if (site.optInt("redirectCode", 301) == 302) 302 else 301
                    append("\tredir ").append(DomainsCore.quote(url)).append(' ').append(code).append('\n')
                }
                "proxy" -> {
                    val target = site.optString("proxyTarget")
                    append("\treverse_proxy ").append(target).append(" {\n")
                    append("\t\theader_up X-Real-IP {remote_host}\n")
                    append("\t}\n")
                }
                "node", "python", "go" -> {
                    val workerPort = site.optInt("phpPort", PHP_PORT_MIN)
                    append("\treverse_proxy 127.0.0.1:").append(workerPort).append(" {\n")
                    append("\t\theader_up X-Real-IP {remote_host}\n")
                    append("\t}\n")
                }
                else -> {
                    append("\troot * ").append(DomainsCore.quote(effectiveRoot)).append('\n')
                    val wpBlock = if (rewrite == "wordpress") " /wp-config.php" else ""
                    append("\t@blockedSensitive path /.env /.env.* /.htaccess /.htpasswd /.git /.git/* /composer.json /composer.lock /package.json /package-lock.json /yarn.lock *.sql *.sqlite *.db")
                    append(wpBlock).append('\n')
                    append("\trespond @blockedSensitive 403\n")
                    when {
                        type == "spa" || site.optBoolean("spaFallback", false) || rewrite == "spa" ->
                            append("\ttry_files {path} {path}.html {path}/index.html /index.html\n")
                        rewrite in setOf("wordpress", "laravel", "flarum", "php_cms") ->
                            append("\ttry_files {path} {path}/ /index.php?{query}\n")
                        rewrite == "clean_html" ->
                            append("\ttry_files {path} {path}.html {path}/index.html\n")
                    }
                    if (type == "php") {
                        val phpPort = site.optInt("phpPort", PHP_PORT_MIN)
                        append("\t@phpIndex {\n")
                        append("\t\tfile {\n")
                        append("\t\t\ttry_files {path}/index.php\n")
                        append("\t\t}\n")
                        append("\t}\n")
                        append("\trewrite @phpIndex {http.matchers.file.relative}\n")
                        append("\t@php path *.php *.php/*\n")
                        append("\thandle @php {\n")
                        append("\t\treverse_proxy 127.0.0.1:").append(phpPort).append(" {\n")
                        append("\t\t\theader_up X-Pidroid-Orig-Uri {http.request.orig_uri}\n")
                        append("\t\t}\n")
                        append("\t}\n")
                    }
                    append("\tfile_server")
                    val browse = site.optBoolean("directoryListing", false)
                    if (browse || indexList.isNotEmpty()) {
                        append(" {\n")
                        if (browse) append("\t\tbrowse\n")
                        if (indexList.isNotEmpty()) append("\t\tindex ").append(indexList.joinToString(" ")).append('\n')
                        append("\t}")
                    }
                    append('\n')
                }
            }
        }

        append("# Site: $name ($id)\n")
        if (sslMode == "off" || keepHttp || forceHttps) {
            append(httpAddresses.joinToString(", ")).append(" {\n")
            if (sslMode != "off" && forceHttps && !keepHttp) {
                append("\timport pidroid-site-log\n")
                append("\tredir https://{host}:$sslPort{uri} 301\n")
            } else {
                appendSiteDirectives(isTlsBlock = false)
            }
            append("}\n")
        }
        if (sslMode != "off") {
            append(httpsAddresses.joinToString(", ")).append(" {\n")
            appendSiteDirectives(isTlsBlock = true)
            append("}\n")
        }
    }

    /** Starter HTML or runtime app files written when a user creates a site with "Create starter files". */
    fun starterIndexHtml(name: String, hostOrPort: String): String = """<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>$name — Hosted on piDroid</title>
  <style>
    body{font-family:system-ui,-apple-system,sans-serif;background:#0f1117;color:#eef1f6;display:grid;place-items:center;min-height:100vh;margin:0;padding:24px}
    .card{max-width:520px;background:#181b24;border:1px solid #2b3040;border-radius:16px;padding:32px;box-shadow:0 16px 40px rgba(0,0,0,.35)}
    .tag{display:inline-block;padding:4px 10px;border-radius:999px;background:rgba(99,102,241,.18);color:#a5b4fc;font-size:12px;font-weight:600;margin-bottom:14px}
    h1{margin:0 0 10px;font-size:24px}
    p{color:#9ca3af;line-height:1.55;margin:0 0 16px}
    code{background:#11131a;padding:2px 6px;border-radius:6px;font-size:13px;color:#e5e7eb}
  </style>
</head>
<body>
  <div class="card">
    <span class="tag">piDroid Web Hosting · Caddy</span>
    <h1>$name is live!</h1>
    <p>This website is actively served by Caddy on <code>$hostOrPort</code>.</p>
    <p>Edit <code>index.html</code> from the piDroid Web Hosting File Editor, Files tab, or SFTP.</p>
  </div>
</body>
</html>
"""

    fun starterIndexPhp(name: String): String = """<?php
header('Content-Type: text/html; charset=utf-8');
?>
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title><?= htmlspecialchars('$name') ?> — PHP on piDroid</title>
  <style>
    body{font-family:system-ui,-apple-system,sans-serif;background:#0f1117;color:#eef1f6;display:grid;place-items:center;min-height:100vh;margin:0;padding:24px}
    .card{max-width:540px;background:#181b24;border:1px solid #2b3040;border-radius:16px;padding:32px}
    h1{margin:0 0 10px;font-size:24px}
    p{color:#9ca3af;line-height:1.55}
    code{background:#11131a;padding:2px 6px;border-radius:6px;color:#a5b4fc}
  </style>
</head>
<body>
  <div class="card">
    <h1><?= htmlspecialchars('$name') ?> (PHP <?= PHP_VERSION ?>)</h1>
    <p>Served by <strong>Caddy + PHP 8.4</strong> on piDroid. Composer dependencies are supported in this folder.</p>
    <p>Server time: <code><?= date('Y-m-d H:i:s T') ?></code></p>
  </div>
</body>
</html>
"""

    fun starterNodePackageJson(id: String): String = """{
  "name": "$id",
  "version": "1.0.0",
  "private": true,
  "scripts": {
    "start": "node server.js"
  }
}
"""

    fun starterNodeServerJs(name: String): String = """const http = require('http');
const port = Number(process.env.PORT || 3000);
const host = process.env.HOST || '127.0.0.1';
const server = http.createServer((req, res) => {
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end('<!doctype html><html><body style="font-family:system-ui;background:#0f1117;color:#eef1f6;padding:32px"><h1>${name.replace("'", "")} (Node.js ' + process.version + ')</h1><p>Served via Caddy on piDroid.</p></body></html>');
});
server.listen(port, host, () => console.log('Listening on ' + host + ':' + port));
"""

    fun starterPythonApp(name: String): String = """import os
from http.server import BaseHTTPRequestHandler, HTTPServer

PORT = int(os.environ.get("PORT", "8000"))
HOST = os.environ.get("HOST", "127.0.0.1")

class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.end_headers()
        self.wfile.write(b"<!doctype html><html><body style='font-family:system-ui;background:#0f1117;color:#eef1f6;padding:32px'><h1>${name.replace("'", "")} (Python)</h1><p>Served via Caddy on piDroid.</p></body></html>")

if __name__ == "__main__":
    HTTPServer((HOST, PORT), Handler).serve_forever()
"""

    fun starterGoMod(id: String): String = "module pidroid/$id\n\ngo 1.22\n"

    fun starterGoMain(name: String): String = """package main

import (
	"fmt"
	"net/http"
	"os"
)

func main() {
	port := os.Getenv("PORT")
	if port == "" {
		port = "8085"
	}
	http.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprint(w, "<!doctype html><html><body style='font-family:system-ui;background:#0f1117;color:#eef1f6;padding:32px'><h1>${name.replace("\"", "")} (Go)</h1><p>Served via Caddy on piDroid.</p></body></html>")
	})
	_ = http.ListenAndServe("127.0.0.1:"+port, nil)
}
"""

    fun starterPhpCmsIndex(name: String): String = """<?php
declare(strict_types=1);
header('Content-Type: text/html; charset=utf-8');
${'$'}path = parse_url(${'$'}_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH) ?: '/';
${'$'}drivers = [
    'mysql' => extension_loaded('pdo_mysql') || extension_loaded('mysqli'),
    'pgsql' => extension_loaded('pdo_pgsql') || extension_loaded('pgsql'),
    'sqlite' => extension_loaded('pdo_sqlite') || extension_loaded('sqlite3'),
    'redis' => extension_loaded('redis'),
];
?>
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title><?= htmlspecialchars('$name') ?> — PHP CMS on piDroid</title>
  <style>
    body{font-family:system-ui,-apple-system,sans-serif;background:#0f1117;color:#eef1f6;display:grid;place-items:center;min-height:100vh;margin:0;padding:24px}
    .card{max-width:580px;background:#181b24;border:1px solid #2b3040;border-radius:16px;padding:32px}
    code{background:#11131a;padding:2px 6px;border-radius:6px;color:#a5b4fc}
    .ok{color:#4ade80}.no{color:#9ca3af}
  </style>
</head>
<body>
  <div class="card">
    <h1><?= htmlspecialchars('$name') ?> · PHP CMS Front Controller</h1>
    <p>Route: <code><?= htmlspecialchars(${'$'}path) ?></code> · PHP <code><?= PHP_VERSION ?></code></p>
    <p>Database drivers:
      <?php foreach (${'$'}drivers as ${'$'}k => ${'$'}on): ?>
        <code class="<?= ${'$'}on ? 'ok' : 'no' ?>"><?= ${'$'}k ?>: <?= ${'$'}on ? 'ready' : 'off' ?></code>
      <?php endforeach; ?>
    </p>
    <p>Upload your custom PHP CMS files or edit <code>index.php</code> — pretty URLs are routed via Caddy.</p>
  </div>
</body>
</html>
"""

    fun starterNextPackageJson(id: String): String = """{
  "name": "$id",
  "version": "1.0.0",
  "private": true,
  "scripts": {
    "dev": "next dev -H 127.0.0.1",
    "build": "next build",
    "start": "next start -H 127.0.0.1"
  },
  "dependencies": {
    "next": "^15.0.0",
    "react": "^19.0.0",
    "react-dom": "^19.0.0"
  }
}
"""

    fun starterNextConfig(): String = """/** @type {import('next').NextConfig} */
const nextConfig = {};
export default nextConfig;
"""

    fun starterNextLayout(name: String): String = """export const metadata = {
  title: '$name — Next.js on piDroid',
};

export default function RootLayout({ children }) {
  return (
    <html lang="en">
      <body style={{ fontFamily: 'system-ui, sans-serif', background: '#0f1117', color: '#eef1f6', margin: 0, padding: 32 }}>
        {children}
      </body>
    </html>
  );
}
"""

    fun starterNextPage(name: String): String = """export default function HomePage() {
  return (
    <main style={{ maxWidth: 600, margin: '48px auto', background: '#181b24', border: '1px solid #2b3040', borderRadius: 16, padding: 32 }}>
      <h1>${name.replace("'", "")} (Next.js)</h1>
      <p style={{ color: '#9ca3af' }}>Run <code>npm install</code> and <code>npm run build</code> in piDroid Web Hosting to start the production Next.js server.</p>
    </main>
  );
}
"""

    fun starterReactSpaHtml(name: String, hostOrPort: String): String = """<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>$name — React / SPA on piDroid</title>
  <style>
    body{font-family:system-ui,-apple-system,sans-serif;background:#0f1117;color:#eef1f6;display:grid;place-items:center;min-height:100vh;margin:0;padding:24px}
    .card{max-width:540px;background:#181b24;border:1px solid #2b3040;border-radius:16px;padding:32px}
    code{background:#11131a;padding:2px 6px;border-radius:6px;color:#67e8f9}
  </style>
</head>
<body>
  <div class="card">
    <h1>$name (React / SPA)</h1>
    <p>Served by Caddy on <code>$hostOrPort</code> with clean URL &amp; History API fallback enabled.</p>
    <p>Current route: <code id="route">/</code></p>
    <p>Upload your built React <code>dist/</code> or <code>build/</code> bundle into this folder, or Next.js static <code>out/</code> export.</p>
  </div>
  <script>document.getElementById('route').textContent = location.pathname;</script>
</body>
</html>
"""

    fun starterReactVitePackageJson(id: String): String = """{
  "name": "$id",
  "version": "1.0.0",
  "private": true,
  "type": "module",
  "scripts": {
    "dev": "vite --host 127.0.0.1",
    "build": "vite build && cp -rf dist/. ."
  },
  "dependencies": {
    "react": "^19.0.0",
    "react-dom": "^19.0.0"
  },
  "devDependencies": {
    "@vitejs/plugin-react": "^4.3.4",
    "vite": "^6.0.0"
  }
}
"""

    fun starterReactViteConfig(): String = """import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  root: 'app',
  plugins: [react()],
  build: {
    outDir: '../dist',
    emptyOutDir: true,
  },
});
"""

    fun starterReactViteIndexHtml(name: String): String = """<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>$name — React on piDroid</title>
</head>
<body style="font-family:system-ui,-apple-system,sans-serif;background:#0f1117;color:#eef1f6;margin:0">
  <div id="root"></div>
  <script type="module" src="/main.jsx"></script>
</body>
</html>
"""

    fun starterReactViteMainJsx(): String = """import React from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';

createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);
"""

    fun starterReactViteAppJsx(name: String, hostOrPort: String): String = """export default function App() {
  return (
    <main style={{ maxWidth: 560, margin: '64px auto', background: '#181b24', border: '1px solid #2b3040', borderRadius: 16, padding: 32 }}>
      <h1>${name.replace("'", "")} (React + Vite)</h1>
      <p style={{ color: '#9ca3af', lineHeight: 1.6 }}>
        Built and served via Caddy on <code>$hostOrPort</code>. Edit <code>app/App.jsx</code> and click <b>Build</b> to redeploy.
      </p>
    </main>
  );
}
"""

    fun starterExpressPackageJson(id: String): String = """{
  "name": "$id",
  "version": "1.0.0",
  "private": true,
  "scripts": {
    "start": "node server.js"
  },
  "dependencies": {
    "express": "^4.21.0"
  }
}
"""

    fun starterExpressServerJs(name: String): String = """const express = require('express');
const app = express();
const port = Number(process.env.PORT || 3000);
const host = process.env.HOST || '127.0.0.1';

app.get('/health', (_req, res) => res.json({ ok: true, app: '${name.replace("'", "")}' }));
app.get('/', (_req, res) => {
  res.send('<!doctype html><html><body style="font-family:system-ui;background:#0f1117;color:#eef1f6;padding:32px"><h1>${name.replace("'", "")} (Express)</h1><p>Served via Caddy on piDroid. Try <a style="color:#67e8f9" href="/health">/health</a>.</p></body></html>');
});

app.listen(port, host, () => console.log('Express listening on ' + host + ':' + port));
"""

    fun starterFastApiRequirements(): String = "fastapi>=0.115.0\nuvicorn>=0.32.0\n"

    fun starterFastApiApp(name: String): String = """from fastapi import FastAPI
from fastapi.responses import HTMLResponse

app = FastAPI(title="${name.replace("\"", "")}")

@app.get("/health")
def health():
    return {"ok": True, "app": "${name.replace("\"", "")}"}

@app.get("/", response_class=HTMLResponse)
def home():
    return "<!doctype html><html><body style='font-family:system-ui;background:#0f1117;color:#eef1f6;padding:32px'><h1>${name.replace("\"", "").replace("'", "")} (FastAPI)</h1><p>Served via Caddy on piDroid. Visit <a style='color:#67e8f9' href='/docs'>/docs</a>.</p></body></html>"
"""
}
