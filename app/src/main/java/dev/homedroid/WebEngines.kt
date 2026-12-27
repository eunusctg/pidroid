package dev.homedroid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Manages alternative Web Server Engines (Nginx, Apache, OpenLiteSpeed, LiteSpeed Enterprise),
 * 1-Click LAMP/LEMP/OLS stack deployments, and supervised daemon specs inside Alpine/proot.
 */
class WebEngines(
    private val ctx: Context,
    private val paths: Paths,
    private val cfg: Config,
    private val alpine: Alpine,
    private val catalogApps: Apps,
    private val loadSites: () -> List<JSONObject>,
) {
    private fun nginxMainFile() = File(alpine.root, "etc/nginx/pidroid-nginx.conf")
    private fun nginxSitesFile() = File(alpine.root, "etc/nginx/http.d/pidroid-sites.conf")
    private fun apacheMainFile() = File(alpine.root, "etc/apache2/pidroid-httpd.conf")
    private fun apacheSitesFile() = File(alpine.root, "etc/apache2/conf.d/pidroid-sites.conf")
    private fun olsMainFile() = File(alpine.root, "usr/local/lsws/conf/httpd_config.conf")
    private fun olsBin() = File(alpine.root, "usr/local/lsws/bin/openlitespeed")
    private fun lswsBin() = File(alpine.root, "usr/local/lsws/bin/lshttpd")
    private fun lswsLicenseFile() = File(alpine.root, "usr/local/lsws/conf/serial.no")

    fun nginxInstalled(): Boolean =
        alpine.installed && (File(alpine.root, "usr/sbin/nginx").exists() || File(alpine.root, "usr/bin/nginx").exists())

    fun apacheInstalled(): Boolean =
        alpine.installed && (File(alpine.root, "usr/sbin/httpd").exists() || File(alpine.root, "usr/bin/httpd").exists())

    fun olsInstalled(): Boolean = alpine.installed && olsBin().exists()

    fun litespeedInstalled(): Boolean = alpine.installed && lswsBin().exists() && lswsLicenseFile().isFile

    fun isInstalled(engineId: String): Boolean = when (WebEnginesCore.normalizeEngine(engineId)) {
        "caddy" -> File(paths.exe("caddy")).let { it.isFile && it.canExecute() }
        "nginx" -> nginxInstalled()
        "apache" -> apacheInstalled()
        "openlitespeed" -> olsInstalled()
        "litespeed" -> litespeedInstalled()
        else -> false
    }

    fun isEnabled(engineId: String): Boolean = when (WebEnginesCore.normalizeEngine(engineId)) {
        "caddy" -> cfg.webEnabled
        "nginx" -> cfg.nginxEnabled
        "apache" -> cfg.apacheEnabled
        "openlitespeed" -> cfg.olsEnabled
        "litespeed" -> cfg.litespeedEnabled
        else -> false
    }

    fun setEnabled(engineId: String, enabled: Boolean) {
        when (WebEnginesCore.normalizeEngine(engineId)) {
            "caddy" -> cfg.webEnabled = enabled
            "nginx" -> cfg.nginxEnabled = enabled
            "apache" -> cfg.apacheEnabled = enabled
            "openlitespeed" -> cfg.olsEnabled = enabled
            "litespeed" -> cfg.litespeedEnabled = enabled
        }
    }

    fun portOf(engineId: String): Int = when (WebEnginesCore.normalizeEngine(engineId)) {
        "caddy" -> cfg.webPort
        "nginx" -> cfg.nginxPort
        "apache" -> cfg.apachePort
        "openlitespeed" -> cfg.olsPort
        "litespeed" -> cfg.litespeedPort
        else -> cfg.webPort
    }

    fun setPort(engineId: String, port: Int): String? {
        if (!WebEnginesCore.validEnginePort(port, cfg.sshPort)) {
            return "Choose a port between 1024 and 65535 that piDroid does not reserve"
        }
        return when (WebEnginesCore.normalizeEngine(engineId)) {
            "caddy" -> "Caddy's default HTTP port is fixed at ${cfg.webPort}; use Nginx, Apache, or OpenLiteSpeed for custom engine ports."
            "nginx" -> { cfg.nginxPort = port; syncInstalledConfigs(); null }
            "apache" -> { cfg.apachePort = port; syncInstalledConfigs(); null }
            "openlitespeed" -> { cfg.olsPort = port; syncInstalledConfigs(); null }
            "litespeed" -> { cfg.litespeedPort = port; null }
            else -> "Unknown engine"
        }
    }

    /** Writes generated configs for every installed alternative web server inside Alpine. */
    fun syncInstalledConfigs() {
        if (!alpine.installed) return
        val sites = loadSites()
        if (nginxInstalled()) {
            val nginxMain = nginxMainFile()
            if (!nginxMain.isFile) {
                nginxMain.parentFile?.mkdirs()
                writeDurably(nginxMain, WebEnginesCore.nginxMainConfig(cfg.nginxPort).toByteArray())
            } else {
                // Keep default listen port updated in managed header block without clobbering custom directives.
                val cur = runCatching { nginxMain.readText() }.getOrNull().orEmpty()
                if (cur.startsWith("# Managed by piDroid Web Hosting (Nginx / LEMP).")) {
                    writeDurably(nginxMain, WebEnginesCore.nginxMainConfig(cfg.nginxPort).toByteArray())
                }
            }
            nginxSitesFile().parentFile?.mkdirs()
            writeDurably(nginxSitesFile(), WebEnginesCore.nginxSitesConfig(sites, "/mnt/www", cfg.nginxPort).toByteArray())
        }
        if (apacheInstalled()) {
            val extraPorts = sites
                .filter { it.optJSONArray("domains")?.let { d -> d.length() == 0 } ?: true }
                .map { it.optInt("port", cfg.apachePort) }
                .filter { it != WebEnginesCore.DEFAULT_CADDY_PORT && it != cfg.apachePort && WebEnginesCore.validEnginePort(it, cfg.sshPort) }
                .toSet()
            apacheMainFile().parentFile?.mkdirs()
            val cur = runCatching { apacheMainFile().readText() }.getOrNull().orEmpty()
            if (!apacheMainFile().isFile || cur.startsWith("# Managed by piDroid Web Hosting (Apache / LAMP).")) {
                writeDurably(apacheMainFile(), WebEnginesCore.apacheMainConfig(cfg.apachePort, extraPorts = extraPorts).toByteArray())
            }
            apacheSitesFile().parentFile?.mkdirs()
            writeDurably(apacheSitesFile(), WebEnginesCore.apacheSitesConfig(sites, "/mnt/www", cfg.apachePort).toByteArray())
        }
        if (olsInstalled()) {
            olsMainFile().parentFile?.mkdirs()
            writeDurably(olsMainFile(), WebEnginesCore.openLiteSpeedConfig(sites, cfg.olsPort, WebEnginesCore.DEFAULT_OLS_ADMIN_PORT, "/mnt/www").toByteArray())
            for (site in sites) {
                val id = site.optString("id")
                val vFile = File(alpine.root, "usr/local/lsws/conf/vhosts/$id/vhconf.conf")
                vFile.parentFile?.mkdirs()
                writeDurably(vFile, WebEnginesCore.openLiteSpeedVhostConfig(site, "/mnt/www").toByteArray())
            }
        }
    }

    /** Returns supervised daemon [Spec]s for enabled & installed alternative web servers. */
    fun daemonSpecs(procEnv: Map<String, String>): List<Spec> = daemonSpecs { procEnv }

    /** Returns supervised daemon [Spec]s, resolving [lazyProotEnv] only for non-chroot commands. */
    fun daemonSpecs(lazyProotEnv: () -> Map<String, String>?): List<Spec> = buildList {
        if (!alpine.installed) return@buildList
        fun envFor(name: String, cmd: List<String>): Map<String, String>? {
            if (RootChrootCore.isChroot(cmd)) return emptyMap()
            return lazyProotEnv() ?: run {
                Jobs.line("Skipping $name: proot is unavailable on this device")
                null
            }
        }
        if (cfg.nginxEnabled && nginxInstalled()) {
            syncInstalledConfigs()
            val name = WebEnginesCore.engineDaemonName("nginx")
            val cmd = alpine.daemonCommand(
                name = name,
                argv = listOf(
                    "/bin/sh", "-c",
                    "mkdir -p /tmp/nginx_body /tmp/nginx_proxy /tmp/nginx_fastcgi /tmp/nginx_uwsgi /tmp/nginx_scgi /run/nginx && exec nginx -c /etc/nginx/pidroid-nginx.conf -g 'daemon off;'"
                ),
                binds = listOf(paths.www.path to "/mnt/www"),
            )
            envFor(name, cmd)?.let { add(Spec(name, cmd, it)) }
        }
        if (cfg.apacheEnabled && apacheInstalled()) {
            syncInstalledConfigs()
            val name = WebEnginesCore.engineDaemonName("apache")
            val cmd = alpine.daemonCommand(
                name = name,
                argv = listOf(
                    "/bin/sh", "-c",
                    "mkdir -p /tmp/apache-run /run/apache2 && rm -f /tmp/httpd.pid && exec httpd -f /etc/apache2/pidroid-httpd.conf -DFOREGROUND"
                ),
                binds = listOf(paths.www.path to "/mnt/www"),
            )
            envFor(name, cmd)?.let { add(Spec(name, cmd, it)) }
        }
        if (cfg.olsEnabled && olsInstalled()) {
            syncInstalledConfigs()
            val name = WebEnginesCore.engineDaemonName("openlitespeed")
            val cmd = alpine.daemonCommand(
                name = name,
                argv = listOf(
                    "/bin/sh", "-c",
                    "mkdir -p /usr/local/lsws/logs /tmp/lshttpd && exec /usr/local/lsws/bin/openlitespeed -d"
                ),
                binds = listOf(paths.www.path to "/mnt/www"),
            )
            envFor(name, cmd)?.let { add(Spec(name, cmd, it)) }
        }
        if (cfg.litespeedEnabled && litespeedInstalled()) {
            val name = WebEnginesCore.engineDaemonName("litespeed")
            val cmd = alpine.daemonCommand(
                name = name,
                argv = listOf(
                    "/bin/sh", "-c",
                    "mkdir -p /usr/local/lsws/logs /tmp/lshttpd && exec /usr/local/lsws/bin/lshttpd -d"
                ),
                binds = listOf(paths.www.path to "/mnt/www"),
            )
            envFor(name, cmd)?.let { add(Spec(name, cmd, it)) }
        }
    }

    fun enginesJson(daemons: List<Supervisor.Daemon>, caddyBinaryPresent: Boolean, caddyError: String?): JSONArray = JSONArray().apply {
        for (def in WebEnginesCore.ENGINES) {
            val dName = WebEnginesCore.engineDaemonName(def.id)
            val d = daemons.firstOrNull { it.spec.name == dName }
            val installed = if (def.id == "caddy") caddyBinaryPresent else isInstalled(def.id)
            val enabled = isEnabled(def.id)
            val running = d?.state == Supervisor.State.RUNNING
            val state = when {
                !installed -> "uninstalled"
                running -> "running"
                d?.state == Supervisor.State.BACKOFF -> "backoff"
                enabled -> d?.state?.name?.lowercase() ?: "starting"
                else -> "stopped"
            }
            val tail = d?.log?.tail(12).orEmpty()
            val err = when {
                def.id == "caddy" -> caddyError
                d?.state == Supervisor.State.BACKOFF -> tail.asReversed().firstOrNull { !it.startsWith("! ") && it.isNotBlank() }?.take(260)
                    ?: "${def.name} exited unexpectedly. Open Logs to inspect."
                else -> null
            }
            put(
                JSONObject()
                    .put("id", def.id)
                    .put("name", def.name)
                    .put("shortName", def.shortName)
                    .put("description", def.description)
                    .put("packageHint", def.packageHint)
                    .put("installMode", def.installMode)
                    .put("port", portOf(def.id))
                    .put("adminPort", def.adminPort ?: JSONObject.NULL)
                    .put("active", cfg.webEngine == def.id)
                    .put("installed", installed)
                    .put("enabled", enabled)
                    .put("running", running)
                    .put("state", state)
                    .put("restarts", d?.restarts ?: 0)
                    .put("daemonName", dName)
                    .put("logTail", JSONArray(tail))
                    .put("error", err ?: JSONObject.NULL)
                    .put("licenseConfigured", def.id == "litespeed" && cfg.litespeedSerial.isNotEmpty())
            )
        }
    }

    fun stacksJson(phpInstalled: Boolean, composerInstalled: Boolean): JSONArray = JSONArray().apply {
        val maria = catalogApps.catalog.firstOrNull { it.id == "mariadb" }
        val mariaInstalled = maria?.let { catalogApps.isInstalled(it) } ?: false
        for (s in WebEnginesCore.STACKS) {
            val engInstalled = isInstalled(s.engineId)
            val ready = engInstalled && phpInstalled && composerInstalled && mariaInstalled
            put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("shortName", s.shortName)
                    .put("engineId", s.engineId)
                    .put("components", JSONArray(s.components))
                    .put("description", s.description)
                    .put("engineInstalled", engInstalled)
                    .put("phpInstalled", phpInstalled)
                    .put("composerInstalled", composerInstalled)
                    .put("mariadbInstalled", mariaInstalled)
                    .put("ready", ready)
            )
        }
    }

    fun configsJson(): JSONObject = JSONObject()
        .put("nginx", nginxMainFile().takeIf { it.isFile }?.readText().orEmpty())
        .put("nginxPath", nginxMainFile().path)
        .put("nginxSites", nginxSitesFile().takeIf { it.isFile }?.readText().orEmpty())
        .put("apache", apacheMainFile().takeIf { it.isFile }?.readText().orEmpty())
        .put("apachePath", apacheMainFile().path)
        .put("apacheSites", apacheSitesFile().takeIf { it.isFile }?.readText().orEmpty())
        .put("openlitespeed", olsMainFile().takeIf { it.isFile }?.readText().orEmpty())
        .put("openlitespeedPath", olsMainFile().path)

    fun saveConfig(engineId: String, content: String): Response {
        val eng = WebEnginesCore.normalizeEngine(engineId)
        if (content.isBlank()) return Response.error(400, "Configuration cannot be empty")
        if (!isInstalled(eng)) return Response.error(409, "$eng is not installed yet")
        val target = when (eng) {
            "nginx" -> nginxMainFile()
            "apache" -> apacheMainFile()
            "openlitespeed" -> olsMainFile()
            else -> return Response.error(400, "Use the Caddyfile editor for Caddy")
        }
        val old = target.takeIf { it.isFile }?.readText()
        target.parentFile?.mkdirs()
        if (!writeDurably(target, content.toByteArray())) return Response.error(500, "Couldn't write config file")
        val err = validateEngine(eng)
        if (err != null) {
            if (old != null) writeDurably(target, old.toByteArray()) else target.delete()
            return Response.error(409, "$eng rejected the configuration: $err")
        }
        if (isEnabled(eng)) ServerService.reconcile(ctx, setOf(WebEnginesCore.engineDaemonName(eng)))
        return Response.json(JSONObject().put("ok", true))
    }

    fun validateEngine(engineId: String): String? {
        if (!alpine.installed) return "Alpine Linux is not installed"
        val eng = WebEnginesCore.normalizeEngine(engineId)
        val cmd = when (eng) {
            "nginx" -> "mkdir -p /tmp/nginx_body /tmp/nginx_proxy /tmp/nginx_fastcgi /tmp/nginx_uwsgi /tmp/nginx_scgi /run/nginx && nginx -t -c /etc/nginx/pidroid-nginx.conf"
            "apache" -> "mkdir -p /tmp/apache-run /run/apache2 && httpd -t -f /etc/apache2/pidroid-httpd.conf"
            "openlitespeed" -> "/usr/local/lsws/bin/openlitespeed -t"
            else -> return null
        }
        val lines = mutableListOf<String>()
        val rc = alpine.run(cmd, { line -> if (lines.size < 40) lines.add(line) }, binds = listOf(paths.www.path to "/mnt/www"))
        return if (rc == 0) null else lines.takeLast(8).joinToString("\n").ifBlank { "$eng syntax check exited with code $rc" }
    }

    fun runAction(engineId: String, action: String): Response {
        val eng = WebEnginesCore.normalizeEngine(engineId)
        val def = WebEnginesCore.engineDef(eng) ?: return Response.error(400, "Unknown engine")
        if (eng == "caddy") return Response.error(400, "Use caddy/action for Caddy")
        if (action == "stop") {
            setEnabled(eng, false)
            ServerService.reconcile(ctx)
            return Response.json(JSONObject().put("ok", true).put("message", "${def.shortName} stopped"))
        }
        if (!isInstalled(eng)) return Response.error(409, "${def.name} is not installed yet. Click Install first.")
        syncInstalledConfigs()
        val dName = WebEnginesCore.engineDaemonName(eng)
        return when (action) {
            "validate" -> {
                val err = validateEngine(eng)
                if (err != null) Response.error(409, err)
                else Response.json(JSONObject().put("ok", true).put("message", "${def.shortName} config is valid"))
            }
            "start" -> {
                setEnabled(eng, true)
                ServerService.reconcile(ctx, setOf(dName))
                Response.json(JSONObject().put("ok", true).put("message", "${def.shortName} started on port ${portOf(eng)}"))
            }
            "reload" -> {
                val err = validateEngine(eng)
                if (err != null) return Response.error(409, err)
                setEnabled(eng, true)
                val reloadCmd = when (eng) {
                    "nginx" -> "nginx -s reload -c /etc/nginx/pidroid-nginx.conf"
                    "apache" -> "httpd -k graceful -f /etc/apache2/pidroid-httpd.conf"
                    else -> null
                }
                val running = ServerService.supervisor?.daemons?.firstOrNull { it.spec.name == dName }?.state == Supervisor.State.RUNNING
                if (running && reloadCmd != null) {
                    val rc = alpine.run(reloadCmd, {}, binds = listOf(paths.www.path to "/mnt/www"))
                    if (rc == 0) return Response.json(JSONObject().put("ok", true).put("message", "${def.shortName} reloaded"))
                }
                ServerService.reconcile(ctx, setOf(dName))
                Response.json(JSONObject().put("ok", true).put("message", "${def.shortName} restarted"))
            }
            "restart" -> {
                val err = validateEngine(eng)
                if (err != null) return Response.error(409, err)
                setEnabled(eng, true)
                ServerService.reconcile(ctx, setOf(dName))
                Response.json(JSONObject().put("ok", true).put("message", "${def.shortName} restarted"))
            }
            else -> Response.error(400, "Unknown action \"$action\"")
        }
    }

    fun installEngine(engineId: String, licenseSerial: String = ""): Response {
        val eng = WebEnginesCore.normalizeEngine(engineId)
        val def = WebEnginesCore.engineDef(eng) ?: return Response.error(400, "Unknown engine")
        if (eng == "caddy") {
            return if (isInstalled("caddy")) Response.json(JSONObject().put("ok", true).put("message", "Caddy is built in"))
            else Response.error(409, "libcaddy.so is missing from this APK build. Download the full pidroid-debug.apk from GitHub Releases.")
        }
        if (eng == "litespeed") {
            val serial = licenseSerial.trim()
            if (serial.isEmpty()) {
                return Response.error(400, "LiteSpeed Enterprise requires a commercial license serial from litespeedtech.com. Install OpenLiteSpeed for free instead.")
            }
            cfg.litespeedSerial = serial
            return Response.json(JSONObject().put("ok", true).put("message", "License serial saved securely. LiteSpeed Enterprise requires a glibc/x86_64 official installer; OpenLiteSpeed is recommended on Android."))
        }
        if (Jobs.running) return Response.error(409, "Another job is running; wait for it to finish")
        ServerService.submitJob {
            Jobs.begin("Installing ${def.name}", def.shortName)
            var error: String? = null
            try {
                installEngineSync(eng)
                cfg.webEngine = eng
                setEnabled(eng, true)
                ServerService.reconcile(ctx, setOf(WebEnginesCore.engineDaemonName(eng)))
                Jobs.line("${def.name} is installed and listening on port ${portOf(eng)}.")
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                Jobs.line("Failed: $error")
            }
            Jobs.finish(error)
        } ?: return Response.error(409, "Start the server first to install ${def.name}")
        return Response.json(JSONObject().put("ok", true))
    }

    fun installEngineSync(eng: String) {
        if (!alpine.installed) {
            Jobs.line("Setting up Alpine Linux…")
            alpine.ensure(Jobs::line)
        }
        when (eng) {
            "nginx" -> {
                Jobs.line("Installing Nginx via Alpine apk…")
                val rc = alpine.run("apk add --no-cache nginx", Jobs::line)
                if (rc != 0) throw IllegalStateException("Nginx install failed (exit $rc)")
                syncInstalledConfigs()
                validateEngine("nginx")?.let { throw IllegalStateException("Nginx config check failed: $it") }
            }
            "apache" -> {
                Jobs.line("Installing Apache HTTP Server (httpd) via Alpine apk…")
                val rc = alpine.run("apk add --no-cache apache2 apache2-proxy apache2-utils apache2-ssl apache2-http2", Jobs::line)
                if (rc != 0) throw IllegalStateException("Apache install failed (exit $rc)")
                syncInstalledConfigs()
                validateEngine("apache")?.let { throw IllegalStateException("Apache config check failed: $it") }
            }
            "openlitespeed" -> {
                val arch = WebEnginesCore.olsArchName(paths.libDir.path)
                Jobs.line("Installing OpenLiteSpeed compatibility packages (gcompat, libstdc++)…")
                val depRc = alpine.run("apk add --no-cache gcompat libstdc++ libgcc bash curl wget tar ca-certificates openssl", Jobs::line)
                if (depRc != 0) throw IllegalStateException("Failed to install OpenLiteSpeed prerequisites (exit $depRc)")
                val url = "https://github.com/litespeedtech/openlitespeed/releases/latest/download/openlitespeed-$arch-linux.tgz"
                Jobs.line("Downloading official OpenLiteSpeed ($arch) from GitHub…")
                val script =
                    "rm -rf /tmp/ols-install && mkdir -p /tmp/ols-install /usr/local/lsws && " +
                    "curl -fSL -o /tmp/ols-install/ols.tgz \"$url\" && " +
                    "tar -xzf /tmp/ols-install/ols.tgz -C /tmp/ols-install && " +
                    "cd /tmp/ols-install/openlitespeed && " +
                    "if [ -x ./install.sh ]; then ./install.sh --quiet || true; fi && " +
                    "if [ ! -x /usr/local/lsws/bin/openlitespeed ]; then " +
                    "  cp -a /tmp/ols-install/openlitespeed/* /usr/local/lsws/ 2>/dev/null || true; " +
                    "fi && " +
                    "rm -rf /tmp/ols-install && " +
                    "test -x /usr/local/lsws/bin/openlitespeed"
                val rc = alpine.run(script, Jobs::line)
                if (rc != 0) {
                    throw IllegalStateException("OpenLiteSpeed binary installation failed on Alpine musl ($arch). You can use Nginx (LEMP) or Apache (LAMP) natively.")
                }
                syncInstalledConfigs()
            }
            "caddy" -> {
                if (!isInstalled("caddy")) {
                    throw IllegalStateException("libcaddy.so is missing from this APK build. Download pidroid-debug.apk from GitHub Releases.")
                }
            }
        }
    }

    /** Deploys a full LEMP / LAMP / OLS / Caddy Modern stack in one background job. */
    fun installStack(stackId: String, phpPkgs: String, phpExtraPkgs: List<String>, phpInstalled: () -> Boolean, composerInstalled: () -> Boolean): Response {
        val stack = WebEnginesCore.stackDef(stackId) ?: return Response.error(400, "Unknown stack \"$stackId\"")
        if (Jobs.running) return Response.error(409, "Another job is running; wait for it to finish")
        ServerService.submitJob {
            Jobs.begin("Deploying ${stack.name}", stack.shortName)
            var error: String? = null
            try {
                if (!alpine.installed) {
                    Jobs.line("Setting up Alpine Linux…")
                    alpine.ensure(Jobs::line)
                }
                if (!isInstalled(stack.engineId)) {
                    installEngineSync(stack.engineId)
                } else {
                    Jobs.line("${stack.engineId} is already installed.")
                }
                if (!phpInstalled() || !composerInstalled()) {
                    Jobs.line("Installing PHP 8.4, extensions & Composer…")
                    val rcPhp = alpine.run("apk add --no-cache $phpPkgs composer git unzip", Jobs::line)
                    if (rcPhp != 0) throw IllegalStateException("PHP 8.4 / Composer install failed (exit $rcPhp)")
                    val extras = phpExtraPkgs.joinToString(" ")
                    alpine.run("for p in $extras; do apk add --no-cache \"\$p\" || true; done", Jobs::line)
                } else {
                    Jobs.line("PHP 8.4 & Composer are already installed.")
                }
                val maria = catalogApps.catalog.firstOrNull { it.id == "mariadb" }
                if (maria != null && !catalogApps.isInstalled(maria)) {
                    Jobs.line("Installing MariaDB (MySQL)…")
                    val rcDb = alpine.run(maria.install, Jobs::line)
                    if (rcDb != 0) throw IllegalStateException("MariaDB install failed (exit $rcDb)")
                    catalogApps.markInstalled(maria, true)
                    cfg.setDisabled(maria.id, false)
                } else {
                    Jobs.line("MariaDB is already installed.")
                }
                syncInstalledConfigs()
                cfg.webEngine = stack.engineId
                setEnabled(stack.engineId, true)
                val force = buildSet {
                    add(WebEnginesCore.engineDaemonName(stack.engineId))
                    if (maria != null) addAll(maria.serviceNames)
                }
                ServerService.reconcile(ctx, force)
                Jobs.line("${stack.name} deployed! Engine listening on port ${portOf(stack.engineId)}, MariaDB on 127.0.0.1:3306.")
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                Jobs.line("Failed: $error")
            }
            Jobs.finish(error)
        } ?: return Response.error(409, "Start the server first to deploy ${stack.name}")
        return Response.json(JSONObject().put("ok", true))
    }
}
