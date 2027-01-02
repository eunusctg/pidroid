package dev.homedroid

import android.content.Context
import java.io.File

object Services {
    private const val WAIT_FOR_DIR =
        "[ -d \"\$1\" ] && [ -w \"\$1\" ] || " +
            "{ echo \"Storage \$1 is not available (card or drive removed?)\"; exit 1; }; shift; exec \"\$@\""

    /**
     * Checked on every (re)start, so an app whose card was removed waits for it to come back
     * instead of writing somewhere else.
     */
    private fun waitFor(dir: String?, command: List<String>) =
        if (dir == null) command else listOf("/system/bin/sh", "-c", WAIT_FOR_DIR, "sh", dir) + command

    /** One process of a multi-service app, in its image's rootfs or in Alpine. */
    private fun serviceSpec(
        ctx: Context, app: AppDef, svc: ServiceDef, apps: Apps, alpine: Alpine, p: Paths, storageDir: String?,
        lazyProotEnv: () -> Map<String, String>?,
    ): Spec? {
        val rootfs = svc.image?.let { apps.imageDir(app, it) } ?: alpine.root
        val image = svc.image?.let { ImageConfig.read(rootfs) }
        val argv = (svc.run ?: image?.let { ImageConfig.stripInit(it.entrypoint + it.cmd) }.orEmpty()) + svc.args
        val secret = if (svc.env.values.any { "{{secret}}" in it }) apps.secret(app) else ""
        val env = svc.env.mapValues { it.value.replace("{{secret}}", secret) }
        val binds = svc.binds.map { (host, guest) ->
            val path = when {
                host == "@storage" -> storageDir ?: File(apps.dataDir(app), "storage").path
                host == "@helpers" -> alpine.helpersDir.path
                host.startsWith("@data/") -> File(apps.dataDir(app), host.removePrefix("@data/")).path
                else -> host
            }
            File(path).mkdirs()
            path to guest
        }
        val usesStorage = svc.binds.any { it.first == "@storage" }
        val baseEnv = image?.env ?: Alpine.BASE_ENV
        val name = "${app.id}-${svc.name}"
        val command = alpine.daemonCommand(
            name, argv, env, binds,
            rootfs = rootfs,
            workdir = image?.workdir ?: "/root",
            baseEnv = baseEnv,
            sysvipc = svc.sysvipc,
        )
        val procEnv = if (RootChrootCore.isChroot(command)) {
            emptyMap()
        } else {
            lazyProotEnv() ?: run {
                val reason = if (svc.sysvipc && RootChroot.active(ctx) && !RootChroot.hasSysvipc(ctx)) {
                    "requires SysV IPC (kernel lacks /proc/sys/kernel/shmmni) and proot is unavailable"
                } else {
                    "proot is unavailable on this device"
                }
                Jobs.line("Skipping $name: $reason")
                return null
            }
        }
        val specEnv = if (Alpine.findGuestEnv(rootfs) != null) procEnv else baseEnv + env + procEnv
        return Spec(name, waitFor(storageDir.takeIf { usesStorage }, command), specEnv)
    }

    /**
     * What each running app daemon waits for before its first start: the ports of the modules it starts after
     * (catalog `after` plus the user's choice) that are installed, on and supervised. Kept out of [Spec] so
     * restarting or toggling a dependency never restarts its dependents.
     */
    fun startWaits(ctx: Context, p: Paths, c: Config, skipAppIds: Set<String> = emptySet()): Map<String, List<StartOrderCore.Wait>> {
        if (!Alpine(ctx, p).installed) return emptyMap()
        val apps = Apps(ctx, p)
        val known = apps.catalog.map { it.id }.toSet()
        val catalog = apps.catalog.associate { it.id to it.after }
        val user = known.associateWith { c.startAfter(it) }.filterValues { it.isNotEmpty() }
        val running = apps.installed().filterNot { c.isDisabled(it.id) || it.id in skipAppIds }
        return StartOrderCore.waits(
            StartOrderCore.effective(catalog, user, known),
            running.associate { it.id to it.serviceNames },
            apps.catalog.associate { it.id to it.port },
        )
    }

