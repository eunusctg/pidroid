package dev.homedroid

import android.content.Context
import android.net.ConnectivityManager
import android.system.Os
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Alpine Linux userland run through proot. Nothing is downloaded until something needs it.
 *
 * proot's loader runs from nativeLibraryDir; guest binaries in app storage are then mapped
 * with mmap(PROT_EXEC), which SDK 29+ still allows (only execve() of app data is blocked).
 */
class Alpine(private val ctx: Context, private val paths: Paths) {
    val root = File(paths.root, "alpine")
    private val meta = File(root, ".homedroid")
    val helpersDir = File(meta, "helpers")

    val installed get() = File(root, "etc/alpine-release").exists()

    /**
     * Arguments to run [argv] as (fake) root inside Alpine, or inside another [rootfs] such as
     * a pulled container image. Pair with [processEnv]. [binds] maps host folders onto guest
     * paths; [sysvipc] emulates System V IPC, which Android kernels lack (PostgreSQL needs it).
     * [bindHome] mounts the SSH home at /mnt/homedroid: only for the user's own interactive shell,
     * never for modules, images or deployments (a compromised app could add an SSH key there).
     */
    fun command(
        argv: List<String>,
        env: Map<String, String> = emptyMap(),
        binds: List<Pair<String, String>> = emptyList(),
        rootfs: File = root,
        workdir: String = "/root",
        baseEnv: Map<String, String> = BASE_ENV,
        sysvipc: Boolean = false,
        bindHome: Boolean = false,
        killOnExit: Boolean = cachedProotMode?.killOnExit ?: true,
        includeEnv: Boolean = true,
    ): List<String> = buildList {
        add(paths.exe("proot"))
        add("-0")
        add("--link2symlink")
        if (killOnExit) add("--kill-on-exit")
        addAll(listOf("-r", rootfs.path, "-w", workdir))
        if (sysvipc) add("--sysvipc")
        for (bind in BINDS) addAll(listOf("-b", bind))
        // Android hides these from apps; programs that read them get plausible stand-ins.
        for (name in FAKE_PROC.keys + "meminfo") addAll(listOf("-b", "${File(meta, "proc/$name").path}:/proc/$name"))
        addAll(homeBind(paths.home.path, bindHome))
        // Android's own userland, so bionic programs (the MediaCodec FFmpeg) run in Alpine
        // too. The lib dir keeps its real path: the linker picks its namespace from it. Not in
        // images: they may mount their own data at /data, where the lib dir would appear.
        if (rootfs == root) {
            for (dir in ANDROID_DIRS) if (File(dir).exists()) addAll(listOf("-b", dir))
            if (File(LINKER_CONFIG).canRead()) addAll(listOf("-b", LINKER_CONFIG))
            addAll(listOf("-b", paths.libDir.path))
        }
        // With storage access, expose each volume at the path Android makes accessible.
        // (USB disks mounted by the root feature "disks" are skipped: mounting one must not change every module's command.)
        if (Storage.hasAccess(ctx)) for (v in Storage.volumes(ctx)) if (!v.privateMount) addAll(listOf("-b", v.root.path))
        // Root feature "disks": USB disks are mounted under this folder after modules start, so bind the folder itself.
        if (Config(ctx).rootFeatureEnabled("disks")) File(ctx.filesDir, RootDisksCore.DIR_NAME).also { it.mkdirs() }.let { addAll(listOf("-b", it.path)) }
        for ((host, guest) in binds) addAll(listOf("-b", "$host:$guest"))
        if (includeEnv) {
            val envExe = findGuestEnv(rootfs)
            if (envExe != null) {
                add(envExe)
                add("-i")
                for ((k, v) in baseEnv + env) add("$k=$v")
            }
        }
        addAll(argv)
    }

    /**
     * [command] for a supervised module daemon. With the experimental chroot root feature on (see [RootChroot]) and the
     * daemon eligible (Alpine rootfs, no System V IPC), this is the launcher that runs it in a real chroot as root;
     * otherwise, and whenever root isn't ready, it is exactly [command]. The decision uses cached flags only.
     * [name] is the daemon's name in the Supervisor. Everything else (shell, installs, deployments) uses [command].
     */
    fun daemonCommand(
        name: String,
        argv: List<String>,
        env: Map<String, String> = emptyMap(),
        binds: List<Pair<String, String>> = emptyList(),
        rootfs: File = root,
        workdir: String = "/root",
        baseEnv: Map<String, String> = BASE_ENV,
        sysvipc: Boolean = false,
    ): List<String> {
        if (RootChroot.wants(ctx, name, rootfs, rootfs == root, sysvipc)) {
            RootChroot.launchCommand(ctx, paths, this, name, argv, env, binds, workdir, baseEnv, rootfs = rootfs)?.let { return it }
        }
        return command(argv, env, binds, rootfs, workdir, baseEnv, sysvipc)
    }

    /** The folders a chroot daemon sees: what proot gets through -b in [command]. */
    fun chrootBinds(binds: List<Pair<String, String>>, includeAndroid: Boolean = true): List<RootChrootCore.Bind> {
        val volumes = buildList {
            if (Storage.hasAccess(ctx)) addAll(Storage.volumes(ctx).filterNot { it.privateMount }.map { it.root.path })
            if (Config(ctx).rootFeatureEnabled("disks")) add(File(ctx.filesDir, RootDisksCore.DIR_NAME).also { it.mkdirs() }.path)
        }
        return RootChrootCore.binds(
            systemDirs = BINDS,
            androidDirs = if (includeAndroid) ANDROID_DIRS.filter { File(it).exists() } else emptyList(),
            linkerConfig = if (includeAndroid) LINKER_CONFIG.takeIf { File(it).canRead() } else null,
            libDir = paths.libDir.path,
            volumeRoots = volumes,
            specBinds = binds,
        ).let { list -> if (includeAndroid) list else list.filterNot { it.guest == paths.libDir.path } }
    }

