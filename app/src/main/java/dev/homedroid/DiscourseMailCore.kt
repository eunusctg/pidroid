package dev.homedroid

import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.util.Base64

/**
 * Pure validation, SSRF checks, shell/config escaping, and SMTP message formatting for Discourse
 * admin email & outgoing SMTP notifications. Zero Android imports so it is fully JVM-testable.
 */
object DiscourseMailCore {
    const val ENV_FILE = ".homedroid-mail.env"
    const val SETTINGS_FILE = ".mail-settings.json"
    const val MAX_EMAIL_LEN = 254
    const val MAX_HOST_LEN = 253
    const val MAX_FIELD_LEN = 256
    const val MAX_PASSWORD_LEN = 512

    val TLS_MODES = setOf("starttls", "tls", "none")
    val AUTH_MODES = setOf("login", "plain", "none")

    private val EMAIL_RX = Regex("^[A-Za-z0-9.!#\$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$")
    private val HOST_RX = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*$")

    data class Settings(
        val adminEmail: String = "",
        val notificationEmail: String = "",
        val publicHostname: String = "",
        val forceHttps: Boolean = true,
        val smtpAddress: String = "",
        val smtpPort: Int = 587,
        val smtpDomain: String = "",
        val smtpUsername: String = "",
        val smtpAuth: String = "login",
        val smtpTlsMode: String = "starttls",
    ) {
        val effectiveNotificationEmail: String get() = notificationEmail.ifBlank { adminEmail }
        val effectiveSmtpDomain: String
            get() = smtpDomain.ifBlank {
                effectiveNotificationEmail.substringAfter('@', "").ifBlank { publicHostname }
            }
        val smtpConfigured: Boolean get() = smtpAddress.isNotBlank() && smtpPort in 1..65535

        fun toJson(hasPassword: Boolean): JSONObject = JSONObject()
            .put("adminEmail", adminEmail)
            .put("notificationEmail", notificationEmail)
            .put("publicHostname", publicHostname)
            .put("forceHttps", forceHttps)
            .put("smtpAddress", smtpAddress)
            .put("smtpPort", smtpPort)
            .put("smtpDomain", smtpDomain)
            .put("smtpUsername", smtpUsername)
            .put("smtpAuth", smtpAuth)
            .put("smtpTlsMode", smtpTlsMode)
            .put("hasPassword", hasPassword)
            .put("smtpConfigured", smtpConfigured)
    }

    data class ParseResult(val settings: Settings, val passwordUpdate: String?, val clearPassword: Boolean)

    fun hasControlChars(s: String): Boolean = s.any { it.code < 0x20 || it.code == 0x7f }

    fun isValidEmail(raw: String): Boolean {
        val s = raw.trim()
        return s.length in 3..MAX_EMAIL_LEN && !hasControlChars(s) && EMAIL_RX.matches(s)
    }