    fun enabled(ctx: Context, p: Paths, c: Config, skipAppIds: Set<String> = emptySet()): List<Spec> = buildList {
        // sshd also serves the dashboard's terminal, so it runs even with SSH off: then it only
        // listens on loopback, on a port picked by the system.
        add(
            Spec(
                "sshd", listOf(
                    p.exe("sshd"),
                    "-listen", if (c.sshEnabled) ":${c.sshPort}" else "127.0.0.1:0",
                    "-hostkey", p.hostKey.path,
                    "-authorized-keys", p.authorizedKeys.path,
                    "-home", p.home.path,
                ) + LogStoreCore.sshdSessionLogArgs(p.sessionLog.path, c.memoryOnlyLogs) + listOf(
                    "-terminal-listen", "127.0.0.1:${Terminal.port(c.sshPort)}",
                ),
                mapOf("HOMEDROID_TERMINAL_TOKEN" to Terminal.token),
            )
        )
        val caddyExe = File(p.exe("caddy"))
        if (c.webEnabled && caddyExe.isFile && caddyExe.canExecute()) add(
            Spec(
                "caddy",
                CaddyConfigCore.launch(p.caddyAdminSocket.path, listOf(caddyExe.path, "run", "--config", p.caddyfile.path, "--adapter", "caddyfile")),
                CaddyConfigCore.env(p.caddyAdminSocket.path),
            )
        )
        if (c.tunnelToken.isNotEmpty() && !c.isDisabled("tunnel")) add(
            // Token goes through the environment so it doesn't show up in `ps`.
            Spec(
                "cloudflared",
                listOf(p.exe("cloudflared"), "tunnel", "--no-autoupdate", "run"),
                mapOf("TUNNEL_TOKEN" to c.tunnelToken),
            )
        )
        if (c.tailscaleEnabled) add(Tailscale(p, c).spec())
        // llama.cpp is built for Android itself (LlamaRuntime), so it needs no Alpine.
        Ai.spec(ctx)?.let(::add)
        val alpine = Alpine(ctx, p)
        if (alpine.installed) {
            var prootTried = false
            var cachedProotEnv: Map<String, String>? = null
            val lazyProotEnv: () -> Map<String, String>? = {
                if (!prootTried) {
                    prootTried = true
                    cachedProotEnv = alpine.prootEnvOrNull(Jobs::line)
                }
                cachedProotEnv
            }
            val deploys = Deploys(ctx, p)
            for (d in deploys.all()) deploys.spec(d, alpine, lazyProotEnv)?.let(::add)
            addAll(WebHosting(ctx, p, c, alpine, { emptyList() }, File(p.logs, "caddy-access.log"), onEnsureDomains = { null }).workerSpecs(lazyProotEnv))
            val apps = Apps(ctx, p)
            for (app in apps.installed().filterNot { c.isDisabled(it.id) || it.id in skipAppIds }) {
                val dir = app.storagePath?.let { c.storageDir(app) }
                if (app.services.isEmpty()) {
                    val binds = if (dir != null) listOf(dir to app.storagePath!!) else emptyList()
                    val command = alpine.daemonCommand(app.id, app.run, app.env, binds)
                    val procEnv = if (RootChrootCore.isChroot(command)) {
                        emptyMap()
                    } else {
                        lazyProotEnv() ?: run {
                            Jobs.line("Skipping ${app.name}: proot is unavailable on this device")
                            continue
                        }
                    }
                    add(Spec(app.id, waitFor(dir, command), procEnv))
                } else {
                    for (svc in app.services) serviceSpec(ctx, app, svc, apps, alpine, p, dir, lazyProotEnv)?.let(::add)
                }
            }
        }
    }
}