    /** Environment for the proot process itself. */
    fun processEnv(log: ((String) -> Unit)? = null): Map<String, String> = buildMap {
        val mode = cachedProotMode ?: probeProot(log)
        paths.tmp.mkdirs()
        put("PROOT_LOADER", paths.exe("proot-loader"))
        File(paths.exe("proot-loader32")).takeIf { it.exists() }?.let { put("PROOT_LOADER_32", it.path) }
        put("PROOT_TMP_DIR", paths.tmp.path)
        if (!mode.seccomp) put("PROOT_NO_SECCOMP", "1")
    }

    /** One-line shell command that opens a login shell in Alpine, for the `alpine` alias. */
    fun shellCommand(log: ((String) -> Unit)? = null): String = shellPrefix(listOf("/bin/sh", "-l"), log)

    /**
     * Shell command prefix that runs a program inside Alpine; append the program and its
     * arguments. Uses shell assignment prefixes, not env(1): the APK path contains "==", which
     * env would mistake for another NAME=VALUE pair.
     */
    fun shellPrefix(argv: List<String> = emptyList(), log: ((String) -> Unit)? = null): String {
        val env = processEnv(log).entries.joinToString(" ") { "${it.key}=${it.value}" }
        return "$env " + command(argv, bindHome = true).joinToString(" ")
    }

    /** Environment for proot, or null if proot cannot run on this device. */
    fun prootEnvOrNull(log: ((String) -> Unit)? = null): Map<String, String>? = try {
        processEnv(log)
    } catch (e: IOException) {
        log?.invoke(e.message ?: "proot unavailable")
        null
    }

    /** Updates the startup file read by new Terminal and SSH sessions. */
    fun refreshShellRc(log: ((String) -> Unit)? = null) {
        if (RootChroot.active(ctx)) return
        if (!installed) {
            paths.writeShellRc(null, null)
            return
        }
        try {
            paths.writeShellRc(shellCommand(log), shellPrefix(log = log))
        } catch (e: IOException) {
            log?.invoke("Skipping shell alias refresh: ${e.message ?: "proot unavailable"}")
        }
    }

    /** Downloads and unpacks the minirootfs if needed, then refreshes per-boot config. */
    @Synchronized
    fun ensure(log: (String) -> Unit) {
        val firstInstall = !installed
        if (firstInstall) {
            val arch = arch()
            val want = AlpineBranchCore.MINIROOTFS_SHA256[arch]
                ?: throw IOException("no pinned Alpine checksum for $arch")
            val name = AlpineBranchCore.minirootfsFile(arch, VERSION)
            paths.tmp.mkdirs()
            val tgz = File(paths.tmp, "$name.part")
            tgz.delete()
            log("Downloading Alpine $VERSION ($arch)…")
            // A reading is only recorded while a job runs; the subject names this step in the progress label.
            downloadWithFallback(AlpineBranchCore.minirootfsUrls(arch, BRANCH, VERSION), tgz, want, log) { done, total ->
                Jobs.reportBytes(done, total, subject = "Alpine Linux")
            }
            Jobs.clearProgress()
            log("Unpacking…")
            val partial = File(paths.root, "alpine.partial")
            try {
                removeTree(partial)
                partial.mkdirs()
                // Our own extractor: Android 10's tar fails on the (impossible) chown.
                java.util.zip.GZIPInputStream(tgz.inputStream().buffered(), 64 * 1024).use { Tar(partial).extract(it) }
            } finally {
                tgz.delete()
            }
            log("Moving Alpine into place…")
            removeTree(root)
            if (!partial.renameTo(root)) throw IOException("could not move Alpine into place")
            log("Alpine $VERSION installed")
        }
        // Alpine's /media is the default media library, which shouldn't open on the empty mount
        // points the base layout ships. delete() leaves them alone once anything is inside.
        for (d in listOf("cdrom", "floppy", "usb")) File(root, "media/$d").delete()
        if (firstInstall) log("Configuring Alpine…")
        refresh()
        // The first module install might fail after Alpine itself was unpacked.
        val useChroot = RootChroot.ensureActiveForInstall(ctx, log)
        if (firstInstall) {
            if (useChroot) {
                log("Alpine ready (root chroot mode)")
            } else {
                refreshShellRc(log)
                log("Alpine ready")
            }
        } else if (!useChroot && cachedProotMode == null) {
            probeProot(log)
        }
    }

    private val reposFile get() = File(root, "etc/apk/repositories")

    private fun readRepositories(): String = runCatching { reposFile.readText() }.getOrDefault("")

    /** Release branch this rootfs installs packages from (such as "3.24"), or null if unknown. */
    fun branch(): String? = AlpineBranchCore.branchOf(readRepositories())

    /** True when the rootfs was made by an older Homedroid and still uses an older Alpine branch. */
    fun migrationPending(): Boolean = installed && migrationStep() != AlpineBranchCore.Step.NONE

    private val migrationMarker get() = File(meta, "alpine-migrating")

    private fun migrationStep() = AlpineBranchCore.step(readRepositories(), migrationMarker.exists())

    /** Repositories text as it would be after the branch migration; for the update check. */
    fun migratedRepositories(): String = AlpineBranchCore.rewriteRepositories(readRepositories())