    /** Strips optional http(s):// scheme and a single trailing slash, then validates DNS hostname or IP literal. */
    fun normalizeHostname(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("https://", ignoreCase = true)) s = s.substring(8)
        else if (s.startsWith("http://", ignoreCase = true)) s = s.substring(7)
        if (s.endsWith("/")) s = s.dropLast(1)
        if (s.startsWith("[") && s.contains("]")) {
            s = s.substring(1).substringBefore(']')
        } else if (s.count { it == ':' } == 1) {
            val port = s.substringAfter(':')
            if (port.isNotEmpty() && port.all(Char::isDigit)) s = s.substringBefore(':')
        }
        return s.trim().lowercase()
    }

    fun isValidHostname(raw: String): Boolean {
        val s = raw.trim()
        return s.length in 1..MAX_HOST_LEN && !hasControlChars(s) && HOST_RX.matches(s)
    }

    fun parseSettings(o: JSONObject, existing: Settings = Settings()): Result<ParseResult> {
        val adminEmail = o.optString("adminEmail", existing.adminEmail).trim()
        if (adminEmail.isEmpty() || !isValidEmail(adminEmail)) {
            return Result.failure(IllegalArgumentException("Enter a valid admin email address (e.g. you@example.com)"))
        }

        val notificationEmail = o.optString("notificationEmail", existing.notificationEmail).trim()
        if (notificationEmail.isNotEmpty() && !isValidEmail(notificationEmail)) {
            return Result.failure(IllegalArgumentException("Enter a valid notification 'From' email address"))
        }

        val rawPublicHost = o.optString("publicHostname", existing.publicHostname).trim()
        val publicHostname = if (rawPublicHost.isEmpty()) "" else normalizeHostname(rawPublicHost)
        if (publicHostname.isNotEmpty() && !isValidHostname(publicHostname)) {
            return Result.failure(IllegalArgumentException("Enter a valid public domain (e.g. forum.example.com)"))
        }

        val forceHttps = o.optBoolean("forceHttps", if (o.has("publicHostname")) publicHostname.isNotEmpty() else existing.forceHttps)

        val rawSmtp = o.optString("smtpAddress", existing.smtpAddress).trim()
        val smtpAddress = if (rawSmtp.isEmpty()) "" else normalizeHostname(rawSmtp)
        if (smtpAddress.isNotEmpty() && !isValidHostname(smtpAddress)) {
            return Result.failure(IllegalArgumentException("Enter a valid SMTP server hostname (e.g. smtp.gmail.com)"))
        }

        val smtpPort = if (o.has("smtpPort")) o.optInt("smtpPort", -1) else existing.smtpPort
        if (smtpPort !in 1..65535) {
            return Result.failure(IllegalArgumentException("SMTP port must be between 1 and 65535"))
        }

        val rawDomain = o.optString("smtpDomain", existing.smtpDomain).trim()
        val smtpDomain = if (rawDomain.isEmpty()) "" else normalizeHostname(rawDomain)
        if (smtpDomain.isNotEmpty() && !isValidHostname(smtpDomain)) {
            return Result.failure(IllegalArgumentException("Enter a valid SMTP domain"))
        }

        val smtpUsername = o.optString("smtpUsername", existing.smtpUsername).trim()
        if (smtpUsername.length > MAX_FIELD_LEN || hasControlChars(smtpUsername)) {
            return Result.failure(IllegalArgumentException("SMTP username contains invalid characters"))
        }

        val smtpAuth = o.optString("smtpAuth", existing.smtpAuth).trim().lowercase().ifEmpty { "login" }
        if (smtpAuth !in AUTH_MODES) {
            return Result.failure(IllegalArgumentException("SMTP auth must be login, plain, or none"))
        }

        val smtpTlsMode = o.optString("smtpTlsMode", existing.smtpTlsMode).trim().lowercase().ifEmpty { "starttls" }
        if (smtpTlsMode !in TLS_MODES) {
            return Result.failure(IllegalArgumentException("SMTP TLS mode must be starttls, tls, or none"))
        }

        val clearPassword = o.optBoolean("clearPassword", false)
        val rawPassword = if (o.has("smtpPassword")) o.optString("smtpPassword", "") else ""
        if (rawPassword.length > MAX_PASSWORD_LEN || hasControlChars(rawPassword)) {
            return Result.failure(IllegalArgumentException("SMTP password contains invalid characters"))
        }
        val passwordUpdate = when {
            clearPassword -> null
            rawPassword.isNotEmpty() -> rawPassword
            else -> null
        }

        val settings = Settings(
            adminEmail = adminEmail,
            notificationEmail = notificationEmail,
            publicHostname = publicHostname,
            forceHttps = forceHttps,
            smtpAddress = smtpAddress,
            smtpPort = smtpPort,
            smtpDomain = smtpDomain,
            smtpUsername = smtpUsername,
            smtpAuth = smtpAuth,
            smtpTlsMode = smtpTlsMode,
        )
        return Result.success(ParseResult(settings, passwordUpdate, clearPassword))
    }

    /** True when [addr] points at loopback, private, link-local, multicast, or unspecified space. */
    fun isBlockedAddress(addr: InetAddress): Boolean =
        addr.isLoopbackAddress ||
            addr.isAnyLocalAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress ||
            isUniqueLocalV6(addr.address)

    private fun isUniqueLocalV6(bytes: ByteArray): Boolean =
        bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc

    /** True when hostname itself is localhost or a blocked IP literal before DNS lookup. */
    fun isBlockedSmtpHostname(host: String): Boolean {
        val h = normalizeHostname(host)
        if (h.isEmpty() || h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal")) {
            return true
        }
        // Check literal IPv4 / IPv6 via FirewallCore without DNS.
        val ipBytes = FirewallCore.parseIp(h) ?: return false
        return try {
            isBlockedAddress(InetAddress.getByAddress(ipBytes))
        } catch (_: Exception) {
            true
        }
    }

    /** POSIX single-quote escaping; rejects null bytes. */
    fun shellQuote(value: String): String {
        require('\u0000' !in value) { "Null byte not allowed" }
        return "'" + value.replace("'", "'\\''") + "'"
    }

    /** Renders the `0600` `.homedroid-mail.env` sourced safely by Discourse's startup script. */
    fun renderEnvFile(s: Settings, password: String): String = buildString {
        append("# Managed by piDroid Dashboard (Discourse Email & Admin settings)\n")
        append("DISCOURSE_ADMIN_EMAIL=").append(shellQuote(s.adminEmail)).append('\n')
        append("DISCOURSE_NOTIFICATION_EMAIL=").append(shellQuote(s.effectiveNotificationEmail)).append('\n')
        append("DISCOURSE_PUBLIC_HOST=").append(shellQuote(s.publicHostname)).append('\n')
        append("DISCOURSE_FORCE_HTTPS=").append(shellQuote(if (s.forceHttps) "true" else "false")).append('\n')
        append("DISCOURSE_SMTP_ADDRESS=").append(shellQuote(s.smtpAddress)).append('\n')
        append("DISCOURSE_SMTP_PORT=").append(shellQuote(s.smtpPort.toString())).append('\n')
        append("DISCOURSE_SMTP_DOMAIN=").append(shellQuote(s.effectiveSmtpDomain)).append('\n')
        append("DISCOURSE_SMTP_USERNAME=").append(shellQuote(s.smtpUsername)).append('\n')
        append("DISCOURSE_SMTP_PASSWORD=").append(shellQuote(password)).append('\n')
        append("DISCOURSE_SMTP_AUTH=").append(shellQuote(s.smtpAuth)).append('\n')
        append("DISCOURSE_SMTP_TLS_MODE=").append(shellQuote(s.smtpTlsMode)).append('\n')
    }

    fun encodeAuthPlain(username: String, password: String): String =
        Base64.getEncoder().encodeToString("\u0000$username\u0000$password".toByteArray(Charsets.UTF_8))

    fun encodeBase64(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    /** Strips CR/LF from email header values to prevent SMTP header injection. */
    fun sanitizeHeader(value: String): String = value.replace(Regex("[\\r\\n\\u0000]+"), " ").trim()

    /** Builds an RFC 5322 message body with dot-stuffing for SMTP DATA. */
    fun buildMessage(from: String, to: String, subject: String, body: String, messageId: String, date: String): String {
        val cleanFrom = sanitizeHeader(from)
        val cleanTo = sanitizeHeader(to)
        val cleanSubject = sanitizeHeader(subject)
        val cleanBody = body.replace("\r\n", "\n").replace('\r', '\n').lines().joinToString("\r\n") { line ->
            if (line.startsWith(".")) ".$line" else line
        }
        return buildString {
            append("From: <").append(cleanFrom).append(">\r\n")
            append("To: <").append(cleanTo).append(">\r\n")
            append("Subject: ").append(cleanSubject).append("\r\n")
            append("Date: ").append(sanitizeHeader(date)).append("\r\n")
            append("Message-ID: <").append(sanitizeHeader(messageId)).append(">\r\n")
            append("MIME-Version: 1.0\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("\r\n")
            append(cleanBody).append("\r\n.\r\n")
        }
    }

    /** Live security hardening checklist shown in the dashboard. */
    fun securityStatus(
        passwordLen: Int,
        viewerPasswordSet: Boolean,
        firewallRuleCount: Int,
        discourseInstalled: Boolean,
        discourseSmtpReady: Boolean,
        discourseForceHttps: Boolean,
        discoursePublicHost: String,
    ): JSONObject {
        val checks = JSONArray()
        fun add(id: String, label: String, ok: Boolean, detail: String) {
            checks.put(JSONObject().put("id", id).put("label", label).put("ok", ok).put("detail", detail))
        }
        add(
            "admin_password",
            "Dashboard admin password",
            passwordLen >= 12,
            if (passwordLen >= 12) "Strong password configured with brute-force lockout (5 attempts / 15 min)."
            else "Use at least 12 characters for the dashboard password.",
        )
        add(
            "security_headers",
            "HTTP & tunnel security headers",
            true,
            "CSP, frame protection, nosniff, Referrer-Policy, Permissions-Policy, COOP, and -Server stripping are active.",
        )
        add(
            "csrf_guard",
            "CSRF & origin protection",
            true,
            "SameSite=Strict HttpOnly cookies, Sec-Fetch-Site checks, and X-Homedroid-Request header required on changes.",
        )
        add(
            "ssh_key_only",
            "SSH public-key login only",
            true,
            "Password SSH logins are disabled; only authorized keys can connect.",
        )
        add(
            "firewall",
            "IP firewall rules",
            firewallRuleCount > 0,
            if (firewallRuleCount > 0) "$firewallRuleCount allow/deny rule(s) active across dashboard and web tunnel."
            else "Optional: add IP rules in Firewall to restrict dashboard or site access.",
        )
        add(
            "viewer_role",
            "Read-only viewer separation",
            viewerPasswordSet,
            if (viewerPasswordSet) "Viewer sessions are isolated from admin controls and secret settings."
            else "Optional: set a separate read-only viewer password in Settings.",
        )
        if (discourseInstalled) {
            add(
                "discourse_smtp",
                "Discourse SMTP notifications",
                discourseSmtpReady,
                if (discourseSmtpReady) "Outgoing SMTP is configured for admin and user notifications."
                else "Configure SMTP in Discourse -> Email & Admin to send notifications.",
            )
            add(
                "discourse_https",
                "Discourse public HTTPS domain",
                discoursePublicHost.isNotBlank() && discourseForceHttps,
                if (discoursePublicHost.isNotBlank() && discourseForceHttps) "Force HTTPS enabled for $discoursePublicHost."
                else "Set your Cloudflare Tunnel domain and enable Force HTTPS in Discourse -> Email & Admin.",
            )
        }
        val passed = (0 until checks.length()).count { checks.getJSONObject(it).getBoolean("ok") }
        return JSONObject()
            .put("passed", passed)
            .put("total", checks.length())
            .put("checks", checks)
    }
}
