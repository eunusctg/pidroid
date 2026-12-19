package dev.homedroid

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Pure multi-engine web server definitions, LAMP/LEMP/OpenLiteSpeed stack presets,
 * unrooted Alpine/proot config generators (Nginx, Apache, OpenLiteSpeed), and
 * custom cPanel tool catalog — zero Android dependencies.
 */
object WebEnginesCore {
    const val DEFAULT_CADDY_PORT = 8080
    const val DEFAULT_NGINX_PORT = 8090
    const val DEFAULT_APACHE_PORT = 8091
    const val DEFAULT_OLS_PORT = 8092
    const val DEFAULT_OLS_ADMIN_PORT = 7080
    const val DEFAULT_LSWS_PORT = 8093

    val RESERVED_PORTS = setOf(2019, 8800, 8801)

    data class EngineDef(
        val id: String,
        val name: String,
        val shortName: String,
        val defaultPort: Int,
        val adminPort: Int? = null,
        val packageHint: String,
        val installMode: String,
        val description: String,
    )

    data class StackDef(
        val id: String,
        val name: String,
        val shortName: String,
        val engineId: String,
        val components: List<String>,
        val description: String,
    )

    val ENGINES: List<EngineDef> = listOf(
        EngineDef(
            id = "caddy",
            name = "Caddy v2",
            shortName = "Caddy",
            defaultPort = DEFAULT_CADDY_PORT,
            packageHint = "Built-in (libcaddy.so)",
            installMode = "builtin",
            description = "Modern Go web server bundled inside the piDroid APK with automatic HTTPS, HTTP/3, reverse proxy, and zero-downtime reloads.",
        ),
        EngineDef(
            id = "nginx",
            name = "Nginx",
            shortName = "Nginx",
            defaultPort = DEFAULT_NGINX_PORT,
            packageHint = "Alpine apk: nginx",
            installMode = "apk",
            description = "High-concurrency event-driven web server and reverse proxy running natively inside Alpine Linux (LEMP stack engine).",
        ),
        EngineDef(
            id = "apache",
            name = "Apache HTTP Server",
            shortName = "Apache",
            defaultPort = DEFAULT_APACHE_PORT,
            packageHint = "Alpine apk: apache2",
            installMode = "apk",
            description = "Classic virtual-host web server with mod_rewrite, mod_proxy, and mod_headers running natively inside Alpine (LAMP stack engine).",
        ),
        EngineDef(
            id = "openlitespeed",
            name = "OpenLiteSpeed (OLS)",
            shortName = "OpenLiteSpeed",
            defaultPort = DEFAULT_OLS_PORT,
            adminPort = DEFAULT_OLS_ADMIN_PORT,
            packageHint = "Official OLS Linux tarball + gcompat",
            installMode = "tarball",
            description = "Open-source LiteSpeed server with event-driven architecture, .htaccess rewrite support, and WebAdmin panel on port 7080.",
        ),
        EngineDef(
            id = "litespeed",
            name = "LiteSpeed Enterprise (LSWS)",
            shortName = "LiteSpeed",
            defaultPort = DEFAULT_LSWS_PORT,
            adminPort = 7081,
            packageHint = "Commercial license required",
            installMode = "license",
            description = "Drop-in Apache replacement by LiteSpeed Technologies. Requires a valid commercial license serial; use OpenLiteSpeed for free.",
        ),
    )

    val ENGINE_IDS: Set<String> = ENGINES.map { it.id }.toSet()

    val STACKS: List<StackDef> = listOf(
        StackDef(
            id = "lemp",
            name = "LEMP Stack",
            shortName = "LEMP",
            engineId = "nginx",
            components = listOf("Linux (Alpine)", "Nginx", "MariaDB (MySQL)", "PHP 8.4 + Composer"),
            description = "Fast, low-memory production stack combining Nginx, MariaDB, PHP 8.4 with extensions, and Composer.",
        ),
        StackDef(
            id = "lamp",
            name = "LAMP Stack",
            shortName = "LAMP",
            engineId = "apache",
            components = listOf("Linux (Alpine)", "Apache (httpd)", "MariaDB (MySQL)", "PHP 8.4 + Composer"),
            description = "Industry-standard Apache + MariaDB + PHP 8.4 hosting stack with mod_rewrite and proxy support.",
        ),
        StackDef(
            id = "ols",
            name = "OpenLiteSpeed Stack",
            shortName = "OLS",
            engineId = "openlitespeed",
            components = listOf("Linux (Alpine + gcompat)", "OpenLiteSpeed", "MariaDB (MySQL)", "PHP 8.4 + Composer"),
            description = "High-speed LiteSpeed stack with OpenLiteSpeed, MariaDB, PHP 8.4 extensions, and WebAdmin console.",
        ),
        StackDef(
            id = "caddy_stack",
            name = "Caddy Modern Stack",
            shortName = "Caddy + DB",
            engineId = "caddy",
            components = listOf("Linux (Alpine)", "Caddy v2", "MariaDB (MySQL)", "PHP 8.4 + Composer"),
            description = "Zero-config HTTPS-ready stack pairing built-in Caddy v2 with MariaDB, PHP 8.4, and Composer.",
        ),
    )