    /**
     * Upgrades every installed apk package. A rootfs on an older Alpine branch is first moved to
     * this build's branch (repositories rewritten, then `apk upgrade --available`, the standard
     * release upgrade); installed modules and their data stay as they are. If the new indexes
     * cannot be fetched the old repositories are put back, so an offline phone is left unchanged.
     * Returns the exit code of the failing step, or 0.
     */
    fun upgradePackages(log: (String) -> Unit): Int {
        val old = readRepositories()
        when (migrationStep()) {
            AlpineBranchCore.Step.NONE -> return run("apk update && apk upgrade --no-cache", log, progress = true)
            AlpineBranchCore.Step.MIGRATE -> {
                log("Moving ${AlpineBranchCore.label(AlpineBranchCore.branchOf(old))} to ${AlpineBranchCore.label(AlpineBranchCore.TARGET)}")
                meta.mkdirs()
                migrationMarker.writeText(old)
                reposFile.writeText(AlpineBranchCore.rewriteRepositories(old))
                val rc = run("apk update", log)
                if (rc != 0) {
                    reposFile.writeText(old)
                    migrationMarker.delete()
                    return rc
                }
            }
            AlpineBranchCore.Step.RESUME -> {
                log("Finishing the move to ${AlpineBranchCore.label(AlpineBranchCore.TARGET)}")
                val rc = run("apk update", log)
                if (rc != 0) return rc
            }
        }
        // The repositories now name the new branch; the marker stays until the upgrade has
        // succeeded, so an interrupted run is finished with --available next time.
        val rc = run("apk upgrade --available --no-cache", log, progress = true)
        if (rc == 0) migrationMarker.delete()
        return rc
    }

    /**
     * Runs a shell script inside Alpine, streaming output to [log]. Returns the exit code.
     * If an apk script fails with a TLS trust error (#28), the rootfs trust is repaired
     * ([repairTrust]) and the script runs once more.
     *
     * With [progress] (install and update jobs), `apk` and `wget` run through the [JobProgressCore.SHIM_DIR]
     * shims, which write progress lines this function turns into [Jobs] progress instead of log lines.
     * The programs, their arguments, output and exit codes are otherwise unchanged.
     */
    fun run(
        script: String,
        log: (String) -> Unit,
        env: Map<String, String> = emptyMap(),
        progress: Boolean = false,
        binds: List<Pair<String, String>> = emptyList(),
    ): Int {
        val seen = StringBuilder()
        val tee: (String) -> Unit = { line -> if (seen.length < 64 * 1024) seen.append(line).append('\n'); log(line) }
        var rc = runOnce(script, tee, env, progress, binds)
        var stage = 0
        while (rc != 0 && stage < 2 && AlpineTrustCore.runsApk(script) &&
            AlpineTrustCore.isTlsTrustError(seen.toString())
        ) {
            stage++
            if (!repairTrust(stage, log)) continue
            seen.setLength(0)
            rc = runOnce(script, tee, env, progress, binds)
        }
        return rc
    }

    private fun runOnce(
        script: String,
        log: (String) -> Unit,
        env: Map<String, String>,
        progress: Boolean = false,
        binds: List<Pair<String, String>> = emptyList(),
    ): Int {
        val useChroot = RootChroot.ensureActiveForInstall(ctx, log)
        val argv = listOf("/bin/sh", "-euc", script)
        val effectiveEnv = if (!progress) env else env + (JobProgressCore.SHIM_ENV to "1")
        val effectiveBaseEnv = if (!progress) BASE_ENV else BASE_ENV + ("PATH" to JobProgressCore.SHIM_DIR + ":" + BASE_ENV.getValue("PATH"))
        val chrootCmd = if (useChroot) {
            RootChroot.installCommand(ctx, paths, this, argv, effectiveEnv, binds, "/root", effectiveBaseEnv)
        } else null
        val prootMode = if (chrootCmd == null) cachedProotMode ?: probeProot(log) else null
        val cmd = chrootCmd ?: command(argv, effectiveEnv, binds, baseEnv = effectiveBaseEnv, killOnExit = prootMode!!.killOnExit)
        val sink: (String) -> Unit = if (!progress) log else { line ->
            val update = if (line.length < 80) JobProgressCore.parseLine(line) else null
            if (update != null) Jobs.report(update) else log(line)
        }
        val pb = ProcessBuilder(cmd)
            .directory(paths.home)
            .redirectErrorStream(true)
        if (chrootCmd == null) pb.environment().putAll(processEnv(log))
        val p = pb.start()
        runCatching { p.outputStream.close() }
        val startMs = System.currentTimeMillis()
        val lastActivityMs = java.util.concurrent.atomic.AtomicLong(startMs)
        val sawOutput = java.util.concurrent.atomic.AtomicBoolean(false)
        val reader = Thread {
            runCatching {
                p.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        sawOutput.set(true)
                        lastActivityMs.set(System.currentTimeMillis())
                        sink(line)
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "alpine-run-reader"
            start()
        }
        var stalledReason: String? = null
        while (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
            val now = System.currentTimeMillis()
            val idleMs = now - lastActivityMs.get()
            if (!sawOutput.get() && idleMs >= ProotProbeCore.INITIAL_SILENCE_TIMEOUT_MS) {
                stalledReason = "Timed out waiting for proot output (${idleMs / 1000}s)"
                break
            }
            if (sawOutput.get() && idleMs >= ProotProbeCore.IDLE_STALL_TIMEOUT_MS) {
                stalledReason = "Command stalled with no output for ${idleMs / 1000}s"
                break
            }
        }
        if (stalledReason != null) {
            p.destroyForcibly()
            runCatching { p.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS) }
            reader.interrupt()
            runCatching { reader.join(300) }
            log(stalledReason)
            if (!sawOutput.get() && chrootCmd == null) {
                val diag = runProbe(
                    argv = ProotProbeCore.FORK_CHECK_ARGV,
                    seccomp = false,
                    killOnExit = prootMode?.killOnExit ?: true,
                    includeEnv = true,
                    verboseLevel = 4,
                    timeoutSeconds = ProotProbeCore.DIAG_TIMEOUT_SECONDS,
                )
                log("Device: ${deviceSummary()}")
                ProotProbeCore.summarizeOutput(diag.output, maxLines = 12).forEach { log("  proot: $it") }
                ProotProbeCore.diagnosticHint(diag)?.let { log("  hint: $it") }
            }
            return 124
        }
        runCatching { reader.join(1000) }
        return p.exitValue()
    }

