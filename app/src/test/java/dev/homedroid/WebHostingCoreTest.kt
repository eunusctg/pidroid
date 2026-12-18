package dev.homedroid

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WebHostingCoreTest {
    private val validBcrypt = "\$2a\$10\$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy"
    private val dummyHash: (String) -> String = { validBcrypt }

    @Test fun safeRootDirAllowsSafeRelativePathsAndRejectsTraversal() {
        assertEquals("", WebHostingCore.safeRootDir(""))
        assertEquals("", WebHostingCore.safeRootDir("///"))
        assertEquals("blog", WebHostingCore.safeRootDir("/blog/"))
        assertEquals("apps/v2/public", WebHostingCore.safeRootDir("apps/v2/public"))
        assertEquals("my.site_1", WebHostingCore.safeRootDir("my.site_1"))

        assertNull(WebHostingCore.safeRootDir("../etc"))
        assertNull(WebHostingCore.safeRootDir("blog/../secret"))
        assertNull(WebHostingCore.safeRootDir("."))
        assertNull(WebHostingCore.safeRootDir("a/./b"))
        assertNull(WebHostingCore.safeRootDir("a\\b"))
        assertNull(WebHostingCore.safeRootDir("a\u0000b"))
        assertNull(WebHostingCore.safeRootDir("my site"))
    }

    @Test fun parseDomainsNormalizesDeduplicatesAndRejectsInvalidHosts() {
        assertEquals(emptyList<String>(), WebHostingCore.parseDomains("   "))
        assertEquals(
            listOf("example.com", "blog.example.com", "localhost"),
            WebHostingCore.parseDomains("Example.COM., blog.example.com, localhost, example.com")
        )
        assertEquals(
            listOf("a.local", "b.local"),
            WebHostingCore.parseDomains("a.local\n\tb.local")
        )

        assertNull(WebHostingCore.parseDomains("*.example.com"))
        assertNull(WebHostingCore.parseDomains("_bad.example.com"))
        assertNull(WebHostingCore.parseDomains("singleword"))
    }

    @Test fun normalizeProxyTargetAndRedirectUrlValidateProperly() {
        assertEquals("127.0.0.1:3000", WebHostingCore.normalizeProxyTarget("http://127.0.0.1:3000"))
        assertEquals("https://backend.local:8443", WebHostingCore.normalizeProxyTarget("https://backend.local:8443"))
        assertNull(WebHostingCore.normalizeProxyTarget("127.0.0.1:8800"))
        assertNull(WebHostingCore.normalizeProxyTarget("127.0.0.1:2019"))
        assertNull(WebHostingCore.normalizeProxyTarget("127.0.0.1"))
        assertNull(WebHostingCore.normalizeProxyTarget("127.0.0.1:70000"))

        assertEquals("https://example.com/docs", WebHostingCore.validRedirectUrl("https://example.com/docs"))
        assertEquals("/v2", WebHostingCore.validRedirectUrl("/v2"))
        assertNull(WebHostingCore.validRedirectUrl("javascript:alert(1)"))
        assertNull(WebHostingCore.validRedirectUrl("https://example.com/{id}"))
        assertNull(WebHostingCore.validRedirectUrl("https://example.com/\"bad"))
    }

    @Test fun nextPhpPortSkipsUsedAndHonorsExcludeId() {
        val sites = listOf(
            JSONObject().put("id", "site-a").put("phpPort", WebHostingCore.PHP_PORT_MIN),
            JSONObject().put("id", "site-b").put("phpPort", WebHostingCore.PHP_PORT_MIN + 1),
        )
        assertEquals(WebHostingCore.PHP_PORT_MIN + 2, WebHostingCore.nextPhpPort(sites))
        assertEquals(WebHostingCore.PHP_PORT_MIN + 1, WebHostingCore.nextPhpPort(sites, excludeId = "site-b"))
    }

    @Test fun normalizeSiteCreatesStaticSpaPhpProxyAndRedirect() {
        val existing = mutableListOf<JSONObject>()

        val staticRes = WebHostingCore.normalizeSite(
            JSONObject()
                .put("name", "Portfolio")
                .put("type", "static")
                .put("domains", "portfolio.local")
                .put("port", 8080),
            existing,
            old = null,
            hashPassword = dummyHash,
        )
        assertTrue(staticRes.isSuccess)
        val staticSite = staticRes.getOrThrow()
        assertEquals("portfolio", staticSite.getString("id"))
        assertEquals("portfolio", staticSite.getString("rootDir"))
        assertEquals(0, staticSite.getInt("phpPort"))
        existing.add(staticSite)

        val phpRes = WebHostingCore.normalizeSite(
            JSONObject()
                .put("name", "WordPress Blog")
                .put("type", "php")
                .put("domains", "wp.local")
                .put("port", 8080)
                .put("rewritePreset", "wordpress"),
            existing,
            old = null,
            hashPassword = dummyHash,
        )
        assertTrue(phpRes.isSuccess)
        val phpSite = phpRes.getOrThrow()
        assertEquals(WebHostingCore.PHP_PORT_MIN, phpSite.getInt("phpPort"))
        assertEquals("wordpress", phpSite.getString("rewritePreset"))
        existing.add(phpSite)

        val proxyRes = WebHostingCore.normalizeSite(
            JSONObject()
                .put("name", "API Gateway")
                .put("type", "proxy")
                .put("port", 8090)
                .put("proxyTarget", "http://127.0.0.1:3000"),
            existing,
            old = null,
            hashPassword = dummyHash,
        )
        assertTrue(proxyRes.isSuccess)
        assertEquals("127.0.0.1:3000", proxyRes.getOrThrow().getString("proxyTarget"))
        existing.add(proxyRes.getOrThrow())

        val redirRes = WebHostingCore.normalizeSite(
            JSONObject()
                .put("name", "Docs Redirect")
                .put("type", "redirect")
                .put("domains", "docs.local")
                .put("redirectUrl", "https://docs.example.com")
                .put("redirectCode", 302),
            existing,
            old = null,
            hashPassword = dummyHash,
        )
        assertTrue(redirRes.isSuccess)
        assertEquals(302, redirRes.getOrThrow().getInt("redirectCode"))
    }

    @Test fun normalizeSiteRejectsCollisionsReservedPortsAndBadAuth() {
        val existing = listOf(
            JSONObject()
                .put("id", "alpha")
                .put("name", "Alpha")
                .put("type", "static")
                .put("domains", JSONArray(listOf("alpha.local")))
                .put("port", 8080),
            JSONObject()
                .put("id", "dedicated")
                .put("name", "Dedicated")
                .put("type", "static")
                .put("domains", JSONArray())
                .put("port", 8091),
        )

        // Missing name
        assertTrue(WebHostingCore.normalizeSite(JSONObject().put("name", "  "), existing, null, hashPassword = dummyHash).isFailure)
        // Reserved / SSH port
        assertTrue(WebHostingCore.normalizeSite(JSONObject().put("name", "BadPort").put("domains", "b.local").put("port", 8800), existing, null, hashPassword = dummyHash).isFailure)
        assertTrue(WebHostingCore.normalizeSite(JSONObject().put("name", "SshPort").put("domains", "b.local").put("port", 8022), existing, null, sshPort = 8022, hashPassword = dummyHash).isFailure)
        // Empty domains on default web port 8080
        assertTrue(WebHostingCore.normalizeSite(JSONObject().put("name", "NoDom").put("port", 8080), existing, null, defaultWebPort = 8080, hashPassword = dummyHash).isFailure)
        // Domain + port collision
        assertTrue(WebHostingCore.normalizeSite(JSONObject().put("name", "DupDom").put("domains", "alpha.local").put("port", 8080), existing, null, hashPassword = dummyHash).isFailure)
        // Exclusive dedicated port collision
        assertTrue(WebHostingCore.normalizeSite(JSONObject().put("name", "DupPort").put("port", 8091), existing, null, hashPassword = dummyHash).isFailure)
        // Traversal rootDir
        assertTrue(WebHostingCore.normalizeSite(JSONObject().put("name", "BadRoot").put("domains", "b.local").put("rootDir", "../../etc"), existing, null, hashPassword = dummyHash).isFailure)
        // Short Basic Auth password
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "BadAuth").put("domains", "b.local")
                    .put("basicAuthEnabled", true).put("basicAuthUser", "admin").put("basicAuthPass", "123"),
                existing, null, hashPassword = dummyHash
            ).isFailure
        )
        // Non-bcrypt hash returned by hasher
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "BadHash").put("domains", "b.local")
                    .put("basicAuthEnabled", true).put("basicAuthUser", "admin").put("basicAuthPass", "secret123"),
                existing, null, hashPassword = { "not-a-bcrypt-hash" }
            ).isFailure
        )
    }

    @Test fun normalizeSitePreservesExistingBasicAuthHashAndStripsInPublicJson() {
        val created = WebHostingCore.normalizeSite(
            JSONObject()
                .put("name", "Private")
                .put("domains", "priv.local")
                .put("basicAuthEnabled", true)
                .put("basicAuthUser", "admin")
                .put("basicAuthPass", "secret123"),
            emptyList(),
            old = null,
            hashPassword = dummyHash,
        ).getOrThrow()

        // Edit without passing basicAuthPass should retain existing hash
        val edited = WebHostingCore.normalizeSite(
            JSONObject()
                .put("name", "Private Renamed")
                .put("domains", "priv.local")
                .put("basicAuthEnabled", true)
                .put("basicAuthUser", "admin"),
            listOf(created),
            old = created,
            hashPassword = { error("Should not re-hash when password unchanged") },
        ).getOrThrow()

        assertEquals(created.getString("id"), edited.getString("id"))
        assertEquals(validBcrypt, edited.getString("basicAuthHash"))

        val publicJson = WebHostingCore.toPublicJson(edited, File("/tmp/www"), workerRunning = false)
        assertFalse(publicJson.has("basicAuthHash"))
        assertTrue(publicJson.getBoolean("basicAuthEnabled"))
        assertEquals("/tmp/www/private", publicJson.getString("absRoot"))
    }

    @Test fun siteBlockAndCaddyConfigRenderPausedPhpRewriteHeadersAndCors() {
        val paused = JSONObject()
            .put("id", "paused-site")
            .put("name", "Paused")
            .put("domains", JSONArray(listOf("paused.local")))
            .put("port", 8080)
            .put("enabled", false)
        val pausedBlock = WebHostingCore.siteBlock(paused, "/data/www", hasFirewallSnippet = true)
        assertTrue(pausedBlock.contains("http://paused.local:8080 {"))
        assertTrue(pausedBlock.contains("respond \"Site paused in piDroid Web Hosting\" 503"))
        assertFalse(pausedBlock.contains("import homedroid-firewall"))

        val laravelPhp = JSONObject()
            .put("id", "app")
            .put("name", "Laravel App")
            .put("domains", JSONArray(listOf("app.local")))
            .put("port", 8080)
            .put("type", "php")
            .put("rootDir", "laravel-app")
            .put("phpPort", 19105)
            .put("rewritePreset", "laravel")
            .put("cacheControl", "7d")
            .put("corsEnabled", true)
            .put("securityHeaders", true)
            .put("directoryListing", true)
            .put("compression", true)
            .put("basicAuthUser", "admin")
            .put("basicAuthHash", validBcrypt)
            .put("headers", JSONObject().put("X-Custom", "piDroid"))
            .put("indexFiles", JSONArray(listOf("index.php", "index.html")))

        val config = WebHostingCore.caddyConfig(
            sites = listOf(laravelPhp, paused),
            wwwDir = "/data/www",
            logFile = "/data/logs/sites.log",
            hasFirewallSnippet = true,
        )
        assertNotNull(config)
        assertTrue(config.contains("output file \"/data/logs/sites.log\""))
        assertTrue(config.contains("import homedroid-firewall"))
        assertTrue(config.contains("basic_auth {\n\t\tadmin $validBcrypt\n\t}"))
        assertTrue(config.contains("encode zstd gzip"))
        assertTrue(config.contains("-Server"))
        assertTrue(config.contains("Cache-Control \"public, max-age=604800\""))
        assertTrue(config.contains("X-Custom \"piDroid\""))
        assertTrue(config.contains("@cors_preflight method OPTIONS"))
        assertTrue(config.contains("root * \"/data/www/laravel-app/public\""))
        assertTrue(config.contains("try_files {path} {path}/ /index.php?{query}"))
        assertTrue(config.contains("reverse_proxy 127.0.0.1:19105"))
        assertTrue(config.contains("\t\tbrowse"))
        assertTrue(config.contains("\t\tindex index.php index.html"))
    }

    @Test fun normalizeAndRenderNodePythonGoWorkersAndSelfContainedFirewall() {
        val existing = mutableListOf<JSONObject>()
        val node = WebHostingCore.normalizeSite(
            JSONObject().put("name", "Express API").put("type", "node").put("domains", "api.local"),
            existing, old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals("node server.js", node.getString("startCommand"))
        assertEquals(WebHostingCore.PHP_PORT_MIN, node.getInt("phpPort"))
        existing.add(node)

        val py = WebHostingCore.normalizeSite(
            JSONObject().put("name", "FastAPI").put("type", "python").put("domains", "py.local")
                .put("startCommand", "uvicorn main:app --host 127.0.0.1 --port \$PORT"),
            existing, old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals(WebHostingCore.PHP_PORT_MIN + 1, py.getInt("phpPort"))
        assertTrue(py.getString("startCommand").contains("uvicorn"))
        existing.add(py)

        val go = WebHostingCore.normalizeSite(
            JSONObject().put("name", "Go Service").put("type", "go").put("domains", "go.local"),
            existing, old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals("go run .", go.getString("startCommand"))
        assertEquals(WebHostingCore.PHP_PORT_MIN + 2, go.getInt("phpPort"))

        // Reject control characters in startCommand
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "BadCmd").put("type", "node").put("domains", "bad.local")
                    .put("startCommand", "node app.js\nrm -rf /"),
                existing, old = null, hashPassword = dummyHash,
            ).isFailure
        )

        val cfg = WebHostingCore.caddyConfig(
            sites = listOf(node, py, go),
            wwwDir = "/data/www",
            logFile = null,
            firewallRules = "\t@blocked remote_ip 1.2.3.4\n\tabort @blocked\n",
        )
        assertTrue(cfg.contains("(pidroid-firewall) {"))
        assertTrue(cfg.contains("\timport pidroid-firewall\n"))
        assertTrue(cfg.contains("reverse_proxy 127.0.0.1:${WebHostingCore.PHP_PORT_MIN}"))
        assertTrue(cfg.contains("reverse_proxy 127.0.0.1:${WebHostingCore.PHP_PORT_MIN + 2}"))
    }

    @Test fun sslModesCustomCertValidationAndForceHttpsRedirect() {
        // ACME requires a public domain (not localhost or empty)
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "NoDomAcme").put("port", 8092).put("sslMode", "acme"),
                emptyList(), old = null, hashPassword = dummyHash,
            ).isFailure
        )
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "LocalAcme").put("domains", "localhost").put("sslMode", "acme"),
                emptyList(), old = null, hashPassword = dummyHash,
            ).isFailure
        )

        val site = WebHostingCore.normalizeSite(
            JSONObject()
                .put("name", "Secure App")
                .put("domains", "secure.example.com")
                .put("port", 8080)
                .put("sslMode", "internal")
                .put("sslPort", 8443)
                .put("keepHttp", false)
                .put("forceHttps", true),
            emptyList(), old = null, hashPassword = dummyHash,
        ).getOrThrow()

        // SSL port collision on dedicated port without domains or matching domain
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "DupSsl").put("domains", "secure.example.com").put("port", 8093)
                    .put("sslMode", "internal").put("sslPort", 8443),
                listOf(site), old = null, hashPassword = dummyHash,
            ).isFailure
        )

        val block = WebHostingCore.siteBlock(site, "/data/www")
        assertTrue(block.contains("http://secure.example.com:8080 {"))
        assertTrue(block.contains("redir https://{host}:8443{uri} 301"))
        assertTrue(block.contains("https://secure.example.com:8443 {"))
        assertTrue(block.contains("\ttls internal"))
        assertTrue(block.contains("Strict-Transport-Security \"max-age=31536000; includeSubDomains\""))

        // Custom PEM cert validation
        assertTrue(WebHostingCore.validateCustomCert("", "key").isFailure)
        assertTrue(WebHostingCore.validateCustomCert("-----BEGIN CERTIFICATE-----\nABC\n-----END CERTIFICATE-----", "not-a-key").isFailure)
        val validPem = WebHostingCore.validateCustomCert(
            "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----",
            "-----BEGIN PRIVATE KEY-----\nMIIE\n-----END PRIVATE KEY-----",
        )
        assertTrue(validPem.isSuccess)
    }

    @Test fun composerPackageValidationAndStarters() {
        assertEquals("monolog/monolog", WebHostingCore.validComposerPackage(" monolog/monolog "))
        assertEquals("laravel/framework:^11.0", WebHostingCore.validComposerPackage("laravel/framework:^11.0"))
        assertNull(WebHostingCore.validComposerPackage("bad; rm -rf /"))
        assertNull(WebHostingCore.validComposerPackage("singleword"))

        assertTrue(WebHostingCore.starterNodePackageJson("my-app").contains("\"my-app\""))
        assertTrue(WebHostingCore.starterNodeServerJs("My App").contains("process.env.PORT"))
        assertTrue(WebHostingCore.starterPythonApp("My App").contains("HTTPServer"))
        assertTrue(WebHostingCore.starterGoMod("my-app").contains("module pidroid/my-app"))
        assertTrue(WebHostingCore.starterGoMain("My App").contains("http.ListenAndServe"))
    }

    @Test fun externalDomainConflictAndPhpIndexRewrite() {
        // Conflict with Domains module host on defaultWebPort (8080) should fail
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "DupDomain").put("domains", "blog.example.com").put("port", 8080),
                emptyList(), old = null, defaultWebPort = 8080, hashPassword = dummyHash,
                externalDomainsOnDefaultPort = setOf("blog.example.com"),
            ).isFailure
        )
        // Same host on a dedicated port (!= defaultWebPort) is allowed
        assertTrue(
            WebHostingCore.normalizeSite(
                JSONObject().put("name", "DedicatedBlog").put("domains", "blog.example.com").put("port", 8095),
                emptyList(), old = null, defaultWebPort = 8080, hashPassword = dummyHash,
                externalDomainsOnDefaultPort = setOf("blog.example.com"),
            ).isSuccess
        )

        // Plain PHP site should emit @phpIndex rewrite so directory requests execute index.php
        val plainPhp = WebHostingCore.normalizeSite(
            JSONObject().put("name", "PHP App").put("type", "php").put("domains", "php.local").put("port", 8080),
            emptyList(), old = null, hashPassword = dummyHash,
        ).getOrThrow()
        val block = WebHostingCore.siteBlock(plainPhp, "/data/www")
        assertTrue(block.contains("@phpIndex {"))
        assertTrue(block.contains("try_files {path}/index.php"))
        assertTrue(block.contains("rewrite @phpIndex {http.matchers.file.relative}"))
        assertTrue(block.contains("@php path *.php *.php/*"))
        assertTrue(block.contains("header_up X-Pidroid-Orig-Uri {http.request.orig_uri}"))
    }

    @Test fun frameworkPresetsWordPressFlarumPhpCmsNextjsAndReact() {
        val wp = WebHostingCore.normalizeSite(
            JSONObject().put("name", "WP").put("type", "php").put("framework", "wordpress").put("domains", "wp.local"),
            emptyList(), old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals("wordpress", wp.getString("rewritePreset"))
        val wpBlock = WebHostingCore.siteBlock(wp, "/data/www")
        assertTrue(wpBlock.contains("@blockedSensitive path /.env"))
        assertTrue(wpBlock.contains("/wp-config.php"))
        assertTrue(wpBlock.contains("respond @blockedSensitive 403"))
        assertTrue(wpBlock.contains("try_files {path} {path}/ /index.php?{query}"))

        val flarum = WebHostingCore.normalizeSite(
            JSONObject().put("name", "Forum").put("type", "php").put("framework", "flarum").put("domains", "forum.local"),
            listOf(wp), old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals("flarum", flarum.getString("rewritePreset"))
        assertTrue(WebHostingCore.usesPublicDir("flarum"))
        val flarumBlock = WebHostingCore.siteBlock(flarum, "/data/www")
        assertTrue(flarumBlock.contains("root * \"/data/www/forum/public\""))
        assertTrue(flarumBlock.contains("try_files {path} {path}/ /index.php?{query}"))

        val phpCms = WebHostingCore.normalizeSite(
            JSONObject().put("name", "Custom CMS").put("type", "php").put("framework", "php_cms").put("domains", "cms.local"),
            listOf(wp, flarum), old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals("php_cms", phpCms.getString("rewritePreset"))
        assertFalse(WebHostingCore.usesPublicDir("php_cms"))
        val cmsBlock = WebHostingCore.siteBlock(phpCms, "/data/www")
        assertTrue(cmsBlock.contains("root * \"/data/www/custom-cms\""))
        assertTrue(cmsBlock.contains("@php path *.php *.php/*"))
        assertTrue(cmsBlock.contains("try_files {path} {path}/ /index.php?{query}"))

        val nextjs = WebHostingCore.normalizeSite(
            JSONObject().put("name", "Next App").put("type", "node").put("framework", "nextjs").put("domains", "next.local"),
            listOf(wp, flarum, phpCms), old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals("npm run start", nextjs.getString("startCommand"))

        val react = WebHostingCore.normalizeSite(
            JSONObject().put("name", "React UI").put("type", "spa").put("framework", "react").put("domains", "react.local"),
            listOf(wp, flarum, phpCms, nextjs), old = null, hashPassword = dummyHash,
        ).getOrThrow()
        assertEquals("spa", react.getString("rewritePreset"))
        val reactBlock = WebHostingCore.siteBlock(react, "/data/www")
        assertTrue(reactBlock.contains("try_files {path} {path}.html {path}/index.html /index.html"))

        // Starter templates
        assertTrue(WebHostingCore.starterPhpCmsIndex("Custom CMS").contains("Front Controller"))
        assertTrue(WebHostingCore.starterNextPackageJson("next-app").contains("\"next\""))
        assertTrue(WebHostingCore.starterNextConfig().contains("nextConfig"))
        assertTrue(WebHostingCore.starterNextLayout("Next App").contains("RootLayout"))
        assertTrue(WebHostingCore.starterNextPage("Next App").contains("Next.js"))
        assertTrue(WebHostingCore.starterReactSpaHtml("React UI", "react.local").contains("React / SPA"))

        // Inspection flags in toPublicJson
        val tmp = java.nio.file.Files.createTempDirectory("wh-flags").toFile()
        try {
            val flarumDir = File(tmp, "forum").apply { mkdirs() }
            File(flarumDir, "flarum").writeText("#!/usr/bin/env php")
            val flarumPub = WebHostingCore.toPublicJson(flarum, tmp, workerRunning = true)
            assertTrue(flarumPub.getBoolean("hasFlarum"))
            assertFalse(flarumPub.getBoolean("hasWordPress"))

            val wpDir = File(tmp, "wp").apply { File(this, "wp-includes").mkdirs() }
            File(wpDir, "wp-includes/version.php").writeText("<?php \$wp_version='6.7';")
            assertTrue(WebHostingCore.toPublicJson(wp, tmp, workerRunning = false).getBoolean("hasWordPress"))

            val nextDir = File(tmp, "next-app").apply {
                File(this, "node_modules").mkdirs()
                File(this, ".next").mkdirs()
            }
            File(nextDir, "package.json").writeText("{}")
            val nextPub = WebHostingCore.toPublicJson(nextjs, tmp, workerRunning = true)
            assertTrue(nextPub.getBoolean("hasPackageJson"))
            assertTrue(nextPub.getBoolean("hasNodeModules"))
            assertTrue(nextPub.getBoolean("hasNextBuild"))
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun oneClickSoftwareCatalogNamingPortAllocationAndStarters() {
        val catalog = WebHostingCore.SOFTWARE_CATALOG
        assertEquals(9, catalog.size)
        val expectedIds = listOf("wordpress", "laravel", "flarum", "php_cms", "nextjs", "react", "express", "fastapi", "static")
        assertEquals(expectedIds, catalog.map { it.id })

        assertNotNull(WebHostingCore.softwarePreset("WordPress"))
        assertEquals("react", WebHostingCore.softwarePreset("REACT")?.id)
        assertNull(WebHostingCore.softwarePreset("unknown-app"))

        val jsonCatalog = WebHostingCore.softwareCatalogJson()
        assertEquals(9, jsonCatalog.length())
        assertEquals("FastAPI", jsonCatalog.getJSONObject(7).getString("name"))
        assertEquals("python", jsonCatalog.getJSONObject(7).getString("siteType"))

        // Default start command for fastapi
        assertEquals(
            "./.venv/bin/uvicorn app:app --host 127.0.0.1 --port \$PORT",
            WebHostingCore.defaultStartCommand("python", "fastapi")
        )
        assertEquals("node server.js", WebHostingCore.defaultStartCommand("node", "express"))

        // Auto site naming handles collisions cleanly
        val existing = mutableListOf(
            JSONObject().put("id", "wordpress").put("port", 8085),
            JSONObject().put("id", "wordpress-2").put("port", 8086).put("sslMode", "internal").put("sslPort", 8087),
        )
        assertEquals("WordPress 3", WebHostingCore.uniqueSiteName("WordPress", existing))
        assertEquals("Laravel", WebHostingCore.uniqueSiteName("Laravel", existing))

        // Auto port allocation skips defaultWebPort, sshPort, reserved ports, and active site/SSL ports
        assertEquals(8088, WebHostingCore.nextAvailablePort(existing, defaultWebPort = 8080, sshPort = 8022))
        existing.add(JSONObject().put("id", "ssh-clash").put("port", 8088))
        assertEquals(8090, WebHostingCore.nextAvailablePort(existing, defaultWebPort = 8080, sshPort = 8089))

        // Starters for React Vite, Express, FastAPI
        assertTrue(WebHostingCore.starterReactVitePackageJson("ui-app").contains("\"vite\""))
        assertTrue(WebHostingCore.starterReactViteConfig().contains("root: 'app'"))
        assertTrue(WebHostingCore.starterReactViteIndexHtml("UI App").contains("/main.jsx"))
        assertTrue(WebHostingCore.starterReactViteMainJsx().contains("createRoot"))
        assertTrue(WebHostingCore.starterReactViteAppJsx("UI App", "127.0.0.1:8085").contains("React + Vite"))
        assertTrue(WebHostingCore.starterExpressPackageJson("api").contains("\"express\""))
        assertTrue(WebHostingCore.starterExpressServerJs("My API").contains("app.get('/health'"))
        assertTrue(WebHostingCore.starterFastApiRequirements().contains("fastapi"))
        assertTrue(WebHostingCore.starterFastApiRequirements().contains("uvicorn"))
        assertTrue(WebHostingCore.starterFastApiApp("Py API").contains("FastAPI"))
    }
}

