package dev.homedroid

/**
 * Pure package filtering rules for [BackgroundHelper].
 * Ensures piDroid, Chrome variants, and critical system components are never asked to release
 * background processes when the user enables memory trimming on server start.
 */
object BackgroundHelperCore {
    val CHROME_PACKAGES: Set<String> = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.chrome.work",
    )

    private val PROTECTED_EXACT: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.android.phone",
        "com.android.settings",
        "com.android.bluetooth",
        "com.android.nfc",
        "com.android.server.telecom",
        "com.android.keychain",
        "com.android.shell",
        "com.android.externalstorage",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.webview",
        "com.android.webview",
        "com.google.android.apps.nexuslauncher",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.swiftkey.swiftkeyconfigurator",
        "com.touchtype.swiftkey",
    )

    private val PROTECTED_PREFIXES: List<String> = listOf(
        "com.android.chrome",
        "com.chrome.",
        "com.android.providers.",
        "com.android.networkstack",
        "com.android.launcher",
        "com.android.inputmethod",
        "com.android.internal.",
        "com.android.wifi",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.google.android.ext.",
        "com.google.android.networkstack",
        "com.google.android.providers.",
        "com.google.android.inputmethod",
        "com.sec.android.app.launcher",
        "com.miui.home",
        "com.oneplus.launcher",
        "com.huawei.android.launcher",
        "com.oppo.launcher",
    )

    /** Returns true when [pkg] must be left untouched during background memory trimming. */
    fun shouldKeep(pkg: String, ownPackage: String): Boolean {
        val name = pkg.trim()
        if (name.isEmpty()) return true
        if (name == ownPackage) return true
        if (name in CHROME_PACKAGES) return true
        if (name in PROTECTED_EXACT) return true
        if (PROTECTED_PREFIXES.any { name.startsWith(it) }) return true
        return false
    }

    /** Deduplicates and returns only packages eligible for `killBackgroundProcesses`. */
    fun filterTrimTargets(packages: Iterable<String>, ownPackage: String): List<String> =
        packages
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !shouldKeep(it, ownPackage) }
            .distinct()
            .toList()
}