    /**
     * Recovery after apk could not verify the mirror's certificate. Stage 1 adds Android's own
     * CA certificates to the rootfs bundle. Stage 2 switches the mirrors to http: apk still
     * verifies the RSA signature of every index and the hash of every package against
     * Alpine's keys, so integrity does not depend on TLS. Returns false if nothing changed.
     */
    private fun repairTrust(stage: Int, log: (String) -> Unit): Boolean = try {
        if (stage == 1) {
            val files = ANDROID_CA_DIRS.flatMap { File(it).listFiles()?.toList().orEmpty() }
                .filter { it.isFile && it.length() in 1..65536 }
                .map { runCatching { it.readText() }.getOrDefault("") }
            val bundle = File(root, "etc/ssl/certs/ca-certificates.crt")
            val old = if (bundle.exists()) bundle.readText() else ""
            val merged = AlpineTrustCore.mergeBundle(old, files)
            val changed = merged != old
            if (changed) {
                bundle.parentFile!!.mkdirs()
                bundle.delete()
                bundle.writeText(merged)
                log("apk could not verify the mirror's certificate; added Android's CA certificates, retrying…")
            }
            changed
        } else {
            val repos = File(root, "etc/apk/repositories")
            val text = if (repos.exists()) repos.readText() else ""
            val changed = AlpineTrustCore.usesHttps(text)
            if (changed) {
                repos.writeText(AlpineTrustCore.httpRepositories(text))
                log("TLS still fails on this phone; fetching packages over http (apk verifies signatures), retrying…")
            }
            changed
        }
    } catch (e: IOException) {
        false
    }

    /**
     * Deletes paths inside Alpine from outside proot. proot fakes hard links as chains of
     * symlinks, and removing those from inside proot fails.
     */
    fun removeGuest(vararg guestPaths: String) {
        for (p in guestPaths) {
            val rel = p.trim('/')
            require(rel.isNotEmpty() && rel.split('/').none { it == ".." || it == "." }) { "bad path $p" }
            removeTree(File(root, rel))
        }
    }

    /** Rewrites config that depends on the current network and app paths. */
    fun refresh() {
        prepareRootfs(root)
        File(meta, "proc").mkdirs()
        for ((name, content) in FAKE_PROC) File(meta, "proc/$name").writeText(content)
        File(meta, "proc/meminfo").writeText(meminfo())
        writeFfmpegShim()
        writeMediaStack()
        writeQemuManager()
        writeJcowAdminExt()
        writeHelpers()
    }

    /** The helper the media automation apps (Prowlarr, Radarr, Sonarr, Seerr) install and run with. */
    private fun writeMediaStack() {
        val f = File(root, MEDIA_STACK.removePrefix("/"))
        f.parentFile!!.mkdirs()
        ctx.assets.open("media-stack.sh").use { input -> f.outputStream().use { input.copyTo(it) } }
        f.setExecutable(true, false)
    }

    /** The web VM manager (noVNC + ISO/disk management) used by the QEMU module. */
    private fun writeQemuManager() {
        val f = File(root, QEMU_MANAGER.removePrefix("/"))
        f.parentFile!!.mkdirs()
        ctx.assets.open("qemu-manager.py").use { input -> f.outputStream().use { input.copyTo(it) } }
        f.setExecutable(true, false)
    }

    /** Admin-only plugin/module/theme uploader, file editor, and bundled Facebook-style Jcow modules. */
    private fun writeJcowAdminExt() {
        val f = File(root, JCOW_ADMIN_EXT.removePrefix("/"))
        f.parentFile!!.mkdirs()
        ctx.assets.open("jcow-admin-ext.php").use { input -> f.outputStream().use { input.copyTo(it) } }
        val modRoot = File(root, JCOW_MODULES_DIR.removePrefix("/"))
        val mods = ctx.assets.list("jcow-modules") ?: return
        for (mod in mods) {
            val files = ctx.assets.list("jcow-modules/$mod") ?: continue
            val destDir = File(modRoot, mod)
            destDir.mkdirs()
            for (name in files) {
                val out = File(destDir, name)
                ctx.assets.open("jcow-modules/$mod/$name").use { input -> out.outputStream().use { input.copyTo(it) } }
            }
        }
    }

    /** The apk and wget progress shims (see [run]); they do nothing unless a job switches them on. */
    private fun writeShims() {
        val dir = File(root, JobProgressCore.SHIM_DIR.removePrefix("/"))
        dir.mkdirs()
        for (name in listOf("apk", "wget")) {
            val f = File(dir, name)
            ctx.assets.open("shims/$name").use { input -> f.outputStream().use { input.copyTo(it) } }
            f.setExecutable(true, false)
        }
    }

    /** Helper scripts bound into OCI app containers that need Homedroid bootstrap logic. */
    private fun writeHelpers() {
        writeShims()
        helpersDir.mkdirs()
        val f = File(helpersDir, AUDIOBOOKSHELF_BOOTSTRAP)
        ctx.assets.open(AUDIOBOOKSHELF_BOOTSTRAP).use { input -> f.outputStream().use { input.copyTo(it) } }
        f.setExecutable(true, false)
    }

