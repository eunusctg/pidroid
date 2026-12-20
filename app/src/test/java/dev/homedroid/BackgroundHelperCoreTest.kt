package dev.homedroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundHelperCoreTest {

    @Test
    fun alwaysKeepsOwnAppAndChromeVariants() {
        val own = "dev.pidroid"
        assertTrue(BackgroundHelperCore.shouldKeep(own, own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.android.chrome", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.chrome.beta", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.chrome.dev", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.chrome.canary", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.android.chrome.beta", own))
    }

    @Test
    fun keepsCriticalSystemPackagesAndAllowsUserApps() {
        val own = "dev.pidroid"
        assertTrue(BackgroundHelperCore.shouldKeep("android", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.android.systemui", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.google.android.gms", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.android.providers.settings", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.google.android.inputmethod.latin", own))
        assertTrue(BackgroundHelperCore.shouldKeep("com.sec.android.app.launcher", own))
        assertTrue(BackgroundHelperCore.shouldKeep("", own))

        assertFalse(BackgroundHelperCore.shouldKeep("com.example.game", own))
        assertFalse(BackgroundHelperCore.shouldKeep("org.videolan.vlc", own))
        assertFalse(BackgroundHelperCore.shouldKeep("com.spotify.music", own))
    }

    @Test
    fun filtersDuplicatesAndPreservesChrome() {
        val targets = BackgroundHelperCore.filterTrimTargets(
            listOf(
                "dev.pidroid",
                "com.android.chrome",
                "com.example.app1",
                "com.example.app1",
                "com.android.systemui",
                "  com.example.app2  ",
                "",
                "com.chrome.canary",
            ),
            ownPackage = "dev.pidroid",
        )
        assertEquals(listOf("com.example.app1", "com.example.app2"), targets)
    }
}
