package dev.homedroid

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebEnginesCoreTest {
    @Test fun engineCatalogAndPortsHaveNoCollisionsWithAppDefaults() {
        val ids = WebEnginesCore.ENGINES.map { it.id }
        assertEquals(listOf("caddy", "nginx", "apache", "openlitespeed", "litespeed"), ids)
        val ports = WebEnginesCore.ENGINES.map { it.defaultPort }
        // Must all be distinct and avoid phpMyAdmin (8082), Adminer (8084), dashboard (8800/8801), SSH (8022).
        assertEquals(ports.size, ports.toSet().size)
        val forbidden = setOf(2019, 8022, 8082, 8084, 8800, 8801)
        assertTrue(ports.none { it in forbidden })

        assertEquals("nginx", WebEnginesCore.normalizeEngine("NGINX"))
        assertEquals("caddy", WebEnginesCore.normalizeEngine("unknown"))
        assertEquals("openlitespeed-server", WebEnginesCore.engineDaemonName("openlitespeed"))
        assertEquals("apache-server", WebEnginesCore.engineDaemonName("apache"))
        assertEquals("nginx-server", WebEnginesCore.engineDaemonName("nginx"))
        assertEquals("caddy", WebEnginesCore.engineDaemonName("caddy"))

        assertTrue(WebEnginesCore.validEnginePort(8090))
        assertFalse(WebEnginesCore.validEnginePort(80))
        assertFalse(WebEnginesCore.validEnginePort(8800))
        assertFalse(WebEnginesCore.validEnginePort(8022, sshPort = 8022))

        assertEquals("aarch64", WebEnginesCore.olsArchName("/data/app/x/lib/arm64"))
        assertEquals("x86_64", WebEnginesCore.olsArchName("/data/app/x/lib/x86_64"))
    }

    @Test fun stackPresetsCoverLempLampOlsAndCaddy() {
        val stacks = WebEnginesCore.STACKS
        assertEquals(listOf("lemp", "lamp", "ols", "caddy_stack"), stacks.map { it.id })
        assertEquals("nginx", WebEnginesCore.stackDef("lemp")?.engineId)
        assertEquals("apache", WebEnginesCore.stackDef("lamp")?.engineId)
        assertEquals("openlitespeed", WebEnginesCore.stackDef("ols")?.engineId)
        assertEquals("caddy", WebEnginesCore.stackDef("caddy_stack")?.engineId)
        assertNull(WebEnginesCore.stackDef("invalid"))

        val json = WebEnginesCore.stacksCatalogJson()
        assertEquals(4, json.length())
        assertEquals("LEMP Stack", json.getJSONObject(0).getString("name"))
        assertNotNull(WebEnginesCore.enginesCatalogJson())
        assertEquals(5, WebEnginesCore.enginesCatalogJson().length())
    }

    @Test fun nginxMainAndSitesConfigGenerateValidUnrootedDirectives() {
        val main = WebEnginesCore.nginxMainConfig(listenPort = 8090)
        assertTrue(main.contains("pid /tmp/nginx.pid;"))
        assertTrue(main.contains("client_body_temp_path /tmp/nginx_body;"))
        assertTrue(main.contains("listen 0.0.0.0:8090 default_server;"))
        assertTrue(main.contains("include /etc/nginx/http.d/pidroid-sites.conf;"))

        val wp = JSONObject()
            .put("id", "wp")
            .put("name", "WP Blog")
            .put("type", "php")
            .put("domains", JSONArray(listOf("wp.local")))
            .put("port", 8080)
            .put("rootDir", "wp")
            .put("rewritePreset", "wordpress")
            .put("phpPort", 19101)
            .put("corsEnabled", true)
            .put("cacheControl", "7d")
            .put("headers", JSONObject().put("X-Engine", "Nginx"))

        val api = JSONObject()
            .put("id", "api")
            .put("name", "Node API")
            .put("type", "node")
            .put("domains", JSONArray(listOf("api.local")))
            .put("port", 8080)
            .put("phpPort", 19102)

        val redir = JSONObject()
            .put("id", "old")
            .put("name", "Old")
            .put("type", "redirect")
            .put("domains", JSONArray(listOf("old.local")))
            .put("redirectUrl", "https://new.example.com")
            .put("redirectCode", 302)

        val cfg = WebEnginesCore.nginxSitesConfig(listOf(wp, api, redir), "/mnt/www", 8090)
        assertTrue(cfg.contains("listen 0.0.0.0:8090;"))
        assertTrue(cfg.contains("server_name wp.local;"))
        assertTrue(cfg.contains("location = /wp-config.php { deny all; }"))
        assertTrue(cfg.contains("try_files \$uri \$uri/ /index.php?\$query_string;"))
        assertTrue(cfg.contains("proxy_pass http://127.0.0.1:19101;"))
        assertTrue(cfg.contains("proxy_pass http://127.0.0.1:19102;"))
        assertTrue(cfg.contains("return 302 https://new.example.com;"))
        assertTrue(cfg.contains("X-Engine \"Nginx\""))
        assertTrue(cfg.contains("Access-Control-Allow-Origin"))
    }

    @Test fun apacheMainAndSitesConfigGenerateValidVirtualHosts() {
        val main = WebEnginesCore.apacheMainConfig(listenPort = 8091, extraPorts = setOf(8099))
        assertTrue(main.contains("PidFile /tmp/httpd.pid"))
        assertTrue(main.contains("Mutex posixsem"))
        assertTrue(main.contains("Listen 0.0.0.0:8091"))
        assertTrue(main.contains("Listen 0.0.0.0:8099"))
        assertTrue(main.contains("IncludeOptional /etc/apache2/conf.d/pidroid-sites.conf"))

        val laravel = JSONObject()
            .put("id", "lar")
            .put("name", "Laravel")
            .put("type", "php")
            .put("domains", JSONArray(listOf("lar.local", "www.lar.local")))
            .put("port", 8080)
            .put("rootDir", "laravel")
            .put("rewritePreset", "laravel")
            .put("phpPort", 19103)

        val proxy = JSONObject()
            .put("id", "px")
            .put("name", "Proxy")
            .put("type", "proxy")
            .put("domains", JSONArray(listOf("px.local")))
            .put("proxyTarget", "127.0.0.1:3000")

        val cfg = WebEnginesCore.apacheSitesConfig(listOf(laravel, proxy), "/mnt/www", 8091)
        assertTrue(cfg.contains("<VirtualHost *:8091>"))
        assertTrue(cfg.contains("ServerName lar.local"))
        assertTrue(cfg.contains("ServerAlias www.lar.local"))
        assertTrue(cfg.contains("DocumentRoot \"/mnt/www/laravel/public\""))
        assertTrue(cfg.contains("RewriteRule ^ /index.php [QSA,L]"))
        assertTrue(cfg.contains("ProxyPassMatch ^/(.*\\.php(/.*)?)$ http://127.0.0.1:19103/\$1"))
        assertTrue(cfg.contains("ProxyPass / http://127.0.0.1:3000/"))
    }

    @Test fun openLiteSpeedAndCpanelCatalogGenerateValidStructures() {
        val site = JSONObject()
            .put("id", "shop")
            .put("name", "Shop")
            .put("type", "php")
            .put("domains", JSONArray(listOf("shop.local")))
            .put("rootDir", "shop")
            .put("rewritePreset", "laravel")
            .put("phpPort", 19110)

        val main = WebEnginesCore.openLiteSpeedConfig(listOf(site), listenPort = 8092, adminPort = 7080)
        assertTrue(main.contains("address               *:8092"))
        assertTrue(main.contains("address               *:7080"))
        assertTrue(main.contains("map                   shop shop.local"))
        assertTrue(main.contains("vhRoot                /mnt/www/shop/public"))

        val vh = WebEnginesCore.openLiteSpeedVhostConfig(site)
        assertTrue(vh.contains("extprocessor pidroid_shop"))
        assertTrue(vh.contains("address               127.0.0.1:19110"))
        assertTrue(vh.contains("autoLoadHtaccess      1"))

        val cpanel = WebEnginesCore.cpanelGroupsJson()
        assertTrue(cpanel.length() >= 7)
        val groupIds = (0 until cpanel.length()).map { cpanel.getJSONObject(it).getString("id") }
        assertTrue(groupIds.containsAll(listOf("servers", "domains", "files", "databases", "software", "security", "advanced")))
    }
}