    /**
     * The phone's real memory size, which Android hides from apps in /proc/meminfo. Some programs
     * can't start without it: .NET 6 (Sonarr) fails with "Failed to create CoreCLR". Available
     * memory is as of the last start.
     */
    private fun meminfo(): String {
        val m = android.app.ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(m)
        return meminfoText(m.totalMem, m.availMem)
    }

    /** Deletes a host directory tree (such as an unpacked image) without following symlinks. */
    fun removeGuestHost(dir: File) = removeTree(dir)

    /** Network config for a rootfs (Alpine or an image); DNS servers change with the network. */
    fun prepareRootfs(dir: File) {
        val etc = File(dir, "etc").also { it.mkdirs() }
        File(etc, "resolv.conf").let {
            it.delete() // images often ship it as a symlink into /run
            it.writeText(DnsConfig.resolvConf(dnsServers()))
        }
        File(etc, "hosts").let {
            if (!it.exists() || it.length() == 0L) it.writeText("127.0.0.1 localhost\n::1 localhost\n")
        }
    }

    /**
     * Jellyfin can't drive MediaCodec, but it can drive V4L2 encoders. The shim takes their
     * place: commands naming a *_v4l2m2m encoder run Android's FFmpeg with the matching
     * *_mediacodec encoder, and everything else runs Alpine's jellyfin-ffmpeg.
     */
    private fun writeFfmpegShim() {
        val shim = File(root, FFMPEG_SHIM.removePrefix("/"))
        shim.parentFile!!.mkdirs()
        // env(1) would read the "==" in the APK path as an assignment, so go through a link.
        val link = File(shim.parentFile, "android-ffmpeg")
        link.delete()
        Os.symlink(paths.exe("ffmpeg"), link.path)
        // Jellyfin looks for ffprobe beside ffmpeg; probing needs no hardware.
        File(shim.parentFile, "ffprobe").let {
            it.delete()
            Os.symlink("/usr/lib/jellyfin-ffmpeg/ffprobe", it.path)
        }
        shim.writeText(
            """
            |#!/bin/sh
            |# Written by Homedroid on every start; edits are overwritten.
            |case " ${'$'}* " in
            |*_v4l2m2m*) ;;
            |*) exec /usr/lib/jellyfin-ffmpeg/ffmpeg "${'$'}@" ;;
            |esac
            |for arg do
            |	shift
            |	case ${'$'}arg in
            |	h264_v4l2m2m) arg=h264_mediacodec ;;
            |	hevc_v4l2m2m) arg=hevc_mediacodec ;;
            |	libfdk_aac) arg=aac ;;
            |	esac
            |	set -- "${'$'}@" "${'$'}arg"
            |done
            |exec env -i ANDROID_ROOT=/system ANDROID_DATA=/data \
            |	ANDROID_ART_ROOT=/apex/com.android.art ANDROID_I18N_ROOT=/apex/com.android.i18n \
            |	ANDROID_TZDATA_ROOT=/apex/com.android.tzdata PATH=/system/bin \
            |	${link.path.removePrefix(root.path)} "${'$'}@"
            |""".trimMargin()
        )
        shim.setExecutable(true, false)
    }

    private fun dnsServers(): List<String> {
        val custom = DnsConfig.parseCustom(Config(ctx).appsDns).orEmpty()
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val link = cm.activeNetwork?.let { cm.getLinkProperties(it) }
        val found = link?.dnsServers.orEmpty().mapNotNull { it.hostAddress?.substringBefore('%') }
        // IPv6-only mobile networks reach IPv4 servers only through 464XLAT, which may be missing.
        val ipv4 = link == null || link.linkAddresses.any { it.address is java.net.Inet4Address } ||
            link.routes.any { it.destination.address is java.net.Inet4Address }
        return DnsConfig.servers(found, custom, ipv4)
    }

    /**
     * Android's app seccomp policy rejects fork(2) on ABIs that have it (x86_64, armv7), and
     * musl uses it. proot rewrites it into clone(2), but only in plain ptrace mode, so probe
     * whether the faster seccomp mode can fork here. It also reads the guest clock: 32-bit musl
     * asks for the time with syscalls the phone may answer wrongly (#258), and the plain ptrace
     * mode is the one where proot answers them itself before the phone's policy sees them.
     */
    private fun deviceSummary(): String {
        val abi = runCatching { arch() }.getOrDefault(File(ctx.applicationInfo.nativeLibraryDir).name)
        val kernel = System.getProperty("os.version").orEmpty().ifBlank { "unknown" }
        return "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}, $abi, kernel $kernel)"
    }

