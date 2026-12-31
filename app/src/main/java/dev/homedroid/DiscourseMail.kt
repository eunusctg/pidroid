package dev.homedroid

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Manages Discourse admin email, public tunnel hostname, and outgoing SMTP settings from the
 * dashboard without SSH. The SMTP password is encrypted at rest in Android Keystore via
 * [SecretStore] and written with mode 0600 inside Discourse's private data folder for startup.
 */
class DiscourseMail(
    private val ctx: Context,
    private val apps: Apps,
    private val daemonState: (String) -> Supervisor.State?,
) {
    private val secrets = SecretStore(ctx.getSharedPreferences("discourse_mail", Context.MODE_PRIVATE))

    private fun app(): AppDef? = apps.catalog.firstOrNull { it.id == "discourse" && apps.isInstalled(it) }

    private fun dataRoot(app: AppDef): File = File(apps.dataDir(app), "discourse").also { it.mkdirs() }

    private fun settingsFile(app: AppDef): File = File(apps.dataDir(app).also { it.mkdirs() }, DiscourseMailCore.SETTINGS_FILE)

    private fun envFile(app: AppDef): File = File(dataRoot(app), DiscourseMailCore.ENV_FILE)

    fun load(app: AppDef? = app()): DiscourseMailCore.Settings {
        val target = app ?: return DiscourseMailCore.Settings()
        val f = settingsFile(target)
        if (!f.isFile) return DiscourseMailCore.Settings()
        return try {
            val o = JSONObject(f.readText())
            DiscourseMailCore.Settings(
                adminEmail = o.optString("adminEmail"),
                notificationEmail = o.optString("notificationEmail"),
                publicHostname = o.optString("publicHostname"),
                forceHttps = o.optBoolean("forceHttps", true),
                smtpAddress = o.optString("smtpAddress"),
                smtpPort = o.optInt("smtpPort", 587),
                smtpDomain = o.optString("smtpDomain"),
                smtpUsername = o.optString("smtpUsername"),
                smtpAuth = o.optString("smtpAuth", "login"),
                smtpTlsMode = o.optString("smtpTlsMode", "starttls"),
            )
        } catch (_: Exception) {
            DiscourseMailCore.Settings()
        }
    }

    fun hasPassword(): Boolean = !secrets.get(PASSWORD_KEY).isNullOrEmpty()

    fun isSmtpReady(): Boolean {
        val s = load()
        return s.smtpConfigured && s.adminEmail.isNotBlank() && (s.smtpAuth == "none" || hasPassword())
    }

    fun statusJson(detectedHostname: String = ""): JSONObject {
        val a = app() ?: return JSONObject().put("installed", false)
        val s = load(a)
        val running = a.serviceNames.mapNotNull(daemonState).any { it == Supervisor.State.RUNNING }
        return s.toJson(hasPassword())
            .put("installed", true)
            .put("running", running)
            .put("detectedHostname", detectedHostname)
    }

    @Synchronized fun save(r: Request): Response {
        val a = app() ?: return Response.error(404, "Discourse is not installed")
        val body = r.json()
        val current = load(a)
        val parsed = DiscourseMailCore.parseSettings(body, current).getOrElse {
            return Response.error(400, it.message ?: "Invalid email settings")
        }
        val effectivePassword = when {
            parsed.clearPassword -> ""
            parsed.passwordUpdate != null -> parsed.passwordUpdate
            else -> secrets.get(PASSWORD_KEY).orEmpty()
        }
        if (parsed.settings.smtpConfigured && parsed.settings.smtpAuth != "none" && parsed.settings.smtpUsername.isBlank()) {
            return Response.error(400, "Enter your SMTP username or switch authentication to None")
        }

        if (parsed.clearPassword) secrets.remove(PASSWORD_KEY)
        else if (parsed.passwordUpdate != null) secrets.put(PASSWORD_KEY, parsed.passwordUpdate)

        val metaFile = settingsFile(a)
        if (!writePrivate(metaFile, parsed.settings.toJson(effectivePassword.isNotEmpty()).toString(2))) {
            return Response.error(500, "Could not save Discourse email settings")
        }
        val env = envFile(a)
        if (!writePrivate(env, DiscourseMailCore.renderEnvFile(parsed.settings, effectivePassword))) {
            return Response.error(500, "Could not write Discourse mail config file")
        }

        val restartRequested = body.optBoolean("restart", true)
        val running = a.serviceNames.mapNotNull(daemonState).any { it == Supervisor.State.RUNNING }
        if (restartRequested && running) {
            ServerService.reconcile(ctx, forceRestart = setOf("discourse-server"))
        }
        return Response.json(
            parsed.settings.toJson(effectivePassword.isNotEmpty())
                .put("ok", true)
                .put("installed", true)
                .put("restarted", restartRequested && running)
        )
    }

    fun sendTest(r: Request): Response {
        val a = app() ?: return Response.error(404, "Discourse is not installed")
        val body = r.json()
        val current = load(a)
        val to = body.optString("to", current.adminEmail).trim()
        if (!DiscourseMailCore.isValidEmail(to)) {
            return Response.error(400, "Enter a valid recipient email address for the test")
        }

        val parsed = if (body.has("smtpAddress") || body.has("adminEmail")) {
            DiscourseMailCore.parseSettings(body, current).getOrElse {
                return Response.error(400, it.message ?: "Invalid SMTP settings")
            }
        } else {
            DiscourseMailCore.ParseResult(current, null, false)
        }
        val s = parsed.settings
        if (!s.smtpConfigured) return Response.error(400, "Enter an SMTP server and port first")
        val password = parsed.passwordUpdate ?: secrets.get(PASSWORD_KEY).orEmpty()
        if (s.smtpAuth != "none" && (s.smtpUsername.isBlank() || password.isBlank())) {
            return Response.error(400, "Enter your SMTP username and password (or app password)")
        }

        return try {
            sendSmtpEmail(s, password, to)
            val fromDomain = s.effectiveNotificationEmail.substringAfter('@', "").lowercase()
            val userDomain = s.smtpUsername.substringAfter('@', "").lowercase()
            val mismatchHint = if (userDomain.isNotEmpty() && fromDomain.isNotEmpty() && fromDomain != userDomain) {
                " Note: your From email ($fromDomain) differs from your SMTP login ($userDomain); some providers reject or spam-folder mismatched senders."
            } else ""
            Response.json(JSONObject().put("ok", true).put("message", "Test email sent to $to. Save & restart Discourse so its Sidekiq background mail worker sends signup/confirmation emails.$mismatchHint"))
        } catch (e: IOException) {
            Response.error(502, e.message ?: "SMTP connection failed")
        } catch (e: Exception) {
            Response.error(502, "Could not send test email: ${e.javaClass.simpleName}")
        }
    }

    private fun sendSmtpEmail(s: DiscourseMailCore.Settings, password: String, to: String) {
        val host = s.smtpAddress
        if (DiscourseMailCore.isBlockedSmtpHostname(host)) {
            throw IOException("Refusing to connect to a local or private SMTP address")
        }
        val addresses = InetAddress.getAllByName(host)
        if (addresses.isEmpty()) throw IOException("Could not resolve SMTP server $host")
        if (addresses.any(DiscourseMailCore::isBlockedAddress)) {
            throw IOException("Refusing to connect to a local or private SMTP address")
        }
        val resolved = addresses[0]

        val plain = Socket()
        plain.connect(InetSocketAddress(resolved, s.smtpPort), TIMEOUT_MS)
        plain.soTimeout = TIMEOUT_MS

        val useImplicitTls = s.smtpTlsMode == "tls"
        var socket: Socket = if (useImplicitTls) wrapTls(plain, host, s.smtpPort) else plain
        try {
            var reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            var writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))

            expect(reader, 220)
            val ehloHost = s.effectiveSmtpDomain.ifBlank { "pidroid.local" }
            val ehloLines = command(writer, reader, "EHLO $ehloHost", 250)

            if (s.smtpTlsMode == "starttls") {
                val supportsStartTls = ehloLines.any { it.contains("STARTTLS", ignoreCase = true) }
                if (!supportsStartTls) throw IOException("SMTP server did not advertise STARTTLS")
                command(writer, reader, "STARTTLS", 220)
                socket = wrapTls(socket, host, s.smtpPort)
                reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                command(writer, reader, "EHLO $ehloHost", 250)
            }

            when (s.smtpAuth) {
                "plain" -> command(writer, reader, "AUTH PLAIN ${DiscourseMailCore.encodeAuthPlain(s.smtpUsername, password)}", 235)
                "login" -> {
                    command(writer, reader, "AUTH LOGIN", 334)
                    command(writer, reader, DiscourseMailCore.encodeBase64(s.smtpUsername), 334)
                    command(writer, reader, DiscourseMailCore.encodeBase64(password), 235)
                }
                "none" -> Unit
            }

            val from = s.effectiveNotificationEmail
            command(writer, reader, "MAIL FROM:<${DiscourseMailCore.sanitizeHeader(from)}>", 250)
            command(writer, reader, "RCPT TO:<${DiscourseMailCore.sanitizeHeader(to)}>", 250, 251)
            command(writer, reader, "DATA", 354)

            val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date())
            val msgId = "${UUID.randomUUID()}@${ehloHost}"
            val payload = DiscourseMailCore.buildMessage(
                from = from,
                to = to,
                subject = "piDroid Discourse SMTP Test",
                body = "Your Discourse outgoing SMTP settings are working.\n\nServer: $host:${s.smtpPort}\nAdmin email: ${s.adminEmail}\n",
                messageId = msgId,
                date = date,
            )
            writer.write(payload)
            writer.flush()
            expect(reader, 250)
            runCatching {
                writer.write("QUIT\r\n")
                writer.flush()
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun wrapTls(base: Socket, host: String, port: Int): SSLSocket {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = factory.createSocket(base, host, port, true) as SSLSocket
        val params: SSLParameters = ssl.sslParameters
        params.endpointIdentificationAlgorithm = "HTTPS"
        params.serverNames = listOf(SNIHostName(host))
        ssl.sslParameters = params
        ssl.soTimeout = TIMEOUT_MS
        ssl.startHandshake()
        return ssl
    }

    private fun command(writer: BufferedWriter, reader: BufferedReader, line: String, vararg okCodes: Int): List<String> {
        writer.write(line)
        writer.write("\r\n")
        writer.flush()
        return expect(reader, *okCodes)
    }

    private fun expect(reader: BufferedReader, vararg okCodes: Int): List<String> {
        val lines = mutableListOf<String>()
        var code = -1
        while (true) {
            val raw = reader.readLine() ?: throw IOException("SMTP server closed connection unexpectedly")
            lines += raw
            if (raw.length >= 3 && raw[0].isDigit() && raw[1].isDigit() && raw[2].isDigit()) {
                code = raw.substring(0, 3).toInt()
                if (raw.length == 3 || raw[3] == ' ') break
            }
        }
        if (code !in okCodes) {
            val last = lines.lastOrNull().orEmpty().take(120)
            throw IOException("SMTP error ($code): $last")
        }
        return lines
    }

    private fun writePrivate(target: File, content: String): Boolean = try {
        val ok = writeDurably(target, content.toByteArray(Charsets.UTF_8))
        if (ok) {
            target.setReadable(false, false)
            target.setReadable(true, true)
            target.setWritable(false, false)
            target.setWritable(true, true)
        }
        ok
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val PASSWORD_KEY = "smtp_password"
        private const val TIMEOUT_MS = 12_000
    }
}
