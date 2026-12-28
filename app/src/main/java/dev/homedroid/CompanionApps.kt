package dev.homedroid

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.system.Os
import android.system.OsConstants
import android.view.View
import java.net.HttpURLConnection
import java.net.URL

/**
 * Android runtime helpers for standalone companion apps such as PocketNT:
 * package detection, launching, device compatibility probing, GitHub release lookup,
 * and an informational bottom sheet.
 */
object CompanionApps {
    private val main = Handler(Looper.getMainLooper())

    fun isInstalled(ctx: Context, app: CompanionAppsCore.CompanionApp): Boolean =
        runCatching {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(app.packageName, 0)
            true
        }.getOrDefault(false)

    fun launch(ctx: Context, app: CompanionAppsCore.CompanionApp): Boolean {
        val intent = ctx.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun deviceCompatibility(ctx: Context, app: CompanionAppsCore.CompanionApp): CompanionAppsCore.Compatibility {
        val pageSize = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)
        val freeBytes = runCatching { StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(0L)
        return CompanionAppsCore.checkCompatibility(
            app = app,
            sdkInt = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            pageSizeBytes = pageSize,
            freeBytes = freeBytes,
        )
    }

    fun openUrl(ctx: Context, url: String): Boolean {
        val safe = CompanionAppsCore.safeHttpsUrl(url) ?: return false
        return runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    /**
     * Fetches the latest GitHub release for [app] on a background thread and opens the release
     * page or APK download URL in the browser. Falls back to [CompanionAppsCore.CompanionApp.releasesUrl]
     * if the API is unreachable or rate-limited.
     */
    fun openLatestRelease(
        ctx: Context,
        app: CompanionAppsCore.CompanionApp,
        onComplete: (message: String) -> Unit,
    ) {
        val appCtx = ctx.applicationContext
        Thread({
            var targetUrl = app.releasesUrl
            var releaseTag: String? = null
            try {
                val conn = (URL(app.releasesApiUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "PiDroid/${BuildConfig.VERSION_NAME}")
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val rel = CompanionAppsCore.parseLatestRelease(body, app.releasesUrl)
                    if (rel != null) {
                        targetUrl = rel.apkUrl ?: rel.htmlUrl
                        releaseTag = rel.tag.takeIf { it.isNotBlank() }
                    }
                }
            } catch (_: Exception) {
                // Fall back gracefully to the official GitHub releases page.
            }
            main.post {
                val opened = openUrl(appCtx, targetUrl)
                val msg = when {
                    !opened -> appCtx.getString(R.string.pocketnt_open_browser_failed)
                    releaseTag != null -> appCtx.getString(R.string.pocketnt_opening_release, releaseTag)
                    else -> appCtx.getString(R.string.pocketnt_opening_releases)
                }
                onComplete(msg)
            }
        }, "companion-release-${app.id}").apply { isDaemon = true; start() }
    }

    fun openOrDetails(
        activity: MobileActivity,
        design: MobileUi,
        app: CompanionAppsCore.CompanionApp,
        onStatusChange: (() -> Unit)? = null,
    ) {
        if (isInstalled(activity, app)) {
            if (!launch(activity, app)) {
                design.snackbar(activity.getString(R.string.pocketnt_launch_failed))
            }
            return
        }
        showDetailsSheet(activity, design, app, onStatusChange)
    }

    fun showDetailsSheet(
        activity: MobileActivity,
        design: MobileUi,
        app: CompanionAppsCore.CompanionApp,
        onStatusChange: (() -> Unit)? = null,
    ) {
        val compat = deviceCompatibility(activity, app)
        val installed = isInstalled(activity, app)
        val sheet = design.sheet(
            app.name,
            activity.getString(R.string.pocketnt_sheet_subtitle),
        )
        val p = design.p

        sheet.body.addView(
            design.text(activity.getString(R.string.pocketnt_description_full), TypeStyle.BodyMedium, p.onSurfaceVariant),
            design.lp(bottom = Space.MD),
        )

        val checks = design.column()
        checks.addView(compatRow(activity, design, compat.meetsAndroidVersion, activity.getString(R.string.pocketnt_req_android)))
        checks.addView(compatRow(activity, design, compat.meetsAbi, activity.getString(R.string.pocketnt_req_arm64)))
        checks.addView(compatRow(activity, design, compat.meetsPageSize, activity.getString(R.string.pocketnt_req_pagesize)))
        val freeText = if (compat.freeBytes > 0L) {
            activity.getString(R.string.pocketnt_req_storage_free, CompanionAppsCore.formatGb(compat.freeBytes))
        } else {
            activity.getString(R.string.pocketnt_req_storage)
        }
        checks.addView(compatRow(activity, design, compat.hasRecommendedStorage, freeText))
        sheet.body.addView(checks, design.lp(bottom = Space.MD))

        sheet.body.addView(
            design.text(activity.getString(R.string.pocketnt_license_note, app.license), TypeStyle.BodySmall, p.onSurfaceVariant).apply {
                setPadding(design.dp(Space.MD), design.dp(Space.SM + 2), design.dp(Space.MD), design.dp(Space.SM + 2))
                background = design.shape(design.containerOf(Tone.Warning), Shape.MD)
                setTextColor(design.onContainerOf(Tone.Warning))
            },
            design.lp(bottom = Space.MD),
        )

        val actions = design.column()
        if (installed) {
            actions.addView(
                design.button(activity.getString(R.string.pocketnt_action_open), ButtonKind.Filled, Icon.OpenExternal) {
                    if (!launch(activity, app)) {
                        sheet.snackbar(activity.getString(R.string.pocketnt_launch_failed))
                    } else {
                        sheet.close()
                    }
                },
                design.lp(bottom = Space.SM),
            )
        } else {
            actions.addView(
                design.button(activity.getString(R.string.pocketnt_action_get_apk), ButtonKind.Filled, Icon.Download) {
                    sheet.snackbar(activity.getString(R.string.pocketnt_checking_release))
                    openLatestRelease(activity, app) { msg ->
                        sheet.snackbar(msg)
                        onStatusChange?.invoke()
                    }
                },
                design.lp(bottom = Space.SM),
            )
        }
        actions.addView(
            design.button(activity.getString(R.string.pocketnt_action_github), ButtonKind.Outlined, Icon.Code) {
                if (!openUrl(activity, app.repoUrl)) {
                    sheet.snackbar(activity.getString(R.string.pocketnt_open_browser_failed))
                }
            },
        )
        sheet.body.addView(actions)
        sheet.show()
    }

    private fun compatRow(activity: MobileActivity, design: MobileUi, ok: Boolean, label: String): View {
        val tone = if (ok) Tone.Success else Tone.Warning
        return design.row().apply {
            setPadding(0, design.dp(Space.XS), 0, design.dp(Space.XS))
            addView(
                design.icon(if (ok) Icon.Check else Icon.Warning, design.accentOf(tone), 18),
                design.lp(design.dp(18), design.dp(18), end = Space.SM),
            )
            addView(
                design.text(label, TypeStyle.BodySmall, design.p.onSurface),
                design.lp(0, -2, 1f),
            )
        }
    }

    fun summaryLine(ctx: Context, app: CompanionAppsCore.CompanionApp): String {
        val compat = deviceCompatibility(ctx, app)
        return when {
            !compat.meetsAbi -> ctx.getString(R.string.pocketnt_status_wrong_abi)
            !compat.meetsAndroidVersion -> ctx.getString(R.string.pocketnt_status_old_android)
            !compat.meetsPageSize -> ctx.getString(R.string.pocketnt_status_16k_pages)
            !compat.hasRecommendedStorage -> ctx.getString(
                R.string.pocketnt_status_low_storage,
                CompanionAppsCore.formatGb(compat.freeBytes),
            )
            else -> ctx.getString(R.string.pocketnt_status_compatible, app.license)
        }
    }
}