    private fun runProbe(
        argv: List<String>,
        seccomp: Boolean,
        killOnExit: Boolean,
        includeEnv: Boolean = true,
        verboseLevel: Int? = null,
        timeoutSeconds: Long = ProotProbeCore.PROBE_TIMEOUT_SECONDS,
    ): ProotProbeCore.ProbeResult {
        val tail = ProotProbeCore.TailBuffer(ProotProbeCore.MAX_OUTPUT_BYTES)
        val done = java.util.concurrent.CountDownLatch(1)
        val resultRef = java.util.concurrent.atomic.AtomicReference<ProotProbeCore.ProbeResult?>()
        val procRef = java.util.concurrent.atomic.AtomicReference<Process?>()

        val worker = Thread {
            var timedOut = false
            var reaped = true
            var exitCode: Int? = null
            try {
                paths.tmp.mkdirs()
                paths.home.mkdirs()
                val pb = ProcessBuilder(command(argv, killOnExit = killOnExit, includeEnv = includeEnv))
                    .directory(paths.home)
                    .redirectErrorStream(true)
                pb.environment()["PROOT_LOADER"] = paths.exe("proot-loader")
                File(paths.exe("proot-loader32")).takeIf { it.exists() }?.let {
                    pb.environment()["PROOT_LOADER_32"] = it.path
                }
                pb.environment()["PROOT_TMP_DIR"] = paths.tmp.path
                if (!seccomp) pb.environment()["PROOT_NO_SECCOMP"] = "1"
                if (verboseLevel != null) pb.environment()["PROOT_VERBOSE"] = verboseLevel.toString()
                val p = pb.start()
                procRef.set(p)
                runCatching { p.outputStream.close() }
                val reader = Thread {
                    runCatching {
                        val buf = ByteArray(4096)
                        p.inputStream.use { input ->
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n > 0) tail.append(buf, 0, n)
                            }
                        }
                    }
                }.apply {
                    isDaemon = true
                    name = "proot-probe-reader"
                    start()
                }
                val finished = p.waitFor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) {
                    timedOut = true
                    runCatching { p.destroyForcibly() }
                    reaped = runCatching { p.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false)
                    runCatching { p.inputStream.close() }
                    reader.interrupt()
                }
                runCatching { reader.join(250) }
                exitCode = if (finished) runCatching { p.exitValue() }.getOrNull() else null
            } catch (e: Exception) {
                resultRef.set(
                    ProotProbeCore.ProbeResult(
                        ok = false,
                        timedOut = false,
                        exitCode = null,
                        output = e.message ?: e.javaClass.simpleName,
                        reaped = true,
                    ),
                )
                done.countDown()
                return@Thread
            }
            val captured = tail.snapshot()
            val out = captured.text
            val isClockProbe = argv.lastOrNull()?.contains("date +%s") == true
            val ok = if (isClockProbe) {
                AlpineClockCore.shouldUseSeccomp(exitCode, timedOut, out, System.currentTimeMillis())
            } else {
                !timedOut && exitCode == 0
            }
            resultRef.set(
                ProotProbeCore.ProbeResult(
                    ok = ok,
                    timedOut = timedOut,
                    exitCode = exitCode,
                    output = out,
                    erestartNoIntrCount = captured.erestartNoIntrCount,
                    getEventMsgError = captured.getEventMsgError,
                    reaped = reaped,
                ),
            )
            done.countDown()
        }.apply {
            isDaemon = true
            name = "proot-probe-runner"
            start()
        }

        val completed = runCatching {
            done.await(timeoutSeconds + 2, java.util.concurrent.TimeUnit.SECONDS)
        }.getOrDefault(false)
        if (!completed) {
            procRef.get()?.let { p ->
                runCatching { p.destroyForcibly() }
                runCatching { p.inputStream.close() }
            }
            worker.interrupt()
            val captured = tail.snapshot()
            return ProotProbeCore.ProbeResult(
                ok = false,
                timedOut = true,
                exitCode = null,
                output = captured.text,
                erestartNoIntrCount = captured.erestartNoIntrCount,
                getEventMsgError = captured.getEventMsgError,
                reaped = false,
            )
        }
        return resultRef.get() ?: ProotProbeCore.ProbeResult(
            ok = false,
            timedOut = true,
            exitCode = null,
            output = tail.snapshot().text,
            reaped = false,
        )
    }

    private fun probeProot(log: ((String) -> Unit)? = null): ProotProbeCore.Mode {
        cachedProotMode?.let { return it }
        prootFailure?.let { throw IOException(it) }
        log?.invoke("Checking proot compatibility…")
        val checkArgv = listOf("/bin/sh", "-c", "/bin/true; /bin/true; date +%s")

        val seccomp = runProbe(checkArgv, seccomp = true, killOnExit = true)
        if (seccomp.ok) {
            return ProotProbeCore.Mode(seccomp = true, killOnExit = true).also { cachedProotMode = it }
        }
        log?.invoke("proot seccomp probe ${ProotProbeCore.reason(seccomp)}")
        ProotProbeCore.summarizeOutput(seccomp.output, maxLines = 3).forEach { log?.invoke("  proot: $it") }
        if (seccomp.timedOut && !seccomp.reaped) {
            val env = deviceSummary()
            ProotProbeCore.diagnosticHint(seccomp)?.let { log?.invoke("  hint: $it") }
            logRootBypassHint(log)
            val msg = ProotProbeCore.failureMessage(env, seccomp, null, null, null, null)
            prootFailure = msg
            throw IOException(msg)
        }

        log?.invoke("Checking plain ptrace mode…")
        val plain = runProbe(checkArgv, seccomp = false, killOnExit = true)
        if (plain.ok) {
            log?.invoke("Compatibility mode (plain ptrace) ready")
            return ProotProbeCore.Mode(seccomp = false, killOnExit = true).also { cachedProotMode = it }
        }
        log?.invoke("proot plain ptrace probe ${ProotProbeCore.reason(plain)}")
        ProotProbeCore.summarizeOutput(plain.output, maxLines = 3).forEach { log?.invoke("  proot: $it") }
        if (plain.timedOut && !plain.reaped) {
            val env = deviceSummary()
            ProotProbeCore.diagnosticHint(seccomp, plain)?.let { log?.invoke("  hint: $it") }
            logRootBypassHint(log)
            val msg = ProotProbeCore.failureMessage(env, seccomp, plain, null, null, null)
            prootFailure = msg
            throw IOException(msg)
        }

        log?.invoke("Checking plain ptrace without --kill-on-exit…")
        val noKill = runProbe(checkArgv, seccomp = false, killOnExit = false)
        if (noKill.ok) {
            log?.invoke("Compatibility mode (plain ptrace, no kill-on-exit) ready")
            return ProotProbeCore.Mode(seccomp = false, killOnExit = false).also { cachedProotMode = it }
        }
        log?.invoke("proot no --kill-on-exit probe ${ProotProbeCore.reason(noKill)}")
        if (noKill.timedOut && !noKill.reaped) {
            val env = deviceSummary()
            ProotProbeCore.diagnosticHint(seccomp, plain, noKill)?.let { log?.invoke("  hint: $it") }
            logRootBypassHint(log)
            val msg = ProotProbeCore.failureMessage(env, seccomp, plain, noKill, null, null)
            prootFailure = msg
            throw IOException(msg)
        }

        // All modes failed: capture fork-vs-exec and verbose proot tail diagnostics, then fail fast.
        val env = deviceSummary()
        log?.invoke("Running proot diagnostics on $env…")
        val execOnly = runProbe(
            argv = listOf("/bin/true"),
            seccomp = false,
            killOnExit = false,
            timeoutSeconds = ProotProbeCore.DIAG_TIMEOUT_SECONDS,
        )
        log?.invoke("  direct /bin/true: ${if (execOnly.ok) "ok" else ProotProbeCore.reason(execOnly)}")
        val verboseArgv = if (execOnly.ok) {
            // BusyBox sh exec-optimizes a single command without forking; two commands force a fork/clone.
            ProotProbeCore.FORK_CHECK_ARGV
        } else {
            listOf("/bin/true")
        }
        log?.invoke("  running verbose fork diagnostic (proot -v 4)…")
        val forkVerbose = runProbe(
            argv = verboseArgv,
            seccomp = false,
            killOnExit = false,
            includeEnv = true,
            verboseLevel = 4,
            timeoutSeconds = ProotProbeCore.DIAG_TIMEOUT_SECONDS,
        )
        if (execOnly.ok) {
            log?.invoke("  fork (/bin/true; /bin/true): ${if (forkVerbose.ok) "ok" else ProotProbeCore.reason(forkVerbose)}")
        }
        val diagProbe = if (execOnly.ok && forkVerbose.ok) {
            val fullVerbose = runProbe(
                argv = checkArgv,
                seccomp = false,
                killOnExit = false,
                includeEnv = true,
                verboseLevel = 4,
                timeoutSeconds = ProotProbeCore.DIAG_TIMEOUT_SECONDS,
            )
            log?.invoke("  full check (with date): ${if (fullVerbose.ok) "ok" else ProotProbeCore.reason(fullVerbose)}")
            fullVerbose
        } else {
            forkVerbose
        }
        ProotProbeCore.summarizeOutput(diagProbe.output, maxLines = 12).forEach { log?.invoke("  proot: $it") }
        ProotProbeCore.diagnosticHint(seccomp, plain, noKill, execOnly, forkVerbose, diagProbe)
            ?.let { log?.invoke("  hint: $it") }
        logRootBypassHint(log)
        val msg = ProotProbeCore.failureMessage(env, seccomp, plain, noKill, execOnly, diagProbe)
        prootFailure = msg
        throw IOException(msg)
    }

    private fun logRootBypassHint(log: ((String) -> Unit)?) {
        val cfg = Config(ctx)
        val root = Root.get(ctx)
        RootChrootCore.bypassHint(
            suFound = root.suFound(),
            rootEnabled = cfg.rootEnabled,
            chrootEnabled = cfg.rootFeatureEnabled(RootChroot.id),
            rootStateId = root.state().id,
        )?.let { log?.invoke("  root: $it") }
    }

    private fun arch(): String = when (File(ctx.applicationInfo.nativeLibraryDir).name) {
        "arm64" -> "aarch64"
        "arm" -> "armv7"
        "x86_64" -> "x86_64"
        else -> throw IOException("unsupported CPU: ${ctx.applicationInfo.nativeLibraryDir}")
    }

    private fun exec(argv: List<String>, timeoutSeconds: Long = 30L) {
        val p = ProcessBuilder(argv).redirectErrorStream(true).start()
        p.outputStream.close()
        val captured = StringBuilder()
        val reader = Thread {
            runCatching {
                p.inputStream.bufferedReader().use { r ->
                    val buf = CharArray(1024)
                    while (captured.length < 16 * 1024) {
                        val n = r.read(buf)
                        if (n < 0) break
                        captured.append(buf, 0, minOf(n, 16 * 1024 - captured.length))
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        val finished = p.waitFor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            p.destroyForcibly()
            reader.interrupt()
            throw IOException("${argv.first()} timed out after ${timeoutSeconds}s")
        }
        runCatching { reader.join(250) }
        if (p.exitValue() != 0) throw IOException("${argv.first()} failed: $captured")
    }

    // rm(1) rather than File.deleteRecursively(), which would follow the rootfs's absolute
    // symlinks out into the host filesystem.
    private fun removeTree(dir: File) {
        if (!dir.exists() && !isSymlink(dir)) return
        try {
            exec(listOf("/system/bin/rm", "-rf", dir.path))
        } catch (_: IOException) {
            deleteNoFollow(dir)
        }
    }

    private fun isSymlink(f: File): Boolean =
        java.nio.file.Files.isSymbolicLink(f.toPath())

    private fun deleteNoFollow(f: File) {
        if (isSymlink(f)) { f.delete(); return }
        if (f.isDirectory) f.listFiles()?.forEach(::deleteNoFollow)
        f.delete()
    }

    companion object {
        /** proot arguments that mount the SSH [home] at /mnt/homedroid, or none. */
        fun homeBind(home: String, bind: Boolean): List<String> = if (bind) listOf("-b", "$home:/mnt/homedroid") else emptyList()

        /**
         * Path of `env` inside [rootfs] (without following symlinks out of the guest), or null
         * for scratch/distroless images that ship no `/usr/bin/env` or `/bin/env`.
         */
        fun findGuestEnv(rootfs: File): String? {
            for (rel in listOf("usr/bin/env", "bin/env")) {
                val p = File(rootfs, rel).toPath()
                if (java.nio.file.Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    return "/$rel"
                }
            }
            return null
        }

        private const val BRANCH = AlpineBranchCore.TARGET
        private const val VERSION = AlpineBranchCore.TARGET_VERSION

        @Volatile
        private var cachedProotMode: ProotProbeCore.Mode? = null

        @Volatile
        private var prootFailure: String? = null

        /** Clears cached proot probe results so the next proot operation retries probing. */
        fun resetProotCache() {
            cachedProotMode = null
            prootFailure = null
        }

        private val ANDROID_CA_DIRS = listOf("/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts")
        private val BINDS = listOf("/dev", "/proc", "/sys")
        private val ANDROID_DIRS = listOf("/system", "/apex", "/vendor", "/product", "/system_ext")

        // Apps can read this file but not list its directory, so bind just the file.
        private const val LINKER_CONFIG = "/linkerconfig/ld.config.txt"

        /** Path of the FFmpeg shim inside Alpine; see [writeFfmpegShim]. */
        const val FFMPEG_SHIM = "/usr/local/lib/homedroid/ffmpeg"
        const val MEDIA_STACK = "/usr/local/lib/homedroid/media-stack"
        const val QEMU_MANAGER = "/usr/local/lib/homedroid/qemu-manager.py"
        const val JCOW_ADMIN_EXT = "/usr/local/lib/homedroid/jcow-admin-ext.php"
        const val JCOW_MODULES_DIR = "/usr/local/lib/homedroid/jcow-modules"
        const val AUDIOBOOKSHELF_BOOTSTRAP = "audiobookshelf-bootstrap.cjs"

        val BASE_ENV = mapOf(
            "HOME" to "/root",
            "USER" to "root",
            "LANG" to "C.UTF-8",
            "TERM" to "xterm-256color",
            "TMPDIR" to "/tmp",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        )

        /** /proc/meminfo for [total] and [available] bytes. */
        fun meminfoText(total: Long, available: Long): String {
            val t = total / 1024
            val a = available.coerceIn(0, total) / 1024
            return listOf(
                "MemTotal" to t, "MemFree" to a, "MemAvailable" to a, "Buffers" to 0L, "Cached" to 0L,
                "SwapCached" to 0L, "SwapTotal" to 0L, "SwapFree" to 0L,
            ).joinToString("") { (k, v) -> "%-16s%8d kB\n".format("$k:", v) }
        }

        private val FAKE_PROC = mapOf(
            "loadavg" to "0.12 0.07 0.02 2/165 765\n",
            "stat" to "cpu  1957 0 2877 93280 262 342 254 87 0 0\n" +
                "cpu0 1957 0 2877 93280 262 342 254 87 0 0\n" +
                "intr 0\nctxt 0\nbtime 0\nprocesses 0\nprocs_running 1\nprocs_blocked 0\nsoftirq 0\n",
            "uptime" to "124.08 932.80\n",
            "version" to "Linux version 6.1.0-homedroid (homedroid@android) #1 SMP PREEMPT\n",
            "vmstat" to "nr_free_pages 0\npgpgin 0\npgpgout 0\npswpin 0\npswpout 0\n",
        )


        private fun downloadWithFallback(
            urls: List<String>,
            dest: File,
            expectedSha256: String,
            log: (String) -> Unit,
            onProgress: ((done: Long, total: Long?) -> Unit)? = null,
        ) {
            var lastError: IOException? = null
            urls.forEachIndexed { index, url ->
                if (index > 0) log("Retrying Alpine download from ${URL(url).host}…")
                try {
                    val actual = download(url, dest, onProgress)
                    if (actual != expectedSha256) {
                        dest.delete()
                        throw IOException("Alpine download from ${URL(url).host} failed checksum verification")
                    }
                    return
                } catch (e: IOException) {
                    dest.delete()
                    lastError = e
                    log("  download failed from ${URL(url).host}: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            throw lastError ?: IOException("Could not download Alpine Linux")
        }

        private fun download(
            url: String,
            dest: File,
            onProgress: ((done: Long, total: Long?) -> Unit)? = null,
        ): String {
            val conn = open(url)
            try {
                val total = conn.contentLengthLong.takeIf { it > 0 }
                val md = MessageDigest.getInstance("SHA-256")
                conn.inputStream.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        onProgress?.invoke(0, total)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n)
                            out.write(buf, 0, n)
                            done += n
                            onProgress?.invoke(done, total)
                        }
                    }
                }
                return md.digest().joinToString("") { "%02x".format(it) }
            } finally {
                conn.disconnect()
            }
        }

        private fun open(startUrl: String): HttpURLConnection {
            var url = URL(startUrl)
            repeat(6) {
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Connection", "close")
                }
                val code = try {
                    conn.responseCode
                } catch (e: IOException) {
                    conn.disconnect()
                    throw e
                }
                when (code) {
                    200 -> return conn
                    301, 302, 303, 307, 308 -> {
                        val loc = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (loc.isNullOrEmpty()) throw IOException("$url: HTTP $code without Location")
                        url = URL(url, loc)
                    }
                    else -> {
                        conn.disconnect()
                        throw IOException("$url: HTTP $code")
                    }
                }
            }
            throw IOException("$startUrl: too many redirects")
        }
    }
}