    fun engineDef(id: String?): EngineDef? = ENGINES.firstOrNull { it.id == id?.trim()?.lowercase() }

    fun normalizeEngine(id: String?): String {
        val k = id?.trim()?.lowercase().orEmpty()
        return if (k in ENGINE_IDS) k else "caddy"
    }

    fun stackDef(id: String?): StackDef? = STACKS.firstOrNull { it.id == id?.trim()?.lowercase() }

    fun validEnginePort(port: Int, sshPort: Int = 8022): Boolean =
        port in 1024..65535 && port !in RESERVED_PORTS && port != sshPort

    fun olsArchName(abiOrLibDir: String): String {
        val lower = abiOrLibDir.lowercase()
        return when {
            "x86_64" in lower || "amd64" in lower -> "x86_64"
            else -> "aarch64"
        }
    }

    fun engineDaemonName(engineId: String): String = when (normalizeEngine(engineId)) {
        "caddy" -> "caddy"
        "nginx" -> "nginx-server"
        "apache" -> "apache-server"
        "openlitespeed" -> "openlitespeed-server"
        "litespeed" -> "litespeed-server"
        else -> "caddy"
    }

    fun enginesCatalogJson(): JSONArray = JSONArray().apply {
        for (e in ENGINES) {
            put(
                JSONObject()
                    .put("id", e.id)
                    .put("name", e.name)
                    .put("shortName", e.shortName)
                    .put("defaultPort", e.defaultPort)
                    .put("adminPort", e.adminPort ?: JSONObject.NULL)
                    .put("packageHint", e.packageHint)
                    .put("installMode", e.installMode)
                    .put("description", e.description)
            )
        }
    }

