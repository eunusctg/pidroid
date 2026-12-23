package dev.homedroid

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings

/**
 * Helpers that improve foreground server durability and optionally ask Android to trim idle
 * background processes from other apps while keeping piDroid and Chrome untouched.
 *
 * Note: On non-rooted Android, the OS only permits `killBackgroundProcesses` for cached/idle
 * background processes. Active foreground or system-protected apps are managed by Android itself.
 */
object BackgroundHelper {
    private const val RESTART_REQUEST_CODE = 9042

    /**
     * Requests Android to release cached background processes for idle non-system apps other than
     * piDroid, Chrome variants, and critical OS components. Safe to call off the main thread.
     */
    fun trimOtherBackgroundApps(ctx: Context): Int {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return 0
        val pm = ctx.packageManager
        val ownPkg = ctx.packageName
        val candidates = linkedSetOf<String>()

        runCatching {
            am.runningAppProcesses?.forEach { proc ->
                if (proc.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND) {
                    proc.pkgList?.forEach { pkg -> candidates.add(pkg) }
                }
            }
        }

        // Fallback/supplement: include user-installed apps in case Android hides other processes.
        runCatching {
            @Suppress("DEPRECATION")
            val installed = pm.getInstalledApplications(0)
            for (info in installed) {
                val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val isUpdatedSystem = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                if (!isSystem && !isUpdatedSystem) {
                    candidates.add(info.packageName)
                }
            }
        }

        val targets = BackgroundHelperCore.filterTrimTargets(candidates, ownPkg)
        var requested = 0
        for (pkg in targets) {
            if (runCatching { am.killBackgroundProcesses(pkg) }.isSuccess) {
                requested++
            }
        }
        return requested
    }

    /** Schedules a short delayed foreground-service restart after task removal if not stopping. */
    fun scheduleRestartAlarm(ctx: Context, delayMs: Long = 1500L) {
        runCatching {
            val pending = restartPendingIntent(ctx, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) ?: return
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
        }
    }

    /** Cancels any pending restart alarm (for example, when the user explicitly stops the server). */
    fun cancelRestartAlarm(ctx: Context) {
        runCatching {
            val pending = restartPendingIntent(ctx, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
            ctx.getSystemService(AlarmManager::class.java)?.cancel(pending)
            pending.cancel()
        }
    }

    private fun restartPendingIntent(ctx: Context, flags: Int): PendingIntent? {
        val intent = Intent(ctx.applicationContext, ServerService::class.java)
        return if (Build.VERSION.SDK_INT >= 26) {
            PendingIntent.getForegroundService(ctx.applicationContext, RESTART_REQUEST_CODE, intent, flags)
        } else {
            PendingIntent.getService(ctx.applicationContext, RESTART_REQUEST_CODE, intent, flags)
        }
    }

    fun batteryOptimizationIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))

    fun appDetailsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
}
