package dev.homedroid

import org.json.JSONObject

/**
 * Pure metadata, compatibility checks, and GitHub release parsing for standalone Android companion
 * apps (such as PocketNT) that cannot run as Alpine/proot server modules.
 *
 * Kept free of Android imports so every rule is unit-tested on the JVM.
 */
object CompanionAppsCore {
    const val GIB = 1024L * 1024L * 1024L

    data class CompanionApp(
        val id: String,
        val name: String,
        val packageName: String,
        val repoUrl: String,
        val releasesUrl: String,
        val releasesApiUrl: String,
        val license: String,
        val minSdk: Int,
        val requiresArm64: Boolean,
        val requires4kPages: Boolean,
        val recommendedFreeBytes: Long,
    )

    data class Compatibility(
        val supported: Boolean,
        val meetsAndroidVersion: Boolean,
        val meetsAbi: Boolean,
        val meetsPageSize: Boolean,
        val hasRecommendedStorage: Boolean,
        val freeBytes: Long,
        val pageSizeBytes: Long,
    )

    data class LatestRelease(
        val tag: String,
        val htmlUrl: String,
        val apkUrl: String?,
        val apkName: String?,
        val apkSizeBytes: Long,
    )

    val POCKETNT = CompanionApp(
        id = "pocketnt",
        name = "PocketNT",
        packageName = "com.pocketnt.app",
        repoUrl = "https://github.com/everettjf/PocketNT",
        releasesUrl = "https://github.com/everettjf/PocketNT/releases",
        releasesApiUrl = "https://api.github.com/repos/everettjf/PocketNT/releases/latest",
        license = "GPL-3.0",
        minSdk = 31,
        requiresArm64 = true,
        requires4kPages = true,
        recommendedFreeBytes = 13L * GIB,
    )

    val ALL: List<CompanionApp> = listOf(POCKETNT)

    /**
     * Checks whether the current device meets hard compatibility requirements ([supported]) and
     * recommended free storage ([hasRecommendedStorage]).
     */
    fun checkCompatibility(
        app: CompanionApp,
        sdkInt: Int,
        supportedAbis: Collection<String>,
        pageSizeBytes: Long,
        freeBytes: Long,
    ): Compatibility {
        val meetsAndroid = sdkInt >= app.minSdk
        val meetsAbi = !app.requiresArm64 || supportedAbis.any { it.equals("arm64-v8a", ignoreCase = true) }
        val meetsPageSize = !app.requires4kPages || pageSizeBytes <= 0L || pageSizeBytes <= 4096L
        val hasStorage = freeBytes <= 0L || freeBytes >= app.recommendedFreeBytes
        return Compatibility(
            supported = meetsAndroid && meetsAbi && meetsPageSize,
            meetsAndroidVersion = meetsAndroid,
            meetsAbi = meetsAbi,
            meetsPageSize = meetsPageSize,
            hasRecommendedStorage = hasStorage,
            freeBytes = freeBytes,
            pageSizeBytes = pageSizeBytes,
        )
    }

    /**
     * Parses a GitHub `/releases/latest` JSON payload, preferring an HTTPS `.apk` asset and
     * falling back to the release's HTTPS HTML page.
     */
    fun parseLatestRelease(json: String, fallbackReleasesUrl: String): LatestRelease? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (obj.optBoolean("draft")) return null
        val tag = obj.optString("tag_name").trim()
        val rawHtml = obj.optString("html_url").trim()
        val htmlUrl = safeHttpsUrl(rawHtml) ?: safeHttpsUrl(fallbackReleasesUrl) ?: return null

        var apkUrl: String? = null
        var apkName: String? = null
        var apkSize = 0L
        val assets = obj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                val url = safeHttpsUrl(asset.optString("browser_download_url").trim())
                if (name.endsWith(".apk", ignoreCase = true) && url != null) {
                    apkUrl = url
                    apkName = name
                    apkSize = asset.optLong("size", 0L).coerceAtLeast(0L)
                    break
                }
            }
        }
        return LatestRelease(
            tag = tag,
            htmlUrl = htmlUrl,
            apkUrl = apkUrl,
            apkName = apkName,
            apkSizeBytes = apkSize,
        )
    }

    /** Mirrors [AppLibraryCore.matches] so search and Installed/Available tabs filter companions consistently. */
    fun matches(app: CompanionApp, query: String, installed: Boolean, filter: Int): Boolean {
        val filterOk = when (filter) {
            1 -> installed
            2 -> !installed
            else -> true
        }
        if (!filterOk) return false
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return app.name.lowercase().contains(q) ||
            app.id.lowercase().contains(q) ||
            app.packageName.lowercase().contains(q) ||
            "windows".contains(q) ||
            "arm64".contains(q)
    }

    /** Returns [url] only if it uses HTTPS and has a non-empty host. */
    fun safeHttpsUrl(url: String): String? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val rest = url.substring("https://".length)
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        return if (host.isNotBlank() && '.' in host) url else null
    }

    /** Whole GiB formatted cleanly for compatibility summaries (e.g. `13 GB`, `4.5 GB`). */
    fun formatGb(bytes: Long): String {
        if (bytes <= 0L) return "0 GB"
        val tenths = (bytes * 10L) / GIB
        return if (tenths % 10L == 0L) "${tenths / 10L} GB" else "${tenths / 10L}.${tenths % 10L} GB"
    }
}