    fun stacksCatalogJson(): JSONArray = JSONArray().apply {
        for (s in STACKS) {
            put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("shortName", s.shortName)
                    .put("engineId", s.engineId)
                    .put("components", JSONArray(s.components))
                    .put("description", s.description)
            )
        }
    }

    /** Unrooted Nginx main configuration designed for Alpine/proot. */
    fun nginxMainConfig(
        listenPort: Int = DEFAULT_NGINX_PORT,
        sitesConfPath: String = "/etc/nginx/http.d/pidroid-sites.conf",
    ): String = """# Managed by piDroid Web Hosting (Nginx / LEMP).
worker_processes auto;
pid /tmp/nginx.pid;
error_log /dev/stderr warn;

events {
    worker_connections 512;
}

http {
    include /etc/nginx/mime.types;
    default_type application/octet-stream;

    access_log /dev/stdout;
    sendfile on;
    tcp_nopush on;
    keepalive_timeout 65;
    server_tokens off;
    client_max_body_size 128m;

    client_body_temp_path /tmp/nginx_body;
    proxy_temp_path /tmp/nginx_proxy;
    fastcgi_temp_path /tmp/nginx_fastcgi;
    uwsgi_temp_path /tmp/nginx_uwsgi;
    scgi_temp_path /tmp/nginx_scgi;

    gzip on;
    gzip_types text/plain text/css application/json application/javascript text/xml application/xml image/svg+xml;

    # Default piDroid Nginx health/landing listener on port $listenPort
    server {
        listen 0.0.0.0:$listenPort default_server;
        server_name _;
        add_header X-Powered-By "piDroid Nginx" always;
        location = /_pidroid_health {
            default_type application/json;
            return 200 '{"engine":"nginx","status":"ok","port":$listenPort}';
        }
        location / {
            default_type text/html;
            return 200 '<!doctype html><html><body style="font-family:system-ui;background:#0f1117;color:#eef1f6;padding:32px"><h1>piDroid Nginx is running</h1><p>Listening on port $listenPort. Add a website or deploy LEMP in piDroid cPanel.</p></body></html>';
        }
    }

    include $sitesConfPath;
}
"""

    /** Generates Nginx server blocks for all sites in `websites.json`. */
    fun nginxSitesConfig(
        sites: List<JSONObject>,
        wwwGuestDir: String = "/mnt/www",
        defaultPort: Int = DEFAULT_NGINX_PORT,
    ): String = buildString {
        append("# Managed by piDroid Web Hosting (Nginx sites). Changes here are overwritten.\n\n")
        for (site in sites.sortedBy { it.optString("id") }) {
            append(nginxSiteBlock(site, wwwGuestDir, defaultPort))
            append('\n')
        }
    }

    fun nginxSiteBlock(
        site: JSONObject,
        wwwGuestDir: String = "/mnt/www",
        defaultPort: Int = DEFAULT_NGINX_PORT,
    ): String = buildString {
        val id = site.optString("id")
        val name = site.optString("name", id)
        val domains = site.optJSONArray("domains")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val serverName = if (domains.isEmpty()) "_" else domains.joinToString(" ")
        val rawPort = site.optInt("port", defaultPort)
        // Map sites on Caddy's default 8080 onto Nginx's listener so both engines can run side-by-side without port collisions.
        val listenPort = if (rawPort == DEFAULT_CADDY_PORT || domains.isNotEmpty()) defaultPort else rawPort
        val type = site.optString("type", "static")
        val rootRel = site.optString("rootDir")
        val baseDir = if (rootRel.isEmpty()) wwwGuestDir else "$wwwGuestDir/$rootRel"
        val rewrite = site.optString("rewritePreset", "none")
        val docRoot = if (WebHostingCore.usesPublicDir(rewrite) && type in setOf("static", "spa", "php")) "$baseDir/public" else baseDir
        val indexList = site.optJSONArray("indexFiles")?.let { a -> (0 until a.length()).map { a.getString(it) } }
            ?.takeIf { it.isNotEmpty() } ?: listOf("index.php", "index.html", "index.htm")

        append("# Site: $name ($id)\n")
        append("server {\n")
        append("    listen 0.0.0.0:$listenPort;\n")
        append("    server_name $serverName;\n")
        if (!site.optBoolean("enabled", true)) {
            append("    return 503 'Site paused in piDroid Web Hosting';\n")
            append("}\n")
            return@buildString
        }
        if (site.optBoolean("securityHeaders", true)) {
            append("    add_header X-Content-Type-Options \"nosniff\" always;\n")
            append("    add_header X-Frame-Options \"SAMEORIGIN\" always;\n")
            append("    add_header Referrer-Policy \"strict-origin-when-cross-origin\" always;\n")
        }
        if (site.optBoolean("corsEnabled", false)) {
            append("    add_header Access-Control-Allow-Origin \"*\" always;\n")
            append("    add_header Access-Control-Allow-Methods \"GET, POST, PUT, PATCH, DELETE, OPTIONS\" always;\n")
            append("    add_header Access-Control-Allow-Headers \"Content-Type, Authorization, X-Requested-With\" always;\n")
        }
        when (site.optString("cacheControl", "off")) {
            "1h" -> append("    add_header Cache-Control \"public, max-age=3600\";\n")
            "7d" -> append("    add_header Cache-Control \"public, max-age=604800\";\n")
            "30d" -> append("    add_header Cache-Control \"public, max-age=2592000\";\n")
        }
        site.optJSONObject("headers")?.let { custom ->
            for (k in custom.keys()) {
                if (!k.startsWith('-')) {
                    append("    add_header ").append(k).append(' ').append(quoteApacheNginx(custom.optString(k))).append(" always;\n")
                }
            }
        }
        when (type) {
            "redirect" -> {
                val url = site.optString("redirectUrl")
                val code = if (site.optInt("redirectCode", 301) == 302) 302 else 301
                append("    return $code $url;\n")
            }
            "proxy" -> {
                val rawTarget = site.optString("proxyTarget")
                val target = if (rawTarget.startsWith("http://") || rawTarget.startsWith("https://")) rawTarget else "http://$rawTarget"
                append("    location / {\n")
                append("        proxy_pass $target;\n")
                append("        proxy_http_version 1.1;\n")
                append("        proxy_set_header Host \$host;\n")
                append("        proxy_set_header X-Real-IP \$remote_addr;\n")
                append("        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;\n")
                append("        proxy_set_header X-Forwarded-Proto \$scheme;\n")
                append("        proxy_set_header Upgrade \$http_upgrade;\n")
                append("        proxy_set_header Connection \"upgrade\";\n")
                append("    }\n")
            }
            "node", "python", "go" -> {
                val workerPort = site.optInt("phpPort", WebHostingCore.PHP_PORT_MIN)
                append("    location / {\n")
                append("        proxy_pass http://127.0.0.1:$workerPort;\n")
                append("        proxy_http_version 1.1;\n")
                append("        proxy_set_header Host \$host;\n")
                append("        proxy_set_header X-Real-IP \$remote_addr;\n")
                append("        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;\n")
                append("        proxy_set_header X-Forwarded-Proto \$scheme;\n")
                append("        proxy_set_header Upgrade \$http_upgrade;\n")
                append("        proxy_set_header Connection \"upgrade\";\n")
                append("    }\n")
            }
            else -> {
                append("    root $docRoot;\n")
                append("    index ").append(indexList.joinToString(" ")).append(";\n")
                if (site.optBoolean("directoryListing", false)) append("    autoindex on;\n")
                append("    location ~ /\\.(?!well-known) { deny all; }\n")
                append("    location ~* \\.(sql|sqlite|db|env|lock)$ { deny all; }\n")
                if (rewrite == "wordpress") {
                    append("    location = /wp-config.php { deny all; }\n")
                }
                append("    location / {\n")
                when {
                    type == "spa" || site.optBoolean("spaFallback", false) || rewrite == "spa" ->
                        append("        try_files \$uri \$uri/ /index.html;\n")
                    rewrite in setOf("wordpress", "laravel", "flarum", "php_cms") ->
                        append("        try_files \$uri \$uri/ /index.php?\$query_string;\n")
                    rewrite == "clean_html" ->
                        append("        try_files \$uri \$uri.html \$uri/ =404;\n")
                    else ->
                        append("        try_files \$uri \$uri/ =404;\n")
                }
                append("    }\n")
                if (type == "php") {
                    val phpPort = site.optInt("phpPort", WebHostingCore.PHP_PORT_MIN)
                    append("    location ~ \\.php(/|\$) {\n")
                    append("        proxy_pass http://127.0.0.1:$phpPort;\n")
                    append("        proxy_http_version 1.1;\n")
                    append("        proxy_set_header Host \$host;\n")
                    append("        proxy_set_header X-Real-IP \$remote_addr;\n")
                    append("        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;\n")
                    append("        proxy_set_header X-Forwarded-Proto \$scheme;\n")
                    append("        proxy_set_header X-Pidroid-Orig-Uri \$request_uri;\n")
                    append("    }\n")
                }
            }
        }
        append("}\n")
    }

    /** Unrooted Apache HTTP Server (`httpd`) main configuration for Alpine/proot. */
    fun apacheMainConfig(
        listenPort: Int = DEFAULT_APACHE_PORT,
        sitesConfPath: String = "/etc/apache2/conf.d/pidroid-sites.conf",
        extraPorts: Set<Int> = emptySet(),
    ): String = buildString {
        append("# Managed by piDroid Web Hosting (Apache / LAMP).\n")
        append("ServerRoot /var/www\n")
        append("ServerName 127.0.0.1\n")
        append("PidFile /tmp/httpd.pid\n")
        append("Mutex posixsem\n")
        append("DefaultRuntimeDir /tmp/apache-run\n")
        append("Timeout 60\n")
        append("KeepAlive On\n")
        append("ServerTokens Prod\n")
        append("ServerSignature Off\n\n")
        append("LoadModule mpm_prefork_module /usr/lib/apache2/mod_mpm_prefork.so\n")
        append("LoadModule authz_core_module /usr/lib/apache2/mod_authz_core.so\n")
        append("LoadModule authz_host_module /usr/lib/apache2/mod_authz_host.so\n")
        append("LoadModule dir_module /usr/lib/apache2/mod_dir.so\n")
        append("LoadModule mime_module /usr/lib/apache2/mod_mime.so\n")
        append("LoadModule log_config_module /usr/lib/apache2/mod_log_config.so\n")
        append("LoadModule unixd_module /usr/lib/apache2/mod_unixd.so\n")
        append("LoadModule alias_module /usr/lib/apache2/mod_alias.so\n")
        append("LoadModule rewrite_module /usr/lib/apache2/mod_rewrite.so\n")
        append("LoadModule headers_module /usr/lib/apache2/mod_headers.so\n")
        append("LoadModule proxy_module /usr/lib/apache2/mod_proxy.so\n")
        append("LoadModule proxy_http_module /usr/lib/apache2/mod_proxy_http.so\n")
        append("LoadModule autoindex_module /usr/lib/apache2/mod_autoindex.so\n\n")
        append("TypesConfig /etc/apache2/mime.types\n")
        append("ErrorLog /dev/stderr\n")
        append("LogLevel warn\n")
        append("LogFormat \"%h %l %u %t \\\"%r\\\" %>s %b\" combined\n")
        append("CustomLog /dev/stdout combined\n\n")
        val allPorts = (setOf(listenPort) + extraPorts).sorted()
        for (p in allPorts) append("Listen 0.0.0.0:$p\n")
        append("\n<Directory />\n    AllowOverride None\n    Require all denied\n</Directory>\n\n")
        append("<Directory \"/mnt/www\">\n    Options FollowSymLinks\n    AllowOverride All\n    Require all granted\n</Directory>\n\n")
        append("<VirtualHost *:$listenPort>\n")
        append("    DocumentRoot /var/www/localhost/htdocs\n")
        append("    DirectoryIndex index.html index.htm\n")
        append("    <Directory \"/var/www/localhost/htdocs\">\n")
        append("        Options Indexes FollowSymLinks\n")
        append("        AllowOverride None\n")
        append("        Require all granted\n")
        append("    </Directory>\n")
        append("</VirtualHost>\n\n")
        append("IncludeOptional $sitesConfPath\n")
    }

    /** Generates Apache `<VirtualHost>` definitions for all sites in `websites.json`. */
    fun apacheSitesConfig(
        sites: List<JSONObject>,
        wwwGuestDir: String = "/mnt/www",
        defaultPort: Int = DEFAULT_APACHE_PORT,
    ): String = buildString {
        append("# Managed by piDroid Web Hosting (Apache VirtualHosts). Changes here are overwritten.\n\n")
        for (site in sites.sortedBy { it.optString("id") }) {
            append(apacheSiteBlock(site, wwwGuestDir, defaultPort))
            append('\n')
        }
    }

    fun apacheSiteBlock(
        site: JSONObject,
        wwwGuestDir: String = "/mnt/www",
        defaultPort: Int = DEFAULT_APACHE_PORT,
    ): String = buildString {
        val id = site.optString("id")
        val name = site.optString("name", id)
        val domains = site.optJSONArray("domains")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val rawPort = site.optInt("port", defaultPort)
        val listenPort = if (rawPort == DEFAULT_CADDY_PORT || domains.isNotEmpty()) defaultPort else rawPort
        val type = site.optString("type", "static")
        val rootRel = site.optString("rootDir")
        val baseDir = if (rootRel.isEmpty()) wwwGuestDir else "$wwwGuestDir/$rootRel"
        val rewrite = site.optString("rewritePreset", "none")
        val docRoot = if (WebHostingCore.usesPublicDir(rewrite) && type in setOf("static", "spa", "php")) "$baseDir/public" else baseDir
        val indexList = site.optJSONArray("indexFiles")?.let { a -> (0 until a.length()).map { a.getString(it) } }
            ?.takeIf { it.isNotEmpty() } ?: listOf("index.php", "index.html", "index.htm")

        append("# Site: $name ($id)\n")
        append("<VirtualHost *:$listenPort>\n")
        if (domains.isNotEmpty()) {
            append("    ServerName ").append(domains.first()).append('\n')
            if (domains.size > 1) append("    ServerAlias ").append(domains.drop(1).joinToString(" ")).append('\n')
        } else {
            append("    ServerName $id.local\n")
        }
        if (!site.optBoolean("enabled", true)) {
            append("    RewriteEngine On\n")
            append("    RewriteRule ^ - [R=503,L]\n")
            append("</VirtualHost>\n")
            return@buildString
        }
        if (site.optBoolean("securityHeaders", true)) {
            append("    Header always set X-Content-Type-Options \"nosniff\"\n")
            append("    Header always set X-Frame-Options \"SAMEORIGIN\"\n")
            append("    Header always set Referrer-Policy \"strict-origin-when-cross-origin\"\n")
        }
        if (site.optBoolean("corsEnabled", false)) {
            append("    Header always set Access-Control-Allow-Origin \"*\"\n")
            append("    Header always set Access-Control-Allow-Methods \"GET, POST, PUT, PATCH, DELETE, OPTIONS\"\n")
            append("    Header always set Access-Control-Allow-Headers \"Content-Type, Authorization, X-Requested-With\"\n")
        }
        site.optJSONObject("headers")?.let { custom ->
            for (k in custom.keys()) {
                if (!k.startsWith('-')) {
                    append("    Header always set ").append(k).append(' ').append(quoteApacheNginx(custom.optString(k))).append('\n')
                }
            }
        }
        when (type) {
            "redirect" -> {
                val url = site.optString("redirectUrl")
                val code = if (site.optInt("redirectCode", 301) == 302) 302 else 301
                append("    Redirect $code / $url\n")
            }
            "proxy" -> {
                val rawTarget = site.optString("proxyTarget")
                val target = if (rawTarget.startsWith("http://") || rawTarget.startsWith("https://")) rawTarget else "http://$rawTarget"
                append("    ProxyPreserveHost On\n")
                append("    ProxyPass / $target/\n")
                append("    ProxyPassReverse / $target/\n")
            }
            "node", "python", "go" -> {
                val workerPort = site.optInt("phpPort", WebHostingCore.PHP_PORT_MIN)
                append("    ProxyPreserveHost On\n")
                append("    ProxyPass / http://127.0.0.1:$workerPort/\n")
                append("    ProxyPassReverse / http://127.0.0.1:$workerPort/\n")
            }
            else -> {
                append("    DocumentRoot \"$docRoot\"\n")
                append("    DirectoryIndex ").append(indexList.joinToString(" ")).append('\n')
                append("    <Directory \"$docRoot\">\n")
                val opts = if (site.optBoolean("directoryListing", false)) "Indexes FollowSymLinks" else "FollowSymLinks"
                append("        Options $opts\n")
                append("        AllowOverride All\n")
                append("        Require all granted\n")
                append("    </Directory>\n")
                append("    <FilesMatch \"\\.(sql|sqlite|db|env|lock)$\">\n")
                append("        Require all denied\n")
                append("    </FilesMatch>\n")
                if (rewrite == "wordpress") {
                    append("    <Files \"wp-config.php\">\n")
                    append("        Require all denied\n")
                    append("    </Files>\n")
                }
                when {
                    type == "spa" || site.optBoolean("spaFallback", false) || rewrite == "spa" -> {
                        append("    RewriteEngine On\n")
                        append("    RewriteCond %{DOCUMENT_ROOT}%{REQUEST_URI} !-f\n")
                        append("    RewriteCond %{DOCUMENT_ROOT}%{REQUEST_URI} !-d\n")
                        append("    RewriteRule ^ /index.html [L]\n")
                    }
                    rewrite in setOf("wordpress", "laravel", "flarum", "php_cms") -> {
                        append("    RewriteEngine On\n")
                        append("    RewriteCond %{DOCUMENT_ROOT}%{REQUEST_URI} !-f\n")
                        append("    RewriteCond %{DOCUMENT_ROOT}%{REQUEST_URI} !-d\n")
                        append("    RewriteRule ^ /index.php [QSA,L]\n")
                    }
                    rewrite == "clean_html" -> {
                        append("    RewriteEngine On\n")
                        append("    RewriteCond %{DOCUMENT_ROOT}%{REQUEST_URI}.html -f\n")
                        append("    RewriteRule ^(.*)$ \$1.html [L]\n")
                    }
                }
                if (type == "php") {
                    val phpPort = site.optInt("phpPort", WebHostingCore.PHP_PORT_MIN)
                    append("    ProxyPreserveHost On\n")
                    append("    ProxyPassMatch ^/(.*\\.php(/.*)?)$ http://127.0.0.1:$phpPort/\$1\n")
                }
            }
        }
        append("</VirtualHost>\n")
    }

    /** Generates an OpenLiteSpeed `httpd_config.conf` covering listeners and managed virtual hosts. */
    fun openLiteSpeedConfig(
        sites: List<JSONObject>,
        listenPort: Int = DEFAULT_OLS_PORT,
        adminPort: Int = DEFAULT_OLS_ADMIN_PORT,
        wwwGuestDir: String = "/mnt/www",
    ): String = buildString {
        append("# Managed by piDroid Web Hosting (OpenLiteSpeed).\n")
        append("serverName                pidroid-ols\n")
        append("user                      nobody\n")
        append("group                     nogroup\n")
        append("autoRestart               1\n")
        append("enableGzipCompress        1\n")
        append("showVersionNumber         0\n\n")
        append("errorlog /dev/stderr {\n")
        append("    useServer             0\n")
        append("    logLevel              WARN\n")
        append("}\n\n")
        append("accesslog /dev/stdout {\n")
        append("    useServer             0\n")
        append("    logFormat             \"%h %l %u %t \\\"%r\\\" %>s %b\"\n")
        append("}\n\n")
        append("listener Default {\n")
        append("    address               *:$listenPort\n")
        append("    secure                0\n")
        for (site in sites.sortedBy { it.optString("id") }) {
            val id = site.optString("id")
            val domains = site.optJSONArray("domains")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            val mapHosts = if (domains.isEmpty()) "*" else domains.joinToString(", ")
            append("    map                   $id $mapHosts\n")
        }
        append("}\n\n")
        append("listener AdminListener {\n")
        append("    address               *:$adminPort\n")
        append("    secure                1\n")
        append("}\n\n")
        for (site in sites.sortedBy { it.optString("id") }) {
            val id = site.optString("id")
            val rootRel = site.optString("rootDir")
            val baseDir = if (rootRel.isEmpty()) wwwGuestDir else "$wwwGuestDir/$rootRel"
            val rewrite = site.optString("rewritePreset", "none")
            val type = site.optString("type", "static")
            val docRoot = if (WebHostingCore.usesPublicDir(rewrite) && type in setOf("static", "spa", "php")) "$baseDir/public" else baseDir
            append("virtualhost $id {\n")
            append("    vhRoot                $docRoot\n")
            append("    configFile            /usr/local/lsws/conf/vhosts/$id/vhconf.conf\n")
            append("    allowSymbolLink       1\n")
            append("    enableScript          1\n")
            append("    restrained            0\n")
            append("}\n\n")
        }
    }

    /** Generates an OpenLiteSpeed per-site `vhconf.conf`. */
    fun openLiteSpeedVhostConfig(site: JSONObject, wwwGuestDir: String = "/mnt/www"): String = buildString {
        val id = site.optString("id")
        val type = site.optString("type", "static")
        val rootRel = site.optString("rootDir")
        val baseDir = if (rootRel.isEmpty()) wwwGuestDir else "$wwwGuestDir/$rootRel"
        val rewrite = site.optString("rewritePreset", "none")
        val docRoot = if (WebHostingCore.usesPublicDir(rewrite) && type in setOf("static", "spa", "php")) "$baseDir/public" else baseDir
        append("# piDroid OpenLiteSpeed virtual host: $id\n")
        append("docRoot                   $docRoot/\n")
        append("index {\n")
        append("    useServer             0\n")
        append("    indexFiles            index.php, index.html, index.htm\n")
        append("    autoIndex             ${if (site.optBoolean("directoryListing", false)) 1 else 0}\n")
        append("}\n")
        if (type in WebHostingCore.WORKER_TYPES) {
            val workerPort = site.optInt("phpPort", WebHostingCore.PHP_PORT_MIN)
            append("extprocessor pidroid_$id {\n")
            append("    type                  proxy\n")
            append("    address               127.0.0.1:$workerPort\n")
            append("    maxConns              64\n")
            append("    initTimeout           60\n")
            append("    retryTimeout          0\n")
            append("    respBuffer            0\n")
            append("}\n")
            append("context / {\n")
            append("    type                  proxy\n")
            append("    handler               pidroid_$id\n")
            append("    addDefaultCharset     off\n")
            append("}\n")
        } else if (type == "proxy") {
            val rawTarget = site.optString("proxyTarget").removePrefix("http://").removePrefix("https://")
            append("extprocessor pidroid_$id {\n")
            append("    type                  proxy\n")
            append("    address               $rawTarget\n")
            append("    maxConns              64\n")
            append("}\n")
            append("context / {\n")
            append("    type                  proxy\n")
            append("    handler               pidroid_$id\n")
            append("}\n")
        }
        append("rewrite {\n")
        append("    enable                1\n")
        append("    autoLoadHtaccess      1\n")
        append("}\n")
    }

    /** Structured custom cPanel tool directory linked to real piDroid routes and actions. */
    fun cpanelGroupsJson(): JSONArray = JSONArray().apply {
        fun tool(id: String, label: String, hint: String, icon: String, action: String, target: String) =
            JSONObject()
                .put("id", id)
                .put("label", label)
                .put("hint", hint)
                .put("icon", icon)
                .put("action", action)
                .put("target", target)

        fun group(id: String, title: String, items: List<JSONObject>) =
            JSONObject().put("id", id).put("title", title).put("items", JSONArray(items))

        put(group("servers", "Web Servers & Stacks", listOf(
            tool("eng-mgr", "Web Server Engines", "Caddy, Nginx, Apache, OLS, LSWS", "cluster", "subtab", "servers"),
            tool("lemp", "Deploy LEMP Stack", "Nginx + MariaDB + PHP 8.4", "download", "stack", "lemp"),
            tool("lamp", "Deploy LAMP Stack", "Apache + MariaDB + PHP 8.4", "download", "stack", "lamp"),
            tool("ols", "Deploy OpenLiteSpeed", "OLS + MariaDB + PHP 8.4", "download", "stack", "ols"),
            tool("caddy-stack", "Caddy Modern Stack", "Caddy + MariaDB + PHP 8.4", "download", "stack", "caddy_stack"),
            tool("cfg-editor", "Config Editor", "Caddyfile, nginx.conf, httpd.conf", "file", "subtab", "caddyfile"),
        )))
        put(group("domains", "Domains & Websites", listOf(
            tool("sites", "Websites", "Manage hosted virtual hosts", "globe", "subtab", "sites"),
            tool("add-site", "Add Website", "Create static, PHP, Node, Python, Go", "plus", "act", "whCreateSite"),
            tool("domains", "Domains & Routes", "Reverse proxy hostnames & gates", "globe", "href", "#domains"),
            tool("tunnel", "Cloudflare Tunnel", "Zero Trust public HTTPS", "cloud", "act", "whConfigTunnel"),
            tool("redirects", "Redirects & Proxies", "301/302 & upstream rules", "external", "act", "whCreateSite"),
            tool("deploys", "Git Deployments", "CI/CD web apps from Git repos", "deploy", "href", "#deploys"),
        )))
        put(group("files", "Files & Backups", listOf(
            tool("files", "File Manager", "Browse & edit device files", "folder", "href", "#files"),
            tool("backups", "Backups", "Snapshot & restore apps", "sync", "href", "#backups"),
            tool("storage", "Disk & Storage", "Volumes, SD cards & usage", "disk", "href", "#storage"),
            tool("sftp", "SSH / SFTP Access", "Keys, port & SFTP login", "key", "href", "#ssh"),
        )))
        put(group("databases", "Databases", listOf(
            tool("db-mgr", "Database Center", "MariaDB, PostgreSQL, Valkey", "db", "subtab", "databases"),
            tool("sqlite", "SQLite Browser", "Inspect tables & run SQL", "db", "href", "#databases"),
            tool("phpmyadmin", "phpMyAdmin", "MySQL / MariaDB web admin", "db", "mod", "phpmyadmin"),
            tool("adminer", "Adminer", "Multi-DB web manager", "db", "mod", "adminer"),
        )))
        put(group("software", "Software & Runtimes", listOf(
            tool("store", "1-Click Software", "WordPress, Laravel, Next.js, FastAPI", "download", "subtab", "apps"),
            tool("runtimes", "Runtimes & Languages", "PHP 8.4, Node, Python, Go, Ruby, Rust, Java", "terminal", "subtab", "runtimes"),
            tool("modules", "App Modules", "30+ self-hosted server apps", "modules", "href", "#modules"),
            tool("mail", "Email Server", "Stalwart SMTP/IMAP mail", "mail", "href", "#mail"),
        )))
        put(group("security", "Security & Monitoring", listOf(
            tool("ssl", "SSL / TLS & Root CA", "Local CA, Let's Encrypt, custom PEM", "shield", "subtab", "databases"),
            tool("firewall", "Firewall", "IP allow/deny & rate rules", "shield", "href", "#firewall"),
            tool("req-logs", "Request Logs", "HTTP traffic & status codes", "logs", "href", "#request-logs"),
            tool("settings", "Panel Security", "Passwords, tokens & access", "settings", "href", "#settings"),
        )))
        put(group("advanced", "Advanced Tools", listOf(
            tool("terminal", "Web Terminal", "Interactive shell session", "terminal", "href", "#terminal"),
            tool("routines", "Cron & Routines", "Scheduled automation jobs", "history", "href", "#routines"),
            tool("network", "Network & VPN", "Tailscale, DNS & port forwards", "net", "href", "#network"),
            tool("overview", "Server Metrics", "Live CPU, RAM, battery & uptime", "overview", "href", "#overview"),
        )))
    }

    private fun quoteApacheNginx(raw: String): String =
        "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
