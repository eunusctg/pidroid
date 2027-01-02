package dev.homedroid

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AppsTest {
    @Test fun parsesRealCatalogWithValidUpdateSpecs() {
        val file = listOf(File("src/main/assets/apps.json"), File("app/src/main/assets/apps.json")).first(File::isFile)
        val catalog = Apps.parse(file.readText())
        assertEquals(97, catalog.size)

        val byId = catalog.associateBy { it.id }
        listOf(
            "mybb", "smf", "woocommerce", "opencart", "flarum", "jcow", "teldrive", "qemu",
            "aapanel", "mirotalk", "livekit", "coturn", "conduit", "prosody", "rustfs",
            "synapse", "dendrite", "element-web", "matrix-wellknown", "lk-jwt-service",
            "matrix-auth-service", "sygnal", "sydent", "matrix-hookshot",
            "matrix-appservice-irc", "mjolnir", "matrix-uvs",
            "mautrix-whatsapp", "mautrix-telegram", "mautrix-signal",
            "pipecat", "srs", "mediamtx", "pairdrop", "searxng", "changedetection",
            "stirling-pdf", "glance", "it-tools", "homer", "openspeedtest",
            "apache-answer", "halo", "wikijs", "owncast", "vikunja",
            "trilium", "wallabag", "nocodb",
        ).forEach { id ->
            assertTrue("Missing catalog app $id", byId.containsKey(id))
        }
        val discourse = byId.getValue("discourse")
        assertEquals(8094, discourse.port)
        assertEquals("admin", discourse.connection?.username)
        assertEquals("@data/discourse/.homedroid-username", discourse.connection?.usernamePath)
        assertEquals("@data/discourse/.homedroid-password", discourse.connection?.passwordPath)
        val discourseScript = discourse.services.first { it.name == "server" }.run!!.joinToString("\n")
        assertTrue(discourseScript.contains("skip_email_validation"))
        assertTrue(discourseScript.contains("HAS_MAIL_ENV"))
        val pipecat = byId.getValue("pipecat")
        assertEquals(8114, pipecat.port)
        assertEquals("pypi", pipecat.update.kind)
        assertEquals("pipecat-ai", pipecat.update.packageName)
        assertEquals(8115, byId.getValue("srs").port)
        assertEquals(8118, byId.getValue("mediamtx").port)
        assertEquals(8120, byId.getValue("pairdrop").port)
        assertEquals(8121, byId.getValue("searxng").port)
        assertEquals(8122, byId.getValue("changedetection").port)
        assertEquals(8124, byId.getValue("stirling-pdf").port)
        assertEquals(8125, byId.getValue("glance").port)
        assertEquals(8126, byId.getValue("it-tools").port)
        assertEquals(8127, byId.getValue("homer").port)
        assertEquals(8128, byId.getValue("openspeedtest").port)
        assertEquals(8129, byId.getValue("apache-answer").port)
        assertEquals(8130, byId.getValue("halo").port)
        assertEquals(8131, byId.getValue("wikijs").port)
        assertEquals(8132, byId.getValue("owncast").port)
        assertEquals(8133, byId.getValue("vikunja").port)
        assertEquals(8134, byId.getValue("trilium").port)
        assertEquals(8135, byId.getValue("wallabag").port)
        assertEquals(8136, byId.getValue("nocodb").port)
        assertEquals(8008, byId.getValue("synapse").port)
        assertTrue(byId.getValue("synapse").openable)
        assertEquals("oci", byId.getValue("synapse").update.kind)
        assertEquals(8009, byId.getValue("dendrite").port)
        assertEquals(8108, byId.getValue("element-web").port)
        assertTrue(byId.getValue("element-web").openable)
        assertEquals(8109, byId.getValue("matrix-wellknown").port)
        assertEquals("apk", byId.getValue("matrix-wellknown").update.kind)
        assertEquals(8110, byId.getValue("lk-jwt-service").port)
        assertEquals("stamp", byId.getValue("lk-jwt-service").update.kind)
        assertEquals("0.11.0", byId.getValue("lk-jwt-service").update.target)
        assertEquals(8111, byId.getValue("matrix-auth-service").port)
        assertEquals(listOf("db", "server"), byId.getValue("matrix-auth-service").services.map { it.name })
        assertEquals(5000, byId.getValue("sygnal").port)
        assertEquals(8090, byId.getValue("sydent").port)
        assertEquals(9993, byId.getValue("matrix-hookshot").port)
        assertEquals(9999, byId.getValue("matrix-appservice-irc").port)
        assertEquals(8112, byId.getValue("mjolnir").port)
        assertEquals(8113, byId.getValue("matrix-uvs").port)
        assertEquals(29318, byId.getValue("mautrix-whatsapp").port)
        assertEquals(29317, byId.getValue("mautrix-telegram").port)
        assertEquals(29328, byId.getValue("mautrix-signal").port)
        val teldrive = byId.getValue("teldrive")
        assertEquals(8105, teldrive.port)
        assertEquals("stamp", teldrive.update.kind)
        val qemu = byId.getValue("qemu")
        assertEquals(8106, qemu.port)
        assertEquals("apk", qemu.update.kind)
        assertEquals("/srv/qemu", qemu.storagePath)
        val aapanel = byId.getValue("aapanel")
        assertEquals(7800, aapanel.port)
        assertTrue(aapanel.openable)
        assertEquals("oci", aapanel.update.kind)
        assertEquals(listOf("arm64", "amd64"), aapanel.arches)
        assertEquals("/www/wwwroot", aapanel.storagePath)
        assertTrue(aapanel.images.getValue("server").startsWith("aapanel/aapanel@sha256:"))
        assertEquals("aapanel", aapanel.connection?.username)
        assertEquals("@data/.secret", aapanel.connection?.passwordPath)
        val aapanelRun = aapanel.services.single().run!!.joinToString(" ")
        assertTrue("aaPanel SQLite locks cannot live in Android's /dev/shm",
            aapanelRun.contains("/tmp/shm") && aapanelRun.contains("patch_dev_shm()"))
        assertTrue("aaPanel must never mkdir /dev/shm inside the host's bind-mounted /dev",
            !aapanelRun.contains("mkdir -p /dev/shm"))
        val mirotalk = byId.getValue("mirotalk")
        assertEquals(8107, mirotalk.port)
        assertTrue(mirotalk.openable)
        assertEquals("oci", mirotalk.update.kind)
        assertEquals(listOf("arm64", "amd64"), mirotalk.arches)
        assertTrue(mirotalk.images.getValue("server").startsWith("mirotalk/p2p@sha256:"))
        assertEquals("8107", mirotalk.services.single().env["PORT"])
        assertEquals("true", mirotalk.services.single().env["TRUST_PROXY"])
        val livekit = byId.getValue("livekit")
        assertEquals(7880, livekit.port)
        assertFalse(livekit.openable)
        assertEquals("stamp", livekit.update.kind)
        assertEquals("/opt/livekit/.homedroid-build", livekit.update.file)
        assertEquals("1.14.1", livekit.update.target)
        assertEquals(listOf("arm64", "armv7", "amd64"), livekit.arches)
        assertEquals("pidroid", livekit.connection?.username)
        assertEquals("/var/lib/livekit/.homedroid-password", livekit.connection?.passwordPath)
        assertEquals("multipathtcp=0", livekit.env["GODEBUG"])
        val adguard = byId.getValue("adguard")
        assertEquals("multipathtcp=0", adguard.env["GODEBUG"])
        assertTrue(adguard.run.joinToString("\n").contains("--no-permcheck"))
        val rommApiRun = byId.getValue("romm").services.first { it.name == "api" }.run!!.joinToString(" ")
        assertTrue("Romm gunicorn must use /tmp instead of missing /dev/shm", rommApiRun.contains("--worker-tmp-dir /tmp"))
        for ((appId, svcName) in listOf(
            "romm" to "web",
            "it-tools" to "server",
            "openspeedtest" to "server",
            "element-web" to "server",
            "fireshare" to "web",
            "wallabag" to "server",
        )) {
            val nginxRun = byId.getValue(appId).services.first { it.name == svcName }.run!!.joinToString("\n")
            assertTrue("$appId nginx must disable worker privilege-drop", nginxRun.contains("master_process off;"))
            assertTrue("$appId nginx must create /tmp temp subdirs", nginxRun.contains("/body"))
            assertTrue("$appId nginx must log to stderr", nginxRun.contains("error_log /dev/stderr"))
        }
        assertTrue("Standalone mariadb must override Alpine skip-networking to listen on TCP 3306",
            byId.getValue("mariadb").run.joinToString("\n").let {
                it.contains("--skip-networking=0") && it.contains("--port=3306")
            })
        for ((appId, port) in listOf("smf" to 3311, "woocommerce" to 3312, "opencart" to 3313, "flarum" to 3314, "jcow" to 3315)) {
            val dbRun = byId.getValue(appId).services.first { it.name == "db" }.run!!.joinToString("\n")
            assertTrue("$appId db must override Alpine skip-networking to listen on TCP $port",
                dbRun.contains("--skip-networking=0") && dbRun.contains("--port=$port"))
        }
        val jcow = byId.getValue("jcow")
        assertEquals(8116, jcow.port)
        assertEquals("admin", jcow.connection?.username)
        assertEquals("@data/jcow/.admin-password", jcow.connection?.passwordPath)
        assertEquals("stamp", jcow.update.kind)
        assertEquals("16.2", jcow.update.target)
        val jcowRun = jcow.services.first { it.name == "server" }.run!!.joinToString("\n")
        assertTrue("Jcow must configure separate host and port for PDO", jcowRun.contains("'port' => '3315'"))
        assertTrue("Jcow must auto-import schema and seed admin account",
            jcowRun.contains("install/data.sql") && jcowRun.contains("INSERT INTO jcow_accounts"))
        assertTrue("Jcow router must block install.php, upgrade.php, pidroid helpers, PHP uploads, and config files",
            jcowRun.contains("'/install.php'") && jcowRun.contains("'/upgrade.php'") &&
                jcowRun.contains("'/includes/libs/pidroid_'") && jcowRun.contains("'/uploads/'"))
        assertTrue("Jcow must persist modules, themes, plugins, custom, and uploads in /var/lib/jcow",
            jcowRun.contains("for d in uploads modules themes plugins custom; do") &&
                jcowRun.contains("jcow-admin-ext.php") &&
                jcowRun.contains("pidroid_admin_plugins") &&
                jcowRun.contains("pidroid_admin_files") &&
                jcowRun.contains("pidroid_admin_quickbar"))
        assertTrue("Jcow must configure unlimited self-hosted posting/upload limits, PWA, SVG brand/landing assets, login fix, and gkey/gvalue schema",
            jcowRun.contains("jcow_limit_posting_volume") && jcowRun.contains("gkey") &&
                jcowRun.contains("gvalue") && !jcowRun.contains("vkey") &&
                jcowRun.contains("'/manifest.webmanifest'") && jcowRun.contains("'/sw.js'") &&
                jcowRun.contains("brand-logo.svg") && jcowRun.contains("landing-hero.svg") &&
                jcowRun.contains("'type' => 'text', 'placeholder' => t('Username or Email')") &&
                jcowRun.contains("modern_ui-v25") &&
                jcowRun.contains("stories24 photos groups_hub saved reels polls marketplace"))
        assertTrue("Jcow must remove Community Edition / Upgrade to Pro footer upsell and user-facing upgrade notices while keeping attribution",
            jcowRun.contains("Community Edition") && jcowRun.contains("Upgrade to Pro") &&
                jcowRun.contains("ss.inc.php") && jcowRun.contains("jcow_inline_banner_ad") &&
                jcowRun.contains("Upgrade your Edition") && jcowRun.contains("friends.module.php"))
        val flarumRun = byId.getValue("flarum").services.first { it.name == "server" }.run!!.joinToString("\n")
        assertTrue("Flarum must discover php binary fallback", flarumRun.contains("command -v php84"))
        assertTrue("Flarum must hide PHP 8.5 deprecation output from responses",
            flarumRun.contains("~E_DEPRECATED") && flarumRun.contains("display_errors=0"))
        assertTrue("Flarum router must safely resolve static files inside /opt/flarum/public",
            flarumRun.contains("realpath(\$docRoot . \$decoded)"))
        val discourseDbRun = byId.getValue("discourse").services.first { it.name == "db" }.run!!.joinToString("\n")
        assertTrue("Discourse db must guard exec su-exec",
            discourseDbRun.contains("if [ \"\$(id -u)\" = \"0\" ] && command -v su-exec >/dev/null 2>&1;") &&
                discourseDbRun.contains("exec \"\$PGBIN/postgres\""))
        assertTrue("Discourse db must clean stale postmaster.pid", discourseDbRun.contains("clear_stale_pid"))
        assertTrue("Discourse db must avoid /dev/shm and SysV shm",
            discourseDbRun.contains("shared_memory_type=mmap") && discourseDbRun.contains("dynamic_shared_memory_type=mmap"))
        assertTrue("Discourse db must skip temp pg_ctl after init",
            discourseDbRun.contains("if [ ! -f \"\$PGDATA/.discourse-init-done\" ]; then"))
        assertTrue("Discourse db must not abort on optional extension failure",
            !discourseDbRun.contains("ON_ERROR_STOP=1") && discourseDbRun.contains("ON_ERROR_STOP=0"))
        assertTrue("Discourse db must guard PostgreSQL 18+ io_method=sync",
            discourseDbRun.contains("io_method=sync"))
        assertTrue("Discourse db must recover from incomplete initdb without PG_VERSION",
            discourseDbRun.contains("PGDATA}.incomplete"))
        assertTrue("Discourse db must clean stale pg_dynshmem files",
            discourseDbRun.contains("pg_dynshmem"))
        assertTrue("Discourse db must probe su-exec postgres before using it",
            discourseDbRun.contains("su-exec postgres true"))
        assertTrue("Discourse db must guard empty POSTGRES_PASSWORD",
            discourseDbRun.contains("POSTGRES_PASSWORD is empty"))
        assertTrue("Discourse db must match PostgreSQL 17+ initdb -c, --set help format",
            discourseDbRun.contains("-c([,[:space:]]|\\$)"))
        assertTrue("Discourse db must keep PostgreSQL logs on stderr",
            discourseDbRun.contains("logging_collector=off"))
        assertTrue("Discourse db must retry initdb without --locale=C.UTF-8 on failure",
            discourseDbRun.contains("retrying with default locale"))
        assertTrue("Discourse db must install missing su-exec when running as root",
            discourseDbRun.contains("su-exec missing; installing su-exec"))
        val discourseDbSvc = byId.getValue("discourse").services.first { it.name == "db" }
        assertFalse("Discourse db must not require kernel SysV IPC so Root Chroot runs it without proot",
            discourseDbSvc.sysvipc)
        assertTrue("Discourse db must provide pg-shm-shim-v1.so fallback when /proc/sys/kernel/shmmni is absent",
            discourseDbRun.contains("/proc/sys/kernel/shmmni") &&
                discourseDbRun.contains("pg-shm-shim-v1.so") &&
                discourseDbRun.contains("LD_PRELOAD="))
        assertTrue("Discourse db must invoke timeout on postgres binary directly, not shell function",
            discourseDbRun.contains("pg_probe_cfg()") && !discourseDbRun.contains("run_timed 15 pg_exec"))
        assertTrue("Discourse db must ensure parent dirs are traversable and start from / for su-exec postgres",
            discourseDbRun.contains("cd / 2>/dev/null || true") &&
                discourseDbRun.contains("chmod 755 /var /var/lib /var/lib/discourse /run") &&
                discourseDbRun.contains("pg_diag_access"))
        assertTrue("Discourse server must include psql readiness fallback",
            discourseScript.contains("psql -h \"\$DISCOURSE_DATABASE_HOST\" -p \"\$DISCOURSE_DATABASE_PORT_NUMBER\" -U \"\$DISCOURSE_DATABASE_USER\" -d postgres -c \"SELECT 1\""))
        assertTrue("Discourse server must always set developer_emails to avoid missing admin email warning",
            discourseScript.contains("export DISCOURSE_DEVELOPER_EMAILS=\"\${DEVELOPER_EMAIL}\"") &&
                discourseScript.contains("developer_emails = \${DEVELOPER_EMAIL}"))
        assertTrue("Discourse server must ignore system/bot admin accounts (id <= 0) and verify password",
            discourseScript.contains("User.where(\"id > 0 AND admin = ?\", true)") &&
                discourseScript.contains("admin.id.to_i <= 0") &&
                discourseScript.contains("confirm_password?(password)") &&
                discourseScript.contains(".admin-verified-v3"))
        assertTrue("Discourse server must auto-activate new users without disabling reset/change email tokens",
            discourseScript.contains("pidroid_auto_activate.rb") &&
                discourseScript.contains("pidroid_auto_activate_new_user") &&
                discourseScript.contains("EmailToken.scopes[:signup]") &&
                discourseScript.contains("self[:scope] == signup_scope") &&
                discourseScript.contains("must_approve_users") &&
                discourseScript.contains("pidroid_auto_confirm_signup"))
        assertTrue("Discourse server must auto-detect Domains public host, never embed port in hostname, install proxy middleware, and refresh icon cache on host change",
            discourseScript.contains(".homedroid-public-host") &&
                !discourseScript.contains("EFFECTIVE_HOSTNAME=\"\${DISCOURSE_HOST}:\${DISCOURSE_PORT_NUMBER}\"") &&
                discourseScript.contains("pidroid_proxy_host.rb") &&
                discourseScript.contains("svg-sprite|user_avatar") &&
                discourseScript.contains(".last-hostname") &&
                discourseScript.contains("SvgSprite.expire_cache"))
        assertTrue("Discourse proxy middleware must rewrite auth redirects, destination_url cookies, and JSON redirects to the request origin",
            discourseScript.contains("detect_origin(env)") &&
                discourseScript.contains("rewrite_url(") &&
                discourseScript.contains("rewrite_set_cookie(") &&
                discourseScript.contains("rewrite_json_redirects(") &&
                discourseScript.contains("LOOPBACK_HOSTS") &&
                discourseScript.contains("res || @app.call(env)"))
        for (appId in listOf("brightbean", "postgresql", "teldrive", "matrix-auth-service")) {
            val dbRun = byId.getValue(appId).services.first { it.name == "db" }.run!!.joinToString("\n")
            assertTrue("$appId db must guard chown", dbRun.lines().filter { it.trim().startsWith("chown ") }.all { it.contains("|| true") })
            assertTrue("$appId db must guard exec su-exec",
                dbRun.contains("command -v su-exec") && dbRun.contains("exec postgres "))
            assertTrue("$appId db must ensure parent dirs are traversable and start from /",
                dbRun.contains("cd / 2>/dev/null || true") && dbRun.contains("chmod 755 /var /var/lib"))
        }
        val coturn = byId.getValue("coturn")
        assertEquals(3478, coturn.port)
        assertFalse(coturn.openable)
        assertEquals("apk", coturn.update.kind)
        assertEquals(listOf("coturn"), coturn.update.packages)
        assertEquals("turn", coturn.connection?.username)
        val conduit = byId.getValue("conduit")
        assertEquals(6167, conduit.port)
        assertTrue(conduit.openable)
        assertEquals("oci", conduit.update.kind)
        assertEquals(listOf("arm64", "amd64"), conduit.arches)
        assertTrue(conduit.images.getValue("server").startsWith("matrixconduit/matrix-conduit@sha256:"))
        assertEquals("{{secret}}", conduit.services.single().env["CONDUIT_REGISTRATION_TOKEN"])
        assertEquals("registration_token", conduit.connection?.username)
        assertEquals("@data/.secret", conduit.connection?.passwordPath)
        val prosody = byId.getValue("prosody")
        assertEquals(5280, prosody.port)
        assertFalse(prosody.openable)
        assertEquals("apk", prosody.update.kind)
        assertEquals(listOf("prosody"), prosody.update.packages)
        assertEquals("admin@localhost", prosody.connection?.username)
        val rustfs = byId.getValue("rustfs")
        assertEquals(9001, rustfs.port)
        assertTrue(rustfs.openable)
        assertEquals("oci", rustfs.update.kind)
        assertEquals(listOf("arm64", "amd64"), rustfs.arches)
        assertEquals("/data", rustfs.storagePath)
        assertTrue(rustfs.images.getValue("server").startsWith("rustfs/rustfs@sha256:"))
        assertEquals("pidroid", rustfs.connection?.username)
        assertEquals("@data/rustfs/.homedroid-password", rustfs.connection?.passwordPath)
        assertEquals("apk", byId.getValue("jellyfin").update.kind)
        assertEquals(listOf("jellyfin", "jellyfin-web", "jellyfin-ffmpeg", "fontconfig", "font-dejavu", "harfbuzz"), byId.getValue("jellyfin").update.packages)
        assertEquals("apk", byId.getValue("qbittorrent").update.kind)
        assertEquals("apk", byId.getValue("adguard").update.kind)

        val aria2 = byId.getValue("aria2")
        assertEquals(6800, aria2.port)
        assertFalse(aria2.openable)
        assertEquals("apk", aria2.update.kind)
        assertEquals(listOf("aria2"), aria2.update.packages)

        val mosquitto = byId.getValue("mosquitto")
        assertEquals(18830, mosquitto.port)
        assertFalse(mosquitto.openable)
        assertEquals("apk", mosquitto.update.kind)
        assertEquals(listOf("mosquitto", "mosquitto-clients"), mosquitto.update.packages)
        assertEquals("homedroid", mosquitto.connection?.username)

        assertEquals(listOf("mosquitto"), byId.getValue("homeassistant").after)
        assertEquals(emptyList<String>(), byId.getValue("mosquitto").after)
        val ids = catalog.map { it.id }.toSet()
        val edges = catalog.associate { it.id to it.after }
        assertTrue(edges.values.flatten().all { it in ids })
        assertNull(StartOrderCore.findCycle(edges))

        val minecraft = byId.getValue("minecraft")
        assertEquals(25565, minecraft.port)
        assertFalse(minecraft.openable)
        assertEquals(setOf("arm64", "amd64"), minecraft.arches.toSet())
        assertEquals("/srv/minecraft", minecraft.storagePath)
        assertEquals("manual", minecraft.update.kind)
        assertNotNull(minecraft.noticePattern!!.find("Review https://aka.ms/MinecraftEULA and set eula=true in the Minecraft folder."))

        val syncthing = byId.getValue("syncthing")
        assertEquals("apk", syncthing.update.kind)
        assertEquals(listOf("syncthing"), syncthing.update.packages)
        assertEquals("/sync", syncthing.storagePath)
        assertNull(syncthing.storageShared)
        assertNull(syncthing.noticePattern)
        assertEquals("/var/lib/syncthing/.initial-password", syncthing.noticeFields.single().path)

        for (id in listOf("prowlarr", "radarr", "sonarr")) {
            val u = byId.getValue(id).update
            assertEquals("homedroid", byId.getValue(id).connection?.username)
            assertEquals("stamp", u.kind)
            assertEquals("media-stack", u.source)
            assertTrue(u.file!!.startsWith("/opt/"))
        }

        val stalwart = byId.getValue("stalwart").update
        assertEquals("stamp", stalwart.kind)
        assertEquals("/usr/local/share/stalwart.version", stalwart.file)
        assertFalse(stalwart.target.isNullOrEmpty())

        val filex = byId.getValue("filex")
        assertEquals("stamp", filex.update.kind)
        assertEquals("/usr/local/share/filex.version", filex.update.file)
        assertEquals(listOf("arm64", "amd64"), filex.arches)
        assertEquals("/srv/filex", filex.storagePath)
        assertEquals(listOf("/var/lib/filex"), filex.data)
        assertEquals("/var/lib/filex", filex.env["FILEX_DATA_DIR"])
        assertEquals("/srv/filex", filex.env["FILEX_DEFAULT_STORAGE_PATH"])
        assertEquals("admin", filex.connection?.username)
        assertNull(filex.noticePattern)

        assertEquals("oci", byId.getValue("seerr").update.kind)
        val immich = byId.getValue("immich")
        assertEquals("oci", immich.update.kind)
        val valkey = immich.services.single { it.name == "valkey" }
        assertEquals(listOf("/bin/sh", "-ec"), valkey.run!!.take(2))
        val valkeyScript = valkey.run[2]
        assertTrue(valkeyScript.contains("mkdir -p /var/lib/valkey"))
        assertTrue(valkeyScript.contains("valkey-server --check-system"))
        assertTrue(valkeyScript.contains("grep -Eq '^\\[madvise-free-fork-bug\\]\\.\\.\\.(WARNING:|skipped)$'"))
        assertTrue(valkeyScript.contains("requirepass %s"))
        assertEquals("{{secret}}", valkey.env["VALKEY_PASSWORD"])
        assertEquals("apk add --no-cache valkey valkey-lua", immich.install)
        assertTrue(valkeyScript.contains("printf 'loadmodule %s\\n' \"\$m\" >> /var/lib/valkey/valkey.conf"))
        assertTrue(valkeyScript.contains("exec valkey-server /var/lib/valkey/valkey.conf --bind 127.0.0.1 --port 6379 --dir /var/lib/valkey --save '' --appendonly no --shutdown-on-sigterm save --ignore-warnings ARM64-COW-BUG"))
        assertTrue(valkeyScript.contains("exec valkey-server /var/lib/valkey/valkey.conf --bind 127.0.0.1 --port 6379 --dir /var/lib/valkey --save '60 1'"))

        val abs = byId.getValue("audiobookshelf")
        assertEquals("oci", abs.update.kind)
        assertTrue(abs.openable)
        assertEquals(listOf("arm64", "amd64"), abs.arches)
        assertEquals("/media", abs.storagePath)
        assertNull(abs.storageShared)
        assertEquals("audiobookshelf", abs.authSetup?.kind)
        assertEquals("config", abs.authSetup?.dataDir)
        assertEquals("msg", abs.noticePattern!!.find("PiDroid audiobookshelf: msg")!!.groupValues[1])
        assertEquals("$1", abs.noticeText)
        val server = abs.services.single()
        assertEquals(abs.port.toString(), server.env["PORT"])
        assertTrue(abs.images.containsKey(server.image))
        assertTrue(server.run!!.any { "audiobookshelf-bootstrap.cjs" in it })
        assertEquals(
            mapOf(
                "@data/config" to "/config",
                "@data/metadata" to "/metadata",
                "@storage" to "/media",
                "@helpers" to "/usr/local/lib/homedroid",
            ),
            server.binds.toMap(),
        )

        // No armv7 wheels for Alpine's Python 3.14 on HA's wheel index: every dependency would build from source (#177).
        assertEquals(listOf("arm64", "amd64"), byId.getValue("homeassistant").arches)
        val ha = byId.getValue("homeassistant").update
        assertEquals("pypi", ha.kind)
        assertEquals("homeassistant", ha.packageName)
        assertEquals("/opt/homeassistant", ha.venv)

        val vw = byId.getValue("vaultwarden")
        assertEquals(8000, vw.port)
        assertFalse(vw.openable)
        assertTrue(byId.getValue("jellyfin").openable)
        assertEquals(listOf("/var/lib/vaultwarden"), vw.data)
        assertEquals("/var/lib/vaultwarden", vw.env["DATA_FOLDER"])
        assertEquals("true", vw.env["WEB_VAULT_ENABLED"])
        assertEquals("/usr/share/webapps/vaultwarden-web", vw.env["WEB_VAULT_FOLDER"])
        assertEquals("127.0.0.1", vw.env["ROCKET_ADDRESS"])
        assertEquals("8000", vw.env["ROCKET_PORT"])
        assertEquals("apk", vw.update.kind)
        assertEquals(listOf("vaultwarden", "vaultwarden-web-vault"), vw.update.packages)
        assertNotNull(vw.noticePattern!!.find("[2026-12-02][start][INFO] Rocket has launched from http://127.0.0.1:8000"))
        assertFalse(vw.run.any { ".admin-token" in it })

        val n8n = byId.getValue("n8n")
        assertEquals(5678, n8n.port)
        assertTrue(n8n.openable)
        assertEquals(listOf("arm64", "amd64"), n8n.arches)
        assertEquals("n8nio/n8n:3.4.5", n8n.images["server"])
        assertEquals("oci", n8n.update.kind)
        assertEquals("admin@homedroid.local", n8n.connection?.username)
        assertEquals("@data/n8n/.homedroid-password", n8n.connection?.passwordPath)
        assertNull(n8n.noticePattern)
        val n8nSvc = n8n.services.single { it.name == "server" }
        assertEquals("false", n8nSvc.env["N8N_DIAGNOSTICS_ENABLED"])
        assertEquals("false", n8nSvc.env["N8N_SECURE_COOKIE"])
        assertEquals("0.0.0.0", n8nSvc.env["N8N_LISTEN_ADDRESS"])
        assertEquals("{{secret}}", n8nSvc.env["N8N_ENCRYPTION_KEY"])
        assertEquals(listOf("@data/n8n" to "/home/node/.n8n"), n8nSvc.binds)

        val nodeRed = byId.getValue("node-red")
        assertEquals(1880, nodeRed.port)
        assertTrue(nodeRed.openable)
        assertEquals(listOf("arm64", "amd64"), nodeRed.arches)
        assertEquals("nodered/node-red:5.0.10-minimal", nodeRed.images["server"])
        assertEquals("oci", nodeRed.update.kind)
        assertEquals("admin", nodeRed.connection?.username)
        assertEquals("@data/node-red/.homedroid-password", nodeRed.connection?.passwordPath)
        val nodeRedSvc = nodeRed.services.single { it.name == "server" }
        assertEquals("{{secret}}", nodeRedSvc.env["NODE_RED_CREDENTIAL_SECRET"])
        assertEquals(listOf("@data/node-red" to "/data"), nodeRedSvc.binds)
        val nodeRedRun = nodeRedSvc.run!!.last()
        // The admin login exists before Node-RED opens its port, and telemetry stays off.
        assertTrue(nodeRedRun.indexOf("adminAuth") in 0 until nodeRedRun.indexOf("exec /usr/local/bin/node"))
        assertTrue("telemetry: { enabled: false, updateNotification: false }" in nodeRedRun)
        assertTrue("[ ! -f /data/settings.js ]" in nodeRedRun)

        val romm = byId.getValue("romm")
        assertEquals(8095, romm.port)
        assertTrue(romm.openable)
        assertEquals(listOf("arm64", "amd64"), romm.arches)
        assertEquals("rommapp/romm:5.5.2", romm.images["server"])
        assertEquals("mariadb:11.4.8", romm.images["db"])
        assertEquals("oci", romm.update.kind)
        assertNull(romm.connection)
        assertEquals(listOf("db", "valkey", "api", "worker", "web"), romm.services.map { it.name })
        assertEquals(listOf("romm-db", "romm-valkey", "romm-api", "romm-worker", "romm-web"), romm.serviceNames)
        assertEquals("/romm/library", romm.storagePath)
        val rommDb = romm.services.single { it.name == "db" }
        assertEquals(listOf("@data/romm-db" to "/var/lib/mysql"), rommDb.binds)
        assertTrue("MariaDB must not use native AIO under proot", rommDb.args.any { "innodb-use-native-aio=0" in it })
        val rommApi = romm.services.single { it.name == "api" }
        assertEquals("3306", rommApi.env["DB_PORT"])
        assertEquals("6380", rommApi.env["REDIS_PORT"])
        assertEquals("{{secret}}", rommApi.env["DB_PASSWD"])
        assertTrue(rommApi.binds.contains("@storage" to "/romm/library"))
        val rommWeb = romm.services.single { it.name == "web" }
        assertEquals(romm.port.toString(), rommWeb.env["ROMM_PORT"])
        val rommWorker = romm.services.single { it.name == "worker" }
        assertEquals(rommApi.env["DB_PASSWD"], rommWorker.env["DB_PASSWD"])
        assertEquals("apk add --no-cache valkey valkey-lua", romm.install)

        val fireshare = byId.getValue("fireshare")
        assertEquals(8010, fireshare.port)
        assertEquals(listOf("arm64", "amd64"), fireshare.arches)
        assertEquals("shaneisrael/fireshare:1.9.8-lite", fireshare.images["server"])
        assertEquals("oci", fireshare.update.kind)
        assertEquals("admin", fireshare.connection?.username)
        assertEquals("@data/fireshare/.homedroid-password", fireshare.connection?.passwordPath)
        assertEquals("/videos", fireshare.storagePath)
        assertEquals(listOf("api", "web"), fireshare.services.map { it.name })
        val fireshareApi = fireshare.services.single { it.name == "api" }
        assertEquals("8010", fireshareApi.env["FIRESHARE_PORT"])
        assertEquals("true", fireshareApi.env["FIRESHARE_LITE"])
        assertEquals("false", fireshareApi.env["ENABLE_TRANSCODING"])
        assertEquals(listOf("@data/fireshare" to "/data", "@storage" to "/videos",
            "@data/fireshare-images" to "/images", "@data/fireshare-processed" to "/processed"), fireshareApi.binds)
        assertTrue(fireshareApi.run!!.joinToString(" ").contains("flask db upgrade"))
        assertTrue("gunicorn's heartbeat file cannot live in Android's /dev/shm",
            fireshareApi.run!!.joinToString(" ").contains("--worker-tmp-dir /tmp"))
        val fireshareWeb = fireshare.services.single { it.name == "web" }
        assertEquals(fireshare.port.toString(), fireshareWeb.env["FIRESHARE_PORT"])

        val sync = byId.getValue("opentubex-sync")
        assertFalse(sync.openable)
        assertEquals(listOf("arm64", "amd64"), sync.arches)
        assertTrue(sync.images.getValue("server").startsWith("ghcr.io/opentubex/sync-server@sha256:"))
        assertEquals("oci", sync.update.kind)
        assertEquals(listOf("opentubex-sync-server"), sync.serviceNames)
        val syncSvc = sync.services.single()
        assertTrue("Caddy always owns 8080, the server's default port", sync.port != 8080)
        assertEquals(sync.port.toString(), syncSvc.env["PORT"])
        assertEquals(listOf("@data/db" to "/app/data"), syncSvc.binds)
        assertTrue("the database must live in the bound data folder", syncSvc.env.getValue("DATABASE_URL").startsWith("/app/data/"))

        val ytptube = byId.getValue("ytptube")
        assertTrue("YTPTube's own default port 8081 is qBittorrent's", ytptube.port != 8081)
        assertTrue(ytptube.setupNotice)
        assertEquals(listOf("arm64", "amd64"), ytptube.arches)
        assertTrue(ytptube.images.getValue("server").startsWith("ghcr.io/arabcoders/ytptube@sha256:"))
        assertEquals("oci", ytptube.update.kind)
        assertEquals("/downloads", ytptube.storagePath)
        val ytSvc = ytptube.services.single()
        assertEquals(ytptube.port.toString(), ytSvc.env["YTP_PORT"])
        assertEquals(listOf("@data/config" to "/config", "@storage" to "/downloads"), ytSvc.binds)

        val opencode = byId.getValue("opencode")
        assertFalse("the web interface has no Homedroid proxy, so no Open button to a LAN address", opencode.openable)
        assertEquals(listOf("arm64", "amd64"), opencode.arches)
        assertEquals("stamp", opencode.update.kind)
        assertEquals("/usr/local/share/opencode.version", opencode.update.file)
        assertEquals("2.5.1", opencode.update.target)
        assertEquals("opencode", opencode.connection?.username)
        assertEquals("/var/lib/opencode/.homedroid-password", opencode.connection?.passwordPath)
        assertEquals("/srv/opencode", opencode.storagePath)
        val ocRun = opencode.run.joinToString(" ")
        assertTrue("opencode must listen on loopback only", ocRun.contains("--hostname 127.0.0.1"))
        assertEquals("1", opencode.env["OPENCODE_DISABLE_AUTOUPDATE"])
        assertEquals("1", opencode.env["OPENCODE_DISABLE_FREE_MODELS"])
        assertTrue("the password stays out of the Spec env", !opencode.env.keys.any { it.contains("PASSWORD") })

        val brightbean = byId.getValue("brightbean")
        assertEquals(8020, brightbean.port)
        assertTrue(brightbean.openable)
        assertEquals(listOf("arm64", "amd64"), brightbean.arches)
        assertEquals("stamp", brightbean.update.kind)
        assertEquals("/opt/brightbean-studio/.homedroid-build", brightbean.update.file)
        assertEquals("admin@homedroid.local", brightbean.connection?.username)
        assertEquals("@data/brightbean/.homedroid-password", brightbean.connection?.passwordPath)
        assertEquals("/var/lib/brightbean-studio/media", brightbean.storagePath)
        assertEquals(listOf("db", "server", "worker"), brightbean.services.map { it.name })
        assertEquals(listOf("brightbean-db", "brightbean-server", "brightbean-worker"), brightbean.serviceNames)
        val bbDb = brightbean.services.single { it.name == "db" }
        assertTrue(bbDb.sysvipc)
        assertEquals("{{secret}}", bbDb.env["POSTGRES_PASSWORD"])
        assertTrue(bbDb.run!!.joinToString(" ").contains("--auth-host=scram-sha-256"))
        assertTrue(bbDb.run!!.joinToString(" ").contains("port=5433"))
        val bbDbScript = bbDb.run!!.joinToString(" ")
        assertTrue("local socket connections need the password too", bbDbScript.contains("--auth-local=scram-sha-256"))
        assertTrue("no trust auth anywhere", !bbDbScript.contains("trust"))
        assertTrue("the socket lives in a private directory", bbDbScript.contains("SOCK=/run/brightbean-postgres"))
        assertTrue(bbDbScript.contains("chmod 700 \"\$PGDATA\" \"\$SOCK\""))
        assertTrue("the shared /tmp and /run/postgresql are not used for the socket",
            !bbDbScript.contains("unix_socket_directories=/tmp") && !bbDbScript.contains("/run/postgresql"))
        assertTrue(bbDbScript.contains("PGPASSWORD=\"\$POSTGRES_PASSWORD\" pg_exec createdb -h \"\$SOCK\""))
        assertTrue(bbDbScript.contains("pg_exec() { if [ \"\$(id -u)\" = \"0\" ] && command -v su-exec >/dev/null 2>&1; then su-exec postgres \"\$@\"; else \"\$@\"; fi; }"))
        assertTrue(brightbean.description.contains("first install takes a while"))
        assertTrue("the venv is built at a .new path, so only venv/bin/python is invoked",
            brightbean.install.contains("Only ever invoke it as venv/bin/python"))
        assertTrue(!Regex("""venv/bin/(?!python)\w""").containsMatchIn(
            brightbean.services.joinToString(" ") { it.run!!.joinToString(" ") }))
        val bbServer = brightbean.services.single { it.name == "server" }
        assertEquals("8020", bbServer.env["PORT"])
        assertEquals("{{secret}}", bbServer.env["POSTGRES_PASSWORD"])
        assertTrue(bbServer.binds.contains("@storage" to "/var/lib/brightbean-studio/media"))
        assertTrue(bbServer.run!!.joinToString(" ").contains("SIGNUP_MODE=invite"))
        assertTrue(bbServer.run!!.joinToString(" ").contains("manage.py migrate --noinput"))
        assertTrue("gunicorn's heartbeat file cannot live in Android's /dev/shm",
            bbServer.run!!.joinToString(" ").contains("--worker-tmp-dir /tmp"))
        val bbWorker = brightbean.services.single { it.name == "worker" }
        assertEquals("{{secret}}", bbWorker.env["POSTGRES_PASSWORD"])
        assertTrue(bbWorker.run!!.joinToString(" ").contains("run_studio_worker"))

        val uptimeKuma = byId.getValue("uptime-kuma")
        assertEquals(3001, uptimeKuma.port)
        assertTrue(uptimeKuma.openable)
        assertEquals("oci", uptimeKuma.update.kind)

        val gitea = byId.getValue("gitea")
        assertEquals(3030, gitea.port)
        assertEquals("/srv/gitea", gitea.storagePath)
        assertEquals("apk", gitea.update.kind)

        val mariadb = byId.getValue("mariadb")
        assertEquals(3306, mariadb.port)
        assertFalse(mariadb.openable)
        assertEquals("root", mariadb.connection?.username)
        assertEquals("apk", mariadb.update.kind)

        val phpmyadmin = byId.getValue("phpmyadmin")
        assertEquals(8082, phpmyadmin.port)
        assertEquals(listOf("mariadb"), phpmyadmin.after)
        assertEquals("apk", phpmyadmin.update.kind)

        val valkeyStandalone = byId.getValue("valkey")
        assertEquals(6379, valkeyStandalone.port)
        assertFalse(valkeyStandalone.openable)
        assertEquals("default", valkeyStandalone.connection?.username)

        val memos = byId.getValue("memos")
        assertEquals(5230, memos.port)
        assertTrue(memos.openable)
        assertEquals("oci", memos.update.kind)

        val navidrome = byId.getValue("navidrome")
        assertEquals(4533, navidrome.port)
        assertEquals("/music", navidrome.storagePath)
        assertEquals("Media", navidrome.storageShared)
        assertEquals("oci", navidrome.update.kind)

        val postgresql = byId.getValue("postgresql")
        assertEquals(5432, postgresql.port)
        assertFalse(postgresql.openable)
        assertEquals("postgres", postgresql.connection?.username)
        assertEquals("/var/lib/pidroid-postgres/.homedroid-password", postgresql.connection?.passwordPath)
        assertEquals("apk", postgresql.update.kind)
        assertEquals(listOf("postgresql17", "postgresql17-client"), postgresql.update.packages)
        assertTrue(postgresql.services.single().sysvipc)

        val adminer = byId.getValue("adminer")
        assertEquals(8084, adminer.port)
        assertTrue(adminer.openable)
        assertEquals("stamp", adminer.update.kind)
        assertEquals("/usr/local/share/adminer.version", adminer.update.file)
        assertEquals("6.3.3", adminer.update.target)
    }

    @Test fun omitsUpdateFallsBackToOciOrManual() {
        val json = """
            [
              {
                "id": "custom-oci", "name": "OCI App", "description": "d", "port": 8000,
                "install": "true", "run": [], "images": {"server": "ghcr.io/example/app:v1.0.0"}
              },
              {
                "id": "custom-plain", "name": "Plain App", "description": "d", "port": 8001,
                "install": "true", "run": ["/usr/bin/plain"]
              }
            ]
        """.trimIndent()
        val apps = Apps.parse(json)
        assertEquals("oci", apps[0].update.kind)
        assertEquals("manual", apps[1].update.kind)
    }
}
