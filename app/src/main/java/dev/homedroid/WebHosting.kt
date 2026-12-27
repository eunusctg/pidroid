package dev.homedroid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * aaPanel-style Web Hosting manager powered by Caddy, Cloudflare Tunnels, and supervised
 * multi-language workers inside Alpine (PHP 8.4, Composer, Node.js, Python, Go, Ruby, Rust, Java).
 *
 * Stores sites in `files/websites.json`, custom TLS certificates in `files/certs/`, writes
 * `etc/Caddyfile.d/homedroid-sites.caddy`, manages raw `etc/Caddyfile` edits with automatic
 * rollback on invalid syntax, and provides in-panel file editing inside `~/www`.
 */
class WebHosting(
    private val ctx: Context,
    private val paths: Paths,
    private val cfg: Config,
    private val alpine: Alpine,
    private val firewall: () -> List<FirewallCore.Rule>,
    private val accessLog: File,
    private val onEnsureDomains: () -> String?,
    private val externalDomainHosts: () -> Set<String> = { emptySet() },
) {
    private val file = File(paths.root, "websites.json")
    private val certDir = File(paths.root, "certs")
    private val managed = File(paths.etc, "Caddyfile.d/homedroid-sites.caddy")
    private val catalogApps by lazy { Apps(ctx, paths) }
    private val engines by lazy { WebEngines(ctx, paths, cfg, alpine, catalogApps) { load() } }

    @Volatile private var applyError: String? = null
    @Volatile private var cachedCaddyVer: String? = null

    private fun caddyBinaryPresent(): Boolean = File(paths.exe("caddy")).let { it.isFile && it.canExecute() }

    fun syncNow(): String? = apply()

    @Synchronized
    fun load(): MutableList<JSONObject> = try {
        val arr = JSONObject(file.readText()).getJSONArray("sites")
        (0 until arr.length()).map { arr.getJSONObject(it) }.toMutableList()
    } catch (_: Exception) {
        mutableListOf()
    }

    @Synchronized
    private fun save(list: List<JSONObject>) {
        writeDurably(file, JSONObject().put("sites", JSONArray(list)).toString(2).toByteArray())
    }

    fun workerDaemonName(id: String, type: String): String =
        if (type == "php") "php-site-$id" else "$type-site-$id"

    /** Compatibility alias kept for callers/tests. */
    fun phpWorkerSpecs(): List<Spec> = workerSpecs()

    /** Worker and alternative web engine specs for [Services.enabled]. */
    fun workerSpecs(): List<Spec> = workerSpecs { alpine.prootEnvOrNull(Jobs::line) }

    /** Worker and alternative web engine specs, resolving [lazyProotEnv] only for non-chroot commands. */
    fun workerSpecs(lazyProotEnv: () -> Map<String, String>?): List<Spec> {
        if (!alpine.installed) return emptyList()
        val engineDaemons = engines.daemonSpecs(lazyProotEnv)
        val sites = load().filter { it.optString("type") in WebHostingCore.WORKER_TYPES && it.optBoolean("enabled", true) }
        val anyWebOn = cfg.webEnabled || cfg.nginxEnabled || cfg.apacheEnabled || cfg.olsEnabled || cfg.litespeedEnabled
        if (!anyWebOn || sites.isEmpty()) return engineDaemons
        fun envFor(name: String, cmd: List<String>): Map<String, String>? {
            if (RootChrootCore.isChroot(cmd)) return emptyMap()
            return lazyProotEnv() ?: run {
                Jobs.line("Skipping $name: proot is unavailable on this device")
                null
            }
        }
        return engineDaemons + sites.mapNotNull { site ->
            val id = site.getString("id")
            val type = site.optString("type")
            val workerPort = site.optInt("phpPort", WebHostingCore.PHP_PORT_MIN)
            val rootRel = site.optString("rootDir")
            val sub = if (rootRel.isEmpty()) "/mnt/www" else "/mnt/www/$rootRel"
            File(paths.www, rootRel).mkdirs()
            val dName = workerDaemonName(id, type)

            when (type) {
                "php" -> {
                    if (!phpInstalled()) return@mapNotNull null
                    val docRoot = if (WebHostingCore.usesPublicDir(site.optString("rewritePreset"))) "$sub/public" else sub
                    val routerPath = "/tmp/pidroid-router-$id.php"
                    val cmd = alpine.daemonCommand(
                        name = dName,
                        argv = listOf(
                            "/bin/sh",
                            "-c",
                            "mkdir -p \"\$1\" /tmp && printf '%s\\n' \"\$2\" > \"\$3\" && exec php84 -d upload_max_filesize=128M -d post_max_size=128M -d memory_limit=256M -d max_execution_time=300 -S 127.0.0.1:\$4 -t \"\$1\" \"\$3\"",
                            "_",
                            docRoot,
                            PHP_ROUTER_SCRIPT,
                            routerPath,
                            workerPort.toString(),
                        ),
                        env = mapOf("PHP_CLI_SERVER_WORKERS" to "4"),
                        binds = listOf(paths.www.path to "/mnt/www"),
                    )
                    envFor(dName, cmd)?.let { Spec(dName, cmd, it) }
                }
                "node", "python", "go" -> {
                    val reqBin = if (type == "python") "python3" else type
                    if (!binaryInstalled(reqBin)) return@mapNotNull null
                    val framework = site.optString("framework")
                    val startCmd = WebHostingCore.safeStartCommand(site.optString("startCommand"), type, framework)
                        ?: return@mapNotNull null
                    val cmd = alpine.daemonCommand(
                        name = dName,
                        argv = listOf("/bin/sh", "-c", "mkdir -p \"\$1\" && cd \"\$1\" && exec /bin/sh -c \"\$2\"", "_", sub, startCmd),
                        env = mapOf(
                            "PORT" to workerPort.toString(),
                            "HOST" to "127.0.0.1",
                            "HOSTNAME" to "127.0.0.1",
                            "PYTHONUNBUFFERED" to "1",
                            "GOPATH" to "/root/go",
                            "GOCACHE" to "/tmp/go-cache",
                        ),
                        binds = listOf(paths.www.path to "/mnt/www"),
                    )
                    envFor(dName, cmd)?.let { Spec(dName, cmd, it) }
                }
                else -> null
            }
        }
    }

    fun handle(r: Request, seg: List<String>): Response = when {
        r.method == "GET" && seg.isEmpty() -> Response.json(stateJson())
        r.method == "GET" && seg == listOf("ca.crt") -> downloadLocalCa()
        r.method == "POST" && seg == listOf("caddy", "action") -> caddyAction(r.json())
        r.method == "POST" && seg == listOf("caddyfile") -> saveCaddyfile(r.json())
        r.method == "POST" && seg == listOf("caddyfile", "reset") -> resetCaddyfile()
        r.method == "POST" && seg == listOf("engine", "select") -> {
            val id = WebEnginesCore.normalizeEngine(r.json().optString("engine"))
            cfg.webEngine = id
            ServerService.reconcile(ctx)
            Response.json(JSONObject().put("ok", true).put("activeEngine", id))
        }
        r.method == "POST" && seg == listOf("engine", "action") -> {
            val body = r.json()
            val eng = WebEnginesCore.normalizeEngine(body.optString("engine"))
            if (eng == "caddy") caddyAction(body) else engines.runAction(eng, body.optString("action").trim().lowercase())
        }
        r.method == "POST" && seg == listOf("engine", "install") -> {
            val body = r.json()
            engines.installEngine(body.optString("engine"), body.optString("licenseSerial"))
        }
        r.method == "POST" && seg == listOf("engine", "port") -> {
            val body = r.json()
            val err = engines.setPort(body.optString("engine"), body.optInt("port"))
            if (err != null) Response.error(400, err)
            else {
                val eng = WebEnginesCore.normalizeEngine(body.optString("engine"))
                if (engines.isEnabled(eng)) ServerService.reconcile(ctx, setOf(WebEnginesCore.engineDaemonName(eng)))
                Response.json(JSONObject().put("ok", true))
            }
        }
        r.method == "POST" && seg == listOf("engine", "config") -> {
            val body = r.json()
            val eng = WebEnginesCore.normalizeEngine(body.optString("engine"))
            if (eng == "caddy") saveCaddyfile(body) else engines.saveConfig(eng, body.optString("content"))
        }
        r.method == "POST" && seg == listOf("stack", "install") -> {
            engines.installStack(
                stackId = r.json().optString("stack"),
                phpPkgs = PHP_PKGS,
                phpExtraPkgs = PHP_EXTRA_PKGS,
                phpInstalled = ::phpInstalled,
                composerInstalled = { binaryInstalled("composer") },
            )
        }
        r.method == "POST" && seg == listOf("tunnel") -> configureTunnel(r.json())
        r.method == "POST" && seg == listOf("php", "install") -> installRuntime(JSONObject().put("runtime", "php"))
        r.method == "POST" && seg == listOf("runtimes", "install") -> installRuntime(r.json())
        r.method == "POST" && seg == listOf("software", "install") -> oneClickInstall(r.json())
        r.method == "POST" && seg == listOf("sites") -> upsertSite(r.json())
        r.method == "POST" && seg.size == 3 && seg[0] == "sites" && seg[2] == "toggle" -> toggleSite(seg[1])
        r.method == "POST" && seg.size == 3 && seg[0] == "sites" && seg[2] == "delete" -> deleteSite(seg[1], r.json().optBoolean("deleteFiles"))
        r.method == "DELETE" && seg.size == 2 && seg[0] == "sites" -> deleteSite(seg[1], r.query["deleteFiles"] == "1")
        r.method == "GET" && seg.size == 3 && seg[0] == "sites" && seg[2] == "preview" -> previewSite(seg[1])
        r.method == "POST" && seg.size == 3 && seg[0] == "sites" && seg[2] == "cert" -> saveSiteCert(seg[1], r.json())
        r.method == "DELETE" && seg.size == 3 && seg[0] == "sites" && seg[2] == "cert" -> deleteSiteCert(seg[1])
        r.method == "POST" && seg.size == 3 && seg[0] == "sites" && seg[2] == "composer" -> runSiteTool(seg[1], "composer", r.json())
        r.method == "POST" && seg.size == 3 && seg[0] == "sites" && seg[2] == "npm" -> runSiteTool(seg[1], "npm", r.json())
        r.method == "POST" && seg.size == 3 && seg[0] == "sites" && seg[2] == "wordpress" -> runSiteTool(seg[1], "wordpress", r.json())
        r.method == "GET" && seg.size == 3 && seg[0] == "sites" && seg[2] == "files" -> siteFilesGet(seg[1], r)
        r.method == "POST" && seg.size == 3 && seg[0] == "sites" && seg[2] == "files" -> siteFilesSave(seg[1], r.json())
        r.method == "DELETE" && seg.size == 3 && seg[0] == "sites" && seg[2] == "files" -> siteFilesDelete(seg[1], r)
        else -> Response.error(404, "No such web hosting endpoint")
    }

    private fun localCaFile(): File = File(paths.home, ".local/share/caddy/pki/authorities/local/root.crt")

    private fun stateJson(): JSONObject {
        val daemons = ServerService.supervisor?.daemons.orEmpty()
        val caddyDaemon = daemons.firstOrNull { it.spec.name == "caddy" }
        val tunnelDaemon = daemons.firstOrNull { it.spec.name == "cloudflared" }
        val sites = load().map { s ->
            val id = s.optString("id")
            val type = s.optString("type", "static")
            val dName = workerDaemonName(id, type)
            val workerDaemon = daemons.firstOrNull { it.spec.name == dName }
                ?: daemons.firstOrNull { it.spec.name == "php-site-$id" }
            val workerState = workerDaemon?.state?.name?.lowercase()
                ?: if (s.optBoolean("enabled", true)) "starting" else "stopped"
            WebHostingCore.toPublicJson(
                site = s,
                wwwBaseDir = paths.www,
                workerRunning = workerDaemon?.state == Supervisor.State.RUNNING,
                certDir = certDir,
            ).apply {
                put("daemonName", workerDaemon?.spec?.name ?: dName)
                put("workerState", workerState)
                put("workerRestarts", workerDaemon?.restarts ?: 0)
            }
        }
        val (wwwBytes, wwwFiles) = dirStats(paths.www)
        val dbVersions = apkInstalledVersions(setOf("php84", "composer", "nodejs", "python3", "go", "ruby", "cargo", "openjdk21-jre-headless"))
        val phpVer = if (phpInstalled()) dbVersions["php84"] ?: "8.4" else null
        val phpExts = if (phpVer != null) installedPhpExtensions() else emptyList()
        val tunnelOn = cfg.tunnelToken.isNotEmpty() && !cfg.isDisabled("tunnel")

        val dbSummary = JSONArray()
        for (dbId in listOf("mariadb", "postgresql", "valkey", "phpmyadmin", "adminer")) {
            val app = catalogApps.catalog.firstOrNull { it.id == dbId } ?: continue
            val installed = catalogApps.isInstalled(app)
            val enabled = installed && !cfg.isDisabled(app.id)
            val d = daemons.firstOrNull { it.spec.name in app.serviceNames }
            dbSummary.put(JSONObject()
                .put("id", app.id)
                .put("name", app.name)
                .put("port", app.port)
                .put("openable", app.openable)
                .put("installed", installed)
                .put("enabled", enabled)
                .put("running", d?.state == Supervisor.State.RUNNING)
                .put("restarts", d?.restarts ?: 0)
                .put("serviceName", app.serviceNames.firstOrNull() ?: app.id)
                .put("hasConnection", installed && app.connection != null)
                .put("username", app.connection?.username ?: JSONObject.NULL)
                .put("state", d?.state?.name?.lowercase() ?: if (installed) "stopped" else "uninstalled"))
        }

        val caddyPresent = caddyBinaryPresent()
        val caddyLogTail = caddyDaemon?.log?.tail(25).orEmpty()
        val missingBinaryError = if (!caddyPresent) {
            "libcaddy.so is missing from this APK build (inaccessible or not found). Install the latest pidroid-debug.apk from GitHub Releases, or switch to Nginx / Apache / OpenLiteSpeed under Servers & Stacks."
        } else null
        val daemonError = if (missingBinaryError == null && applyError == null && caddyDaemon?.state == Supervisor.State.BACKOFF) {
            caddyLogTail.asReversed().firstOrNull { !it.startsWith("! ") && it.isNotBlank() }?.take(260)
                ?: "Caddy exited unexpectedly and is retrying. Open Caddy Logs or click Restart."
        } else null
        val effectiveCaddyError = missingBinaryError ?: applyError ?: daemonError
        val phpInstalledNow = phpVer != null
        val composerInstalledNow = binaryInstalled("composer")

        return JSONObject()
            .put("activeEngine", cfg.webEngine)
            .put("engines", engines.enginesJson(daemons, caddyPresent, effectiveCaddyError))
            .put("stacks", engines.stacksJson(phpInstalledNow, composerInstalledNow))
            .put("cpanel", WebEnginesCore.cpanelGroupsJson())
            .put("engineConfigs", engines.configsJson())
            .put("caddy", JSONObject()
                .put("enabled", cfg.webEnabled)
                .put("binaryPresent", caddyPresent)
                .put("running", caddyDaemon?.state == Supervisor.State.RUNNING)
                .put("state", if (!caddyPresent) "missing" else caddyDaemon?.state?.name?.lowercase() ?: if (cfg.webEnabled) "starting" else "stopped")
                .put("restarts", caddyDaemon?.restarts ?: 0)
                .put("port", cfg.webPort)
                .put("version", if (caddyPresent) caddyVersionCached() else "Binary missing")
                .put("caddyfilePath", paths.caddyfile.path)
                .put("managedPath", managed.path)
                .put("wwwPath", paths.www.path)
                .put("wwwBytes", wwwBytes)
                .put("wwwFiles", wwwFiles)
                .put("caReady", localCaFile().isFile)
                .put("logTail", JSONArray(caddyLogTail))
                .put("error", effectiveCaddyError ?: JSONObject.NULL))
            .put("tunnel", JSONObject()
                .put("configured", cfg.tunnelToken.isNotEmpty())
                .put("enabled", tunnelOn)
                .put("running", tunnelDaemon?.state == Supervisor.State.RUNNING)
                .put("state", tunnelDaemon?.state?.name?.lowercase() ?: if (tunnelOn) "starting" else "stopped")
                .put("restarts", tunnelDaemon?.restarts ?: 0)
                .put("serviceUrl", "http://127.0.0.1:${engines.portOf(cfg.webEngine)}"))
            .put("sites", JSONArray(sites))
            .put("softwareCatalog", WebHostingCore.softwareCatalogJson())
            .put("databases", dbSummary)
            .put("runtimes", JSONObject()
                .put("alpineInstalled", alpine.installed)
                .put("phpInstalled", phpInstalledNow)
                .put("phpVersion", phpVer ?: JSONObject.NULL)
                .put("phpExtensions", JSONArray(phpExts))
                .put("phpExtensionCount", phpExts.size)
                .put("composerInstalled", composerInstalledNow)
                .put("composerVersion", dbVersions["composer"] ?: JSONObject.NULL)
                .put("nodeInstalled", binaryInstalled("node"))
                .put("nodeVersion", dbVersions["nodejs"] ?: JSONObject.NULL)
                .put("pythonInstalled", binaryInstalled("python3"))
                .put("pythonVersion", dbVersions["python3"] ?: JSONObject.NULL)
                .put("goInstalled", binaryInstalled("go"))
                .put("goVersion", dbVersions["go"] ?: JSONObject.NULL)
                .put("rubyInstalled", binaryInstalled("ruby"))
                .put("rubyVersion", dbVersions["ruby"] ?: JSONObject.NULL)
                .put("rustInstalled", binaryInstalled("cargo"))
                .put("rustVersion", dbVersions["cargo"] ?: JSONObject.NULL)
                .put("javaInstalled", binaryInstalled("java"))
                .put("javaVersion", dbVersions["openjdk21-jre-headless"] ?: JSONObject.NULL))
            .put("caddyfile", paths.caddyfile.takeIf { it.exists() }?.readText().orEmpty())
            .put("managedSitesCaddy", managed.takeIf { it.exists() }?.readText().orEmpty())
    }

    private fun downloadLocalCa(): Response {
        val f = localCaFile()
        if (!f.isFile) return Response.error(404, "Local Root CA has not been generated yet (create an Internal CA SSL site first)")
        return Response(
            status = 200,
            body = f.readBytes(),
            contentType = "application/x-x509-ca-cert",
            headers = mapOf(
                "Content-Disposition" to "attachment; filename=\"pidroid-local-ca.crt\"",
                "Cache-Control" to "no-store",
            ),
        )
    }

    private fun configureTunnel(body: JSONObject): Response {
        val token = body.optString("token").trim()
        if (token.isNotEmpty()) cfg.tunnelToken = token
        val enabled = if (body.has("enabled")) body.optBoolean("enabled") else cfg.tunnelToken.isNotEmpty()
        if (enabled && cfg.tunnelToken.isEmpty()) {
            return Response.error(400, "Paste a Cloudflare Tunnel token first")
        }
        cfg.setDisabled("tunnel", !enabled)
        if (enabled && !cfg.webEnabled) cfg.webEnabled = true
        apply()
        ServerService.reconcile(ctx)
        return Response.json(JSONObject()
            .put("ok", true)
            .put("enabled", enabled)
            .put("configured", cfg.tunnelToken.isNotEmpty()))
    }

    private fun caddyAction(body: JSONObject): Response {
        val caddyDaemon = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == "caddy" }
        val action = body.optString("action").trim().lowercase()
        if (action != "stop" && !caddyBinaryPresent()) {
            return Response.error(409, "libcaddy.so is missing from this APK build. Download pidroid-debug.apk from GitHub Releases or switch to Nginx / Apache / OpenLiteSpeed under Servers & Stacks.")
        }
        return when (action) {
            "start" -> {
                cfg.webEnabled = true
                val err = apply()
                if (err != null) return Response.error(409, err)
                val force = if (caddyDaemon != null && caddyDaemon.state != Supervisor.State.RUNNING) setOf("caddy") else emptySet()
                ServerService.reconcile(ctx, force)
                Response.json(JSONObject().put("ok", true).put("message", "Caddy started"))
            }
            "stop" -> {
                cfg.webEnabled = false
                ServerService.reconcile(ctx)
                Response.json(JSONObject().put("ok", true).put("message", "Caddy stopped"))
            }
            "reload" -> {
                cfg.webEnabled = true
                val applyErr = apply()
                if (applyErr != null) return Response.error(409, applyErr)
                if (caddyDaemon?.state == Supervisor.State.RUNNING) {
                    val reloadErr = synchronized(CaddySync.lock) {
                        caddy(listOf("reload", "--config", paths.caddyfile.path, "--adapter", "caddyfile", "--address", CaddyConfigCore.cliAddress(paths.caddyAdminSocket.path)))
                    }
                    if (reloadErr == null) return Response.json(JSONObject().put("ok", true).put("message", "Caddy reloaded"))
                }
                val adaptErr = synchronized(CaddySync.lock) {
                    caddy(listOf("adapt", "--config", paths.caddyfile.path, "--adapter", "caddyfile"))
                }
                if (adaptErr != null) return Response.error(409, adaptErr)
                ServerService.reconcile(ctx, setOf("caddy"))
                Response.json(JSONObject().put("ok", true).put("message", "Caddy started"))
            }
            "restart" -> {
                cfg.webEnabled = true
                val applyErr = apply()
                if (applyErr != null) return Response.error(409, applyErr)
                val adaptErr = synchronized(CaddySync.lock) {
                    caddy(listOf("adapt", "--config", paths.caddyfile.path, "--adapter", "caddyfile"))
                }
                if (adaptErr != null) return Response.error(409, adaptErr)
                ServerService.reconcile(ctx, setOf("caddy"))
                Response.json(JSONObject().put("ok", true).put("message", "Caddy restarted"))
            }
            "validate" -> {
                val err = synchronized(CaddySync.lock) {
                    caddy(listOf("adapt", "--config", paths.caddyfile.path, "--adapter", "caddyfile"))
                }
                if (err != null) Response.error(409, err)
                else Response.json(JSONObject().put("ok", true).put("message", "Caddyfile syntax is valid"))
            }
            else -> Response.error(400, "Unknown action $action")
        }
    }

    private fun saveCaddyfile(body: JSONObject): Response = synchronized(this) {
        synchronized(CaddySync.lock) {
            val text = body.optString("content")
            if (text.isBlank()) return@synchronized Response.error(400, "Caddyfile cannot be empty")
            val old = paths.caddyfile.takeIf { it.exists() }?.readText().orEmpty()
            if (!writeDurably(paths.caddyfile, text.toByteArray())) return@synchronized Response.error(500, "Couldn't write Caddyfile")
            val err = loadIntoCaddy(true)
            if (err != null) {
                writeDurably(paths.caddyfile, old.toByteArray())
                return@synchronized Response.error(409, "Caddy rejected the Caddyfile: $err")
            }
            applyError = null
            Response.json(JSONObject().put("ok", true))
        }
    }

    private fun resetCaddyfile(): Response = synchronized(this) {
        synchronized(CaddySync.lock) {
            val old = paths.caddyfile.takeIf { it.exists() }?.readText().orEmpty()
            val def = DomainsCore.ensureCaddyfile(CaddyConfigCore.default(paths.caddyAdminSocket.path))
            if (!writeDurably(paths.caddyfile, def.toByteArray())) return@synchronized Response.error(500, "Couldn't reset Caddyfile")
            val err = loadIntoCaddy(true)
            if (err != null) {
                writeDurably(paths.caddyfile, old.toByteArray())
                return@synchronized Response.error(409, err)
            }
            applyError = null
            Response.json(JSONObject().put("ok", true).put("caddyfile", def))
        }
    }

    private fun installRuntime(body: JSONObject): Response {
        val target = body.optString("runtime", "php").trim().lowercase()
        val (title, shortLabel, pkgs) = when (target) {
            "php", "php-extensions" -> Triple("Installing PHP 8.4 & extensions", "PHP 8.4", PHP_PKGS)
            "composer" -> Triple("Installing PHP 8.4 & Composer", "Composer", "$PHP_PKGS composer git unzip")
            "node" -> Triple("Installing Node.js & npm", "Node.js", "nodejs npm")
            "python" -> Triple("Installing Python 3 & uv", "Python 3", "python3 py3-pip uv")
            "go" -> Triple("Installing Go toolchain", "Go", "go")
            "ruby" -> Triple("Installing Ruby & Bundler", "Ruby", "ruby ruby-bundler")
            "rust" -> Triple("Installing Rust & Cargo", "Rust", "rust cargo")
            "java" -> Triple("Installing OpenJDK 21", "Java 21", "openjdk21-jre-headless")
            "all-web" -> Triple("Installing full web runtime stack", "Web Runtimes", "$PHP_PKGS composer git unzip nodejs npm python3 py3-pip uv go")
            else -> return Response.error(400, "Unknown runtime \"$target\"")
        }
        val includeExtras = target in setOf("php", "php-extensions", "composer", "all-web")
        if (Jobs.running) return Response.error(409, "Another job is running; wait for it to finish")
        ServerService.submitJob {
            Jobs.begin(title, shortLabel)
            var error: String? = null
            try {
                if (!alpine.installed) {
                    Jobs.line("Setting up Alpine Linux…")
                    alpine.ensure(Jobs::line)
                }
                val rc = alpine.run("apk add --no-cache $pkgs", Jobs::line)
                if (rc != 0) throw IllegalStateException("apk failed with code $rc")
                if (includeExtras) {
                    val extras = PHP_EXTRA_PKGS.joinToString(" ")
                    alpine.run("for p in $extras; do apk add --no-cache \"\$p\" || echo \"Optional package \$p skipped\"; done", Jobs::line)
                }
                val phpWorkers = ServerService.supervisor?.daemons
                    ?.filter { it.spec.name.startsWith("php-site-") }
                    ?.map { it.spec.name }
                    .orEmpty()
                ServerService.reconcile(ctx, if (includeExtras) phpWorkers else emptyList())
                Jobs.line("$shortLabel installed and ready.")
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                Jobs.line("Failed: $error")
            }
            Jobs.finish(error)
        } ?: return Response.error(409, "Start the server first to install $shortLabel")
        return Response.json(JSONObject().put("ok", true))
    }

    private fun runSiteTool(id: String, tool: String, body: JSONObject): Response {
        val site = load().firstOrNull { it.optString("id") == id } ?: return Response.error(404, "Site not found")
        if (!alpine.installed && tool != "wordpress") return Response.error(409, "Install a runtime first so Alpine Linux is ready")
        val rootRel = site.optString("rootDir")
        val sub = if (rootRel.isEmpty()) "/mnt/www" else "/mnt/www/$rootRel"
        val action = body.optString("action", "install").trim().lowercase()
        val workerName = workerDaemonName(id, site.optString("type"))

        if (tool == "composer") {
            if (!binaryInstalled("composer")) return Response.error(409, "Composer is not installed yet — install it under Runtimes & Languages")
            val (label, cmd) = when (action) {
                "install" -> "Composer install" to "mkdir -p \"$sub\" && cd \"$sub\" && COMPOSER_ALLOW_SUPERUSER=1 composer install --no-interaction"
                "update" -> "Composer update" to "mkdir -p \"$sub\" && cd \"$sub\" && COMPOSER_ALLOW_SUPERUSER=1 composer update --no-interaction"
                "require" -> {
                    val pkg = WebHostingCore.validComposerPackage(body.optString("package"))
                        ?: return Response.error(400, "Enter a valid Composer package (e.g. monolog/monolog)")
                    "Composer require $pkg" to "mkdir -p \"$sub\" && cd \"$sub\" && COMPOSER_ALLOW_SUPERUSER=1 composer require --no-interaction $pkg"
                }
                "laravel-setup" -> "Create Laravel app" to
                    "if [ -f \"$sub/artisan\" ]; then echo \"Laravel is already installed here.\"; exit 1; fi; " +
                    "rm -rf \"/tmp/laravel-$id\" && COMPOSER_ALLOW_SUPERUSER=1 composer create-project --prefer-dist --no-interaction laravel/laravel \"/tmp/laravel-$id\" && " +
                    "mkdir -p \"$sub\" && (cd \"/tmp/laravel-$id\" && tar -cf - .) | (cd \"$sub\" && tar -xpf -) && rm -rf \"/tmp/laravel-$id\" && " +
                    "cd \"$sub\" && ([ -f .env ] && php84 artisan key:generate --force || true) && chmod -R u+rwX storage bootstrap/cache 2>/dev/null || true"
                "flarum-setup" -> "Create Flarum forum" to
                    "if [ -f \"$sub/flarum\" ]; then echo \"Flarum is already installed here.\"; exit 1; fi; " +
                    "rm -rf \"/tmp/flarum-$id\" && COMPOSER_ALLOW_SUPERUSER=1 composer create-project --prefer-dist --no-interaction flarum/flarum \"/tmp/flarum-$id\" && " +
                    "mkdir -p \"$sub\" && (cd \"/tmp/flarum-$id\" && tar -cf - .) | (cd \"$sub\" && tar -xpf -) && rm -rf \"/tmp/flarum-$id\" && " +
                    "cd \"$sub\" && chmod -R u+rwX storage public/assets 2>/dev/null || true"
                "artisan-migrate" -> "Laravel migrate" to
                    "[ -f \"$sub/artisan\" ] || { echo \"Laravel artisan file not found\"; exit 1; }; cd \"$sub\" && php84 artisan migrate --force"
                "flarum-migrate" -> "Flarum migrate" to
                    "[ -f \"$sub/flarum\" ] || { echo \"Flarum CLI not found\"; exit 1; }; cd \"$sub\" && php84 flarum migrate"
                "cache-clear" -> "Clear app cache" to
                    "cd \"$sub\" && if [ -f artisan ]; then php84 artisan optimize:clear; elif [ -f flarum ]; then php84 flarum cache:clear; else echo \"No Laravel or Flarum CLI found in $sub\"; exit 1; fi"
                else -> return Response.error(400, "Unknown composer action \"$action\"")
            }
            if (Jobs.running) return Response.error(409, "Another job is running; wait for it to finish")
            ServerService.submitJob {
                Jobs.begin("$label for ${site.optString("name")}", label)
                var error: String? = null
                try {
                    val rc = alpine.run(cmd, Jobs::line, binds = listOf(paths.www.path to "/mnt/www"))
                    if (rc != 0) throw IllegalStateException("$label exited with code $rc")
                    ServerService.reconcile(ctx, setOf(workerName))
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                    Jobs.line("Failed: $error")
                }
                Jobs.finish(error)
            } ?: return Response.error(409, "Start the server first")
            return Response.json(JSONObject().put("ok", true))
        }

        if (tool == "npm") {
            if (!binaryInstalled("npm")) return Response.error(409, "Node.js & npm are not installed yet — install Node.js under Runtimes & Languages")
            val (label, cmd) = when (action) {
                "install" -> "npm install" to "mkdir -p \"$sub\" && cd \"$sub\" && npm install --no-audit --no-fund"
                "ci" -> "npm ci" to "mkdir -p \"$sub\" && cd \"$sub\" && npm ci --no-audit --no-fund"
                "build" -> "npm run build" to "mkdir -p \"$sub\" && cd \"$sub\" && npm run build"
                "install-build" -> "npm install & build" to "mkdir -p \"$sub\" && cd \"$sub\" && npm install --no-audit --no-fund && npm run build"
                else -> return Response.error(400, "Unknown npm action \"$action\"")
            }
            if (Jobs.running) return Response.error(409, "Another job is running; wait for it to finish")
            ServerService.submitJob {
                Jobs.begin("$label for ${site.optString("name")}", label)
                var error: String? = null
                try {
                    val rc = alpine.run(cmd, Jobs::line, binds = listOf(paths.www.path to "/mnt/www"))
                    if (rc != 0) throw IllegalStateException("$label exited with code $rc")
                    ServerService.reconcile(ctx, setOf(workerName))
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                    Jobs.line("Failed: $error")
                }
                Jobs.finish(error)
            } ?: return Response.error(409, "Start the server first")
            return Response.json(JSONObject().put("ok", true))
        }

        if (tool == "wordpress") {
            if (Jobs.running) return Response.error(409, "Another job is running; wait for it to finish")
            ServerService.submitJob {
                Jobs.begin("Install WordPress for ${site.optString("name")}", "WordPress")
                var error: String? = null
                try {
                    if (!alpine.installed) {
                        Jobs.line("Setting up Alpine Linux…")
                        alpine.ensure(Jobs::line)
                    }
                    if (!phpInstalled()) {
                        Jobs.line("Installing PHP 8.4 & extensions…")
                        val rcPhp = alpine.run("apk add --no-cache $PHP_PKGS wget ca-certificates tar", Jobs::line)
                        if (rcPhp != 0) throw IllegalStateException("Failed to install PHP 8.4 (code $rcPhp)")
                        val extras = PHP_EXTRA_PKGS.joinToString(" ")
                        alpine.run("for p in $extras; do apk add --no-cache \"\$p\" || true; done", Jobs::line)
                    }
                    Jobs.line("Downloading latest WordPress archive…")
                    val wpCmd =
                        "mkdir -p \"$sub\" /tmp && rm -rf \"/tmp/wp-$id\" && mkdir -p \"/tmp/wp-$id\" && " +
                        "(command -v wget >/dev/null 2>&1 || apk add --no-cache wget ca-certificates tar) && " +
                        "wget -O \"/tmp/wp-$id/wp.tar.gz\" https://wordpress.org/latest.tar.gz && " +
                        "tar -xzf \"/tmp/wp-$id/wp.tar.gz\" -C \"/tmp/wp-$id\" && " +
                        "[ -f \"/tmp/wp-$id/wordpress/wp-includes/version.php\" ] && " +
                        "(cd \"/tmp/wp-$id/wordpress\" && if [ -f \"$sub/wp-config.php\" ]; then tar --exclude=wp-config.php --exclude=wp-content -cf - .; else tar -cf - .; fi) | (cd \"$sub\" && tar -xpf -) && " +
                        "rm -rf \"/tmp/wp-$id\""
                    val rc = alpine.run(wpCmd, Jobs::line, binds = listOf(paths.www.path to "/mnt/www"))
                    if (rc != 0) throw IllegalStateException("WordPress installer exited with code $rc")
                    ServerService.reconcile(ctx, setOf(workerName))
                    Jobs.line("WordPress installed! Open your site URL to complete the 1-minute setup wizard.")
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                    Jobs.line("Failed: $error")
                }
                Jobs.finish(error)
            } ?: return Response.error(409, "Start the server first")
            return Response.json(JSONObject().put("ok", true))
        }

        return Response.error(400, "Unknown tool")
    }

    private fun oneClickInstall(body: JSONObject): Response {
        val softwareId = body.optString("software").trim().lowercase()
        val preset = WebHostingCore.softwarePreset(softwareId)
            ?: return Response.error(400, "Unknown software \"$softwareId\"")
        if (Jobs.running) return Response.error(409, "Another job is running; wait for it to finish")
        if (ServerService.supervisor == null) return Response.error(409, "Start the server first to install ${preset.name}")

        val site: JSONObject = synchronized(this) {
            val list = load()
            val previous = load()
            val existingId = body.optString("siteId").trim()
            val resolved = if (existingId.isNotEmpty()) {
                val old = list.firstOrNull { it.optString("id") == existingId }
                    ?: return Response.error(404, "Site not found")
                val updated = WebHostingCore.normalizeSite(
                    input = JSONObject(old.toString())
                        .put("type", preset.siteType)
                        .put("framework", preset.framework)
                        .put("rewritePreset", preset.rewritePreset)
                        .apply {
                            if (preset.startCommand.isNotEmpty()) put("startCommand", preset.startCommand)
                        },
                    existing = list,
                    old = old,
                    defaultWebPort = cfg.webPort,
                    sshPort = cfg.sshPort,
                    hashPassword = ::hashPasswordWithCaddy,
                    externalDomainsOnDefaultPort = externalDomainHosts(),
                ).getOrElse { return Response.error(400, it.message ?: "Invalid site") }
                val idx = list.indexOfFirst { it.optString("id") == existingId }
                list[idx] = updated
                updated
            } else {
                if (list.size >= WebHostingCore.MAX_SITES) {
                    return Response.error(409, "Maximum of ${WebHostingCore.MAX_SITES} hosted sites reached")
                }
                val rawName = body.optString("name").trim()
                val siteName = if (rawName.isNotEmpty()) rawName else WebHostingCore.uniqueSiteName(preset.name, list)
                val domains = body.optString("domains").trim()
                val reqPort = body.optInt("port", 0)
                val port = when {
                    reqPort > 0 -> reqPort
                    domains.isNotEmpty() -> cfg.webPort
                    else -> WebHostingCore.nextAvailablePort(list, cfg.webPort, cfg.sshPort)
                }
                val input = JSONObject()
                    .put("name", siteName)
                    .put("type", preset.siteType)
                    .put("framework", preset.framework)
                    .put("rewritePreset", preset.rewritePreset)
                    .put("startCommand", preset.startCommand)
                    .put("domains", domains)
                    .put("port", port)
                    .put("sslMode", body.optString("sslMode", "off"))
                    .put("sslPort", body.optInt("sslPort", WebHostingCore.DEFAULT_SSL_PORT))
                    .put("keepHttp", true)
                    .put("note", "${preset.name} deployed via 1-Click Installer")
                val created = WebHostingCore.normalizeSite(
                    input = input,
                    existing = list,
                    old = null,
                    defaultWebPort = cfg.webPort,
                    sshPort = cfg.sshPort,
                    hashPassword = ::hashPasswordWithCaddy,
                    externalDomainsOnDefaultPort = externalDomainHosts(),
                ).getOrElse { return Response.error(400, it.message ?: "Invalid site settings") }
                list.add(created)
                created
            }

            scaffoldSiteFiles(resolved, createStarter = true)
            if (!cfg.webEnabled) cfg.webEnabled = true
            save(list)
            apply()?.let { err ->
                save(previous)
                apply()
                return Response.error(409, "Caddy rejected the site configuration: $err")
            }
            resolved
        }

        val id = site.getString("id")
        val siteName = site.getString("name")
        val type = site.optString("type")
        val rootRel = site.optString("rootDir")
        val sub = if (rootRel.isEmpty()) "/mnt/www" else "/mnt/www/$rootRel"
        val workerName = if (type in WebHostingCore.WORKER_TYPES) workerDaemonName(id, type) else null
        val caddyBackoff = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == "caddy" }?.state == Supervisor.State.BACKOFF

        ServerService.submitJob {
            Jobs.begin("1-Click Install: ${preset.name} ($siteName)", preset.name)
            var error: String? = null
            try {
                if (preset.id != "static") {
                    if (!alpine.installed) {
                        Jobs.line("Setting up Alpine Linux…")
                        alpine.ensure(Jobs::line)
                    }
                    when (preset.id) {
                        "wordpress", "php_cms" -> {
                            if (!phpInstalled()) {
                                Jobs.line("Installing PHP 8.4 & extensions…")
                                val rc = alpine.run("apk add --no-cache $PHP_PKGS wget ca-certificates tar", Jobs::line)
                                if (rc != 0) throw IllegalStateException("PHP 8.4 install exited with code $rc")
                                val extras = PHP_EXTRA_PKGS.joinToString(" ")
                                alpine.run("for p in $extras; do apk add --no-cache \"\$p\" || true; done", Jobs::line)
                            }
                        }
                        "laravel", "flarum" -> {
                            if (!phpInstalled() || !binaryInstalled("composer")) {
                                Jobs.line("Installing PHP 8.4, extensions & Composer…")
                                val rc = alpine.run("apk add --no-cache $PHP_PKGS composer git unzip wget ca-certificates tar", Jobs::line)
                                if (rc != 0) throw IllegalStateException("PHP/Composer install exited with code $rc")
                                val extras = PHP_EXTRA_PKGS.joinToString(" ")
                                alpine.run("for p in $extras; do apk add --no-cache \"\$p\" || true; done", Jobs::line)
                            }
                        }
                        "nextjs", "react", "express" -> {
                            if (!binaryInstalled("node") || !binaryInstalled("npm")) {
                                Jobs.line("Installing Node.js & npm…")
                                val rc = alpine.run("apk add --no-cache nodejs npm", Jobs::line)
                                if (rc != 0) throw IllegalStateException("Node.js install exited with code $rc")
                            }
                        }
                        "fastapi" -> {
                            if (!binaryInstalled("python3")) {
                                Jobs.line("Installing Python 3 & pip…")
                                val rc = alpine.run("apk add --no-cache python3 py3-pip uv", Jobs::line)
                                if (rc != 0) throw IllegalStateException("Python install exited with code $rc")
                            }
                        }
                    }

                    val installCmd = when (preset.id) {
                        "wordpress" -> {
                            Jobs.line("Downloading and installing WordPress…")
                            "mkdir -p \"$sub\" /tmp && rm -rf \"/tmp/wp-$id\" && mkdir -p \"/tmp/wp-$id\" && " +
                            "(command -v wget >/dev/null 2>&1 || apk add --no-cache wget ca-certificates tar) && " +
                            "wget -O \"/tmp/wp-$id/wp.tar.gz\" https://wordpress.org/latest.tar.gz && " +
                            "tar -xzf \"/tmp/wp-$id/wp.tar.gz\" -C \"/tmp/wp-$id\" && " +
                            "[ -f \"/tmp/wp-$id/wordpress/wp-includes/version.php\" ] && " +
                            "(cd \"/tmp/wp-$id/wordpress\" && if [ -f \"$sub/wp-config.php\" ]; then tar --exclude=wp-config.php --exclude=wp-content -cf - .; else tar -cf - .; fi) | (cd \"$sub\" && tar -xpf -) && " +
                            "rm -rf \"/tmp/wp-$id\""
                        }
                        "laravel" -> {
                            Jobs.line("Creating Laravel application with Composer…")
                            "if [ ! -f \"$sub/artisan\" ]; then " +
                            "rm -rf \"/tmp/laravel-$id\" && COMPOSER_ALLOW_SUPERUSER=1 composer create-project --prefer-dist --no-interaction laravel/laravel \"/tmp/laravel-$id\" && " +
                            "mkdir -p \"$sub\" && (cd \"/tmp/laravel-$id\" && tar -cf - .) | (cd \"$sub\" && tar -xpf -) && rm -rf \"/tmp/laravel-$id\"; " +
                            "fi && cd \"$sub\" && ([ -f .env ] && php84 artisan key:generate --force || true) && " +
                            "mkdir -p database && touch database/database.sqlite && php84 artisan migrate --force || true && " +
                            "chmod -R u+rwX storage bootstrap/cache 2>/dev/null || true"
                        }
                        "flarum" -> {
                            Jobs.line("Creating Flarum forum with Composer…")
                            "if [ ! -f \"$sub/flarum\" ]; then " +
                            "rm -rf \"/tmp/flarum-$id\" && COMPOSER_ALLOW_SUPERUSER=1 composer create-project --prefer-dist --no-interaction flarum/flarum \"/tmp/flarum-$id\" && " +
                            "mkdir -p \"$sub\" && (cd \"/tmp/flarum-$id\" && tar -cf - .) | (cd \"$sub\" && tar -xpf -) && rm -rf \"/tmp/flarum-$id\"; " +
                            "fi && cd \"$sub\" && chmod -R u+rwX storage public/assets 2>/dev/null || true"
                        }
                        "nextjs" -> {
                            Jobs.line("Installing Next.js dependencies & building production app…")
                            "cd \"$sub\" && npm install --no-audit --no-fund && npm run build"
                        }
                        "react" -> {
                            Jobs.line("Installing React + Vite dependencies & building bundle…")
                            "cd \"$sub\" && npm install --no-audit --no-fund && npm run build"
                        }
                        "express" -> {
                            Jobs.line("Installing Express dependencies…")
                            "cd \"$sub\" && npm install --no-audit --no-fund"
                        }
                        "fastapi" -> {
                            Jobs.line("Creating Python .venv & installing FastAPI + Uvicorn…")
                            "cd \"$sub\" && ([ -x .venv/bin/uvicorn ] || (python3 -m venv .venv && UV_LINK_MODE=copy ./.venv/bin/pip install --no-cache-dir -r requirements.txt))"
                        }
                        "php_cms" -> {
                            Jobs.line("Verifying PHP 8.4 CMS extensions…")
                            "php84 -m | head -n 40"
                        }
                        else -> ""
                    }
                    if (installCmd.isNotEmpty()) {
                        val rc = alpine.run(installCmd, Jobs::line, binds = listOf(paths.www.path to "/mnt/www"))
                        if (rc != 0) throw IllegalStateException("${preset.name} installer exited with code $rc")
                    }
                }

                val force = buildSet {
                    if (caddyBackoff) add("caddy")
                    if (workerName != null) add(workerName)
                }
                ServerService.reconcile(ctx, force)
                Jobs.line("${preset.name} is installed and live!")
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                Jobs.line("Failed: $error")
            }
            Jobs.finish(error)
        } ?: return Response.error(409, "Start the server first to install ${preset.name}")

        return Response.json(JSONObject()
            .put("ok", true)
            .put("site", WebHostingCore.toPublicJson(site, paths.www, false, certDir)))
    }

    private fun saveSiteCert(id: String, body: JSONObject): Response = synchronized(this) {
        val list = load()
        val idx = list.indexOfFirst { it.optString("id") == id }
        if (idx < 0) return Response.error(404, "Site not found")
        val (certPem, keyPem) = WebHostingCore.validateCustomCert(body.optString("cert"), body.optString("key"))
            .getOrElse { return Response.error(400, it.message ?: "Invalid PEM certificate or key") }

        certDir.mkdirs()
        val crtFile = File(certDir, "$id.crt")
        val keyFile = File(certDir, "$id.key")
        val oldCrt = crtFile.takeIf { it.isFile }?.readBytes()
        val oldKey = keyFile.takeIf { it.isFile }?.readBytes()

        if (!writeDurably(crtFile, certPem.toByteArray()) || !writeDurably(keyFile, keyPem.toByteArray())) {
            return Response.error(500, "Couldn't write certificate files")
        }
        keyFile.setReadable(false, false)
        keyFile.setReadable(true, true)

        val previous = load()
        val site = JSONObject(list[idx].toString())
        val updated = WebHostingCore.normalizeSite(
            input = JSONObject(site.toString())
                .put("sslMode", "custom")
                .apply {
                    if (body.has("sslPort")) put("sslPort", body.optInt("sslPort"))
                    if (body.has("keepHttp")) put("keepHttp", body.optBoolean("keepHttp"))
                    if (body.has("forceHttps")) put("forceHttps", body.optBoolean("forceHttps"))
                },
            existing = list,
            old = site,
            defaultWebPort = cfg.webPort,
            sshPort = cfg.sshPort,
            hashPassword = ::hashPasswordWithCaddy,
            externalDomainsOnDefaultPort = externalDomainHosts(),
        ).getOrElse { err ->
            restoreCertFiles(crtFile, keyFile, oldCrt, oldKey)
            return Response.error(400, err.message ?: "Invalid SSL configuration")
        }

        list[idx] = updated
        save(list)
        apply()?.let { err ->
            restoreCertFiles(crtFile, keyFile, oldCrt, oldKey)
            save(previous)
            apply()
            return Response.error(409, "Caddy rejected the certificate: $err")
        }
        Response.json(WebHostingCore.toPublicJson(updated, paths.www, false, certDir))
    }

    private fun deleteSiteCert(id: String): Response = synchronized(this) {
        val list = load()
        val idx = list.indexOfFirst { it.optString("id") == id }
        if (idx < 0) return Response.error(404, "Site not found")
        File(certDir, "$id.crt").delete()
        File(certDir, "$id.key").delete()
        val site = JSONObject(list[idx].toString())
        if (site.optString("sslMode") == "custom") {
            site.put("sslMode", "off").put("updatedAt", System.currentTimeMillis())
            list[idx] = site
            save(list)
            apply()
        }
        Response.json(WebHostingCore.toPublicJson(site, paths.www, false, certDir))
    }

    private fun restoreCertFiles(crtFile: File, keyFile: File, oldCrt: ByteArray?, oldKey: ByteArray?) {
        if (oldCrt != null) writeDurably(crtFile, oldCrt) else crtFile.delete()
        if (oldKey != null) writeDurably(keyFile, oldKey) else keyFile.delete()
    }

    private fun upsertSite(body: JSONObject): Response = synchronized(this) {
        val list = load()
        val previous = load()
        val old = body.optString("id").takeIf { it.isNotEmpty() }?.let { id -> list.firstOrNull { it.optString("id") == id } }
        if (old == null && list.size >= WebHostingCore.MAX_SITES) {
            return Response.error(409, "Maximum of ${WebHostingCore.MAX_SITES} hosted sites reached")
        }
        val site = WebHostingCore.normalizeSite(
            input = body,
            existing = list,
            old = old,
            defaultWebPort = cfg.webPort,
            sshPort = cfg.sshPort,
            hashPassword = ::hashPasswordWithCaddy,
            externalDomainsOnDefaultPort = externalDomainHosts(),
        ).getOrElse { return Response.error(400, it.message ?: "Invalid site") }

        val idx = list.indexOfFirst { it.optString("id") == site.getString("id") }
        if (idx >= 0) list[idx] = site else list.add(site)

        scaffoldSiteFiles(site, body.optBoolean("createStarter", old == null))

        // Automatically activate Caddy Web Hosting when a site is created/enabled so it's live immediately.
        val type = site.optString("type")
        val turnedOnWeb = site.optBoolean("enabled", true) && !cfg.webEnabled
        if (turnedOnWeb) cfg.webEnabled = true

        save(list)
        apply()?.let { err ->
            save(previous)
            apply()
            return Response.error(409, "Caddy rejected the site configuration: $err")
        }
        val caddyInBackoff = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == "caddy" }?.state == Supervisor.State.BACKOFF
        val workerChanged = type in WebHostingCore.WORKER_TYPES || old?.optString("type") in WebHostingCore.WORKER_TYPES
        if (turnedOnWeb || workerChanged || caddyInBackoff) {
            ServerService.reconcile(ctx, if (caddyInBackoff) setOf("caddy") else emptySet())
        }
        Response.json(WebHostingCore.toPublicJson(site, paths.www, false, certDir))
    }

    private fun scaffoldSiteFiles(site: JSONObject, createStarter: Boolean) {
        val type = site.optString("type")
        val framework = site.optString("framework")
        val rewritePreset = site.optString("rewritePreset")
        val id = site.getString("id")
        val siteName = site.getString("name")
        if (type !in setOf("static", "spa", "php", "node", "python", "go")) return

        val rootRel = site.optString("rootDir")
        val docRoot = if (rootRel.isEmpty()) paths.www else File(paths.www, rootRel)
        val targetDir = if (WebHostingCore.usesPublicDir(rewritePreset) && type in setOf("static", "spa", "php")) File(docRoot, "public") else docRoot
        targetDir.mkdirs()
        if (rewritePreset in setOf("laravel", "flarum")) {
            File(docRoot, "storage/framework/sessions").mkdirs()
            File(docRoot, "storage/framework/views").mkdirs()
            File(docRoot, "storage/framework/cache").mkdirs()
            File(docRoot, "storage/logs").mkdirs()
            File(docRoot, "bootstrap/cache").mkdirs()
        }
        if (!createStarter) return

        val domains = site.optJSONArray("domains")
        val hostOrPort = if (domains != null && domains.length() > 0) domains.getString(0) else ":${site.optInt("port")}"
        when (type) {
            "php" -> {
                val content = if (framework == "php_cms") {
                    WebHostingCore.starterPhpCmsIndex(siteName)
                } else {
                    WebHostingCore.starterIndexPhp(siteName)
                }
                File(targetDir, "index.php").let { if (!it.exists()) it.writeText(content) }
            }
            "node" -> {
                when (framework) {
                    "nextjs" -> {
                        File(docRoot, "package.json").let { if (!it.exists()) it.writeText(WebHostingCore.starterNextPackageJson(id)) }
                        File(docRoot, "next.config.mjs").let { if (!it.exists()) it.writeText(WebHostingCore.starterNextConfig()) }
                        val appDir = File(docRoot, "app").apply { mkdirs() }
                        File(appDir, "layout.js").let { if (!it.exists()) it.writeText(WebHostingCore.starterNextLayout(siteName)) }
                        File(appDir, "page.js").let { if (!it.exists()) it.writeText(WebHostingCore.starterNextPage(siteName)) }
                    }
                    "express" -> {
                        File(docRoot, "package.json").let { if (!it.exists()) it.writeText(WebHostingCore.starterExpressPackageJson(id)) }
                        File(docRoot, "server.js").let { if (!it.exists()) it.writeText(WebHostingCore.starterExpressServerJs(siteName)) }
                    }
                    else -> {
                        File(docRoot, "package.json").let { if (!it.exists()) it.writeText(WebHostingCore.starterNodePackageJson(id)) }
                        File(docRoot, "server.js").let { if (!it.exists()) it.writeText(WebHostingCore.starterNodeServerJs(siteName)) }
                    }
                }
            }
            "python" -> {
                if (framework == "fastapi") {
                    File(docRoot, "requirements.txt").let { if (!it.exists()) it.writeText(WebHostingCore.starterFastApiRequirements()) }
                    File(docRoot, "app.py").let { if (!it.exists()) it.writeText(WebHostingCore.starterFastApiApp(siteName)) }
                } else {
                    File(docRoot, "app.py").let { if (!it.exists()) it.writeText(WebHostingCore.starterPythonApp(siteName)) }
                }
            }
            "go" -> {
                File(docRoot, "go.mod").let { if (!it.exists()) it.writeText(WebHostingCore.starterGoMod(id)) }
                File(docRoot, "main.go").let { if (!it.exists()) it.writeText(WebHostingCore.starterGoMain(siteName)) }
            }
            else -> {
                if (framework == "react") {
                    File(docRoot, "package.json").let { if (!it.exists()) it.writeText(WebHostingCore.starterReactVitePackageJson(id)) }
                    File(docRoot, "vite.config.js").let { if (!it.exists()) it.writeText(WebHostingCore.starterReactViteConfig()) }
                    val appDir = File(docRoot, "app").apply { mkdirs() }
                    File(appDir, "index.html").let { if (!it.exists()) it.writeText(WebHostingCore.starterReactViteIndexHtml(siteName)) }
                    File(appDir, "main.jsx").let { if (!it.exists()) it.writeText(WebHostingCore.starterReactViteMainJsx()) }
                    File(appDir, "App.jsx").let { if (!it.exists()) it.writeText(WebHostingCore.starterReactViteAppJsx(siteName, hostOrPort)) }
                    File(targetDir, "index.html").let { if (!it.exists()) it.writeText(WebHostingCore.starterReactSpaHtml(siteName, hostOrPort)) }
                } else {
                    val html = if (type == "spa") {
                        WebHostingCore.starterReactSpaHtml(siteName, hostOrPort)
                    } else {
                        WebHostingCore.starterIndexHtml(siteName, hostOrPort)
                    }
                    File(targetDir, "index.html").let { if (!it.exists()) it.writeText(html) }
                }
            }
        }
    }

    private fun toggleSite(id: String): Response = synchronized(this) {
        val list = load()
        val idx = list.indexOfFirst { it.optString("id") == id }
        if (idx < 0) return Response.error(404, "Site not found")
        val previous = load()
        val site = JSONObject(list[idx].toString())
        val next = !site.optBoolean("enabled", true)
        site.put("enabled", next).put("updatedAt", System.currentTimeMillis())
        list[idx] = site
        if (next && !cfg.webEnabled) cfg.webEnabled = true
        save(list)
        apply()?.let { err ->
            save(previous)
            apply()
            return Response.error(409, "Caddy rejected the update: $err")
        }
        if (site.optString("type") in WebHostingCore.WORKER_TYPES) ServerService.reconcile(ctx)
        Response.json(WebHostingCore.toPublicJson(site, paths.www, false, certDir))
    }

    private fun deleteSite(id: String, deleteFiles: Boolean): Response = synchronized(this) {
        val list = load()
        val site = list.firstOrNull { it.optString("id") == id } ?: return Response.error(404, "Site not found")
        val previous = load()
        list.removeAll { it.optString("id") == id }
        save(list)
        apply()?.let { err ->
            save(previous)
            apply()
            return Response.error(409, "Caddy rejected the update: $err")
        }
        File(certDir, "$id.crt").delete()
        File(certDir, "$id.key").delete()
        if (deleteFiles) {
            val rel = site.optString("rootDir")
            if (rel.isNotEmpty()) {
                val target = File(paths.www, rel).canonicalFile
                val base = paths.www.canonicalFile
                if (target != base && target.path.startsWith(base.path + File.separator)) {
                    target.deleteRecursively()
                }
            }
        }
        if (site.optString("type") in WebHostingCore.WORKER_TYPES) ServerService.reconcile(ctx)
        Response.ok()
    }

    private fun previewSite(id: String): Response {
        val site = load().firstOrNull { it.optString("id") == id } ?: return Response.error(404, "Site not found")
        val fwRules = FirewallCore.caddyRules(firewall())
        return Response.json(JSONObject().put("caddy", WebHostingCore.siteBlock(
            site = site,
            wwwDir = paths.www.path,
            hasFirewallSnippet = fwRules != null,
            firewallSnippetName = if (fwRules != null) "pidroid-firewall" else "homedroid-firewall",
            certDir = certDir.path,
        )))
    }

    private fun resolveSiteFile(site: JSONObject, relPath: String): Pair<File, File>? {
        val rootRel = site.optString("rootDir")
        val siteRoot = (if (rootRel.isEmpty()) paths.www else File(paths.www, rootRel)).canonicalFile
        siteRoot.mkdirs()
        val clean = relPath.trim().trimStart('/')
        if ('\u0000' in clean || '\\' in clean) return null
        val candidate = if (clean.isEmpty()) siteRoot else File(siteRoot, clean).canonicalFile
        if (candidate != siteRoot && !candidate.path.startsWith(siteRoot.path + File.separator)) return null
        return siteRoot to candidate
    }

    private fun siteFilesGet(id: String, r: Request): Response {
        val site = load().firstOrNull { it.optString("id") == id } ?: return Response.error(404, "Site not found")
        val rel = r.query["path"].orEmpty()
        val (siteRoot, f) = resolveSiteFile(site, rel) ?: return Response.error(403, "Path is outside site root")
        if (r.query["read"] == "1") {
            if (!f.isFile) return Response.error(404, "File not found")
            if (f.length() > WebHostingCore.MAX_FILE_EDIT_BYTES) {
                return Response.error(413, "File is larger than 512 KB; edit it in Files or over SFTP")
            }
            return Response.json(JSONObject()
                .put("path", siteRoot.toPath().relativize(f.toPath()).toString().replace('\\', '/'))
                .put("name", f.name)
                .put("content", f.readText()))
        }
        if (!f.isDirectory) return Response.error(404, "Folder not found")
        val entries = f.listFiles().orEmpty()
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .map { child ->
                JSONObject()
                    .put("name", child.name)
                    .put("path", siteRoot.toPath().relativize(child.toPath()).toString().replace('\\', '/'))
                    .put("dir", child.isDirectory)
                    .put("size", if (child.isDirectory) 0L else child.length())
                    .put("modified", child.lastModified())
            }
        return Response.json(JSONObject()
            .put("rootDir", site.optString("rootDir"))
            .put("path", if (f == siteRoot) "" else siteRoot.toPath().relativize(f.toPath()).toString().replace('\\', '/'))
            .put("entries", JSONArray(entries)))
    }

    private fun siteFilesSave(id: String, body: JSONObject): Response {
        val site = load().firstOrNull { it.optString("id") == id } ?: return Response.error(404, "Site not found")
        val path = body.optString("path").trim()
        if (path.isEmpty()) return Response.error(400, "Enter a file path (e.g. index.html)")
        val (siteRoot, f) = resolveSiteFile(site, path) ?: return Response.error(403, "Path is outside site root")
        if (f == siteRoot || f.isDirectory) return Response.error(400, "Target is a directory")
        val content = body.optString("content")
        if (content.toByteArray().size > WebHostingCore.MAX_FILE_EDIT_BYTES) {
            return Response.error(413, "File content exceeds 512 KB limit")
        }
        f.parentFile?.mkdirs()
        if (!writeDurably(f, content.toByteArray())) return Response.error(500, "Couldn't save ${f.name}")
        return Response.json(JSONObject().put("ok", true).put("name", f.name))
    }

    private fun siteFilesDelete(id: String, r: Request): Response {
        val site = load().firstOrNull { it.optString("id") == id } ?: return Response.error(404, "Site not found")
        val path = r.query["path"].orEmpty().trim()
        if (path.isEmpty()) return Response.error(400, "File path is required")
        val (siteRoot, f) = resolveSiteFile(site, path) ?: return Response.error(403, "Path is outside site root")
        if (f == siteRoot || !f.exists()) return Response.error(404, "Not found")
        if (f.isDirectory) f.deleteRecursively() else f.delete()
        return Response.ok()
    }

    @Synchronized
    fun apply(): String? {
        onEnsureDomains()
        return synchronized(CaddySync.lock) {
            val fwRules = FirewallCore.caddyRules(firewall())
            val config = WebHostingCore.caddyConfig(
                sites = load(),
                wwwDir = paths.www.path,
                logFile = accessLog.path.takeUnless { LogStore.memoryOnly },
                hasFirewallSnippet = fwRules != null,
                firewallRules = fwRules,
                certDir = certDir.path,
            )
            val oldConfig = managed.takeIf { it.exists() }?.readText()
            val oldCaddyfile = paths.caddyfile.takeIf { it.exists() }?.readText() ?: return@synchronized "There's no Caddyfile yet"
            val caddyfile = DomainsCore.ensureCaddyfile(oldCaddyfile)
            if (config == oldConfig && caddyfile == oldCaddyfile) {
                applyError = null
                return@synchronized null
            }
            managed.parentFile?.mkdirs()
            if (!writeDurably(managed, config.toByteArray()) || !writeDurably(paths.caddyfile, caddyfile.toByteArray())) {
                return@synchronized "Couldn't write Caddy config"
            }
            runCatching { engines.syncInstalledConfigs() }
            if (!caddyBinaryPresent()) {
                val err = if (cfg.webEngine == "caddy") {
                    "libcaddy.so is missing from this APK build. Install the latest pidroid-debug.apk from GitHub Releases, or switch to Nginx / Apache / OpenLiteSpeed."
                } else null
                applyError = err
                return@synchronized null
            }
            val err = loadIntoCaddy(caddyfile != oldCaddyfile)
            if (err != null) {
                if (oldConfig != null) writeDurably(managed, oldConfig.toByteArray()) else managed.delete()
                writeDurably(paths.caddyfile, oldCaddyfile.toByteArray())
            }
            applyError = err
            err
        }
    }

    fun start() {
        Thread({ runCatching { apply() } }, "webhosting-apply").apply { isDaemon = true; start() }
    }

    private fun loadIntoCaddy(caddyfileChanged: Boolean): String? {
        val caddyDaemon = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == "caddy" }
        val running = caddyDaemon != null && caddyDaemon.state == Supervisor.State.RUNNING
        if (running && caddy(listOf("reload", "--config", paths.caddyfile.path, "--adapter", "caddyfile", "--address", CaddyConfigCore.cliAddress(paths.caddyAdminSocket.path))) == null) {
            return null
        }
        val error = caddy(listOf("adapt", "--config", paths.caddyfile.path, "--adapter", "caddyfile"))
        if (error == null && cfg.webEnabled) {
            if (running) caddyDaemon!!.restart()
            else if (caddyDaemon?.state == Supervisor.State.BACKOFF) ServerService.reconcile(ctx, setOf("caddy"))
        }
        if (caddyfileChanged && error == null) Jobs.line("Web Hosting: Caddy config updated")
        return error
    }

    private fun hashPasswordWithCaddy(plaintext: String): String {
        val pb = ProcessBuilder(listOf(paths.exe("caddy"), "hash-password", "--plaintext", plaintext))
            .directory(paths.home)
            .redirectErrorStream(true)
        pb.environment().putAll(paths.env())
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText().trim()
        if (!p.waitFor(15, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            throw IllegalStateException("caddy hash-password timed out")
        }
        if (p.exitValue() != 0 || out.isEmpty()) throw IllegalStateException("caddy hash-password failed")
        return out.lines().last { it.isNotBlank() }.trim()
    }

    private fun caddy(args: List<String>): String? = try {
        val pb = ProcessBuilder(listOf(paths.exe("caddy")) + args).directory(paths.home).redirectErrorStream(true)
        pb.environment().putAll(paths.env())
        pb.environment().putAll(CaddyConfigCore.env(paths.caddyAdminSocket.path))
        val p = pb.start()
        val out = StringBuilder()
        val reader = ProcessOutputCore.reader("wh-caddy-out", p.inputStream) {
            synchronized(out) { if (out.length < 8192) out.append(it).append('\n') }
        }
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            "Caddy took too long"
        } else {
            reader.join(1000)
            if (p.exitValue() == 0) null
            else out.lines().lastOrNull { it.isNotBlank() }?.let {
                Regex("\"msg\":\"([^\"]*)\".*\"error\":\"([^\"]*)\"").find(it)?.let { m -> "${m.groupValues[1]}: ${m.groupValues[2]}" } ?: it.take(500)
            } ?: "caddy failed"
        }
    } catch (e: Exception) {
        e.message ?: "Couldn't run caddy"
    }

    private fun caddyVersionCached(): String {
        cachedCaddyVer?.let { return it }
        return try {
            val pb = ProcessBuilder(listOf(paths.exe("caddy"), "version")).redirectErrorStream(true)
            pb.environment().putAll(paths.env())
            val p = pb.start()
            val out = p.inputStream.bufferedReader().readText().trim()
            if (p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0) {
                out.lineSequence().firstOrNull().orEmpty().ifEmpty { "Caddy v2" }.also { cachedCaddyVer = it }
            } else "Caddy v2"
        } catch (_: Exception) {
            "Caddy v2"
        }
    }

    private fun binaryInstalled(bin: String): Boolean =
        alpine.installed && (File(alpine.root, "usr/bin/$bin").exists() || File(alpine.root, "usr/local/bin/$bin").exists())

    private fun phpInstalled(): Boolean = binaryInstalled("php84")

    private fun installedPhpExtensions(): List<String> {
        if (!alpine.installed) return emptyList()
        val fromModules = File(alpine.root, "usr/lib/php84/modules").listFiles().orEmpty()
            .filter { it.isFile && it.extension == "so" }
            .map { it.nameWithoutExtension.lowercase() }
        val fromConf = File(alpine.root, "etc/php84/conf.d").listFiles().orEmpty()
            .filter { it.isFile && it.extension == "ini" }
            .map { it.nameWithoutExtension.replace(Regex("^\\d+_"), "").lowercase() }
        return (fromModules + fromConf).distinct().sorted()
    }

    private fun apkInstalledVersions(wanted: Set<String>): Map<String, String> {
        if (!alpine.installed) return emptyMap()
        val db = File(alpine.root, "lib/apk/db/installed")
        if (!db.isFile) return emptyMap()
        val out = HashMap<String, String>(wanted.size)
        var curPkg: String? = null
        try {
            db.forEachLine { line ->
                when {
                    line.isEmpty() -> curPkg = null
                    line.startsWith("P:") -> curPkg = line.substring(2).takeIf { it in wanted }
                    line.startsWith("V:") && curPkg != null -> {
                        out[curPkg!!] = line.substring(2)
                        curPkg = null
                    }
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun dirStats(root: File): Pair<Long, Int> {
        if (!root.isDirectory) return 0L to 0
        var bytes = 0L
        var count = 0
        val stack = ArrayDeque<File>().apply { add(root) }
        while (stack.isNotEmpty() && count < 10_000) {
            val cur = stack.removeFirst()
            for (f in cur.listFiles().orEmpty()) {
                if (f.isDirectory) stack.add(f)
                else {
                    bytes += f.length()
                    count++
                }
            }
        }
        return bytes to count
    }

    companion object {
        private const val PHP_PKGS =
            "php84 php84-fpm php84-cli php84-opcache php84-bcmath php84-bz2 php84-ctype php84-curl " +
                "php84-dom php84-exif php84-fileinfo php84-ftp php84-gd php84-gettext php84-gmp " +
                "php84-iconv php84-intl php84-ldap php84-mbstring php84-mysqli php84-mysqlnd " +
                "php84-openssl php84-pcntl php84-pdo php84-pdo_mysql php84-pdo_pgsql " +
                "php84-pdo_sqlite php84-pgsql php84-phar php84-posix php84-session " +
                "php84-simplexml php84-soap php84-sockets php84-sodium php84-sqlite3 php84-tidy " +
                "php84-tokenizer php84-xml php84-xmlreader php84-xmlwriter php84-xsl php84-zip"

        private const val PHP_ROUTER_SCRIPT =
            "<?php\n" +
            "if (!empty(\$_SERVER[\"HTTP_X_PIDROID_ORIG_URI\"])) { \$_SERVER[\"REQUEST_URI\"] = \$_SERVER[\"HTTP_X_PIDROID_ORIG_URI\"]; }\n" +
            "\$p = strtolower(trim(explode(\",\", \$_SERVER[\"HTTP_X_FORWARDED_PROTO\"] ?? \"\")[0]));\n" +
            "if (\$p === \"https\" || (\$_SERVER[\"HTTP_X_FORWARDED_SSL\"] ?? \"\") === \"on\") { \$_SERVER[\"HTTPS\"] = \"on\"; \$_SERVER[\"SERVER_PORT\"] = \"443\"; }\n" +
            "if (!empty(\$_SERVER[\"HTTP_X_FORWARDED_HOST\"])) { \$_SERVER[\"HTTP_HOST\"] = \$_SERVER[\"HTTP_X_FORWARDED_HOST\"]; }\n" +
            "return false;\n"

        private val PHP_EXTRA_PKGS = listOf(
            "php84-pecl-redis",
            "php84-pecl-apcu",
            "php84-pecl-imagick",
            "php84-pecl-mongodb",
        )
    }
}
